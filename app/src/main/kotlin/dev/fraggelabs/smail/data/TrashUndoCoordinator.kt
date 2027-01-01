package dev.fraggelabs.smail.data

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class UndoTrashEvent(
    val messageId: String,
    val label: String = "Moved to Trash",
)

/**
 * Stages non-permanent move-to-Trash deletions for a brief Undo window before committing
 * to Room and the IMAP outbox. Works seamlessly whether deletion starts from Inbox or Reader.
 */
@Singleton
class TrashUndoCoordinator @Inject constructor(
    private val mailRepository: MailRepository,
) {
    private val _hiddenMessageIds = MutableStateFlow<Set<String>>(emptySet())
    val hiddenMessageIds: StateFlow<Set<String>> = _hiddenMessageIds.asStateFlow()

    private val _undoEvents = Channel<UndoTrashEvent>(Channel.BUFFERED)
    val undoEvents = _undoEvents.receiveAsFlow()

    private var activeStagedId: String? = null

    suspend fun stageMoveToTrash(messageId: String) {
        val previous = activeStagedId
        if (previous != null && previous != messageId) {
            commit(previous)
        }
        activeStagedId = messageId
        _hiddenMessageIds.update { it + messageId }
        _undoEvents.send(UndoTrashEvent(messageId = messageId))
    }

    fun undo(messageId: String) {
        if (activeStagedId == messageId) {
            activeStagedId = null
        }
        _hiddenMessageIds.update { it - messageId }
    }

    suspend fun commit(messageId: String): Boolean {
        val wasHidden = messageId in _hiddenMessageIds.value
        if (activeStagedId == messageId) {
            activeStagedId = null
        }
        if (!wasHidden) return false
        mailRepository.deleteMessage(messageId)
        _hiddenMessageIds.update { it - messageId }
        return true
    }

    suspend fun commitPendingNow(): Boolean {
        val staged = activeStagedId ?: return false
        return commit(staged)
    }
}
