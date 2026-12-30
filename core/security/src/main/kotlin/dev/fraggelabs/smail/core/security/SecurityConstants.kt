package dev.fraggelabs.smail.core.security

/**
 * Shared compile-time security constants for smail.
 */
object SecurityConstants {
    /** Increment whenever HTML sanitization rules tighten so cached bodies re-sanitize. */
    const val HTML_SANITIZER_VERSION: Int = 1

    /** Virtual local HTTPS origin used by WebViewAssetLoader for permanent CSP isolation. */
    const val VIRTUAL_WEBVIEW_HOST: String = "appassets.androidplatform.net"

    /** Permanent Content-Security-Policy header enforced on rendered HTML messages. */
    const val HTML_CSP_HEADER: String =
        "default-src 'none'; img-src 'self' data:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none';"

    /** Strict upper bound for proxied opt-in remote image downloads (5 MiB). */
    const val MAX_REMOTE_IMAGE_BYTES: Long = 5L * 1024L * 1024L

    /** Strict upper bound for autoconfig XML responses (128 KiB). */
    const val MAX_AUTOCONFIG_XML_BYTES: Long = 128L * 1024L
}
