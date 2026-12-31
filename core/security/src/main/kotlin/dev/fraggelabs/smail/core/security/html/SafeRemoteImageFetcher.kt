package dev.fraggelabs.smail.core.security.html

import dev.fraggelabs.smail.core.security.SecurityConstants
import dev.fraggelabs.smail.core.security.SmailLogger
import dev.fraggelabs.smail.core.security.tls.HardenedHttpClientFactory
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale

data class FetchedRasterImage(
    val mimeType: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FetchedRasterImage) return false
        return mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * mimeType.hashCode() + bytes.contentHashCode()
}

/**
 * Shared strict raster image magic-byte sniffer allowing only safe raster formats
 * (`png`, `jpeg`, `gif`, `webp`, `avif`) and rejecting SVG or arbitrary payloads.
 */
object RasterImageSniffer {

    private const val HEADER_SNIFF_BYTES = 16

    fun sniffMimeType(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        return when {
            isPng(bytes) -> "image/png"
            isJpeg(bytes) -> "image/jpeg"
            isGif(bytes) -> "image/gif"
            isWebp(bytes) -> "image/webp"
            isAvif(bytes) -> "image/avif"
            else -> null
        }
    }

    fun sniffFromFile(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val header = ByteArray(HEADER_SNIFF_BYTES)
            val bytesRead = FileInputStream(file).use { it.read(header) }
            if (bytesRead < 12) null else sniffMimeType(header.copyOf(bytesRead))
        }.getOrNull()
    }

    private fun isPng(b: ByteArray): Boolean =
        b[0] == 0x89.toByte() && b[1] == 0x50.toByte() && b[2] == 0x4E.toByte() && b[3] == 0x47.toByte()

    private fun isJpeg(b: ByteArray): Boolean =
        b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()

    private fun isGif(b: ByteArray): Boolean {
        val header = String(b, 0, 6, Charsets.US_ASCII)
        return header == "GIF87a" || header == "GIF89a"
    }

    private fun isWebp(b: ByteArray): Boolean =
        String(b, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(b, 8, 4, Charsets.US_ASCII) == "WEBP"

    private fun isAvif(b: ByteArray): Boolean {
        if (String(b, 4, 4, Charsets.US_ASCII) != "ftyp") return false
        val brand = String(b, 8, 4, Charsets.US_ASCII)
        return brand == "avif" || brand == "avis"
    }
}

/**
 * OkHttp [Dns] guard that blocks loopback, link-local, RFC 1918 private, Carrier-Grade NAT,
 * multicast, unspecified, and IPv6 ULA addresses to prevent opt-in remote images from probing
 * local LAN or loopback HTTPS services (SSRF defense).
 */
class PublicInternetDns(
    private val delegate: Dns = Dns.SYSTEM,
) : Dns {

    override fun lookup(hostname: String): List<InetAddress> {
        val resolved = delegate.lookup(hostname)
        if (resolved.isEmpty() || resolved.any(::isBlockedAddress)) {
            throw UnknownHostException("Blocked non-public IP address for host: $hostname")
        }
        return resolved
    }

    companion object {
        fun isBlockedAddress(address: InetAddress): Boolean {
            if (isJavaNonPublicFlag(address)) return true
            return when (address) {
                is Inet4Address -> isBlockedIpv4(address.address)
                is Inet6Address -> isBlockedIpv6(address.address)
                else -> true
            }
        }

        private fun isJavaNonPublicFlag(address: InetAddress): Boolean = when {
            address.isLoopbackAddress -> true
            address.isLinkLocalAddress -> true
            address.isSiteLocalAddress -> true
            address.isAnyLocalAddress -> true
            address.isMulticastAddress -> true
            else -> false
        }

        private val BLOCKED_IPV4_FIRST_OCTETS = setOf(0, 10, 127)

        private fun isBlockedIpv4(bytes: ByteArray): Boolean {
            if (bytes.size != 4) return true
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 in BLOCKED_IPV4_FIRST_OCTETS || b0 >= 224) return true
            return isBlockedIpv4Pair(b0, b1)
        }

        private fun isBlockedIpv4Pair(b0: Int, b1: Int): Boolean = when (b0) {
            100 -> (b1 and 0xC0) == 64 // RFC 6598 CGNAT 100.64.0.0/10
            169 -> b1 == 254 // Link-local 169.254.0.0/16
            172 -> b1 in 16..31 // RFC 1918 172.16.0.0/12
            192 -> b1 == 168 // RFC 1918 192.168.0.0/16
            else -> false
        }

        private fun isBlockedIpv6(bytes: ByteArray): Boolean {
            if (bytes.size != 16) return true
            val b0 = bytes[0].toInt() and 0xFF
            if ((b0 and 0xFE) == 0xFC) return true // fc00::/7 Unique Local Addresses (ULA)
            val isIpv4Mapped = (0 until 10).all { bytes[it].toInt() == 0 } &&
                bytes[10] == 0xFF.toByte() &&
                bytes[11] == 0xFF.toByte()
            return isIpv4Mapped && isBlockedIpv4(bytes.copyOfRange(12, 16))
        }
    }
}

/**
 * Proxies opt-in remote images for the locked-down WebView over HTTPS only.
 *
 * Security controls:
 * - Uses [HardenedHttpClientFactory] (TLS 1.2/1.3 only, HTTPS-only redirects, zero cookies)
 *   paired with [PublicInternetDns] so remote images cannot probe loopback or local LAN hosts.
 * - Strips `Referer` and uses a generic `User-Agent` to minimize tracking fingerprints.
 * - Enforces a strict byte cap ([SecurityConstants.MAX_REMOTE_IMAGE_BYTES] = 5 MiB).
 * - Validates BOTH declared `Content-Type` and magic bytes, allowing safe raster formats only
 *   (`png`, `jpeg`, `gif`, `webp`, `avif`) and explicitly rejecting `image/svg+xml`.
 */
class SafeRemoteImageFetcher(
    private val httpClient: OkHttpClient = HardenedHttpClientFactory.create(dns = PublicInternetDns()),
    private val maxBytes: Long = SecurityConstants.MAX_REMOTE_IMAGE_BYTES,
) {

    fun fetchSafeRasterImage(approvedHttpsUrl: String): FetchedRasterImage? {
        if (!approvedHttpsUrl.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val request = Request.Builder()
            .url(approvedHttpsUrl)
            .header("User-Agent", GENERIC_USER_AGENT)
            .header("Accept", "image/png, image/jpeg, image/gif, image/webp, image/avif")
            .removeHeader("Referer")
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val contentLength = response.body.contentLength()
                if (contentLength > maxBytes) return null

                val declaredMime = response.header("Content-Type")
                    ?.substringBefore(';')
                    ?.trim()
                    ?.lowercase(Locale.ROOT)
                    .orEmpty()

                if (declaredMime == "image/svg+xml" || declaredMime !in ALLOWED_RASTER_MIMES) {
                    return null
                }

                val bytes = readBounded(response.body.byteStream(), maxBytes) ?: return null
                val sniffedMime = RasterImageSniffer.sniffMimeType(bytes) ?: return null
                FetchedRasterImage(mimeType = sniffedMime, bytes = bytes)
            }
        } catch (e: IOException) {
            SmailLogger.w(TAG, "Blocked or failed remote image fetch", e)
            null
        }
    }

    private fun readBounded(stream: InputStream, limit: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        private const val TAG = "SafeRemoteImageFetcher"
        private const val GENERIC_USER_AGENT = "smail/1.0"
        private val ALLOWED_RASTER_MIMES = setOf(
            "image/png",
            "image/jpeg",
            "image/jpg",
            "image/gif",
            "image/webp",
            "image/avif",
        )
    }
}
