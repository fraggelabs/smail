package dev.fraggelabs.smail.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.fraggelabs.smail.core.security.files.AttachmentFilenameSanitizer
import dev.fraggelabs.smail.core.security.html.SafeRemoteImageFetcher
import dev.fraggelabs.smail.core.security.phishing.SanitizedLink
import dev.fraggelabs.smail.data.MailRepository
import dev.fraggelabs.smail.data.SettingsRepository
import dev.fraggelabs.smail.data.TrashUndoCoordinator
import dev.fraggelabs.smail.domain.model.AttachmentItem
import dev.fraggelabs.smail.domain.model.MailFolder
import dev.fraggelabs.smail.domain.model.MailLabel
import dev.fraggelabs.smail.domain.model.MessageDetail
import dev.fraggelabs.smail.domain.model.MessageSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class ReaderUiState(
    val activeMessageId: String = "",
    val detail: MessageDetail? = null,
    val folders: List<MailFolder> = emptyList(),
    val labels: List<MailLabel> = emptyList(),
    val threadMessages: List<MessageSummary> = emptyList(),
    val isLoadingBody: Boolean = false,
    val allowRemoteImages: Boolean = false,
    val confirmSuspiciousLinks: Boolean = true,
    val forceDarkCanvas: Boolean = false,
    val showRecipientsExpanded: Boolean = false,
    val showMoveFolderSheet: Boolean = false,
    val showLabelPickerSheet: Boolean = false,
    val showCreateLabelDialog: Boolean = false,
    val pendingLinkConfirmation: SanitizedLink? = null,
    val pendingDangerousAttachment: Pair<AttachmentItem, File>? = null,
    val downloadingAttachmentId: String? = null,
    val errorMessage: String? = null,
)

sealed interface ReaderIntent {
    data class LoadMessage(val messageId: String) : ReaderIntent
    data object LoadRemoteImages : ReaderIntent
    data object ToggleForceDarkCanvas : ReaderIntent
    data object ToggleRecipients : ReaderIntent
    data object ToggleStar : ReaderIntent
    data object OpenMoveFolderSheet : ReaderIntent
    data object DismissMoveFolderSheet : ReaderIntent
    data class MoveToFolder(val targetFolder: MailFolder) : ReaderIntent
    data object OpenLabelPicker : ReaderIntent
    data object DismissLabelPicker : ReaderIntent
    data object OpenCreateLabelDialog : ReaderIntent
    data object DismissCreateLabelDialog : ReaderIntent
    data class ToggleLabel(val labelId: String, val assigned: Boolean) : ReaderIntent
    data class CreateAndAssignLabel(val name: String, val colorArgb: Long) : ReaderIntent
    data class LinkTapped(val link: SanitizedLink) : ReaderIntent
    data object DismissLinkWarning : ReaderIntent
    data object ConfirmOpenSuspiciousLink : ReaderIntent
    data class AttachmentTapped(val attachment: AttachmentItem) : ReaderIntent
    data object DismissDangerousAttachment : ReaderIntent
    data object ConfirmOpenDangerousAttachment : ReaderIntent
    data object DeleteMessage : ReaderIntent
    data object MarkUnreadAndExit : ReaderIntent
}

sealed interface ReaderEffect {
    data class OpenExternalUrl(val url: String) : ReaderEffect
    data class OpenAttachmentFile(val file: File, val mimeType: String) : ReaderEffect
    data class ShowSnackbar(val message: String) : ReaderEffect
    data object NavigateBack : ReaderEffect
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val mailRepository: MailRepository,
    private val settingsRepository: SettingsRepository,
    private val trashUndoCoordinator: TrashUndoCoordinator,
    val remoteImageFetcher: SafeRemoteImageFetcher,
) : ViewModel() {

    private val activeIdFlow = MutableStateFlow<String?>(null)
    private var defaultBlockRemoteImages: Boolean = true

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private val _effects = Channel<ReaderEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        observeSettings()
        observeActiveMessage()
    }

    fun resolveInlineCidFile(cid: String): File? {
        val messageId = _state.value.activeMessageId.ifBlank { return null }
        return mailRepository.resolveInlineCidFile(messageId, cid)
    }

    fun onIntent(intent: ReaderIntent) {
        if (handleUiToggleIntent(intent)) return
        handleActionIntent(intent)
    }

    private fun handleUiToggleIntent(intent: ReaderIntent): Boolean {
        when (intent) {
            ReaderIntent.LoadRemoteImages -> _state.update { it.copy(allowRemoteImages = true) }
            ReaderIntent.ToggleForceDarkCanvas -> _state.update {
                it.copy(forceDarkCanvas = !it.forceDarkCanvas)
            }
            ReaderIntent.ToggleRecipients -> _state.update {
                it.copy(showRecipientsExpanded = !it.showRecipientsExpanded)
            }
            ReaderIntent.OpenMoveFolderSheet -> _state.update { it.copy(showMoveFolderSheet = true) }
            ReaderIntent.DismissMoveFolderSheet -> _state.update { it.copy(showMoveFolderSheet = false) }
            ReaderIntent.OpenLabelPicker -> _state.update { it.copy(showLabelPickerSheet = true) }
            ReaderIntent.DismissLabelPicker -> _state.update { it.copy(showLabelPickerSheet = false) }
            ReaderIntent.OpenCreateLabelDialog -> _state.update {
                it.copy(showLabelPickerSheet = false, showCreateLabelDialog = true)
            }
            ReaderIntent.DismissCreateLabelDialog -> _state.update { it.copy(showCreateLabelDialog = false) }
            ReaderIntent.DismissLinkWarning -> _state.update { it.copy(pendingLinkConfirmation = null) }
            ReaderIntent.DismissDangerousAttachment -> _state.update {
                it.copy(pendingDangerousAttachment = null)
            }
            else -> return false
        }
        return true
    }

    private fun handleActionIntent(intent: ReaderIntent) {
        when (intent) {
            is ReaderIntent.LoadMessage -> selectMessage(intent.messageId)
            ReaderIntent.ToggleStar -> toggleStar()
            is ReaderIntent.MoveToFolder -> moveActiveMessage(intent.targetFolder)
            is ReaderIntent.ToggleLabel -> toggleLabel(intent.labelId, intent.assigned)
            is ReaderIntent.CreateAndAssignLabel -> createAndAssignLabel(intent.name, intent.colorArgb)
            is ReaderIntent.LinkTapped -> handleLinkTap(intent.link)
            ReaderIntent.ConfirmOpenSuspiciousLink -> confirmSuspiciousLink()
            is ReaderIntent.AttachmentTapped -> downloadAndInspectAttachment(intent.attachment)
            ReaderIntent.ConfirmOpenDangerousAttachment -> confirmOpenDangerousAttachment()
            ReaderIntent.DeleteMessage -> deleteActiveMessage()
            ReaderIntent.MarkUnreadAndExit -> markUnreadAndExit()
            else -> Unit
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                defaultBlockRemoteImages = settings.blockRemoteImagesByDefault
                _state.update {
                    it.copy(
                        allowRemoteImages = it.allowRemoteImages || !settings.blockRemoteImagesByDefault,
                        confirmSuspiciousLinks = settings.confirmSuspiciousLinks,
                    )
                }
            }
        }
    }

    private fun observeActiveMessage() {
        viewModelScope.launch {
            val detailFlow = activeIdFlow.flatMapLatest { id ->
                if (id == null) flowOf(null) else mailRepository.observeMessageDetail(id)
            }.distinctUntilChanged()

            launch {
                detailFlow.collect { detail ->
                    _state.update { it.copy(detail = detail) }
                }
            }

            launch {
                detailFlow
                    .map { detail -> detail?.accountId }
                    .distinctUntilChanged()
                    .flatMapLatest { accountId ->
                        if (accountId == null) flowOf(emptyList()) else mailRepository.observeFolders(accountId)
                    }.collect { folders ->
                        _state.update { it.copy(folders = folders) }
                    }
            }

            launch {
                detailFlow
                    .map { detail -> detail?.accountId }
                    .distinctUntilChanged()
                    .flatMapLatest { accountId ->
                        if (accountId == null) flowOf(emptyList()) else mailRepository.observeLabels(accountId)
                    }.collect { labels ->
                        _state.update { it.copy(labels = labels) }
                    }
            }

            launch {
                detailFlow
                    .map { detail -> detail?.let { it.accountId to it.threadKey } }
                    .distinctUntilChanged()
                    .flatMapLatest { key ->
                        if (key == null) {
                            flowOf(emptyList())
                        } else {
                            mailRepository.observeThread(key.first, key.second)
                        }
                    }.collect { thread ->
                        _state.update { it.copy(threadMessages = thread) }
                    }
            }
        }
    }

    private fun selectMessage(messageId: String) {
        if (activeIdFlow.value == messageId && _state.value.detail != null) return
        activeIdFlow.value = messageId
        _state.update {
            it.copy(
                activeMessageId = messageId,
                allowRemoteImages = !defaultBlockRemoteImages,
                forceDarkCanvas = false,
                showMoveFolderSheet = false,
                pendingLinkConfirmation = null,
                pendingDangerousAttachment = null,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            val alreadyCached = mailRepository.isMessageBodyCached(messageId)
            _state.update { it.copy(isLoadingBody = !alreadyCached) }
            val loaded = if (alreadyCached) {
                true
            } else {
                runCatching { mailRepository.ensureMessageBodyLoaded(messageId) }
                    .getOrElse { err ->
                        _state.update { it.copy(errorMessage = err.message ?: "Unable to load message body.") }
                        false
                    }
            }
            _state.update { it.copy(isLoadingBody = false) }
            if (loaded && _state.value.detail?.isRead == false) {
                mailRepository.setReadStatus(messageId, isRead = true)
            }
        }
    }

    private fun toggleStar() {
        val detail = _state.value.detail ?: return
        viewModelScope.launch {
            mailRepository.setStarredStatus(detail.id, !detail.isFlagged)
        }
    }

    private fun toggleLabel(labelId: String, assigned: Boolean) {
        val messageId = _state.value.activeMessageId.ifBlank { return }
        viewModelScope.launch {
            mailRepository.setMessageLabel(messageId, labelId, assigned)
        }
    }

    private fun createAndAssignLabel(name: String, colorArgb: Long) {
        val detail = _state.value.detail ?: return
        _state.update { it.copy(showCreateLabelDialog = false) }
        viewModelScope.launch {
            runCatching {
                val created = mailRepository.createLabel(detail.accountId, name, colorArgb)
                mailRepository.setMessageLabel(detail.id, created.id, assigned = true)
            }.onFailure { err ->
                _effects.send(ReaderEffect.ShowSnackbar(err.message ?: "Unable to create label."))
            }
        }
    }

    private fun moveActiveMessage(targetFolder: MailFolder) {
        val messageId = _state.value.activeMessageId.ifBlank { return }
        _state.update { it.copy(showMoveFolderSheet = false) }
        viewModelScope.launch {
            val moved = mailRepository.moveMessageToFolder(messageId, targetFolder.id)
            if (moved) {
                _effects.send(ReaderEffect.ShowSnackbar("Moved to ${targetFolder.displayName}"))
                _effects.send(ReaderEffect.NavigateBack)
            }
        }
    }

    private fun handleLinkTap(link: SanitizedLink) {
        val mustWarn = link.requiresWarning && _state.value.confirmSuspiciousLinks
        if (mustWarn) {
            _state.update { it.copy(pendingLinkConfirmation = link) }
        } else {
            viewModelScope.launch {
                _effects.send(ReaderEffect.OpenExternalUrl(link.originalHref))
            }
        }
    }

    private fun confirmSuspiciousLink() {
        val pending = _state.value.pendingLinkConfirmation ?: return
        _state.update { it.copy(pendingLinkConfirmation = null) }
        viewModelScope.launch {
            _effects.send(ReaderEffect.OpenExternalUrl(pending.originalHref))
        }
    }

    private fun downloadAndInspectAttachment(attachment: AttachmentItem) {
        val messageId = _state.value.activeMessageId.ifBlank { return }
        viewModelScope.launch {
            _state.update { it.copy(downloadingAttachmentId = attachment.id) }
            val file = runCatching {
                mailRepository.downloadAttachment(messageId, attachment.id)
            }.getOrNull()
            _state.update { it.copy(downloadingAttachmentId = null) }

            if (file == null) {
                _effects.send(ReaderEffect.ShowSnackbar("Unable to download ${attachment.filename}"))
                return@launch
            }
            if (AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment(
                    filename = attachment.filename,
                    mimeType = attachment.mimeType,
                )
            ) {
                _state.update { it.copy(pendingDangerousAttachment = attachment to file) }
            } else {
                _effects.send(ReaderEffect.OpenAttachmentFile(file, attachment.mimeType))
            }
        }
    }

    private fun confirmOpenDangerousAttachment() {
        val (attachment, file) = _state.value.pendingDangerousAttachment ?: return
        _state.update { it.copy(pendingDangerousAttachment = null) }
        viewModelScope.launch {
            _effects.send(ReaderEffect.OpenAttachmentFile(file, attachment.mimeType))
        }
    }

    private fun deleteActiveMessage() {
        val messageId = _state.value.activeMessageId.ifBlank { return }
        viewModelScope.launch {
            if (mailRepository.isMessageInTrash(messageId)) {
                mailRepository.deleteMessage(messageId)
                _effects.send(ReaderEffect.ShowSnackbar("Deleted permanently"))
            } else {
                trashUndoCoordinator.stageMoveToTrash(messageId)
            }
            _effects.send(ReaderEffect.NavigateBack)
        }
    }

    private fun markUnreadAndExit() {
        val messageId = _state.value.activeMessageId.ifBlank { return }
        viewModelScope.launch {
            mailRepository.setReadStatus(messageId, isRead = false)
            _effects.send(ReaderEffect.NavigateBack)
        }
    }
}
