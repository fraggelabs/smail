package dev.fraggelabs.smail.ui.composer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.fraggelabs.smail.core.security.files.AttachmentFilenameSanitizer
import dev.fraggelabs.smail.core.security.headers.HeaderSanitizer
import dev.fraggelabs.smail.data.AccountRepository
import dev.fraggelabs.smail.data.MailRepository
import dev.fraggelabs.smail.domain.model.AliasMatcher
import dev.fraggelabs.smail.domain.model.ComposeDraftInput
import dev.fraggelabs.smail.domain.model.MessageDetail
import dev.fraggelabs.smail.domain.model.OutgoingAttachmentInput
import dev.fraggelabs.smail.domain.model.SenderAlias
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

data class ComposerUiState(
    val accountId: String = "",
    val aliases: List<SenderAlias> = emptyList(),
    val selectedFromAddress: String = "",
    val selectedFromDisplayName: String = "",
    val toText: String = "",
    val ccText: String = "",
    val bccText: String = "",
    val showCcBcc: Boolean = false,
    val subject: String = "",
    val body: String = "",
    val inReplyTo: String? = null,
    val references: List<String> = emptyList(),
    val attachments: List<OutgoingAttachmentInput> = emptyList(),
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
)

sealed interface ComposerIntent {
    data class Initialize(
        val accountId: String,
        val replyToMessageId: String?,
        val mode: String,
    ) : ComposerIntent

    data class SelectAlias(val alias: SenderAlias) : ComposerIntent
    data class UpdateTo(val value: String) : ComposerIntent
    data class UpdateCc(val value: String) : ComposerIntent
    data class UpdateBcc(val value: String) : ComposerIntent
    data object ToggleCcBcc : ComposerIntent
    data class UpdateSubject(val value: String) : ComposerIntent
    data class UpdateBody(val value: String) : ComposerIntent
    data class AddAttachment(val attachment: OutgoingAttachmentInput) : ComposerIntent
    data class RemoveAttachment(val index: Int) : ComposerIntent
    data object Send : ComposerIntent
    data object SaveDraftAndClose : ComposerIntent
    data object DiscardAndClose : ComposerIntent
}

sealed interface ComposerEffect {
    data class ShowSnackbar(val message: String) : ComposerEffect
    data object CloseComposer : ComposerEffect
}

@HiltViewModel
class ComposerViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val mailRepository: MailRepository,
) : ViewModel() {

    private var initializedKey: String? = null

    private val _state = MutableStateFlow(ComposerUiState())
    val state: StateFlow<ComposerUiState> = _state.asStateFlow()

    private val _effects = Channel<ComposerEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    fun onIntent(intent: ComposerIntent) {
        when (intent) {
            is ComposerIntent.Initialize -> initialize(intent.accountId, intent.replyToMessageId, intent.mode)
            is ComposerIntent.SelectAlias -> _state.update {
                it.copy(
                    selectedFromAddress = intent.alias.emailAddress,
                    selectedFromDisplayName = intent.alias.displayName,
                )
            }
            is ComposerIntent.UpdateTo -> _state.update { it.copy(toText = intent.value, errorMessage = null) }
            is ComposerIntent.UpdateCc -> _state.update { it.copy(ccText = intent.value, errorMessage = null) }
            is ComposerIntent.UpdateBcc -> _state.update { it.copy(bccText = intent.value, errorMessage = null) }
            ComposerIntent.ToggleCcBcc -> _state.update { it.copy(showCcBcc = !it.showCcBcc) }
            is ComposerIntent.UpdateSubject -> _state.update { it.copy(subject = intent.value) }
            is ComposerIntent.UpdateBody -> _state.update { it.copy(body = intent.value) }
            is ComposerIntent.AddAttachment -> addAttachment(intent.attachment)
            is ComposerIntent.RemoveAttachment -> _state.update { state ->
                state.copy(attachments = state.attachments.filterIndexed { idx, _ -> idx != intent.index })
            }
            ComposerIntent.Send -> enqueueSend()
            ComposerIntent.SaveDraftAndClose -> saveDraftAndClose()
            ComposerIntent.DiscardAndClose -> viewModelScope.launch {
                _effects.send(ComposerEffect.CloseComposer)
            }
        }
    }

    private fun initialize(accountId: String, replyToMessageId: String?, mode: String) {
        val key = "$accountId|$replyToMessageId|$mode"
        if (initializedKey == key) return
        initializedKey = key

        viewModelScope.launch {
            val account = accountRepository.observeAccount(accountId).firstOrNull() ?: return@launch
            val aliases = accountRepository.getAliases(accountId).ifEmpty {
                listOf(
                    SenderAlias(
                        id = "primary",
                        accountId = account.id,
                        emailAddress = account.emailAddress,
                        displayName = account.displayName,
                        isDefault = true,
                    ),
                )
            }

            val original = replyToMessageId?.let {
                mailRepository.observeMessageDetail(it).firstOrNull()
            }

            if (original != null) {
                populateFromOriginal(account.emailAddress, account.displayName, aliases, original, mode)
            } else {
                val defaultAlias = aliases.firstOrNull { it.isDefault } ?: aliases.first()
                _state.update {
                    it.copy(
                        accountId = accountId,
                        aliases = aliases,
                        selectedFromAddress = defaultAlias.emailAddress,
                        selectedFromDisplayName = defaultAlias.displayName,
                    )
                }
            }
        }
    }

    private fun populateFromOriginal(
        primaryEmail: String,
        primaryName: String,
        aliases: List<SenderAlias>,
        original: MessageDetail,
        mode: String,
    ) {
        // Detail #3: Auto-select configured alias matching Delivered-To -> To -> Cc -> primary fallback.
        val matchedAddress = AliasMatcher.selectReplyAlias(
            primaryAccountEmail = primaryEmail,
            configuredAliases = aliases,
            deliveredTo = original.deliveredTo,
            toAddresses = original.to.map { it.address },
            ccAddresses = original.cc.map { it.address },
        )
        val matchedAlias = aliases.firstOrNull {
            it.emailAddress.equals(matchedAddress, ignoreCase = true)
        }
        val selfAddresses = (aliases.map { it.emailAddress } + primaryEmail)
            .map { it.trim().lowercase(Locale.ROOT) }
            .toSet()

        val replyRecipient = original.replyToAddress?.takeIf { it.isNotBlank() } ?: original.from.address
        val toField = when (mode) {
            "FORWARD" -> ""
            else -> replyRecipient
        }
        val ccField = if (mode == "REPLY_ALL") {
            (original.to.map { it.address } + original.cc.map { it.address })
                .filter { addr ->
                    val normalized = addr.trim().lowercase(Locale.ROOT)
                    normalized !in selfAddresses && normalized != replyRecipient.lowercase(Locale.ROOT)
                }
                .distinct()
                .joinToString(", ")
        } else {
            ""
        }

        val subject = buildPrefixedSubject(original.subject, isForward = mode == "FORWARD")
        val quotedText = buildQuotedBody(original, isForward = mode == "FORWARD")
        val refs = buildList {
            addAll(original.references)
            original.messageIdHeader?.let { if (it !in this) add(it) }
        }

        _state.update {
            it.copy(
                accountId = original.accountId,
                aliases = aliases,
                selectedFromAddress = matchedAlias?.emailAddress ?: primaryEmail,
                selectedFromDisplayName = matchedAlias?.displayName ?: primaryName,
                toText = toField,
                ccText = ccField,
                showCcBcc = ccField.isNotBlank(),
                subject = subject,
                body = quotedText,
                inReplyTo = if (mode == "FORWARD") null else original.messageIdHeader,
                references = if (mode == "FORWARD") emptyList() else refs,
            )
        }
    }

    private fun addAttachment(attachment: OutgoingAttachmentInput) {
        if (attachment.bytes.size > MAX_SINGLE_ATTACHMENT_BYTES) {
            _state.update { it.copy(errorMessage = "Attachments must be 20 MB or smaller.") }
            return
        }
        val sanitized = attachment.copy(
            filename = AttachmentFilenameSanitizer.sanitize(attachment.filename),
        )
        _state.update { it.copy(attachments = it.attachments + sanitized, errorMessage = null) }
    }

    private fun enqueueSend() {
        val current = _state.value
        val toList = parseRecipientList(current.toText)
        val ccList = parseRecipientList(current.ccText)
        val bccList = parseRecipientList(current.bccText)

        if (toList.isEmpty() && ccList.isEmpty() && bccList.isEmpty()) {
            _state.update { it.copy(errorMessage = "Add at least one recipient.") }
            return
        }
        val invalid = (toList + ccList + bccList).firstOrNull { addr ->
            runCatching { HeaderSanitizer.requireValidEmailAddress(addr) }.isFailure
        }
        if (invalid != null) {
            _state.update { it.copy(errorMessage = "Invalid email address: $invalid") }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(isSubmitting = true, errorMessage = null) }
            runCatching {
                mailRepository.enqueueSendMessage(
                    accountId = current.accountId,
                    draft = ComposeDraftInput(
                        fromAddress = current.selectedFromAddress,
                        fromDisplayName = current.selectedFromDisplayName,
                        toAddresses = toList,
                        ccAddresses = ccList,
                        bccAddresses = bccList,
                        subject = current.subject,
                        plainTextBody = current.body,
                        inReplyTo = current.inReplyTo,
                        references = current.references,
                        attachments = current.attachments,
                    ),
                )
            }.onSuccess {
                _effects.send(ComposerEffect.ShowSnackbar("Sending message..."))
                _effects.send(ComposerEffect.CloseComposer)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isSubmitting = false,
                        errorMessage = err.message ?: "Unable to queue message.",
                    )
                }
            }
        }
    }

    private fun saveDraftAndClose() {
        val current = _state.value
        val hasContent = current.toText.isNotBlank() ||
            current.subject.isNotBlank() ||
            current.body.isNotBlank() ||
            current.attachments.isNotEmpty()

        if (!hasContent || current.accountId.isBlank()) {
            viewModelScope.launch { _effects.send(ComposerEffect.CloseComposer) }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(isSubmitting = true) }
            val validTo = parseRecipientList(current.toText).filter {
                runCatching { HeaderSanitizer.requireValidEmailAddress(it) }.isSuccess
            }
            val validCc = parseRecipientList(current.ccText).filter {
                runCatching { HeaderSanitizer.requireValidEmailAddress(it) }.isSuccess
            }
            runCatching {
                mailRepository.enqueueSaveDraft(
                    accountId = current.accountId,
                    draft = ComposeDraftInput(
                        fromAddress = current.selectedFromAddress,
                        fromDisplayName = current.selectedFromDisplayName,
                        toAddresses = validTo,
                        ccAddresses = validCc,
                        subject = current.subject,
                        plainTextBody = current.body,
                        inReplyTo = current.inReplyTo,
                        references = current.references,
                        attachments = current.attachments,
                    ),
                )
            }
            _effects.send(ComposerEffect.ShowSnackbar("Draft saved"))
            _effects.send(ComposerEffect.CloseComposer)
        }
    }

    private fun parseRecipientList(raw: String): List<String> =
        raw.split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun buildPrefixedSubject(original: String, isForward: Boolean): String {
        val trimmed = original.trim()
        return if (isForward) {
            if (trimmed.startsWith("Fwd:", ignoreCase = true)) trimmed else "Fwd: $trimmed"
        } else {
            if (trimmed.startsWith("Re:", ignoreCase = true)) trimmed else "Re: $trimmed"
        }
    }

    private fun buildQuotedBody(original: MessageDetail, isForward: Boolean): String {
        val originalText = original.body?.plainText.orEmpty().trim()
        if (originalText.isEmpty()) return "\n\n"
        return if (isForward) {
            """
            |
            |
            |---------- Forwarded message ----------
            |From: ${original.from.label} <${original.from.address}>
            |Subject: ${original.subject}
            |
            |$originalText
            """.trimMargin()
        } else {
            val quotedLines = originalText.lines().joinToString("\n") { "> $it" }
            """
            |
            |
            |On ${original.from.label} wrote:
            |$quotedLines
            """.trimMargin()
        }
    }

    companion object {
        private const val MAX_SINGLE_ATTACHMENT_BYTES = 20 * 1024 * 1024
    }
}
