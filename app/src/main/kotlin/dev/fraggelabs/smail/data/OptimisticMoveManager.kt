package dev.fraggelabs.smail.data

import dev.fraggelabs.smail.core.database.dao.LabelDao
import dev.fraggelabs.smail.core.database.dao.MessageDao
import dev.fraggelabs.smail.core.database.dao.PendingActionDao
import dev.fraggelabs.smail.core.database.entity.MessageEntity
import dev.fraggelabs.smail.core.database.entity.MessageFtsEntity
import dev.fraggelabs.smail.core.database.entity.MessageLabelEntity
import dev.fraggelabs.smail.core.database.entity.PendingActionEntity
import dev.fraggelabs.smail.sync.SyncScheduler
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Handles instantaneous optimistic Room folder moves (including Trash), coalesces rapid
 * back-and-forth moves (e.g., Inbox -> Trash -> Inbox) before IMAP flushes so duplicates
 * never form, and rewrites pending moves if permanently deleted.
 */
@Singleton
class OptimisticMoveManager @Inject constructor(
    private val messageDao: MessageDao,
    private val labelDao: LabelDao,
    private val pendingActionDao: PendingActionDao,
    private val syncScheduler: SyncScheduler,
) {
    suspend fun moveMessageOptimistic(
        accountId: String,
        messageId: String,
        sourceFolderId: String,
        targetFolderId: String,
    ) {
        val message = messageDao.getMessageById(messageId) ?: return
        if (message.uid <= 0L) {
            coalesceInFlightOptimisticMove(accountId, message, targetFolderId)
            return
        }
        val now = System.currentTimeMillis()
        val tempUid = -abs(System.nanoTime()).coerceAtLeast(1L)
        val optimisticId = "$targetFolderId:$tempUid"

        relocateMessageLocally(message, targetFolderId, tempUid, optimisticId)

        pendingActionDao.insert(
            PendingActionEntity(
                accountId = accountId,
                actionType = PendingActionEntity.ACTION_MOVE_FOLDER,
                folderId = sourceFolderId,
                targetFolderId = targetFolderId,
                messageId = messageId,
                payloadJson = "${message.uid}|$optimisticId",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        syncScheduler.enqueueOutboxFlush()
    }

    suspend fun rewritePendingMoveToDelete(accountId: String, optimisticId: String, now: Long) {
        val pending = findPendingMoveForOptimisticId(accountId, optimisticId) ?: return
        val originalSourceFolderId = pending.folderId ?: return
        val originalRealUid = pending.payloadJson.substringBefore('|').toLongOrNull() ?: return
        pendingActionDao.delete(pending.id)
        pendingActionDao.insert(
            PendingActionEntity(
                accountId = accountId,
                actionType = PendingActionEntity.ACTION_DELETE,
                folderId = originalSourceFolderId,
                messageId = "$originalSourceFolderId:$originalRealUid",
                payloadJson = originalRealUid.toString(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        syncScheduler.enqueueOutboxFlush()
    }

    private suspend fun coalesceInFlightOptimisticMove(
        accountId: String,
        optimisticMessage: MessageEntity,
        targetFolderId: String,
    ) {
        val pending = findPendingMoveForOptimisticId(accountId, optimisticMessage.id)
        if (pending == null) {
            messageDao.deleteMessage(optimisticMessage.id)
            messageDao.deleteFtsByMessageId(optimisticMessage.id)
            return
        }
        val originalSourceFolderId = pending.folderId ?: return
        val originalRealUid = pending.payloadJson.substringBefore('|').toLongOrNull() ?: return
        pendingActionDao.delete(pending.id)

        if (targetFolderId == originalSourceFolderId) {
            val restoredId = "$originalSourceFolderId:$originalRealUid"
            relocateMessageLocally(optimisticMessage, originalSourceFolderId, originalRealUid, restoredId)
            return
        }

        val now = System.currentTimeMillis()
        val nextTempUid = -abs(System.nanoTime()).coerceAtLeast(1L)
        val nextOptimisticId = "$targetFolderId:$nextTempUid"
        relocateMessageLocally(optimisticMessage, targetFolderId, nextTempUid, nextOptimisticId)
        pendingActionDao.insert(
            PendingActionEntity(
                accountId = accountId,
                actionType = PendingActionEntity.ACTION_MOVE_FOLDER,
                folderId = originalSourceFolderId,
                targetFolderId = targetFolderId,
                messageId = "$originalSourceFolderId:$originalRealUid",
                payloadJson = "$originalRealUid|$nextOptimisticId",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        syncScheduler.enqueueOutboxFlush()
    }

    private suspend fun findPendingMoveForOptimisticId(
        accountId: String,
        optimisticId: String,
    ): PendingActionEntity? = pendingActionDao.getActionableForAccount(accountId).firstOrNull { action ->
        action.actionType == PendingActionEntity.ACTION_MOVE_FOLDER &&
            action.payloadJson.substringAfter('|', "") == optimisticId
    }

    private suspend fun relocateMessageLocally(
        message: MessageEntity,
        targetFolderId: String,
        targetUid: Long,
        targetMessageId: String,
    ) {
        val existingBody = messageDao.getMessageBody(message.id)
        val existingAttachments = messageDao.getAttachments(message.id)
        val existingLabelIds = labelDao.getLabelIdsForMessage(message.id)

        val movedMessage = message.copy(
            id = targetMessageId,
            folderId = targetFolderId,
            uid = targetUid,
        )
        val movedFts = MessageFtsEntity(
            messageId = targetMessageId,
            accountId = message.accountId,
            subject = movedMessage.subject,
            fromDisplay = listOfNotNull(movedMessage.fromName, movedMessage.fromAddress).joinToString(" "),
            recipients = "${movedMessage.toAddressesJson} ${movedMessage.ccAddressesJson}",
            bodyText = existingBody?.plainText ?: movedMessage.snippet,
        )
        messageDao.upsertMessagesWithFts(listOf(movedMessage), listOf(movedFts))
        if (existingBody != null) {
            messageDao.upsertBody(existingBody.copy(messageId = targetMessageId))
        }
        if (existingAttachments.isNotEmpty()) {
            messageDao.upsertAttachments(
                existingAttachments.map { att ->
                    att.copy(id = "$targetMessageId:${att.partIndex}", messageId = targetMessageId)
                },
            )
        }
        if (existingLabelIds.isNotEmpty()) {
            labelDao.addMessageLabels(existingLabelIds.map { MessageLabelEntity(targetMessageId, it) })
        }

        messageDao.deleteMessage(message.id)
        messageDao.deleteFtsByMessageId(message.id)
    }
}
