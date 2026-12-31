package dev.fraggelabs.smail.ui.composer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fraggelabs.smail.domain.model.OutgoingAttachmentInput
import dev.fraggelabs.smail.domain.model.SenderAlias
import dev.fraggelabs.smail.ui.components.SmailHaptics
import dev.fraggelabs.smail.ui.theme.LocalThemeBackdropBrush
import dev.fraggelabs.smail.ui.theme.smailScaffoldContainerColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun ComposerScreen(
    accountId: String,
    replyToMessageId: String?,
    mode: String,
    onClose: () -> Unit,
    viewModel: ComposerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var sendMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(accountId, replyToMessageId, mode) {
        viewModel.onIntent(ComposerIntent.Initialize(accountId, replyToMessageId, mode))
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ComposerEffect.ShowSnackbar -> {
                    Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
                }
                ComposerEffect.CloseComposer -> onClose()
            }
        }
    }

    val attachmentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        scope.launch {
            uris.forEach { uri ->
                readAttachmentFromUri(context, uri)?.let { attachment ->
                    viewModel.onIntent(ComposerIntent.AddAttachment(attachment))
                }
            }
        }
    }

    Scaffold(
        containerColor = smailScaffoldContainerColor(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ComposerTopBar(
                isSubmitting = state.isSubmitting,
                sendMenuExpanded = sendMenuExpanded,
                onToggleSendMenu = { sendMenuExpanded = it },
                onCloseSaveDraft = { viewModel.onIntent(ComposerIntent.SaveDraftAndClose) },
                onAttachClick = { attachmentPicker.launch(arrayOf("*/*")) },
                onSendClick = {
                    SmailHaptics.confirm(view)
                    viewModel.onIntent(ComposerIntent.Send)
                },
                onDiscardClick = { viewModel.onIntent(ComposerIntent.DiscardAndClose) },
            )
        },
    ) { innerPadding ->
        ComposerFormBody(
            state = state,
            onIntent = viewModel::onIntent,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .preferredFrameRate(FrameRateCategory.High),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ComposerTopBar(
    isSubmitting: Boolean,
    sendMenuExpanded: Boolean,
    onToggleSendMenu: (Boolean) -> Unit,
    onCloseSaveDraft: () -> Unit,
    onAttachClick: () -> Unit,
    onSendClick: () -> Unit,
    onDiscardClick: () -> Unit,
) {
    TopAppBar(
        title = {},
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        ),
        navigationIcon = {
            IconButton(onClick = onCloseSaveDraft) {
                Icon(Icons.Outlined.Close, contentDescription = "Close and save draft")
            }
        },
        actions = {
            IconButton(onClick = onAttachClick) {
                Icon(Icons.Outlined.AttachFile, contentDescription = "Attach file")
            }
            Box(modifier = Modifier.padding(end = 8.dp)) {
                SplitButtonLayout(
                    leadingButton = {
                        SplitButtonDefaults.LeadingButton(
                            onClick = onSendClick,
                            enabled = !isSubmitting,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Send,
                                contentDescription = "Send",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send")
                        }
                    },
                    trailingButton = {
                        SplitButtonDefaults.TrailingButton(
                            checked = sendMenuExpanded,
                            onCheckedChange = onToggleSendMenu,
                            enabled = !isSubmitting,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "More send actions",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                )
                DropdownMenu(
                    expanded = sendMenuExpanded,
                    onDismissRequest = { onToggleSendMenu(false) },
                ) {
                    DropdownMenuItem(
                        text = { Text("Save draft") },
                        leadingIcon = { Icon(Icons.Outlined.Drafts, contentDescription = null) },
                        onClick = {
                            onToggleSendMenu(false)
                            onCloseSaveDraft()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Discard") },
                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                        onClick = {
                            onToggleSendMenu(false)
                            onDiscardClick()
                        },
                    )
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComposerFormBody(
    state: ComposerUiState,
    onIntent: (ComposerIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasGradientBackdrop = LocalThemeBackdropBrush.current != null
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        if (hasGradientBackdrop) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                ComposerFormFields(state = state, horizontalPadding = 12.dp, onIntent = onIntent)
            }
        } else {
            ComposerFormFields(state = state, horizontalPadding = 16.dp, onIntent = onIntent)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComposerFormFields(
    state: ComposerUiState,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onIntent: (ComposerIntent) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding),
    ) {
        AliasPickerRow(
            selectedAddress = state.selectedFromAddress,
            aliases = state.aliases,
            onSelectAlias = { onIntent(ComposerIntent.SelectAlias(it)) },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TransparentComposeField(
                value = state.toText,
                onValueChange = { onIntent(ComposerIntent.UpdateTo(it)) },
                placeholder = "To",
                keyboardType = KeyboardType.Email,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onIntent(ComposerIntent.ToggleCcBcc) }) {
                Icon(
                    imageVector = if (state.showCcBcc) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = "Toggle Cc and Bcc",
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        AnimatedVisibility(visible = state.showCcBcc) {
            Column {
                TransparentComposeField(
                    value = state.ccText,
                    onValueChange = { onIntent(ComposerIntent.UpdateCc(it)) },
                    placeholder = "Cc",
                    keyboardType = KeyboardType.Email,
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                TransparentComposeField(
                    value = state.bccText,
                    onValueChange = { onIntent(ComposerIntent.UpdateBcc(it)) },
                    placeholder = "Bcc",
                    keyboardType = KeyboardType.Email,
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
        }

        TransparentComposeField(
            value = state.subject,
            onValueChange = { onIntent(ComposerIntent.UpdateSubject(it)) },
            placeholder = "Subject",
            capitalization = KeyboardCapitalization.Sentences,
            modifier = Modifier.fillMaxWidth(),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        if (state.attachments.isNotEmpty()) {
            ComposerAttachmentsRow(
                attachments = state.attachments,
                onRemove = { idx -> onIntent(ComposerIntent.RemoveAttachment(idx)) },
            )
        }

        state.errorMessage?.let { error ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        TextField(
            value = state.body,
            onValueChange = { onIntent(ComposerIntent.UpdateBody(it)) },
            placeholder = { Text("Compose message...") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = transparentTextFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp),
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComposerAttachmentsRow(
    attachments: List<OutgoingAttachmentInput>,
    onRemove: (Int) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        attachments.forEachIndexed { idx, att ->
            InputChip(
                selected = true,
                onClick = { onRemove(idx) },
                label = { Text(att.filename, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = {
                    Icon(Icons.Outlined.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                },
            )
        }
    }
}

@Composable
private fun AliasPickerRow(
    selectedAddress: String,
    aliases: List<SenderAlias>,
    onSelectAlias: (SenderAlias) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = "From",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Box {
            FilterChip(
                selected = true,
                onClick = { if (aliases.size > 1) menuExpanded = true },
                shape = RoundedCornerShape(12.dp),
                label = {
                    Text(
                        text = selectedAddress.ifBlank { "Loading..." },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingIcon = if (aliases.size > 1) {
                    { Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Pick alias") }
                } else {
                    null
                },
            )
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                aliases.forEach { alias ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(alias.emailAddress)
                                if (alias.displayName.isNotBlank()) {
                                    Text(
                                        text = alias.displayName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        onClick = {
                            menuExpanded = false
                            onSelectAlias(alias)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TransparentComposeField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            keyboardType = keyboardType,
        ),
        colors = transparentTextFieldColors(),
        modifier = modifier,
    )
}

@Composable
private fun transparentTextFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
)

private suspend fun readAttachmentFromUri(
    context: Context,
    uri: Uri,
): OutgoingAttachmentInput? = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val mimeType = resolver.getType(uri) ?: "application/octet-stream"
    val filename = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: "attachment"

    val bytes = runCatching {
        resolver.openInputStream(uri)?.use { stream -> stream.readBytes() }
    }.getOrNull() ?: return@withContext null

    OutgoingAttachmentInput(
        filename = filename,
        mimeType = mimeType,
        bytes = bytes,
    )
}
