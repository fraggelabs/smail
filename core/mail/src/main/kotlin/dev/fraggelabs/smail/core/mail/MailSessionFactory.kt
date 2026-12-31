package dev.fraggelabs.smail.core.mail

import dev.fraggelabs.smail.core.mail.autoconfig.TlsMode
import dev.fraggelabs.smail.core.security.tls.StrictTlsSocketFactory
import jakarta.activation.CommandMap
import jakarta.activation.MailcapCommandMap
import jakarta.mail.Session
import java.util.Properties
import javax.net.ssl.X509TrustManager

/**
 * Ensures Jakarta Activation's [MailcapCommandMap] has standard MIME data handlers registered
 * explicitly on Android, where classloader lookup of `META-INF/mailcap` can be inconsistent.
 */
object MailcapInitializer {

    @Volatile
    private var initialized = false

    fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val existing = CommandMap.getDefaultCommandMap() as? MailcapCommandMap ?: MailcapCommandMap()
            existing.addMailcap("text/html;; x-java-content-handler=org.eclipse.angus.mail.handlers.text_html")
            existing.addMailcap("text/xml;; x-java-content-handler=org.eclipse.angus.mail.handlers.text_xml")
            existing.addMailcap("text/plain;; x-java-content-handler=org.eclipse.angus.mail.handlers.text_plain")
            existing.addMailcap(
                "multipart/*;; x-java-content-handler=org.eclipse.angus.mail.handlers.multipart_mixed",
            )
            existing.addMailcap(
                "message/rfc822;; x-java-content-handler=org.eclipse.angus.mail.handlers.message_rfc822",
            )
            CommandMap.setDefaultCommandMap(existing)
            initialized = true
        }
    }
}

/**
 * Constructs TLS-hardened Jakarta Mail [Session] instances for IMAP and SMTP.
 *
 * Security invariants enforced on every session:
 * - TLS 1.3 and TLS 1.2 ONLY via [StrictTlsSocketFactory].
 * - Strict certificate hostname verification (`ssl.checkserveridentity = true`).
 * - Never fall back to cleartext sockets (`ssl.socketFactory.fallback = false`).
 * - For [TlsMode.STARTTLS], `starttls.required = true` strictly forbids silent downgrade to plaintext.
 * - Debug wire logging permanently disabled (`session.debug = false`) so passwords never leak.
 */
class MailSessionFactory(
    private val trustManager: X509TrustManager = StrictTlsSocketFactory.systemDefaultTrustManager(),
) {

    fun createImapSession(config: ImapServerConfig): Pair<String, Session> {
        MailcapInitializer.ensureInitialized()
        val protocol = when (config.tlsMode) {
            TlsMode.IMPLICIT_TLS -> "imaps"
            TlsMode.STARTTLS -> "imap"
        }
        val socketFactory = StrictTlsSocketFactory.create(trustManager)
        val props = Properties().apply {
            put("mail.$protocol.host", config.host)
            put("mail.$protocol.port", config.port.toString())
            put("mail.$protocol.connectiontimeout", MailProtocolDefaults.CONNECT_TIMEOUT_MS.toString())
            put("mail.$protocol.timeout", MailProtocolDefaults.READ_TIMEOUT_MS.toString())
            put("mail.$protocol.writetimeout", MailProtocolDefaults.WRITE_TIMEOUT_MS.toString())
            put("mail.$protocol.ssl.protocols", MailProtocolDefaults.ALLOWED_TLS_PROTOCOLS.joinToString(" "))
            put("mail.$protocol.ssl.checkserveridentity", "true")
            put("mail.$protocol.ssl.socketFactory", socketFactory)
            put("mail.$protocol.socketFactory.fallback", "false")
            put("mail.$protocol.ssl.socketFactory.fallback", "false")
            put("mail.$protocol.partialfetch", "true")
            put("mail.$protocol.fetchsize", "524288")
            if (config.tlsMode == TlsMode.IMPLICIT_TLS) {
                put("mail.$protocol.ssl.enable", "true")
                put("mail.$protocol.socketFactory", socketFactory)
            } else {
                put("mail.$protocol.starttls.enable", "true")
                put("mail.$protocol.starttls.required", "true")
            }
        }
        val session = Session.getInstance(props).apply { debug = false }
        return protocol to session
    }

    fun createSmtpSession(config: SmtpServerConfig): Pair<String, Session> {
        MailcapInitializer.ensureInitialized()
        val protocol = when (config.tlsMode) {
            TlsMode.IMPLICIT_TLS -> "smtps"
            TlsMode.STARTTLS -> "smtp"
        }
        val socketFactory = StrictTlsSocketFactory.create(trustManager)
        val props = Properties().apply {
            put("mail.$protocol.host", config.host)
            put("mail.$protocol.port", config.port.toString())
            put("mail.$protocol.auth", "true")
            put("mail.$protocol.connectiontimeout", MailProtocolDefaults.CONNECT_TIMEOUT_MS.toString())
            put("mail.$protocol.timeout", MailProtocolDefaults.READ_TIMEOUT_MS.toString())
            put("mail.$protocol.writetimeout", MailProtocolDefaults.WRITE_TIMEOUT_MS.toString())
            put("mail.$protocol.ssl.protocols", MailProtocolDefaults.ALLOWED_TLS_PROTOCOLS.joinToString(" "))
            put("mail.$protocol.ssl.checkserveridentity", "true")
            put("mail.$protocol.ssl.socketFactory", socketFactory)
            put("mail.$protocol.socketFactory.fallback", "false")
            put("mail.$protocol.ssl.socketFactory.fallback", "false")
            if (config.tlsMode == TlsMode.IMPLICIT_TLS) {
                put("mail.$protocol.ssl.enable", "true")
                put("mail.$protocol.socketFactory", socketFactory)
            } else {
                put("mail.$protocol.starttls.enable", "true")
                put("mail.$protocol.starttls.required", "true")
            }
        }
        val session = Session.getInstance(props).apply { debug = false }
        return protocol to session
    }

    fun createOfflineSession(): Session {
        MailcapInitializer.ensureInitialized()
        return Session.getInstance(Properties()).apply { debug = false }
    }
}
