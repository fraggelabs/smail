package dev.fraggelabs.smail.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation 3 destination keys for smail.
 */
@Serializable
sealed interface SmailDestination : NavKey {
    @Serializable
    data class Onboarding(val isAddingAccount: Boolean = false) : SmailDestination

    @Serializable
    data object Inbox : SmailDestination

    @Serializable
    data class Reader(val messageId: String) : SmailDestination

    @Serializable
    data class Composer(
        val accountId: String,
        val replyToMessageId: String? = null,
        val mode: String = "NEW",
    ) : SmailDestination

    @Serializable
    data object Settings : SmailDestination
}
