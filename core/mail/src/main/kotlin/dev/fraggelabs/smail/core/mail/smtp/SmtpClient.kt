package dev.fraggelabs.smail.core.mail.smtp

import dev.fraggelabs.smail.core.mail.MailSessionFactory
import dev.fraggelabs.smail.core.mail.SmtpServerConfig
import dev.fraggelabs.smail.core.security.SmailLogger
import jakarta.mail.internet.MimeMessage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

/**
 * Stateless, TLS-hardened SMTP client built on Eclipse Angus Mail.
 *
 * Transmits pre-built RFC 5322 MIME byte arrays so the exact same `Message-ID` and payload
 * can be appended to IMAP `\Sent` afterward.
 */
class SmtpClient(
    private val sessionFactory: MailSessionFactory = MailSessionFactory(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun verifyConnection(config: SmtpServerConfig) = withContext(ioDispatcher) {
        val (protocol, session) = sessionFactory.createSmtpSession(config)
        val transport = session.getTransport(protocol)
        try {
            transport.connect(config.host, config.port, config.username, config.password)
            SmailLogger.d(TAG, "Verified SMTP connection to ${config.host}:${config.port}")
        } finally {
            runCatching {
                if (transport.isConnected) transport.close()
            }
        }
    }

    suspend fun send(
        config: SmtpServerConfig,
        rawMimeBytes: ByteArray,
    ) = withContext(ioDispatcher) {
        val (protocol, session) = sessionFactory.createSmtpSession(config)
        val mimeMessage = MimeMessage(session, ByteArrayInputStream(rawMimeBytes))
        val recipients = mimeMessage.allRecipients
        require(!recipients.isNullOrEmpty()) { "Outgoing message must have at least one recipient." }

        val transport = session.getTransport(protocol)
        try {
            transport.connect(config.host, config.port, config.username, config.password)
            transport.sendMessage(mimeMessage, recipients)
        } finally {
            runCatching {
                if (transport.isConnected) transport.close()
            }
        }
    }

    companion object {
        private const val TAG = "SmtpClient"
    }
}
