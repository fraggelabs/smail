package dev.fraggelabs.smail.core.mail

/**
 * Strict transport and protocol defaults for IMAP, SMTP, and autoconfig discovery.
 */
object MailProtocolDefaults {
    const val IMAPS_PORT: Int = 993
    const val IMAP_STARTTLS_PORT: Int = 143
    const val SMTPS_PORT: Int = 465
    const val SMTP_STARTTLS_PORT: Int = 587

    const val CONNECT_TIMEOUT_MS: Int = 15_000
    const val READ_TIMEOUT_MS: Int = 30_000
    const val WRITE_TIMEOUT_MS: Int = 30_000

    val ALLOWED_TLS_PROTOCOLS: List<String> = listOf("TLSv1.3", "TLSv1.2")
}
