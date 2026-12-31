package dev.fraggelabs.smail.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "accounts",
    indices = [Index(value = ["email_address"], unique = true)],
)
data class AccountEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "email_address") val emailAddress: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "imap_host") val imapHost: String,
    @ColumnInfo(name = "imap_port") val imapPort: Int,
    @ColumnInfo(name = "imap_tls_mode") val imapTlsMode: String,
    @ColumnInfo(name = "imap_username") val imapUsername: String,
    @ColumnInfo(name = "smtp_host") val smtpHost: String,
    @ColumnInfo(name = "smtp_port") val smtpPort: Int,
    @ColumnInfo(name = "smtp_tls_mode") val smtpTlsMode: String,
    @ColumnInfo(name = "smtp_username") val smtpUsername: String,
    @ColumnInfo(name = "save_sent_to_imap") val saveSentToImap: Boolean = true,
    @ColumnInfo(name = "needs_reauth") val needsReauth: Boolean = false,
    @ColumnInfo(name = "created_at_epoch_ms") val createdAtEpochMs: Long,
    @ColumnInfo(name = "last_synced_at_epoch_ms") val lastSyncedAtEpochMs: Long? = null,
)

@Entity(
    tableName = "aliases",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["account_id"]),
        Index(value = ["account_id", "email_address"], unique = true),
    ],
)
data class AliasEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "email_address") val emailAddress: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "is_default") val isDefault: Boolean = false,
)

@Entity(
    tableName = "folders",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["account_id"]),
        Index(value = ["account_id", "full_name"], unique = true),
    ],
)
data class FolderEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "full_name") val fullName: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "role") val role: String,
    @ColumnInfo(name = "delimiter") val delimiter: String = "/",
    @ColumnInfo(name = "uid_validity") val uidValidity: Long = -1L,
    @ColumnInfo(name = "highest_mod_seq") val highestModSeq: Long = -1L,
    @ColumnInfo(name = "highest_synced_uid") val highestSyncedUid: Long = 0L,
    @ColumnInfo(name = "unread_count") val unreadCount: Int = 0,
    @ColumnInfo(name = "total_count") val totalCount: Int = 0,
    @ColumnInfo(name = "last_synced_at_epoch_ms") val lastSyncedAtEpochMs: Long? = null,
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folder_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["folder_id", "uid"], unique = true),
        Index(value = ["folder_id", "received_at_epoch_ms"]),
        Index(value = ["account_id", "thread_key"]),
        Index(value = ["account_id", "message_id_header"]),
    ],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "folder_id") val folderId: String,
    @ColumnInfo(name = "uid") val uid: Long,
    @ColumnInfo(name = "message_id_header") val messageIdHeader: String? = null,
    @ColumnInfo(name = "in_reply_to_header") val inReplyToHeader: String? = null,
    @ColumnInfo(name = "references_json") val referencesJson: String = "[]",
    @ColumnInfo(name = "thread_key") val threadKey: String,
    @ColumnInfo(name = "subject") val subject: String,
    @ColumnInfo(name = "from_name") val fromName: String? = null,
    @ColumnInfo(name = "from_address") val fromAddress: String,
    @ColumnInfo(name = "reply_to_address") val replyToAddress: String? = null,
    @ColumnInfo(name = "to_addresses_json") val toAddressesJson: String = "[]",
    @ColumnInfo(name = "cc_addresses_json") val ccAddressesJson: String = "[]",
    /** Persisted `Delivered-To` / `X-Original-To` headers for accurate reply alias auto-selection. */
    @ColumnInfo(name = "delivered_to_addresses_json") val deliveredToAddressesJson: String = "[]",
    @ColumnInfo(name = "snippet") val snippet: String = "",
    @ColumnInfo(name = "sent_at_epoch_ms") val sentAtEpochMs: Long,
    @ColumnInfo(name = "received_at_epoch_ms") val receivedAtEpochMs: Long,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long = 0L,
    @ColumnInfo(name = "is_read") val isRead: Boolean = false,
    @ColumnInfo(name = "is_flagged") val isFlagged: Boolean = false,
    @ColumnInfo(name = "is_draft") val isDraft: Boolean = false,
    @ColumnInfo(name = "has_attachments") val hasAttachments: Boolean = false,
    @ColumnInfo(name = "is_body_fetched") val isBodyFetched: Boolean = false,
)

/**
 * Persists pre-sanitized message bodies alongside serialized `links` and `remoteImages` maps
 * so offline messages retain full phishing inspection and opt-in remote image loading without
 * re-sanitizing on every open.
 */
@Entity(
    tableName = "message_bodies",
    foreignKeys = [
        ForeignKey(
            entity = MessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["message_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MessageBodyEntity(
    @PrimaryKey
    @ColumnInfo(name = "message_id")
    val messageId: String,
    @ColumnInfo(name = "plain_text") val plainText: String? = null,
    @ColumnInfo(name = "sanitized_html") val sanitizedHtml: String? = null,
    @ColumnInfo(name = "links_json") val linksJson: String = "{}",
    @ColumnInfo(name = "remote_images_json") val remoteImagesJson: String = "{}",
    @ColumnInfo(name = "inline_cid_references_json") val inlineCidReferencesJson: String = "[]",
    @ColumnInfo(name = "has_remote_images") val hasRemoteImages: Boolean = false,
    @ColumnInfo(name = "has_blocked_http_images") val hasBlockedHttpImages: Boolean = false,
    @ColumnInfo(name = "has_complex_inline_styling") val hasComplexInlineStyling: Boolean = false,
    @ColumnInfo(name = "sanitizer_version") val sanitizerVersion: Int = 1,
    @ColumnInfo(name = "fetched_at_epoch_ms") val fetchedAtEpochMs: Long,
)

/**
 * Standalone FTS4 full-text search index combining message headers and plaintext body/snippet
 * for instant offline search across an account.
 */
@Fts4
@Entity(tableName = "message_fts")
data class MessageFtsEntity(
    @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "subject") val subject: String,
    @ColumnInfo(name = "from_display") val fromDisplay: String,
    @ColumnInfo(name = "recipients") val recipients: String,
    @ColumnInfo(name = "body_text") val bodyText: String,
)

@Entity(
    tableName = "attachments",
    foreignKeys = [
        ForeignKey(
            entity = MessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["message_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["message_id"])],
)
data class AttachmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "part_index") val partIndex: Int,
    @ColumnInfo(name = "content_id") val contentId: String? = null,
    @ColumnInfo(name = "filename") val filename: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "is_inline") val isInline: Boolean = false,
    @ColumnInfo(name = "local_cache_path") val localCachePath: String? = null,
)

@Entity(
    tableName = "labels",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["account_id"]),
        Index(value = ["account_id", "imap_keyword"], unique = true),
    ],
)
data class LabelEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "imap_keyword") val imapKeyword: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "color_argb") val colorArgb: Long,
    @ColumnInfo(name = "created_at_epoch_ms") val createdAtEpochMs: Long,
)

@Entity(
    tableName = "message_labels",
    primaryKeys = ["message_id", "label_id"],
    foreignKeys = [
        ForeignKey(
            entity = MessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["message_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = LabelEntity::class,
            parentColumns = ["id"],
            childColumns = ["label_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["label_id"])],
)
data class MessageLabelEntity(
    @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "label_id") val labelId: String,
)

@Entity(
    tableName = "pending_actions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["account_id", "state"]),
        Index(value = ["created_at_epoch_ms"]),
    ],
)
data class PendingActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "action_type") val actionType: String,
    @ColumnInfo(name = "state") val state: String = STATE_QUEUED,
    @ColumnInfo(name = "folder_id") val folderId: String? = null,
    @ColumnInfo(name = "target_folder_id") val targetFolderId: String? = null,
    @ColumnInfo(name = "message_id") val messageId: String? = null,
    @ColumnInfo(name = "payload_json") val payloadJson: String = "{}",
    @ColumnInfo(name = "generated_message_id_header") val generatedMessageIdHeader: String? = null,
    @ColumnInfo(name = "raw_mime_cache_path") val rawMimeCachePath: String? = null,
    @ColumnInfo(name = "retry_count") val retryCount: Int = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms") val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms") val updatedAtEpochMs: Long,
) {
    companion object {
        const val ACTION_MARK_READ = "MARK_READ"
        const val ACTION_MARK_UNREAD = "MARK_UNREAD"
        const val ACTION_STAR = "STAR"
        const val ACTION_UNSTAR = "UNSTAR"
        const val ACTION_ADD_LABEL = "ADD_LABEL"
        const val ACTION_REMOVE_LABEL = "REMOVE_LABEL"
        const val ACTION_MOVE_FOLDER = "MOVE_FOLDER"
        const val ACTION_DELETE = "DELETE"
        const val ACTION_SAVE_DRAFT = "SAVE_DRAFT"
        const val ACTION_SEND_MESSAGE = "SEND_MESSAGE"

        const val STATE_QUEUED = "QUEUED"
        const val STATE_SMTP_SENT_PENDING_APPEND = "SMTP_SENT_PENDING_APPEND"
        const val STATE_FAILED_PERMANENT = "FAILED_PERMANENT"
    }
}
