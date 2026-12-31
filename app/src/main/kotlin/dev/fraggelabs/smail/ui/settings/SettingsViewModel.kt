package dev.fraggelabs.smail.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.fraggelabs.smail.data.AccountRepository
import dev.fraggelabs.smail.data.SettingsRepository
import dev.fraggelabs.smail.domain.model.Account
import dev.fraggelabs.smail.domain.model.AppSettings
import dev.fraggelabs.smail.domain.model.SenderAlias
import dev.fraggelabs.smail.domain.model.SyncInterval
import dev.fraggelabs.smail.domain.model.ThemeAccent
import dev.fraggelabs.smail.domain.model.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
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

data class SettingsUiState(
    val isLoaded: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val accounts: List<Account> = emptyList(),
    val managingAliasesAccount: Account? = null,
    val managedAliases: List<SenderAlias> = emptyList(),
    val newAliasEmail: String = "",
    val newAliasDisplayName: String = "",
    val aliasError: String? = null,
    val accountPendingDeletion: Account? = null,
)

sealed interface SettingsIntent {
    data class SetSyncInterval(val interval: SyncInterval) : SettingsIntent
    data class SetThemeMode(val mode: ThemeMode) : SettingsIntent
    data class SetDynamicColor(val enabled: Boolean) : SettingsIntent
    data class SetThemeAccent(val accent: ThemeAccent) : SettingsIntent
    data class SetBlockRemoteImages(val enabled: Boolean) : SettingsIntent
    data class SetConfirmSuspiciousLinks(val enabled: Boolean) : SettingsIntent
    data class SetBlockScreenshots(val enabled: Boolean) : SettingsIntent
    data class SetSaveSentToImap(val accountId: String, val enabled: Boolean) : SettingsIntent
    data class OpenAliasManager(val account: Account) : SettingsIntent
    data object CloseAliasManager : SettingsIntent
    data class UpdateNewAliasEmail(val value: String) : SettingsIntent
    data class UpdateNewAliasName(val value: String) : SettingsIntent
    data object AddAlias : SettingsIntent
    data class DeleteAlias(val aliasId: String) : SettingsIntent
    data class RequestRemoveAccount(val account: Account) : SettingsIntent
    data object DismissRemoveAccount : SettingsIntent
    data object ConfirmRemoveAccount : SettingsIntent
}

sealed interface SettingsEffect {
    data class ShowSnackbar(val message: String) : SettingsEffect
    data object AllAccountsRemoved : SettingsEffect
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val accountRepository: AccountRepository,
) : ViewModel() {

    private val aliasAccountIdFlow = MutableStateFlow<String?>(null)

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                accountRepository.accounts,
            ) { settings, accounts -> settings to accounts }
                .collect { (settings, accounts) ->
                    _state.update { it.copy(isLoaded = true, settings = settings, accounts = accounts) }
                }
        }

        viewModelScope.launch {
            aliasAccountIdFlow.flatMapLatest { accountId ->
                if (accountId == null) flowOf(emptyList()) else accountRepository.observeAliases(accountId)
            }.collect { aliases ->
                _state.update { it.copy(managedAliases = aliases) }
            }
        }
    }

    fun onIntent(intent: SettingsIntent) {
        if (handlePreferenceIntent(intent)) return
        handleAccountAndAliasIntent(intent)
    }

    private fun handlePreferenceIntent(intent: SettingsIntent): Boolean {
        when (intent) {
            is SettingsIntent.SetSyncInterval -> viewModelScope.launch {
                settingsRepository.setSyncInterval(intent.interval)
            }
            is SettingsIntent.SetThemeMode -> viewModelScope.launch {
                settingsRepository.setThemeMode(intent.mode)
            }
            is SettingsIntent.SetDynamicColor -> viewModelScope.launch {
                settingsRepository.setDynamicColor(intent.enabled)
            }
            is SettingsIntent.SetThemeAccent -> viewModelScope.launch {
                settingsRepository.setThemeAccent(intent.accent)
            }
            is SettingsIntent.SetBlockRemoteImages -> viewModelScope.launch {
                settingsRepository.setBlockRemoteImagesByDefault(intent.enabled)
            }
            is SettingsIntent.SetConfirmSuspiciousLinks -> viewModelScope.launch {
                settingsRepository.setConfirmSuspiciousLinks(intent.enabled)
            }
            is SettingsIntent.SetBlockScreenshots -> viewModelScope.launch {
                settingsRepository.setBlockScreenshots(intent.enabled)
            }
            else -> return false
        }
        return true
    }

    private fun handleAccountAndAliasIntent(intent: SettingsIntent) {
        when (intent) {
            is SettingsIntent.SetSaveSentToImap -> viewModelScope.launch {
                accountRepository.setSaveSentToImap(intent.accountId, intent.enabled)
            }
            is SettingsIntent.OpenAliasManager -> {
                aliasAccountIdFlow.value = intent.account.id
                _state.update {
                    it.copy(
                        managingAliasesAccount = intent.account,
                        newAliasEmail = "",
                        newAliasDisplayName = "",
                        aliasError = null,
                    )
                }
            }
            SettingsIntent.CloseAliasManager -> {
                aliasAccountIdFlow.value = null
                _state.update { it.copy(managingAliasesAccount = null, aliasError = null) }
            }
            is SettingsIntent.UpdateNewAliasEmail -> _state.update {
                it.copy(newAliasEmail = intent.value, aliasError = null)
            }
            is SettingsIntent.UpdateNewAliasName -> _state.update {
                it.copy(newAliasDisplayName = intent.value)
            }
            SettingsIntent.AddAlias -> addAlias()
            is SettingsIntent.DeleteAlias -> viewModelScope.launch {
                accountRepository.deleteAlias(intent.aliasId)
            }
            is SettingsIntent.RequestRemoveAccount -> _state.update {
                it.copy(accountPendingDeletion = intent.account)
            }
            SettingsIntent.DismissRemoveAccount -> _state.update {
                it.copy(accountPendingDeletion = null)
            }
            SettingsIntent.ConfirmRemoveAccount -> confirmRemoveAccount()
            else -> Unit
        }
    }

    private fun addAlias() {
        val current = _state.value
        val account = current.managingAliasesAccount ?: return
        val email = current.newAliasEmail.trim()
        if (!email.contains('@')) {
            _state.update { it.copy(aliasError = "Enter a valid alias email address.") }
            return
        }
        viewModelScope.launch {
            runCatching {
                accountRepository.addAlias(
                    accountId = account.id,
                    emailAddress = email,
                    displayName = current.newAliasDisplayName.trim().ifBlank { account.displayName },
                )
            }.onSuccess {
                _state.update {
                    it.copy(newAliasEmail = "", newAliasDisplayName = "", aliasError = null)
                }
            }.onFailure { err ->
                _state.update { it.copy(aliasError = err.message ?: "Unable to add alias.") }
            }
        }
    }

    private fun confirmRemoveAccount() {
        val account = _state.value.accountPendingDeletion ?: return
        val willBeEmpty = _state.value.accounts.size <= 1
        _state.update { it.copy(accountPendingDeletion = null) }
        viewModelScope.launch {
            accountRepository.deleteAccount(account.id)
            _effects.send(SettingsEffect.ShowSnackbar("Removed ${account.emailAddress}"))
            if (willBeEmpty) {
                _effects.send(SettingsEffect.AllAccountsRemoved)
            }
        }
    }
}
