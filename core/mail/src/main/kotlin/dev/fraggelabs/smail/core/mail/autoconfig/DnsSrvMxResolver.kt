package dev.fraggelabs.smail.core.mail.autoconfig

import android.net.DnsResolver
import android.os.CancellationSignal
import dev.fraggelabs.smail.core.security.SmailLogger
import kotlinx.coroutines.suspendCancellableCoroutine
import org.minidns.dnsmessage.DnsMessage
import org.minidns.dnsmessage.Question
import org.minidns.record.MX
import org.minidns.record.Record
import org.minidns.record.SRV
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.coroutines.resume

data class SrvRecord(
    val priority: Int,
    val weight: Int,
    val port: Int,
    val target: String,
)

data class MxRecord(
    val preference: Int,
    val exchange: String,
)

interface DnsLookup {
    suspend fun querySrv(name: String): List<SrvRecord>
    suspend fun queryMx(domain: String): List<MxRecord>
}

/**
 * RFC 1035 wire encoder/decoder built on `minidns-core`.
 *
 * Used strictly for wire packet construction and safe response parsing while delegating
 * actual network transport to Android's platform [DnsResolver] (respecting Private DNS & VPN).
 */
object MiniDnsWireCodec {

    fun buildQueryPacket(name: String, type: Record.TYPE): ByteArray =
        DnsMessage.builder()
            .setRecursionDesired(true)
            .setQuestion(Question(name, type))
            .build()
            .toArray()

    fun parseSrvResponse(rawResponse: ByteArray): List<SrvRecord> {
        val message = parseMessageSafely(rawResponse) ?: return emptyList()
        if (message.responseCode != DnsMessage.RESPONSE_CODE.NO_ERROR) return emptyList()
        return message.answerSection
            .mapNotNull { record ->
                val srv = record.payload as? SRV ?: return@mapNotNull null
                val target = srv.target.toString().trimEnd('.').lowercase(Locale.ROOT)
                // RFC 2782: target "." (empty after trimEnd) explicitly means service not available.
                if (target.isEmpty() || !AutoconfigSecurityFilter.isValidHostname(target)) {
                    return@mapNotNull null
                }
                if (!AutoconfigSecurityFilter.isValidPort(srv.port)) {
                    return@mapNotNull null
                }
                SrvRecord(
                    priority = srv.priority,
                    weight = srv.weight,
                    port = srv.port,
                    target = target,
                )
            }
            .sortedWith(compareBy<SrvRecord> { it.priority }.thenByDescending { it.weight })
    }

    fun parseMxResponse(rawResponse: ByteArray): List<MxRecord> {
        val message = parseMessageSafely(rawResponse) ?: return emptyList()
        if (message.responseCode != DnsMessage.RESPONSE_CODE.NO_ERROR) return emptyList()
        return message.answerSection
            .mapNotNull { record ->
                val mx = record.payload as? MX ?: return@mapNotNull null
                val exchange = mx.target.toString().trimEnd('.').lowercase(Locale.ROOT)
                // RFC 7505: null MX "." means domain does not accept mail.
                if (exchange.isEmpty() || !AutoconfigSecurityFilter.isValidHostname(exchange)) {
                    return@mapNotNull null
                }
                MxRecord(
                    preference = mx.priority,
                    exchange = exchange,
                )
            }
            .sortedBy { it.preference }
    }

    private fun parseMessageSafely(rawResponse: ByteArray): DnsMessage? {
        if (rawResponse.size < MIN_DNS_HEADER_BYTES) return null
        return runCatching { DnsMessage(rawResponse) }
            .onFailure { SmailLogger.w(TAG, "Ignored malformed DNS response packet") }
            .getOrNull()
    }

    private const val TAG = "MiniDnsWireCodec"
    private const val MIN_DNS_HEADER_BYTES = 12
}

/**
 * Android platform DNS lookup using `android.net.DnsResolver.rawQuery(network, dname, nsClass, nsType, ...)`.
 *
 * Delegates wire-query construction (transaction ID, EDNS0, flags) to Android's `netd` resolver
 * so Private DNS (DoT/DoH) and active VPN DNS routing work reliably across Android versions,
 * while parsing the raw RFC 1035 answer packet with [MiniDnsWireCodec].
 */
class AndroidDnsResolverLookup(
    private val executor: Executor = Executors.newSingleThreadExecutor(),
) : DnsLookup {

    override suspend fun querySrv(name: String): List<SrvRecord> {
        val response = executeTypedRawQuery(name, TYPE_SRV) ?: return emptyList()
        return MiniDnsWireCodec.parseSrvResponse(response)
    }

    override suspend fun queryMx(domain: String): List<MxRecord> {
        val response = executeTypedRawQuery(domain, TYPE_MX) ?: return emptyList()
        return MiniDnsWireCodec.parseMxResponse(response)
    }

    private suspend fun executeTypedRawQuery(dname: String, nsType: Int): ByteArray? =
        suspendCancellableCoroutine { continuation ->
            val cancellationSignal = CancellationSignal()
            continuation.invokeOnCancellation { cancellationSignal.cancel() }

            DnsResolver.getInstance().rawQuery(
                null,
                dname,
                DnsResolver.CLASS_IN,
                nsType,
                DnsResolver.FLAG_EMPTY,
                executor,
                cancellationSignal,
                object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) {
                        SmailLogger.d(
                            TAG,
                            "rawQuery($dname, type=$nsType) rcode=$rcode bytes=${answer.size}",
                        )
                        if (continuation.isActive) {
                            continuation.resume(if (rcode == 0 && answer.isNotEmpty()) answer else null)
                        }
                    }

                    override fun onError(error: DnsResolver.DnsException) {
                        SmailLogger.w(TAG, "DnsResolver rawQuery($dname, type=$nsType) failed: ${error.code}", error)
                        if (continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                },
            )
        }

    companion object {
        private const val TAG = "AndroidDnsResolver"
        private const val TYPE_MX = 15
        private const val TYPE_SRV = 33
    }
}
