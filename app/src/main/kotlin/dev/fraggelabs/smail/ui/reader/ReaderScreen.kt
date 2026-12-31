package dev.fraggelabs.smail.ui.reader

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.ReplyAll
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fraggelabs.smail.BuildConfig
import dev.fraggelabs.smail.core.security.phishing.LinkRiskReason
import dev.fraggelabs.smail.core.security.phishing.LinkSafetyAnalyzer
import dev.fraggelabs.smail.core.security.phishing.SanitizedLink
import dev.fraggelabs.smail.domain.model.AttachmentItem
import dev.fraggelabs.smail.domain.model.MessageDetail
import dev.fraggelabs.smail.domain.model.MessageSummary
import dev.fraggelabs.smail.ui.components.CreateOrEditLabelDialog
import dev.fraggelabs.smail.ui.components.HardenedMailWebView
import dev.fraggelabs.smail.ui.components.LabelPickerSheet
import dev.fraggelabs.smail.ui.components.LabelPillRow
import dev.fraggelabs.smail.ui.components.MoveToFolderSheet
import dev.fraggelabs.smail.ui.components.RelativeTimeFormatter
import dev.fraggelabs.smail.ui.components.SenderMonogramAvatar
import dev.fraggelabs.smail.ui.components.SmailHaptics
import dev.fraggelabs.smail.ui.theme.LocalIsDarkTheme
import dev.fraggelabs.smail.ui.theme.LocalThemeBackdropBrush
import dev.fraggelabs.smail.ui.theme.smailScaffoldContainerColor
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReaderScreen(
    messageId: String,
    onBack: () -> Unit,
    onReply: (accountId: String, replyToMessageId: String, mode: String) -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val snackbarHostState = remember { SnackbarHostState() }
    val isDarkTheme = LocalIsDarkTheme.current

    LaunchedEffect(messageId) {
        viewModel.onIntent(ReaderIntent.LoadMessage(messageId))
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ReaderEffect.OpenExternalUrl -> launchExternalUrl(context, effect.url)
                is ReaderEffect.OpenAttachmentFile -> openAttachmentViaFileProvider(
                    context = context,
                    file = effect.file,
                    mimeType = effect.mimeType,
                )
                is ReaderEffect.ShowSnackbar -> {
                    Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
                }
                ReaderEffect.NavigateBack -> onBack()
            }
        }
    }

    Scaffold(
        containerColor = smailScaffoldContainerColor(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ReaderTopBar(
                isStarred = state.detail?.isFlagged == true,
                showStarAction = state.detail != null,
                showDarkCanvasToggle = isDarkTheme && state.detail?.body?.hasComplexInlineStyling == true,
                onBack = onBack,
                onOpenLabels = { viewModel.onIntent(ReaderIntent.OpenLabelPicker) },
                onToggleStar = {
                    if (state.detail?.isFlagged == true) {
                        SmailHaptics.subtleTick(view)
                    } else {
                        SmailHaptics.confirm(view)
                    }
                    viewModel.onIntent(ReaderIntent.ToggleStar)
                },
                onToggleDarkCanvas = { viewModel.onIntent(ReaderIntent.ToggleForceDarkCanvas) },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            ReaderContentBody(
                state = state,
                isDarkTheme = isDarkTheme,
                viewModel = viewModel,
            )

            state.detail?.let { detail ->
                ReaderFloatingToolbar(
                    onReply = { mode -> onReply(detail.accountId, detail.id, mode) },
                    onMoveToFolder = { viewModel.onIntent(ReaderIntent.OpenMoveFolderSheet) },
                    onDelete = {
                        SmailHaptics.confirm(view)
                        viewModel.onIntent(ReaderIntent.DeleteMessage)
                    },
                    onMarkUnread = { viewModel.onIntent(ReaderIntent.MarkUnreadAndExit) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp)
                        .preferredFrameRate(FrameRateCategory.High),
                )
            }
        }
    }

    ReaderDialogsHost(
        state = state,
        onIntent = viewModel::onIntent,
    )
}

@Composable
private fun ReaderDialogsHost(
    state: ReaderUiState,
    onIntent: (ReaderIntent) -> Unit,
) {
    if (state.showMoveFolderSheet) {
        MoveToFolderSheet(
            folders = state.folders,
            excludeFolderId = state.detail?.folderId,
            onSelectFolder = { folder -> onIntent(ReaderIntent.MoveToFolder(folder)) },
            onDismiss = { onIntent(ReaderIntent.DismissMoveFolderSheet) },
        )
    }

    if (state.showLabelPickerSheet) {
        val assignedIds = state.detail?.labels?.map { it.id }?.toSet().orEmpty()
        LabelPickerSheet(
            labels = state.labels,
            assignedLabelIds = assignedIds,
            onToggleLabel = { label, assigned ->
                onIntent(ReaderIntent.ToggleLabel(label.id, assigned))
            },
            onCreateLabelClick = { onIntent(ReaderIntent.OpenCreateLabelDialog) },
            onDismiss = { onIntent(ReaderIntent.DismissLabelPicker) },
        )
    }

    if (state.showCreateLabelDialog) {
        CreateOrEditLabelDialog(
            onSave = { name, colorArgb ->
                onIntent(ReaderIntent.CreateAndAssignLabel(name, colorArgb))
            },
            onDismiss = { onIntent(ReaderIntent.DismissCreateLabelDialog) },
        )
    }

    state.pendingLinkConfirmation?.let { suspiciousLink ->
        PhishingLinkConfirmationSheet(
            link = suspiciousLink,
            onDismiss = { onIntent(ReaderIntent.DismissLinkWarning) },
            onProceed = { onIntent(ReaderIntent.ConfirmOpenSuspiciousLink) },
        )
    }

    state.pendingDangerousAttachment?.let { (attachment, _) ->
        DangerousAttachmentDialog(
            filename = attachment.filename,
            mimeType = attachment.mimeType,
            onDismiss = { onIntent(ReaderIntent.DismissDangerousAttachment) },
            onConfirm = { onIntent(ReaderIntent.ConfirmOpenDangerousAttachment) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderTopBar(
    isStarred: Boolean,
    showStarAction: Boolean,
    showDarkCanvasToggle: Boolean,
    onBack: () -> Unit,
    onOpenLabels: () -> Unit,
    onToggleStar: () -> Unit,
    onToggleDarkCanvas: () -> Unit,
) {
    TopAppBar(
        title = {},
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        ),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
        },
        actions = {
            if (showStarAction) {
                IconButton(onClick = onOpenLabels) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Label,
                        contentDescription = "Manage labels",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (isStarred) "Remove star" else "Star message",
                        tint = if (isStarred) Color(0xFFF5A623) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (showDarkCanvasToggle) {
                IconButton(onClick = onToggleDarkCanvas) {
                    Icon(
                        imageVector = Icons.Outlined.Contrast,
                        contentDescription = "Toggle dark canvas",
                    )
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReaderContentBody(
    state: ReaderUiState,
    isDarkTheme: Boolean,
    viewModel: ReaderViewModel,
) {
    val detail = state.detail ?: return
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 112.dp),
    ) {
        Text(
            text = detail.subject.ifBlank { "(No subject)" },
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (detail.labels.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LabelPillRow(
                labels = detail.labels,
                maxVisible = 6,
                onClick = { viewModel.onIntent(ReaderIntent.OpenLabelPicker) },
            )
        }
        Spacer(modifier = Modifier.height(14.dp))

        if (state.threadMessages.size > 1) {
            ThreadHistoryStrip(
                messages = state.threadMessages,
                activeMessageId = detail.id,
                onSelectMessage = { id -> viewModel.onIntent(ReaderIntent.LoadMessage(id)) },
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        SenderHeaderCard(
            detail = detail,
            isDarkTheme = isDarkTheme,
            expanded = state.showRecipientsExpanded,
            onToggleExpanded = { viewModel.onIntent(ReaderIntent.ToggleRecipients) },
        )

        if (state.isLoadingBody) {
            Spacer(modifier = Modifier.height(16.dp))
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        val body = detail.body
        val showPrivacyBanner = body != null && shouldShowPrivacyBanner(body, state.allowRemoteImages)
        if (showPrivacyBanner) {
            Spacer(modifier = Modifier.height(12.dp))
            RemoteImagePrivacyBanner(
                hasLoadableHttpsImages = body.hasRemoteImages && !state.allowRemoteImages,
                hasBlockedHttpImages = body.hasBlockedHttpImages,
                onLoadImages = { viewModel.onIntent(ReaderIntent.LoadRemoteImages) },
            )
        }

        if (detail.attachments.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            AttachmentsStrip(
                attachments = detail.attachments,
                downloadingId = state.downloadingAttachmentId,
                onAttachmentClick = { att -> viewModel.onIntent(ReaderIntent.AttachmentTapped(att)) },
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        MessageBodyDisplay(
            body = body,
            state = state,
            isDarkTheme = isDarkTheme,
            viewModel = viewModel,
        )
    }
}

private fun shouldShowPrivacyBanner(
    body: dev.fraggelabs.smail.domain.model.MessageBodyContent,
    allowRemoteImages: Boolean,
): Boolean = (body.hasRemoteImages && !allowRemoteImages) || body.hasBlockedHttpImages

@Composable
private fun MessageBodyDisplay(
    body: dev.fraggelabs.smail.domain.model.MessageBodyContent?,
    state: ReaderUiState,
    isDarkTheme: Boolean,
    viewModel: ReaderViewModel,
) {
    when {
        body != null && !body.sanitizedHtml.isNullOrBlank() -> {
            HardenedMailWebView(
                body = body,
                allowRemoteImages = state.allowRemoteImages,
                isDarkTheme = isDarkTheme,
                forceDarkCanvas = state.forceDarkCanvas,
                resolveInlineCidFile = viewModel::resolveInlineCidFile,
                remoteImageFetcher = viewModel.remoteImageFetcher,
                onLinkTapped = { link -> viewModel.onIntent(ReaderIntent.LinkTapped(link)) },
            )
        }
        body != null && !body.plainText.isNullOrBlank() -> {
            val hasGradientBackdrop = LocalThemeBackdropBrush.current != null
            if (hasGradientBackdrop) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = body.plainText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                SelectionContainer {
                    Text(
                        text = body.plainText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        !state.isLoadingBody -> {
            Text(
                text = state.errorMessage ?: "Empty message.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SenderHeaderCard(
    detail: MessageDetail,
    isDarkTheme: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded),
            ) {
                SenderMonogramAvatar(
                    displayLabel = detail.from.label,
                    seedKey = detail.from.address,
                    isDarkTheme = isDarkTheme,
                    size = 42.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detail.from.label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Always display the full sender address to prevent display-name spoofing.
                    Text(
                        text = detail.from.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = RelativeTimeFormatter.format(detail.receivedAtEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = "Details",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))
                    if (detail.to.isNotEmpty()) {
                        Text(
                            text = "To: ${detail.to.joinToString(", ") { it.address }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (detail.cc.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Cc: ${detail.cc.joinToString(", ") { it.address }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreadHistoryStrip(
    messages: List<MessageSummary>,
    activeMessageId: String,
    onSelectMessage: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        messages.forEachIndexed { idx, msg ->
            val selected = msg.id == activeMessageId
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier.clickable { onSelectMessage(msg.id) },
            ) {
                Text(
                    text = "${idx + 1}. ${msg.from.label.take(18)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun RemoteImagePrivacyBanner(
    hasLoadableHttpsImages: Boolean,
    hasBlockedHttpImages: Boolean,
    onLoadImages: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.HideImage,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = when {
                    hasLoadableHttpsImages && hasBlockedHttpImages ->
                        "Remote images hidden for privacy. Cleartext HTTP images remain blocked."
                    hasLoadableHttpsImages -> "Remote images hidden to block tracking pixels."
                    else -> "Unencrypted HTTP images were blocked."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            if (hasLoadableHttpsImages) {
                Spacer(modifier = Modifier.width(8.dp))
                FilledTonalButton(onClick = onLoadImages) {
                    Text("Load")
                }
            }
        }
    }
}

@Composable
private fun AttachmentsStrip(
    attachments: List<AttachmentItem>,
    downloadingId: String?,
    onAttachmentClick: (AttachmentItem) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attachments.forEach { attachment ->
            val label = if (downloadingId == attachment.id) {
                "Downloading ${attachment.filename}..."
            } else {
                "${attachment.filename} (${formatSize(attachment.sizeBytes)})"
            }
            AssistChip(
                onClick = { onAttachmentClick(attachment) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.AttachFile,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReaderFloatingToolbar(
    onReply: (mode: String) -> Unit,
    onMoveToFolder: () -> Unit,
    onDelete: () -> Unit,
    onMarkUnread: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var replyMenuExpanded by remember { mutableStateOf(false) }

    HorizontalFloatingToolbar(
        expanded = true,
        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
        modifier = modifier,
    ) {
        Box {
            SplitButtonLayout(
                leadingButton = {
                    SplitButtonDefaults.LeadingButton(onClick = { onReply("REPLY") }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Reply,
                            contentDescription = "Reply",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reply")
                    }
                },
                trailingButton = {
                    SplitButtonDefaults.TrailingButton(
                        checked = replyMenuExpanded,
                        onCheckedChange = { replyMenuExpanded = it },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = "More reply options",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )
            DropdownMenu(
                expanded = replyMenuExpanded,
                onDismissRequest = { replyMenuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("Reply all") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ReplyAll, contentDescription = null) },
                    onClick = {
                        replyMenuExpanded = false
                        onReply("REPLY_ALL")
                    },
                )
                DropdownMenuItem(
                    text = { Text("Forward") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Forward, contentDescription = null) },
                    onClick = {
                        replyMenuExpanded = false
                        onReply("FORWARD")
                    },
                )
            }
        }

        Spacer(modifier = Modifier.width(4.dp))
        IconButton(onClick = onMoveToFolder) {
            Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = "Move to folder")
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.Delete, contentDescription = "Delete")
        }
        IconButton(onClick = onMarkUnread) {
            Icon(Icons.Outlined.MarkEmailUnread, contentDescription = "Mark unread")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhishingLinkConfirmationSheet(
    link: SanitizedLink,
    onDismiss: () -> Unit,
    onProceed: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Check this link carefully",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))

            link.riskReasons.forEach { reason ->
                Text(
                    text = "• ${riskDescription(reason)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    if (link.visibleText.isNotBlank()) {
                        Text(
                            text = "Displayed text",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(text = link.visibleText, style = MaterialTheme.typography.bodyMedium)
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    Text(
                        text = "Actual destination",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = link.originalHref,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onProceed,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Open anyway")
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DangerousAttachmentDialog(
    filename: String,
    mimeType: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val declaredType = mimeType.ifBlank { "unknown" }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null) },
        title = { Text("Potentially unsafe file") },
        text = {
            Text(
                "\"$filename\" (declared type: $declaredType) has an executable, active-web, " +
                    "or mismatched file type. Only open it if you fully trust the sender.",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Open anyway") }
        },
        dismissButton = {
            Button(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun riskDescription(reason: LinkRiskReason): String = when (reason) {
    LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH ->
        "The link text looks like a different website than the actual destination."
    LinkRiskReason.PUNYCODE_OR_IDN_HOMOGRAPH ->
        "The destination uses internationalized / Punycode characters that can mimic another domain."
    LinkRiskReason.USERINFO_SPOOFING ->
        "The URL contains an '@' username trick often used to disguise the real host."
    LinkRiskReason.PLAINTEXT_HTTP ->
        "This link uses unencrypted HTTP instead of HTTPS."
    LinkRiskReason.UNSAFE_SCHEME ->
        "This link uses a potentially unsafe URL scheme."
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024L -> "${bytes / 1_024L} KB"
    else -> "$bytes B"
}

private fun launchExternalUrl(context: android.content.Context, url: String) {
    if (!LinkSafetyAnalyzer.isAllowedScheme(url)) return
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

private fun openAttachmentViaFileProvider(
    context: android.content.Context,
    file: File,
    mimeType: String,
) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, file.name))
    }
}
