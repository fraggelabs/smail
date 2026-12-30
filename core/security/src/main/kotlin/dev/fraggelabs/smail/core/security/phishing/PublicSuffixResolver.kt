package dev.fraggelabs.smail.core.security.phishing

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/**
 * Resolves the registrable base domain (eTLD+1) for a hostname.
 *
 * Uses OkHttp's embedded Public Suffix List on Android and falls back cleanly to a
 * deterministic multi-part public-suffix table in standalone JVM environments where
 * OkHttp's Android AssetManager is unavailable.
 */
object PublicSuffixResolver {

    private val MULTI_PART_PUBLIC_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "net.uk",
        "com.au", "net.au", "org.au", "edu.au", "gov.au",
        "co.jp", "ne.jp", "or.jp", "go.jp", "ac.jp",
        "co.nz", "net.nz", "org.nz", "govt.nz",
        "com.br", "net.br", "org.br", "gov.br",
        "com.mx", "org.mx", "gob.mx",
        "co.in", "net.in", "org.in", "gov.in", "ac.in",
        "co.za", "org.za", "gov.za", "ac.za",
        "co.kr", "or.kr", "go.kr", "ac.kr",
        "com.sg", "org.sg", "gov.sg",
        "com.hk", "org.hk", "gov.hk",
        "com.tw", "org.tw", "gov.tw",
        "com.cn", "org.cn", "gov.cn", "net.cn",
        "com.ar", "org.ar", "gob.ar",
        "com.tr", "org.tr", "gov.tr",
        "com.pl", "net.pl", "org.pl", "gov.pl",
        "com.ua", "org.ua", "gov.ua",
        "co.il", "org.il", "gov.il",
        "co.id", "or.id", "go.id",
        "com.my", "org.my", "gov.my",
        "com.ph", "org.ph", "gov.ph",
        "com.vn", "org.vn", "gov.vn",
        "co.th", "or.th", "go.th",
        "eu.org", "github.io", "gitlab.io", "pages.dev",
    )

    fun registrableDomain(host: String): String {
        val normalized = host.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return normalized

        val okHttpResolved = runCatching {
            "https://$normalized".toHttpUrlOrNull()?.topPrivateDomain()?.lowercase(Locale.ROOT)
        }.getOrNull()
        if (!okHttpResolved.isNullOrBlank()) {
            return okHttpResolved
        }

        val labels = normalized.split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return normalized

        val lastTwo = "${labels[labels.size - 2]}.${labels[labels.size - 1]}"
        return if (lastTwo in MULTI_PART_PUBLIC_SUFFIXES && labels.size >= 3) {
            "${labels[labels.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }
}
