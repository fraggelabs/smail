package dev.fraggelabs.smail.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.fraggelabs.smail.core.database.entity.AccountEntity
import dev.fraggelabs.smail.core.database.entity.AliasEntity
import dev.fraggelabs.smail.core.database.entity.AttachmentEntity
import dev.fraggelabs.smail.core.database.entity.FolderEntity
import dev.fraggelabs.smail.core.database.entity.LabelEntity
import dev.fraggelabs.smail.core.database.entity.MessageBodyEntity
import dev.fraggelabs.smail.core.database.entity.MessageEntity
import dev.fraggelabs.smail.core.database.entity.MessageFtsEntity
import dev.fraggelabs.smail.core.database.entity.MessageLabelEntity
import dev.fraggelabs.smail.core.database.entity.PendingActionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY created_at_epoch_ms ASC")
    fun observeAllAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY created_at_epoch_ms ASC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :accountId LIMIT 1")
    suspend fun getAccountById(accountId: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE id = :accountId LIMIT 1")
    fun observeAccount(accountId: String): Flow<AccountEntity?>

    @Upsert
    suspend fun upsertAccount(account: AccountEntity)

    @Query("UPDATE accounts SET needs_reauth = :needsReauth WHERE id = :accountId")
    suspend fun setNeedsReauth(accountId: String, needsReauth: Boolean)

    @Query("UPDATE accounts SET needs_reauth = 1")
    suspend fun markAllAccountsNeedReauth()

    @Query("UPDATE accounts SET save_sent_to_imap = :enabled WHERE id = :accountId")
    suspend fun setSaveSentToImap(accountId: String, enabled: Boolean)

    @Query("UPDATE accounts SET last_synced_at_epoch_ms = :syncedAtMs WHERE id = :accountId")
    suspend fun updateLastSyncedAt(accountId: String, syncedAtMs: Long)

    @Query("DELETE FROM accounts WHERE id = :accountId")
    suspend fun deleteAccount(accountId: String)

    // Aliases
    @Query("SELECT * FROM aliases WHERE account_id = :accountId ORDER BY is_default DESC, email_address ASC")
    fun observeAliases(accountId: String): Flow<List<AliasEntity>>

    @Query("SELECT * FROM aliases WHERE account_id = :accountId ORDER BY is_default DESC, email_address ASC")
    suspend fun getAliases(accountId: String): List<AliasEntity>

    @Upsert
    suspend fun upsertAlias(alias: AliasEntity)

    @Query("DELETE FROM aliases WHERE id = :aliasId")
    suspend fun deleteAlias(aliasId: String)
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders WHERE account_id = :accountId ORDER BY full_name ASC")
    fun observeFolders(accountId: String): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE account_id = :accountId ORDER BY full_name ASC")
    suspend fun getFolders(accountId: String): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :folderId LIMIT 1")
    suspend fun getFolderById(folderId: String): FolderEntity?

    @Query("SELECT * FROM folders WHERE account_id = :accountId AND role = :role LIMIT 1")
    suspend fun getFolderByRole(accountId: String, role: String): FolderEntity?

    @Upsert
    suspend fun upsertFolders(folders: List<FolderEntity>)

    @Upsert
    suspend fun upsertFolder(folder: FolderEntity)

    @Query(
        "UPDATE folders SET uid_validity = :uidValidity, highest_mod_seq = :highestModSeq, " +
            "highest_synced_uid = :highestSyncedUid, unread_count = :unreadCount, " +
            "total_count = :totalCount, last_synced_at_epoch_ms = :syncedAtMs WHERE id = :folderId",
    )
    suspend fun updateSyncState(
        folderId: String,
        uidValidity: Long,
        highestModSeq: Long,
        highestSyncedUid: Long,
        unreadCount: Int,
        totalCount: Int,
        syncedAtMs: Long,
    )

    @Query("DELETE FROM folders WHERE id = :folderId")
    suspend fun deleteFolder(folderId: String)

    @Query("SELECT id FROM folders WHERE account_id = :accountId AND id NOT IN (:activeFolderIds)")
    suspend fun getRemovedFolderIds(accountId: String, activeFolderIds: List<String>): List<String>

    @Query("DELETE FROM folders WHERE account_id = :accountId AND id NOT IN (:activeFolderIds)")
    suspend fun pruneRemovedFolders(accountId: String, activeFolderIds: List<String>)
}

@Dao
interface MessageDao {
    @Query(
        "SELECT * FROM messages WHERE folder_id = :folderId " +
            "ORDER BY received_at_epoch_ms DESC, uid DESC",
    )
    fun observeMessagesInFolder(folderId: String): Flow<List<MessageEntity>>

    @Query(
        "SELECT * FROM messages WHERE account_id = :accountId AND is_flagged = 1 " +
            "ORDER BY received_at_epoch_ms DESC, uid DESC",
    )
    fun observeStarredMessages(accountId: String): Flow<List<MessageEntity>>

    @Query("SELECT COUNT(*) FROM messages WHERE account_id = :accountId AND is_flagged = 1")
    fun observeStarredCount(accountId: String): Flow<Int>

    @Query(
        "SELECT * FROM messages WHERE account_id = :accountId AND thread_key = :threadKey " +
            "ORDER BY received_at_epoch_ms ASC, uid ASC",
    )
    fun observeThreadMessages(accountId: String, threadKey: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE id = :messageId LIMIT 1")
    fun observeMessage(messageId: String): Flow<MessageEntity?>

    @Query("SELECT * FROM message_bodies WHERE message_id = :messageId LIMIT 1")
    suspend fun getMessageBody(messageId: String): MessageBodyEntity?

    @Query("SELECT * FROM message_bodies WHERE message_id = :messageId LIMIT 1")
    fun observeMessageBody(messageId: String): Flow<MessageBodyEntity?>

    @Query("SELECT * FROM attachments WHERE message_id = :messageId ORDER BY part_index ASC")
    fun observeAttachments(messageId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE message_id = :messageId ORDER BY part_index ASC")
    suspend fun getAttachments(messageId: String): List<AttachmentEntity>

    @Query("SELECT id FROM messages WHERE account_id = :accountId")
    suspend fun getMessageIdsForAccount(accountId: String): List<String>

    @Query("SELECT id FROM messages WHERE folder_id = :folderId")
    suspend fun getMessageIdsInFolder(folderId: String): List<String>

    @Query("SELECT id FROM messages WHERE folder_id = :folderId AND uid IN (:uids)")
    suspend fun getMessageIdsByUids(folderId: String, uids: List<Long>): List<String>

    @Query(
        "SELECT a.local_cache_path FROM attachments a " +
            "INNER JOIN messages m ON a.message_id = m.id " +
            "WHERE m.account_id = :accountId AND a.local_cache_path IS NOT NULL",
    )
    suspend fun getAttachmentCachePathsForAccount(accountId: String): List<String>

    @Query("SELECT uid FROM messages WHERE folder_id = :folderId")
    suspend fun getUidsInFolder(folderId: String): List<Long>

    @Query(
        "SELECT * FROM messages WHERE folder_id = :folderId AND is_body_fetched = 0 " +
            "AND size_bytes <= :maxSizeBytes ORDER BY received_at_epoch_ms DESC, uid DESC LIMIT :limit",
    )
    suspend fun getUnfetchedSmallMessages(folderId: String, maxSizeBytes: Long, limit: Int): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE folder_id = :folderId AND is_read = 0")
    suspend fun countUnreadInFolder(folderId: String): Int

    @Upsert
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Upsert
    suspend fun upsertMessage(message: MessageEntity)

    @Upsert
    suspend fun upsertBody(body: MessageBodyEntity)

    @Upsert
    suspend fun upsertAttachments(attachments: List<AttachmentEntity>)

    @Query("UPDATE attachments SET local_cache_path = :localPath WHERE id = :attachmentId")
    suspend fun updateAttachmentCachePath(attachmentId: String, localPath: String?)

    @Query("UPDATE messages SET is_body_fetched = 1 WHERE id = :messageId")
    suspend fun markBodyFetched(messageId: String)

    @Query("UPDATE messages SET is_body_fetched = 1, snippet = :snippet WHERE id = :messageId")
    suspend fun markBodyFetchedWithSnippet(messageId: String, snippet: String)

    @Query("UPDATE messages SET is_read = :isRead WHERE id = :messageId")
    suspend fun setReadStatus(messageId: String, isRead: Boolean)

    @Query("UPDATE messages SET is_flagged = :isFlagged WHERE id = :messageId")
    suspend fun setFlaggedStatus(messageId: String, isFlagged: Boolean)

    @Query("UPDATE messages SET is_read = :isRead, is_flagged = :isFlagged WHERE folder_id = :folderId AND uid = :uid")
    suspend fun updateFlagsByUid(folderId: String, uid: Long, isRead: Boolean, isFlagged: Boolean)

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteMessage(messageId: String)

    @Query("DELETE FROM messages WHERE folder_id = :folderId AND uid IN (:uids)")
    suspend fun deleteByUids(folderId: String, uids: List<Long>)

    @Query("DELETE FROM messages WHERE folder_id = :folderId")
    suspend fun clearFolderMessages(folderId: String)

    // FTS4 offline search
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFtsEntries(entries: List<MessageFtsEntity>)

    @Query("DELETE FROM message_fts WHERE message_id = :messageId")
    suspend fun deleteFtsByMessageId(messageId: String)

    @Query("DELETE FROM message_fts WHERE message_id IN (:messageIds)")
    suspend fun deleteFtsByMessageIds(messageIds: List<String>)

    @Query("DELETE FROM message_fts WHERE account_id = :accountId")
    suspend fun clearFtsForAccount(accountId: String)

    @Transaction
    suspend fun deleteByUidsWithFts(folderId: String, uids: List<Long>) {
        if (uids.isEmpty()) return
        val messageIds = uids.chunked(SQLITE_BIND_CHUNK_SIZE).flatMap { chunk ->
            getMessageIdsByUids(folderId, chunk)
        }
        uids.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            deleteByUids(folderId, chunk)
        }
        messageIds.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            deleteFtsByMessageIds(chunk)
        }
    }

    @Transaction
    suspend fun clearFolderMessagesWithFts(folderId: String) {
        val messageIds = getMessageIdsInFolder(folderId)
        clearFolderMessages(folderId)
        messageIds.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            deleteFtsByMessageIds(chunk)
        }
    }

    @Query(
        """
        SELECT DISTINCT m.* FROM messages m
        LEFT JOIN message_bodies b ON m.id = b.message_id
        WHERE m.account_id = :accountId AND (
            m.id IN (
                SELECT message_id FROM message_fts
                WHERE account_id = :accountId AND message_fts MATCH :ftsQuery
            )
            OR m.subject LIKE :likePattern ESCAPE '\'
            OR m.from_name LIKE :likePattern ESCAPE '\'
            OR m.from_address LIKE :likePattern ESCAPE '\'
            OR m.snippet LIKE :likePattern ESCAPE '\'
            OR b.plain_text LIKE :likePattern ESCAPE '\'
        )
        ORDER BY m.received_at_epoch_ms DESC
        LIMIT :limit
        """,
    )
    suspend fun searchMessages(
        accountId: String,
        ftsQuery: String,
        likePattern: String,
        limit: Int = 100,
    ): List<MessageEntity>

    @Transaction
    suspend fun saveMessageBodyAndIndex(
        message: MessageEntity,
        body: MessageBodyEntity,
        attachments: List<AttachmentEntity>,
        ftsEntry: MessageFtsEntity,
        snippet: String? = null,
    ) {
        upsertBody(body)
        if (attachments.isNotEmpty()) {
            upsertAttachments(attachments)
        }
        if (!snippet.isNullOrBlank()) {
            markBodyFetchedWithSnippet(message.id, snippet)
        } else {
            markBodyFetched(message.id)
        }
        deleteFtsByMessageId(message.id)
        insertFtsEntries(listOf(ftsEntry))
    }

    @Transaction
    suspend fun upsertMessagesWithFts(
        messages: List<MessageEntity>,
        ftsEntries: List<MessageFtsEntity>,
    ) {
        if (messages.isEmpty()) return
        upsertMessages(messages)
        ftsEntries.forEach { deleteFtsByMessageId(it.messageId) }
        insertFtsEntries(ftsEntries)
    }

    companion object {
        private const val SQLITE_BIND_CHUNK_SIZE = 500
    }
}

@Dao
interface LabelDao {
    @Query("SELECT * FROM labels WHERE account_id = :accountId ORDER BY display_name COLLATE NOCASE ASC")
    fun observeLabels(accountId: String): Flow<List<LabelEntity>>

    @Query("SELECT * FROM labels WHERE account_id = :accountId ORDER BY display_name COLLATE NOCASE ASC")
    suspend fun getLabels(accountId: String): List<LabelEntity>

    @Query("SELECT * FROM labels WHERE id = :labelId LIMIT 1")
    suspend fun getLabelById(labelId: String): LabelEntity?

    @Upsert
    suspend fun upsertLabel(label: LabelEntity)

    @Upsert
    suspend fun upsertLabels(labels: List<LabelEntity>)

    @Query("UPDATE labels SET display_name = :displayName, color_argb = :colorArgb WHERE id = :labelId")
    suspend fun updateLabelAppearance(labelId: String, displayName: String, colorArgb: Long)

    @Query("DELETE FROM labels WHERE id = :labelId")
    suspend fun deleteLabel(labelId: String)

    @Query(
        """
        SELECT ml.* FROM message_labels ml
        INNER JOIN labels l ON ml.label_id = l.id
        WHERE l.account_id = :accountId
        """,
    )
    fun observeMessageLabelsForAccount(accountId: String): Flow<List<MessageLabelEntity>>

    @Query(
        """
        SELECT l.* FROM labels l
        INNER JOIN message_labels ml ON l.id = ml.label_id
        WHERE ml.message_id = :messageId
        ORDER BY l.display_name COLLATE NOCASE ASC
        """,
    )
    fun observeLabelsForMessage(messageId: String): Flow<List<LabelEntity>>

    @Query(
        """
        SELECT m.* FROM messages m
        INNER JOIN message_labels ml ON m.id = ml.message_id
        WHERE m.account_id = :accountId AND ml.label_id = :labelId
        ORDER BY m.received_at_epoch_ms DESC, m.uid DESC
        """,
    )
    fun observeMessagesWithLabel(accountId: String, labelId: String): Flow<List<MessageEntity>>

    @Query("SELECT label_id FROM message_labels WHERE message_id = :messageId")
    suspend fun getLabelIdsForMessage(messageId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMessageLabel(ref: MessageLabelEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMessageLabels(refs: List<MessageLabelEntity>)

    @Query("DELETE FROM message_labels WHERE message_id = :messageId AND label_id = :labelId")
    suspend fun removeMessageLabel(messageId: String, labelId: String)

    @Query("DELETE FROM message_labels WHERE message_id = :messageId")
    suspend fun clearLabelsForMessage(messageId: String)

    @Transaction
    suspend fun replaceMessageLabels(messageId: String, labelIds: List<String>) {
        clearLabelsForMessage(messageId)
        if (labelIds.isNotEmpty()) {
            addMessageLabels(labelIds.distinct().map { MessageLabelEntity(messageId, it) })
        }
    }
}

@Dao
interface PendingActionDao {
    @Query("SELECT * FROM pending_actions WHERE state != 'FAILED_PERMANENT' ORDER BY created_at_epoch_ms ASC")
    suspend fun getActionablePendingActions(): List<PendingActionEntity>

    @Query(
        "SELECT * FROM pending_actions WHERE account_id = :accountId AND state != 'FAILED_PERMANENT' " +
            "ORDER BY created_at_epoch_ms ASC",
    )
    suspend fun getActionableForAccount(accountId: String): List<PendingActionEntity>

    @Query(
        "SELECT raw_mime_cache_path FROM pending_actions " +
            "WHERE account_id = :accountId AND raw_mime_cache_path IS NOT NULL",
    )
    suspend fun getOutboxMimePathsForAccount(accountId: String): List<String>

    @Insert
    suspend fun insert(action: PendingActionEntity): Long

    @Query(
        "UPDATE pending_actions SET state = :state, retry_count = :retryCount, " +
            "last_error = :lastError, updated_at_epoch_ms = :updatedAtMs WHERE id = :id",
    )
    suspend fun updateState(
        id: Long,
        state: String,
        retryCount: Int,
        lastError: String?,
        updatedAtMs: Long,
    )

    @Query("DELETE FROM pending_actions WHERE id = :id")
    suspend fun delete(id: Long)
}
