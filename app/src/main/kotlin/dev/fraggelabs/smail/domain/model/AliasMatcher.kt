package dev.fraggelabs.smail.domain.model

import java.util.Locale

/**
 * Selects the best configured sender alias when replying to an email.
 *
 * Priority order:
 * 1. Matching configured alias in `Delivered-To` / `X-Original-To` headers.
 * 2. Matching configured alias in `To` recipients.
 * 3. Matching configured alias in `Cc` recipients.
 * 4. Configured default alias, or the account's primary email address.
 */
object AliasMatcher {

    fun selectReplyAlias(
        primaryAccountEmail: String,
        configuredAliases: List<SenderAlias>,
        deliveredTo: List<String>,
        toAddresses: List<String>,
        ccAddresses: List<String>,
    ): String {
        val aliasByNormalized = configuredAliases.associateBy { it.emailAddress.trim().lowercase(Locale.ROOT) }
        val normalizedPrimary = primaryAccountEmail.trim().lowercase(Locale.ROOT)

        val candidateBuckets = listOf(deliveredTo, toAddresses, ccAddresses)
        for (bucket in candidateBuckets) {
            for (raw in bucket) {
                val normalized = raw.trim().lowercase(Locale.ROOT)
                val matchedAlias = aliasByNormalized[normalized]
                if (matchedAlias != null) {
                    return matchedAlias.emailAddress
                }
                if (normalized == normalizedPrimary) {
                    return primaryAccountEmail.trim()
                }
            }
        }

        return configuredAliases.firstOrNull { it.isDefault }?.emailAddress ?: primaryAccountEmail.trim()
    }
}
