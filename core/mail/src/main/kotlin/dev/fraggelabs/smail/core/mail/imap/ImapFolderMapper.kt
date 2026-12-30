package dev.fraggelabs.smail.core.mail.imap

import dev.fraggelabs.smail.core.mail.FolderRole
import java.util.Locale

/**
 * Maps IMAP RFC 6154 `SPECIAL-USE` attributes and standard folder names to [FolderRole].
 */
object ImapFolderMapper {

    private val ATTRIBUTE_TO_ROLE: Map<String, FolderRole> = mapOf(
        "\\inbox" to FolderRole.INBOX,
        "\\sent" to FolderRole.SENT,
        "\\drafts" to FolderRole.DRAFTS,
        "\\archive" to FolderRole.ARCHIVE,
        "\\all" to FolderRole.ARCHIVE,
        "\\trash" to FolderRole.TRASH,
        "\\junk" to FolderRole.JUNK,
    )

    private val LEAF_NAME_TO_ROLE: Map<String, FolderRole> = mapOf(
        "inbox" to FolderRole.INBOX,
        "sent" to FolderRole.SENT,
        "sent items" to FolderRole.SENT,
        "sent messages" to FolderRole.SENT,
        "sent mail" to FolderRole.SENT,
        "skickat" to FolderRole.SENT,
        "drafts" to FolderRole.DRAFTS,
        "draft" to FolderRole.DRAFTS,
        "utkast" to FolderRole.DRAFTS,
        "archive" to FolderRole.ARCHIVE,
        "archives" to FolderRole.ARCHIVE,
        "all mail" to FolderRole.ARCHIVE,
        "arkiv" to FolderRole.ARCHIVE,
        "trash" to FolderRole.TRASH,
        "deleted" to FolderRole.TRASH,
        "deleted items" to FolderRole.TRASH,
        "deleted messages" to FolderRole.TRASH,
        "bin" to FolderRole.TRASH,
        "papperskorg" to FolderRole.TRASH,
        "junk" to FolderRole.JUNK,
        "junk e-mail" to FolderRole.JUNK,
        "spam" to FolderRole.JUNK,
        "bulk mail" to FolderRole.JUNK,
        "skräppost" to FolderRole.JUNK,
    )

    fun resolveRole(fullName: String, attributes: Array<String>): FolderRole {
        val byAttr = attributes
            .asSequence()
            .map { it.lowercase(Locale.ROOT) }
            .mapNotNull { ATTRIBUTE_TO_ROLE[it] }
            .firstOrNull()
        if (byAttr != null) return byAttr

        val leafName = fullName.substringAfterLast('/').substringAfterLast('.').trim().lowercase(Locale.ROOT)
        return LEAF_NAME_TO_ROLE[leafName] ?: FolderRole.CUSTOM
    }
}
