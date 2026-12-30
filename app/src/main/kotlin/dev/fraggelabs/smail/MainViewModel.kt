package dev.fraggelabs.smail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.fraggelabs.smail.data.AccountRepository
import dev.fraggelabs.smail.data.SettingsRepository
import dev.fraggelabs.smail.domain.model.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class MainAppState(
    val isReady: Boolean = false,
    val hasAccounts: Boolean = false,
    val settings: AppSettings = AppSettings(),
)

@HiltViewModel
class MainViewModel @Inject constructor(
    accountRepository: AccountRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    val appState: StateFlow<MainAppState> = combine(
        accountRepository.accounts,
        settingsRepository.settings,
    ) { accounts, settings ->
        MainAppState(
            isReady = true,
            hasAccounts = accounts.isNotEmpty(),
            settings = settings,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = MainAppState(),
    )

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
