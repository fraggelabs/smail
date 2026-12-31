package dev.fraggelabs.smail.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.fraggelabs.smail.data.AccountRepository
import dev.fraggelabs.smail.data.MailRepository
import dev.fraggelabs.smail.domain.model.Account
import dev.fraggelabs.smail.domain.model.MailFolder
import dev.fraggelabs.smail.domain.model.MailFolderRole
import dev.fraggelabs.smail.domain.model.MessageSummary
import dev.fraggelabs.smail.domain.model.SyncOutcome
import dev.fraggelabs.smail.domain.model.VaultHealthState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class InboxUiState(
    val accounts: List<Account> = emptyList(),
    val activeAccount: Account? = null,
    val folders: List<MailFolder> = emptyList(),
    val activeFolder: MailFolder? = null,
    val isViewingStarred: Boolean = false,
    val starredCount: Int = 0,
    val messages: List<MessageSummary> = emptyList(),
    val isRefreshing: Boolean = false,
    val isCreatingFolder: Boolean = false,
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<MessageSummary> = emptyList(),
    val vaultHealth: VaultHealthState = VaultHealthState.Ready,
    val reauthPasswordInput: String = "",
    val isRecoveringVault: Boolean = false,
    val reauthError: String? = null,
) {
    val showReauthPrompt: Boolean
        get() = vaultHealth is VaultHealthState.RecoveryRequired || activeAccount?.needsReauth == true

    val headerTitle: String
        get() = if (isViewingStarred) "Starred" else activeFolder?.displayName ?: "Inbox"
}

sealed interface InboxIntent {
    data class SelectAccount(val accountId: String) : InboxIntent
    data class SelectFolder(val folderId: String) : InboxIntent
    data object SelectStarred : InboxIntent
    data object Refresh : InboxIntent
    data class ToggleRead(val message: MessageSummary) : InboxIntent
    data class ToggleStar(val message: MessageSummary) : InboxIntent
    data class DeleteMessage(val message: MessageSummary) : InboxIntent
    data class MoveMessage(val message: MessageSummary, val targetFolder: MailFolder) : InboxIntent
    data class CreateFolder(val name: String) : InboxIntent
    data class SetSearchActive(val active: Boolean) : InboxIntent
    data class UpdateSearchQuery(val query: String) : InboxIntent
    data class UpdateReauthPassword(val password: String) : InboxIntent
    data object SubmitReauth : InboxIntent
}

sealed interface InboxEffect {
    data class ShowSnackbar(val message: String) : InboxEffect
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class InboxViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val mailRepository: MailRepository,
) : ViewModel() {

    private val selectedAccountId = MutableStateFlow<String?>(null)
    private val selectedFolderId = MutableStateFlow<String?>(null)
    private val viewingStarred = MutableStateFlow(false)

    private val _state = MutableStateFlow(InboxUiState())
    val state: StateFlow<InboxUiState> = _state.asStateFlow()

    private val _effects = Channel<InboxEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private var searchJob: Job? = null
    private var prefetchJob: Job? = null
    private var lastPrefetchKey: String? = null
    private val autoSyncedUnsyncedFolderIds = mutableSetOf<String>()

    init {
        observeAccountsAndVault()
        observeFoldersAndMessages()
    }

    fun onIntent(intent: InboxIntent) {
        when (intent) {
            is InboxIntent.SelectAccount -> {
                selectedAccountId.value = intent.accountId
                selectedFolderId.value = null
                viewingStarred.value = false
            }
            is InboxIntent.SelectFolder -> {
                viewingStarred.value = false
                selectedFolderId.value = intent.folderId
            }
            InboxIntent.SelectStarred -> {
                viewingStarred.value = true
            }
            InboxIntent.Refresh -> refreshActiveAccount()
            is InboxIntent.ToggleRead -> toggleRead(intent.message)
            is InboxIntent.ToggleStar -> toggleStar(intent.message)
            is InboxIntent.DeleteMessage -> deleteMessage(intent.message)
            is InboxIntent.MoveMessage -> moveMessage(intent.message, intent.targetFolder)
            is InboxIntent.CreateFolder -> createFolder(intent.name)
            is InboxIntent.SetSearchActive -> handleSetSearchActive(intent.active)
            is InboxIntent.UpdateSearchQuery -> updateSearch(intent.query)
            is InboxIntent.UpdateReauthPassword -> _state.update {
                it.copy(reauthPasswordInput = intent.password, reauthError = null)
            }
            InboxIntent.SubmitReauth -> submitVaultRecovery()
        }
    }

    private fun handleSetSearchActive(active: Boolean) {
        _state.update {
            it.copy(
                isSearchActive = active,
                searchQuery = if (active) it.searchQuery else "",
                searchResults = if (active) it.searchResults else emptyList(),
            )
        }
    }

    private fun observeAccountsAndVault() {
        viewModelScope.launch {
            combine(
                accountRepository.accounts,
                accountRepository.vaultHealth,
                selectedAccountId,
            ) { accounts, health, chosenId ->
                val active = accounts.firstOrNull { it.id == chosenId } ?: accounts.firstOrNull()
                Triple(accounts, health, active)
            }.collect { (accounts, health, active) ->
                if (active != null && selectedAccountId.value != active.id) {
                    selectedAccountId.value = active.id
                }
                _state.update {
                    it.copy(
                        accounts = accounts,
                        activeAccount = active,
                        vaultHealth = health,
                    )
                }
            }
        }

        viewModelScope.launch {
            selectedAccountId.flatMapLatest { accountId ->
                if (accountId == null) flowOf(0) else mailRepository.observeStarredCount(accountId)
            }.collect { count ->
                _state.update { it.copy(starredCount = count) }
            }
        }
    }

    private fun observeFoldersAndMessages() {
        viewModelScope.launch {
            val foldersFlow = selectedAccountId.flatMapLatest { accountId ->
                if (accountId == null) flowOf(emptyList()) else mailRepository.observeFolders(accountId)
            }
            val selectionFlow = combine(
                selectedAccountId,
                foldersFlow,
                selectedFolderId,
                viewingStarred,
            ) { accountId, folders, chosenFolderId, isStarred ->
                val active = folders.firstOrNull { it.id == chosenFolderId }
                    ?: folders.firstOrNull { it.role == MailFolderRole.INBOX }
                    ?: folders.firstOrNull()
                FolderSelection(accountId, folders, active, isStarred)
            }
            selectionFlow.flatMapLatest { sel ->
                val messagesFlow = when {
                    sel.isStarred && sel.accountId != null -> mailRepository.observeStarredMessages(sel.accountId)
                    sel.activeFolder != null -> mailRepository.observeMessages(sel.activeFolder.id)
                    else -> flowOf(emptyList())
                }
                messagesFlow.combine(flowOf(sel)) { msgs, s -> s to msgs }
            }.collect { (sel, messages) ->
                _state.update {
                    it.copy(
                        folders = sel.folders,
                        activeFolder = sel.activeFolder,
                        isViewingStarred = sel.isStarred,
                        messages = messages,
                    )
                }
                if (!sel.isStarred && sel.activeFolder != null) {
                    syncFolderIfNeverSynced(sel.activeFolder)
                    scheduleRecentBodyPrefetch(sel.activeFolder.id, messages.firstOrNull()?.id)
                }
            }
        }
    }

    private data class FolderSelection(
        val accountId: String?,
        val folders: List<MailFolder>,
        val activeFolder: MailFolder?,
        val isStarred: Boolean,
    )

    private fun syncFolderIfNeverSynced(folder: MailFolder) {
        if (folder.lastSyncedAtEpochMs != null) return
        if (!autoSyncedUnsyncedFolderIds.add(folder.id)) return
        val accountId = folder.accountId
        viewModelScope.launch {
            mailRepository.refreshAccountNow(accountId = accountId, priorityFolderId = folder.id)
        }
    }

    private fun scheduleRecentBodyPrefetch(folderId: String, topMessageId: String?) {
        if (topMessageId == null) return
        val key = "$folderId:$topMessageId"
        if (lastPrefetchKey == key) return
        lastPrefetchKey = key
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            mailRepository.prefetchRecentBodies(folderId)
        }
    }

    private fun refreshActiveAccount() {
        val accountId = _state.value.activeAccount?.id ?: return
        if (_state.value.isRefreshing) return
        val activeFolderId = if (_state.value.isViewingStarred) null else _state.value.activeFolder?.id

        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true) }
            val outcome = mailRepository.refreshAccountNow(
                accountId = accountId,
                priorityFolderId = activeFolderId,
            )
            _state.update { it.copy(isRefreshing = false) }
            when (outcome) {
                is SyncOutcome.Success -> {
                    if (activeFolderId != null) {
                        viewModelScope.launch {
                            mailRepository.prefetchRecentBodies(activeFolderId)
                        }
                    }
                }
                is SyncOutcome.VaultRecoveryRequired -> {
                    _effects.send(InboxEffect.ShowSnackbar("Please re-enter your password to unlock credentials."))
                }
                is SyncOutcome.TransientFailure -> {
                    _effects.send(InboxEffect.ShowSnackbar("Sync failed: ${outcome.message}"))
                }
            }
        }
    }

    private fun toggleRead(message: MessageSummary) {
        viewModelScope.launch {
            val nextRead = !message.isRead
            mailRepository.setReadStatus(message.id, nextRead)
            _effects.send(InboxEffect.ShowSnackbar(if (nextRead) "Marked as read" else "Marked as unread"))
        }
    }

    private fun toggleStar(message: MessageSummary) {
        viewModelScope.launch {
            mailRepository.setStarredStatus(message.id, !message.isFlagged)
        }
    }

    private fun deleteMessage(message: MessageSummary) {
        viewModelScope.launch {
            val isAlreadyInTrash = _state.value.activeFolder?.role == MailFolderRole.TRASH &&
                !_state.value.isViewingStarred
            mailRepository.deleteMessage(message.id)
            _effects.send(
                InboxEffect.ShowSnackbar(if (isAlreadyInTrash) "Deleted permanently" else "Moved to Trash"),
            )
        }
    }

    private fun moveMessage(message: MessageSummary, targetFolder: MailFolder) {
        viewModelScope.launch {
            val moved = mailRepository.moveMessageToFolder(message.id, targetFolder.id)
            if (moved) {
                _effects.send(InboxEffect.ShowSnackbar("Moved to ${targetFolder.displayName}"))
            }
        }
    }

    private fun createFolder(name: String) {
        val accountId = _state.value.activeAccount?.id ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return

        viewModelScope.launch {
            _state.update { it.copy(isCreatingFolder = true) }
            runCatching {
                mailRepository.createFolder(accountId, trimmed)
            }.onSuccess { folder ->
                _state.update { it.copy(isCreatingFolder = false) }
                _effects.send(InboxEffect.ShowSnackbar("Created folder \"${folder.displayName}\""))
            }.onFailure { err ->
                _state.update { it.copy(isCreatingFolder = false) }
                _effects.send(InboxEffect.ShowSnackbar(err.message ?: "Unable to create folder."))
            }
        }
    }

    private fun updateSearch(query: String) {
        _state.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        val accountId = _state.value.activeAccount?.id ?: return
        if (query.isBlank()) {
            _state.update { it.copy(searchResults = emptyList()) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            val results = mailRepository.searchOffline(accountId, query)
            _state.update { it.copy(searchResults = results) }
        }
    }

    private fun submitVaultRecovery() {
        val account = _state.value.activeAccount ?: return
        val password = _state.value.reauthPasswordInput
        if (password.isBlank()) {
            _state.update { it.copy(reauthError = "Enter your password to resume syncing.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isRecoveringVault = true, reauthError = null) }
            runCatching {
                accountRepository.recoverCorruptedVaultAndReauthenticate(account.id, password)
            }.onSuccess {
                _state.update {
                    it.copy(
                        isRecoveringVault = false,
                        reauthPasswordInput = "",
                        reauthError = null,
                    )
                }
                _effects.send(InboxEffect.ShowSnackbar("Credentials restored. Syncing mailbox..."))
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isRecoveringVault = false,
                        reauthError = err.message ?: "Unable to verify password.",
                    )
                }
            }
        }
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 150L
    }
}
