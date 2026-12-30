package dev.fraggelabs.smail.core.security.html

import dev.fraggelabs.smail.core.security.SecurityConstants
import dev.fraggelabs.smail.core.security.SmailLogger
import dev.fraggelabs.smail.core.security.tls.HardenedHttpClientFactory
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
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
 * Proxies opt-in remote images for the locked-down WebView over HTTPS only.
 *
 * Security controls:
 * - Uses [HardenedHttpClientFactory] (TLS 1.2/1.3 only, HTTPS-only redirects, zero cookies).
 * - Strips `Referer` and uses a generic `User-Agent` to minimize tracking fingerprints.
 * - Enforces a strict byte cap ([SecurityConstants.MAX_REMOTE_IMAGE_BYTES] = 5 MiB).
 * - Validates BOTH declared `Content-Type` and magic bytes, allowing safe raster formats only
 *   (`png`, `jpeg`, `gif`, `webp`, `avif`) and explicitly rejecting `image/svg+xml`.
 */
class SafeRemoteImageFetcher(
    private val httpClient: OkHttpClient = HardenedHttpClientFactory.create(),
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
                val sniffedMime = sniffRasterMime(bytes) ?: return null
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

    private fun sniffRasterMime(bytes: ByteArray): String? {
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
