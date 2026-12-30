package dev.fraggelabs.smail.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.fraggelabs.smail.data.AccountRepository
import dev.fraggelabs.smail.domain.model.AccountSetupInput
import dev.fraggelabs.smail.domain.model.AutoconfigDiscoverySource
import dev.fraggelabs.smail.domain.model.AutoconfigProgressStep
import dev.fraggelabs.smail.domain.model.MailTlsMode
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OnboardingStep {
    EMAIL_ENTRY,
    REVIEW_AND_SIGN_IN,
    ALIASES_OPTIONAL,
}

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.EMAIL_ENTRY,
    val email: String = "",
    val displayName: String = "",
    val isDiscovering: Boolean = false,
    val discoveryStep: AutoconfigProgressStep? = null,
    val discoverySource: AutoconfigDiscoverySource? = null,
    val providerDisplayName: String? = null,
    val showServerEditor: Boolean = false,
    val imapHost: String = "",
    val imapPort: String = "993",
    val imapTlsMode: MailTlsMode = MailTlsMode.IMPLICIT_TLS,
    val imapUsername: String = "",
    val smtpHost: String = "",
    val smtpPort: String = "465",
    val smtpTlsMode: MailTlsMode = MailTlsMode.IMPLICIT_TLS,
    val smtpUsername: String = "",
    val password: String = "",
    val saveSentToImap: Boolean = true,
    val isConnecting: Boolean = false,
    val errorMessage: String? = null,
    val createdAccountId: String? = null,
    val aliasEmailInput: String = "",
    val aliasNameInput: String = "",
    val addedAliases: List<String> = emptyList(),
)

sealed interface OnboardingIntent {
    data class UpdateEmail(val value: String) : OnboardingIntent
    data class UpdateDisplayName(val value: String) : OnboardingIntent
    data object StartDiscovery : OnboardingIntent
    data object OpenManualSetup : OnboardingIntent
    data object ToggleServerEditor : OnboardingIntent
    data class UpdateImapHost(val value: String) : OnboardingIntent
    data class UpdateImapPort(val value: String) : OnboardingIntent
    data class UpdateImapTlsMode(val mode: MailTlsMode) : OnboardingIntent
    data class UpdateImapUsername(val value: String) : OnboardingIntent
    data class UpdateSmtpHost(val value: String) : OnboardingIntent
    data class UpdateSmtpPort(val value: String) : OnboardingIntent
    data class UpdateSmtpTlsMode(val mode: MailTlsMode) : OnboardingIntent
    data class UpdateSmtpUsername(val value: String) : OnboardingIntent
    data class UpdatePassword(val value: String) : OnboardingIntent
    data class UpdateSaveSentToImap(val enabled: Boolean) : OnboardingIntent
    data object VerifyAndSignIn : OnboardingIntent
    data object BackToEmail : OnboardingIntent
    data class UpdateAliasEmail(val value: String) : OnboardingIntent
    data class UpdateAliasName(val value: String) : OnboardingIntent
    data object AddAlias : OnboardingIntent
    data object FinishOnboarding : OnboardingIntent
}

sealed interface OnboardingEffect {
    data object NavigateToInbox : OnboardingEffect
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    private val _effects = Channel<OnboardingEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    fun onIntent(intent: OnboardingIntent) {
        if (handleIdentityFieldUpdate(intent) || handleServerFieldUpdate(intent)) return
        when (intent) {
            OnboardingIntent.StartDiscovery -> runAutoconfigDiscovery()
            OnboardingIntent.OpenManualSetup -> openManualEditor()
            OnboardingIntent.ToggleServerEditor -> _state.update {
                it.copy(showServerEditor = !it.showServerEditor)
            }
            OnboardingIntent.VerifyAndSignIn -> verifyAndSignIn()
            OnboardingIntent.BackToEmail -> _state.update {
                it.copy(step = OnboardingStep.EMAIL_ENTRY, errorMessage = null)
            }
            OnboardingIntent.AddAlias -> addOptionalAlias()
            OnboardingIntent.FinishOnboarding -> viewModelScope.launch {
                _effects.send(OnboardingEffect.NavigateToInbox)
            }
            else -> Unit
        }
    }

    private fun handleIdentityFieldUpdate(intent: OnboardingIntent): Boolean {
        when (intent) {
            is OnboardingIntent.UpdateEmail -> _state.update {
                it.copy(email = intent.value, errorMessage = null)
            }
            is OnboardingIntent.UpdateDisplayName -> _state.update { it.copy(displayName = intent.value) }
            is OnboardingIntent.UpdatePassword -> _state.update {
                it.copy(password = intent.value, errorMessage = null)
            }
            is OnboardingIntent.UpdateSaveSentToImap -> _state.update { it.copy(saveSentToImap = intent.enabled) }
            is OnboardingIntent.UpdateAliasEmail -> _state.update {
                it.copy(aliasEmailInput = intent.value, errorMessage = null)
            }
            is OnboardingIntent.UpdateAliasName -> _state.update { it.copy(aliasNameInput = intent.value) }
            else -> return false
        }
        return true
    }

    private fun handleServerFieldUpdate(intent: OnboardingIntent): Boolean {
        when (intent) {
            is OnboardingIntent.UpdateImapHost -> _state.update {
                it.copy(imapHost = intent.value, errorMessage = null)
            }
            is OnboardingIntent.UpdateImapPort -> _state.update {
                it.copy(imapPort = intent.value, errorMessage = null)
            }
            is OnboardingIntent.UpdateImapTlsMode -> updateImapTlsMode(intent.mode)
            is OnboardingIntent.UpdateImapUsername -> _state.update { it.copy(imapUsername = intent.value) }
            is OnboardingIntent.UpdateSmtpHost -> _state.update {
                it.copy(smtpHost = intent.value, errorMessage = null)
            }
            is OnboardingIntent.UpdateSmtpPort -> _state.update {
                it.copy(smtpPort = intent.value, errorMessage = null)
            }
            is OnboardingIntent.UpdateSmtpTlsMode -> updateSmtpTlsMode(intent.mode)
            is OnboardingIntent.UpdateSmtpUsername -> _state.update { it.copy(smtpUsername = intent.value) }
            else -> return false
        }
        return true
    }

    private fun updateImapTlsMode(mode: MailTlsMode) {
        val defaultPort = if (mode == MailTlsMode.IMPLICIT_TLS) "993" else "143"
        _state.update { it.copy(imapTlsMode = mode, imapPort = defaultPort) }
    }

    private fun updateSmtpTlsMode(mode: MailTlsMode) {
        val defaultPort = if (mode == MailTlsMode.IMPLICIT_TLS) "465" else "587"
        _state.update { it.copy(smtpTlsMode = mode, smtpPort = defaultPort) }
    }

    private fun runAutoconfigDiscovery() {
        val email = _state.value.email.trim()
        if (!email.contains('@') || email.substringAfter('@').length < 3) {
            _state.update { it.copy(errorMessage = "Please enter a valid email address.") }
            return
        }

        viewModelScope.launch {
            _state.update {
                it.copy(
                    isDiscovering = true,
                    discoveryStep = AutoconfigProgressStep.CHECKING_DOMAIN,
                    errorMessage = null,
                )
            }
            val discovered = accountRepository.discoverMailConfig(email) { step ->
                _state.update { it.copy(discoveryStep = step) }
            }
            if (discovered != null) {
                _state.update {
                    it.copy(
                        isDiscovering = false,
                        discoveryStep = null,
                        step = OnboardingStep.REVIEW_AND_SIGN_IN,
                        discoverySource = discovered.source,
                        providerDisplayName = discovered.providerDisplayName,
                        showServerEditor = false,
                        imapHost = discovered.imap.host,
                        imapPort = discovered.imap.port.toString(),
                        imapTlsMode = discovered.imap.tlsMode,
                        imapUsername = discovered.imap.username,
                        smtpHost = discovered.smtp.host,
                        smtpPort = discovered.smtp.port.toString(),
                        smtpTlsMode = discovered.smtp.tlsMode,
                        smtpUsername = discovered.smtp.username,
                    )
                }
            } else {
                val domain = email.substringAfter('@')
                _state.update {
                    it.copy(
                        isDiscovering = false,
                        discoveryStep = null,
                        step = OnboardingStep.REVIEW_AND_SIGN_IN,
                        discoverySource = null,
                        providerDisplayName = null,
                        showServerEditor = true,
                        imapHost = "imap.$domain",
                        imapPort = "993",
                        imapTlsMode = MailTlsMode.IMPLICIT_TLS,
                        imapUsername = email,
                        smtpHost = "smtp.$domain",
                        smtpPort = "465",
                        smtpTlsMode = MailTlsMode.IMPLICIT_TLS,
                        smtpUsername = email,
                        errorMessage = "Automatic discovery found no config. Review or edit your server details below.",
                    )
                }
            }
        }
    }

    private fun openManualEditor() {
        val email = _state.value.email.trim()
        val domain = email.substringAfter('@', missingDelimiterValue = "")
        _state.update {
            it.copy(
                step = OnboardingStep.REVIEW_AND_SIGN_IN,
                discoverySource = null,
                providerDisplayName = null,
                showServerEditor = true,
                imapHost = if (domain.isNotEmpty()) "imap.$domain" else it.imapHost,
                imapUsername = email.ifEmpty { it.imapUsername },
                smtpHost = if (domain.isNotEmpty()) "smtp.$domain" else it.smtpHost,
                smtpUsername = email.ifEmpty { it.smtpUsername },
                errorMessage = null,
            )
        }
    }

    private fun verifyAndSignIn() {
        val current = _state.value
        val imapPort = current.imapPort.toIntOrNull()
        val smtpPort = current.smtpPort.toIntOrNull()
        val validationError = validateSetup(current, imapPort, smtpPort)
        if (validationError != null) {
            _state.update { it.copy(errorMessage = validationError) }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(isConnecting = true, errorMessage = null) }
            val result = runCatching {
                accountRepository.verifyAndAddAccount(
                    AccountSetupInput(
                        emailAddress = current.email.trim(),
                        displayName = current.displayName.trim(),
                        imapHost = current.imapHost.trim(),
                        imapPort = imapPort!!,
                        imapTlsMode = current.imapTlsMode,
                        imapUsername = current.imapUsername.trim().ifBlank { current.email.trim() },
                        smtpHost = current.smtpHost.trim(),
                        smtpPort = smtpPort!!,
                        smtpTlsMode = current.smtpTlsMode,
                        smtpUsername = current.smtpUsername.trim().ifBlank { current.email.trim() },
                        password = current.password,
                        saveSentToImap = current.saveSentToImap,
                    ),
                )
            }
            result.fold(
                onSuccess = { account ->
                    _state.update {
                        it.copy(
                            isConnecting = false,
                            password = "",
                            createdAccountId = account.id,
                            step = OnboardingStep.ALIASES_OPTIONAL,
                        )
                    }
                },
                onFailure = { err ->
                    _state.update {
                        it.copy(
                            isConnecting = false,
                            errorMessage = err.message?.take(180)
                                ?: "Could not verify TLS connection or credentials.",
                        )
                    }
                },
            )
        }
    }

    private fun addOptionalAlias() {
        val current = _state.value
        val accountId = current.createdAccountId ?: return
        val aliasEmail = current.aliasEmailInput.trim()
        if (!aliasEmail.contains('@')) {
            _state.update { it.copy(errorMessage = "Enter a valid alias email address.") }
            return
        }
        viewModelScope.launch {
            runCatching {
                accountRepository.addAlias(
                    accountId = accountId,
                    emailAddress = aliasEmail,
                    displayName = current.aliasNameInput.trim().ifBlank { current.displayName.trim() },
                )
            }.onSuccess {
                _state.update {
                    it.copy(
                        aliasEmailInput = "",
                        aliasNameInput = "",
                        addedAliases = it.addedAliases + aliasEmail,
                        errorMessage = null,
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(errorMessage = err.message ?: "Unable to add alias.") }
            }
        }
    }

    private fun validateSetup(state: OnboardingUiState, imapPort: Int?, smtpPort: Int?): String? = when {
        state.imapHost.isBlank() || state.smtpHost.isBlank() -> "IMAP and SMTP hostnames are required."
        imapPort == null || imapPort !in 1..65535 -> "Enter a valid IMAP port (e.g. 993)."
        smtpPort == null || smtpPort !in 1..65535 -> "Enter a valid SMTP port (e.g. 465)."
        state.password.isBlank() -> "Enter your account password or app password."
        else -> null
    }
}
