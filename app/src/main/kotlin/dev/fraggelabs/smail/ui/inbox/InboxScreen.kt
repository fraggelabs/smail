package dev.fraggelabs.smail.ui.inbox

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fraggelabs.smail.R
import dev.fraggelabs.smail.domain.model.MailFolder
import dev.fraggelabs.smail.domain.model.MailFolderRole
import dev.fraggelabs.smail.domain.model.MailLabel
import dev.fraggelabs.smail.domain.model.MessageSummary
import dev.fraggelabs.smail.ui.components.CreateOrEditLabelDialog
import dev.fraggelabs.smail.ui.components.EmptyStateView
import dev.fraggelabs.smail.ui.components.HardenedWebViewPool
import dev.fraggelabs.smail.ui.components.LabelPickerSheet
import dev.fraggelabs.smail.ui.components.LabelPillRow
import dev.fraggelabs.smail.ui.components.MoveToFolderSheet
import dev.fraggelabs.smail.ui.components.RelativeTimeFormatter
import dev.fraggelabs.smail.ui.components.SenderMonogramAvatar
import dev.fraggelabs.smail.ui.components.SmailHaptics
import dev.fraggelabs.smail.ui.components.folderIconForRole
import dev.fraggelabs.smail.ui.theme.LocalIsDarkTheme
import dev.fraggelabs.smail.ui.theme.smailScaffoldContainerColor
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    onOpenMessage: (String) -> Unit,
    onComposeNew: (accountId: String) -> Unit,
    onOpenSettings: () -> Unit,
    onRootBackPress: () -> Unit = {},
    viewModel: InboxViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var overlays by remember { mutableStateOf(InboxOverlayState()) }

    InboxBackHandler(
        drawerState = drawerState,
        isSearchActive = state.isSearchActive,
        onCloseDrawer = { scope.launch { drawerState.close() } },
        onCloseSearch = { viewModel.onIntent(InboxIntent.SetSearchActive(false)) },
        onRootBackPress = onRootBackPress,
    )

    InboxEffectsCollector(
        viewModel = viewModel,
        snackbarHostState = snackbarHostState,
        onPrewarm = { HardenedWebViewPool.prewarm(context) },
        onUndoHaptic = { SmailHaptics.subtleTick(view) },
    )

    val closeDrawer: () -> Unit = { scope.launch { drawerState.close() } }
    ModalNavigationDrawer(
        drawerState = drawerState,
        // Disable drag interception while sliding open so rapid taps on folders always register.
        gesturesEnabled = !drawerState.isAnimationRunning,
        drawerContent = {
            FolderDrawerContent(
                drawerState = drawerState,
                state = state,
                onSelectAccount = { id -> viewModel.onIntent(InboxIntent.SelectAccount(id)) },
                onSelectFolder = { id -> viewModel.onIntent(InboxIntent.SelectFolder(id)); closeDrawer() },
                onSelectStarred = { viewModel.onIntent(InboxIntent.SelectStarred); closeDrawer() },
                onSelectLabel = { id -> viewModel.onIntent(InboxIntent.SelectLabel(id)); closeDrawer() },
                onCreateFolderClick = { overlays = overlays.copy(showCreateFolder = true) },
                onEditFolder = { folder ->
                    SmailHaptics.longPress(view)
                    overlays = overlays.copy(editingFolder = folder)
                },
                onCreateLabelClick = { overlays = overlays.copy(showCreateLabel = true) },
                onEditLabel = { label ->
                    SmailHaptics.longPress(view)
                    overlays = overlays.copy(editingLabel = label)
                },
                onOpenSettings = { closeDrawer(); onOpenSettings() },
            )
        },
    ) {
        InboxMainScaffold(
            state = state,
            listState = listState,
            snackbarHostState = snackbarHostState,
            onMenuClick = { scope.launch { drawerState.open() } },
            onComposeNew = onComposeNew,
            onOpenMessage = onOpenMessage,
            onLongPressMessage = {
                SmailHaptics.longPress(view)
                overlays = overlays.copy(actionSheetMessage = it)
            },
            onSwipeMoveMessage = { overlays = overlays.copy(moveSheetMessage = it) },
            onEmptyTrashClick = { overlays = overlays.copy(showEmptyTrash = true) },
            onIntent = viewModel::onIntent,
        )
    }

    InboxModalsHost(
        state = state,
        overlays = overlays,
        onUpdateOverlays = { overlays = it },
        onConfirmEmptyTrash = {
            SmailHaptics.confirm(view)
            overlays = overlays.copy(showEmptyTrash = false)
            viewModel.onIntent(InboxIntent.EmptyTrash)
        },
        onIntent = viewModel::onIntent,
    )
}

private data class InboxOverlayState(
    val showCreateFolder: Boolean = false,
    val editingFolder: MailFolder? = null,
    val deletingFolder: MailFolder? = null,
    val showEmptyTrash: Boolean = false,
    val actionSheetMessage: MessageSummary? = null,
    val moveSheetMessage: MessageSummary? = null,
    val labelSheetMessageId: String? = null,
    val showCreateLabel: Boolean = false,
    val editingLabel: MailLabel? = null,
)

@Composable
private fun InboxEffectsCollector(
    viewModel: InboxViewModel,
    snackbarHostState: SnackbarHostState,
    onPrewarm: () -> Unit,
    onUndoHaptic: () -> Unit,
) {
    LaunchedEffect(Unit) {
        onPrewarm()
        var activeSnackbarJob: Job? = null
        viewModel.effects.collect { effect ->
            when (effect) {
                is InboxEffect.ShowSnackbar -> {
                    activeSnackbarJob?.cancel()
                    snackbarHostState.currentSnackbarData?.dismiss()
                    activeSnackbarJob = launch {
                        snackbarHostState.showSnackbar(effect.message)
                    }
                }
                is InboxEffect.ShowUndoTrash -> {
                    activeSnackbarJob?.cancel()
                    snackbarHostState.currentSnackbarData?.dismiss()
                    activeSnackbarJob = launch {
                        val result = snackbarHostState.showSnackbar(
                            message = effect.message,
                            actionLabel = "Undo",
                            withDismissAction = false,
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            onUndoHaptic()
                            viewModel.onIntent(InboxIntent.UndoTrash(effect.messageId))
                        } else {
                            viewModel.onIntent(InboxIntent.CommitTrash(effect.messageId))
                        }
                    }
                }
                InboxEffect.DismissSnackbar -> {
                    activeSnackbarJob?.cancel()
                    snackbarHostState.currentSnackbarData?.dismiss()
                }
            }
        }
    }
}

@Composable
private fun InboxMainScaffold(
    state: InboxUiState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    snackbarHostState: SnackbarHostState,
    onMenuClick: () -> Unit,
    onComposeNew: (accountId: String) -> Unit,
    onOpenMessage: (String) -> Unit,
    onLongPressMessage: (MessageSummary) -> Unit,
    onSwipeMoveMessage: (MessageSummary) -> Unit,
    onEmptyTrashClick: () -> Unit,
    onIntent: (InboxIntent) -> Unit,
) {
    val isFabExpanded by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 60 }
    }
    Scaffold(
        containerColor = smailScaffoldContainerColor(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            InboxSearchTopBar(
                folderTitle = state.headerTitle,
                isSearchActive = state.isSearchActive,
                query = state.searchQuery,
                onMenuClick = onMenuClick,
                onSearchActivate = { onIntent(InboxIntent.SetSearchActive(true)) },
                onSearchClose = { onIntent(InboxIntent.SetSearchActive(false)) },
                onQueryChange = { onIntent(InboxIntent.UpdateSearchQuery(it)) },
            )
        },
        floatingActionButton = {
            InboxComposeFab(
                accountId = state.activeAccount?.id,
                expanded = isFabExpanded && !state.isSearchActive,
                onComposeNew = onComposeNew,
            )
        },
    ) { innerPadding ->
        InboxBodyContent(
            state = state,
            listState = listState,
            onIntent = onIntent,
            onOpenMessage = onOpenMessage,
            onLongPressMessage = onLongPressMessage,
            onSwipeMoveMessage = onSwipeMoveMessage,
            onEmptyTrashClick = onEmptyTrashClick,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        )
    }
}

@Composable
private fun InboxModalsHost(
    state: InboxUiState,
    overlays: InboxOverlayState,
    onUpdateOverlays: (InboxOverlayState) -> Unit,
    onConfirmEmptyTrash: () -> Unit,
    onIntent: (InboxIntent) -> Unit,
) {
    InboxFolderModalsHost(
        state = state,
        overlays = overlays,
        onUpdateOverlays = onUpdateOverlays,
        onConfirmEmptyTrash = onConfirmEmptyTrash,
        onIntent = onIntent,
    )

    overlays.actionSheetMessage?.let { msg ->
        MessageQuickActionsSheet(
            message = msg,
            onMoveToFolder = {
                onUpdateOverlays(overlays.copy(actionSheetMessage = null, moveSheetMessage = msg))
            },
            onEditLabels = {
                onUpdateOverlays(overlays.copy(actionSheetMessage = null, labelSheetMessageId = msg.id))
            },
            onToggleStar = {
                onUpdateOverlays(overlays.copy(actionSheetMessage = null))
                onIntent(InboxIntent.ToggleStar(msg))
            },
            onToggleRead = {
                onUpdateOverlays(overlays.copy(actionSheetMessage = null))
                onIntent(InboxIntent.ToggleRead(msg))
            },
            onDelete = {
                onUpdateOverlays(overlays.copy(actionSheetMessage = null))
                onIntent(InboxIntent.DeleteMessage(msg))
            },
            onDismiss = { onUpdateOverlays(overlays.copy(actionSheetMessage = null)) },
        )
    }

    overlays.moveSheetMessage?.let { msg ->
        MoveToFolderSheet(
            folders = state.folders,
            excludeFolderId = msg.folderId,
            onSelectFolder = { folder ->
                onUpdateOverlays(overlays.copy(moveSheetMessage = null))
                onIntent(InboxIntent.MoveMessage(msg, folder))
            },
            onDismiss = { onUpdateOverlays(overlays.copy(moveSheetMessage = null)) },
        )
    }

    InboxLabelModalsHost(
        state = state,
        overlays = overlays,
        onUpdateOverlays = onUpdateOverlays,
        onIntent = onIntent,
    )

    if (state.showReauthPrompt) {
        KeystoreRecoverySheet(
            accountEmail = state.activeAccount?.emailAddress.orEmpty(),
            password = state.reauthPasswordInput,
            isLoading = state.isRecoveringVault,
            errorMessage = state.reauthError,
            onPasswordChange = { onIntent(InboxIntent.UpdateReauthPassword(it)) },
            onSubmit = { onIntent(InboxIntent.SubmitReauth) },
        )
    }
}

@Composable
private fun InboxFolderModalsHost(
    state: InboxUiState,
    overlays: InboxOverlayState,
    onUpdateOverlays: (InboxOverlayState) -> Unit,
    onConfirmEmptyTrash: () -> Unit,
    onIntent: (InboxIntent) -> Unit,
) {
    val view = LocalView.current
    if (overlays.showCreateFolder) {
        CreateFolderDialog(
            isCreating = state.isCreatingFolder,
            onCreate = { name ->
                onUpdateOverlays(overlays.copy(showCreateFolder = false))
                onIntent(InboxIntent.CreateFolder(name))
            },
            onDismiss = { onUpdateOverlays(overlays.copy(showCreateFolder = false)) },
        )
    }

    overlays.editingFolder?.let { folder ->
        EditFolderDialog(
            folder = folder,
            isUpdating = state.isUpdatingFolder,
            onRename = { newName ->
                onUpdateOverlays(overlays.copy(editingFolder = null))
                onIntent(InboxIntent.RenameFolder(folder.id, newName))
            },
            onRequestDelete = {
                onUpdateOverlays(overlays.copy(editingFolder = null, deletingFolder = folder))
            },
            onDismiss = { onUpdateOverlays(overlays.copy(editingFolder = null)) },
        )
    }

    overlays.deletingFolder?.let { folder ->
        DeleteFolderConfirmDialog(
            folderName = folder.displayName,
            isDeleting = state.isUpdatingFolder,
            onConfirm = {
                SmailHaptics.confirm(view)
                onUpdateOverlays(overlays.copy(deletingFolder = null))
                onIntent(InboxIntent.DeleteFolder(folder.id))
            },
            onDismiss = { onUpdateOverlays(overlays.copy(deletingFolder = null)) },
        )
    }

    if (overlays.showEmptyTrash) {
        EmptyTrashConfirmDialog(
            messageCount = state.messages.size,
            isEmptying = state.isEmptyingTrash,
            onConfirm = onConfirmEmptyTrash,
            onDismiss = { onUpdateOverlays(overlays.copy(showEmptyTrash = false)) },
        )
    }
}

@Composable
private fun InboxLabelModalsHost(
    state: InboxUiState,
    overlays: InboxOverlayState,
    onUpdateOverlays: (InboxOverlayState) -> Unit,
    onIntent: (InboxIntent) -> Unit,
) {
    overlays.labelSheetMessageId?.let { msgId ->
        val liveMessage = state.messages.firstOrNull { it.id == msgId }
            ?: state.searchResults.firstOrNull { it.id == msgId }
        val assignedIds = liveMessage?.labels?.map { it.id }?.toSet().orEmpty()
        LabelPickerSheet(
            labels = state.labels,
            assignedLabelIds = assignedIds,
            onToggleLabel = { label, assigned ->
                onIntent(InboxIntent.ToggleMessageLabel(msgId, label.id, assigned))
            },
            onCreateLabelClick = {
                onUpdateOverlays(overlays.copy(labelSheetMessageId = null, showCreateLabel = true))
            },
            onDismiss = { onUpdateOverlays(overlays.copy(labelSheetMessageId = null)) },
        )
    }

    if (overlays.showCreateLabel) {
        CreateOrEditLabelDialog(
            onSave = { name, colorArgb ->
                onUpdateOverlays(overlays.copy(showCreateLabel = false))
                onIntent(InboxIntent.CreateLabel(name, colorArgb))
            },
            onDismiss = { onUpdateOverlays(overlays.copy(showCreateLabel = false)) },
        )
    }

    overlays.editingLabel?.let { label ->
        CreateOrEditLabelDialog(
            initialLabel = label,
            onSave = { name, colorArgb ->
                onUpdateOverlays(overlays.copy(editingLabel = null))
                onIntent(InboxIntent.UpdateLabel(label.id, name, colorArgb))
            },
            onDelete = {
                onUpdateOverlays(overlays.copy(editingLabel = null))
                onIntent(InboxIntent.DeleteLabel(label.id))
            },
            onDismiss = { onUpdateOverlays(overlays.copy(editingLabel = null)) },
        )
    }
}

@Composable
private fun InboxComposeFab(
    accountId: String?,
    expanded: Boolean,
    onComposeNew: (accountId: String) -> Unit,
) {
    if (accountId == null) return
    ExtendedFloatingActionButton(
        onClick = { onComposeNew(accountId) },
        expanded = expanded,
        icon = { Icon(Icons.Outlined.Edit, contentDescription = "Compose") },
        text = { Text("Compose") },
    )
}

@Composable
private fun InboxBackHandler(
    drawerState: DrawerState,
    isSearchActive: Boolean,
    onCloseDrawer: () -> Unit,
    onCloseSearch: () -> Unit,
    onRootBackPress: () -> Unit,
) {
    BackHandler(enabled = true) {
        when {
            drawerState.isOpen || drawerState.targetValue == DrawerValue.Open -> onCloseDrawer()
            isSearchActive -> onCloseSearch()
            else -> onRootBackPress()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxBodyContent(
    state: InboxUiState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onIntent: (InboxIntent) -> Unit,
    onOpenMessage: (String) -> Unit,
    onLongPressMessage: (MessageSummary) -> Unit,
    onSwipeMoveMessage: (MessageSummary) -> Unit,
    onEmptyTrashClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val isFilteringSearch = state.isSearchActive && state.searchQuery.isNotBlank()
    val displayedMessages = if (isFilteringSearch) state.searchResults else state.messages
    val showEmptyTrashBanner = state.activeFolder?.role == MailFolderRole.TRASH &&
        !state.isViewingStarred &&
        state.activeLabel == null &&
        !isFilteringSearch &&
        displayedMessages.isNotEmpty()

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = {
            SmailHaptics.refreshStart(view)
            onIntent(InboxIntent.Refresh)
        },
        modifier = modifier,
    ) {
        if (displayedMessages.isEmpty()) {
            InboxEmptyState(
                isFilteringSearch = isFilteringSearch,
                isViewingStarred = state.isViewingStarred,
                activeLabel = state.activeLabel,
                activeFolderRole = state.activeFolder?.role,
                folderName = state.activeFolder?.displayName ?: "Inbox",
            )
        } else {
            val isDarkTheme = LocalIsDarkTheme.current
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .preferredFrameRate(FrameRateCategory.High),
            ) {
                if (showEmptyTrashBanner) {
                    item(key = "empty_trash_banner") {
                        EmptyTrashBanner(
                            isEmptying = state.isEmptyingTrash,
                            onEmptyTrashClick = onEmptyTrashClick,
                        )
                    }
                }
                items(displayedMessages, key = { it.id }) { message ->
                    SwipeableMessageRow(
                        message = message,
                        isDarkTheme = isDarkTheme,
                        onClick = { onOpenMessage(message.id) },
                        onLongClick = { onLongPressMessage(message) },
                        onMoveToFolder = { onSwipeMoveMessage(message) },
                        onToggleStar = {
                            if (message.isFlagged) {
                                SmailHaptics.subtleTick(view)
                            } else {
                                SmailHaptics.confirm(view)
                            }
                            onIntent(InboxIntent.ToggleStar(message))
                        },
                        onDelete = { onIntent(InboxIntent.DeleteMessage(message)) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyTrashBanner(
    isEmptying: Boolean,
    onEmptyTrashClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteSweep,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Deleted messages",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(
                onClick = onEmptyTrashClick,
                enabled = !isEmptying,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(if (isEmptying) "Emptying..." else "Empty Trash")
            }
        }
    }
}

private data class EmptyStateSpec(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val subtitle: String,
)

private fun resolveEmptyStateSpec(
    isFilteringSearch: Boolean,
    isViewingStarred: Boolean,
    activeLabel: MailLabel?,
    activeFolderRole: MailFolderRole?,
    folderName: String,
): EmptyStateSpec = when {
    isFilteringSearch -> EmptyStateSpec(
        icon = Icons.Outlined.Search,
        title = "No matching messages",
        subtitle = "Offline search checks subjects, senders, recipients, and downloaded message bodies.",
    )
    activeLabel != null -> EmptyStateSpec(
        icon = Icons.AutoMirrored.Outlined.Label,
        title = "No messages with \"${activeLabel.displayName}\"",
        subtitle = "Assign this label from the message reader or by long-pressing any email.",
    )
    isViewingStarred -> EmptyStateSpec(
        icon = Icons.Outlined.StarBorder,
        title = "No starred messages",
        subtitle = "Tap the star on any important email to keep it handy here.",
    )
    activeFolderRole == MailFolderRole.TRASH -> EmptyStateSpec(
        icon = Icons.Outlined.Delete,
        title = "Trash is empty",
        subtitle = "Pull down to refresh.",
    )
    else -> EmptyStateSpec(
        icon = Icons.Outlined.Inbox,
        title = "All caught up",
        subtitle = "Pull down to check for new mail in $folderName.",
    )
}

@Composable
private fun InboxEmptyState(
    isFilteringSearch: Boolean,
    isViewingStarred: Boolean,
    activeLabel: MailLabel?,
    activeFolderRole: MailFolderRole?,
    folderName: String,
) {
    val spec = resolveEmptyStateSpec(
        isFilteringSearch = isFilteringSearch,
        isViewingStarred = isViewingStarred,
        activeLabel = activeLabel,
        activeFolderRole = activeFolderRole,
        folderName = folderName,
    )
    EmptyStateView(
        icon = spec.icon,
        title = spec.title,
        subtitle = spec.subtitle,
    )
}

@Composable
private fun InboxSearchTopBar(
    folderTitle: String,
    isSearchActive: Boolean,
    query: String,
    onMenuClick: () -> Unit,
    onSearchActivate: () -> Unit,
    onSearchClose: () -> Unit,
    onQueryChange: (String) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 6.dp),
        ) {
            IconButton(onClick = if (isSearchActive) onSearchClose else onMenuClick) {
                Icon(
                    imageVector = if (isSearchActive) Icons.Outlined.Close else Icons.Outlined.Menu,
                    contentDescription = if (isSearchActive) "Close search" else "Open folders",
                )
            }

            if (isSearchActive) {
                val focusRequester = remember { FocusRequester() }
                val keyboardController = LocalSoftwareKeyboardController.current
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                    keyboardController?.show()
                }
                TextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Search offline mail...") },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onSearchActivate)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = folderTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Search mail",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeableMessageRow(
    message: MessageSummary,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoveToFolder: () -> Unit,
    onToggleStar: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var cardWidthPx by remember { mutableIntStateOf(0) }
    var peakDragPx by remember { mutableFloatStateOf(0f) }

    // High 42% positional threshold prevents accidental swipes while scrolling vertically.
    val dismissState = rememberSwipeToDismissBoxState(
        positionalThreshold = { totalDistance -> totalDistance * SWIPE_THRESHOLD_FRACTION },
    )

    val currentOffsetPx = runCatching { abs(dismissState.requireOffset()) }.getOrDefault(0f)
    if (currentOffsetPx > peakDragPx) {
        peakDragPx = currentOffsetPx
    } else if (dismissState.dismissDirection == SwipeToDismissBoxValue.Settled && currentOffsetPx == 0f) {
        peakDragPx = 0f
    }

    val isArmed = dismissState.targetValue != SwipeToDismissBoxValue.Settled
    var wasArmed by remember { mutableStateOf(false) }
    LaunchedEffect(isArmed) {
        if (isArmed && !wasArmed) {
            SmailHaptics.swipeThresholdActivate(view)
        } else if (!isArmed && wasArmed && dismissState.dismissDirection != SwipeToDismissBoxValue.Settled) {
            SmailHaptics.swipeThresholdDeactivate(view)
        }
        wasArmed = isArmed
    }

    SwipeToDismissBox(
        state = dismissState,
        onDismiss = { direction ->
            val minCommitPx = cardWidthPx * SWIPE_MIN_COMMIT_FRACTION
            val committed = cardWidthPx == 0 || peakDragPx >= minCommitPx
            peakDragPx = 0f
            scope.launch { dismissState.reset() }
            if (committed) {
                when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> onMoveToFolder()
                    SwipeToDismissBoxValue.EndToStart -> onDelete()
                    SwipeToDismissBoxValue.Settled -> Unit
                }
            }
        },
        modifier = modifier
            .onSizeChanged { cardWidthPx = it.width }
            .clip(RoundedCornerShape(18.dp)),
        backgroundContent = {
            SwipeRowBackground(
                direction = dismissState.dismissDirection,
                isArmed = isArmed,
            )
        },
        content = {
            MessageRowContent(
                message = message,
                isDarkTheme = isDarkTheme,
                onClick = onClick,
                onLongClick = onLongClick,
                onToggleStar = onToggleStar,
            )
        },
    )
}

@Composable
private fun SwipeRowBackground(
    direction: SwipeToDismissBoxValue,
    isArmed: Boolean,
) {
    val bgColor by animateColorAsState(
        targetValue = when (direction) {
            SwipeToDismissBoxValue.StartToEnd -> if (isArmed) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
            SwipeToDismissBoxValue.EndToStart -> if (isArmed) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.errorContainer
            }
            SwipeToDismissBoxValue.Settled -> Color.Transparent
        },
        label = "swipe_bg",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (isArmed) 1.2f else 0.92f,
        label = "swipe_icon_scale",
    )
    val alignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
        Alignment.CenterStart
    } else {
        Alignment.CenterEnd
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind { drawRect(bgColor) }
            .padding(horizontal = 24.dp),
        contentAlignment = alignment,
    ) {
        if (direction == SwipeToDismissBoxValue.StartToEnd) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                contentDescription = "Move to folder",
                tint = if (isArmed) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
            )
        } else if (direction == SwipeToDismissBoxValue.EndToStart) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "Delete",
                tint = if (isArmed) {
                    MaterialTheme.colorScheme.onError
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
                modifier = Modifier.graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
            )
        }
    }
}

private const val SWIPE_THRESHOLD_FRACTION = 0.42f
private const val SWIPE_MIN_COMMIT_FRACTION = 0.34f

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRowContent(
    message: MessageSummary,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleStar: () -> Unit,
) {
    val isUnread = !message.isRead
    val cardColor = when {
        isUnread && isDarkTheme -> MaterialTheme.colorScheme.surfaceContainerHigh
        isUnread -> MaterialTheme.colorScheme.surfaceContainerLowest
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (isUnread) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cardColor,
        border = BorderStroke(if (isUnread) 1.25.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            SenderMonogramAvatar(
                displayLabel = message.from.label,
                seedKey = message.from.address,
                isDarkTheme = isDarkTheme,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                MessageSenderHeader(message = message, isUnread = isUnread)
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = message.subject.ifBlank { "(No subject)" },
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (message.hasAttachments) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Outlined.AttachFile,
                                    contentDescription = "Has attachments",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (message.snippet.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = message.snippet,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (message.labels.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LabelPillRow(labels = message.labels, maxVisible = 3)
                        }
                    }
                    StarToggleButton(
                        isStarred = message.isFlagged,
                        onClick = onToggleStar,
                    )
                }
            }
        }
    }
}

@Composable
private fun StarToggleButton(
    isStarred: Boolean,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp),
    ) {
        Icon(
            imageVector = if (isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
            contentDescription = if (isStarred) "Remove star" else "Star message",
            tint = if (isStarred) {
                Color(0xFFF5A623)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            },
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun MessageSenderHeader(message: MessageSummary, isUnread: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 8.dp),
    ) {
        if (isUnread) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = message.from.label,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = if (isUnread) FontWeight.Bold else FontWeight.Medium,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        val formattedTime = remember(message.receivedAtEpochMs) {
            RelativeTimeFormatter.format(message.receivedAtEpochMs)
        }
        Text(
            text = formattedTime,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (isUnread) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun FolderDrawerContent(
    drawerState: DrawerState,
    state: InboxUiState,
    onSelectAccount: (String) -> Unit,
    onSelectFolder: (String) -> Unit,
    onSelectStarred: () -> Unit,
    onSelectLabel: (String) -> Unit,
    onCreateFolderClick: () -> Unit,
    onEditFolder: (MailFolder) -> Unit,
    onCreateLabelClick: () -> Unit,
    onEditLabel: (MailLabel) -> Unit,
    onOpenSettings: () -> Unit,
) {
    ModalDrawerSheet(
        drawerState = drawerState,
        modifier = Modifier.width(304.dp),
    ) {
        FolderDrawerHeader(
            state = state,
            onSelectAccount = onSelectAccount,
        )

        HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))

        val inboxFolder = remember(state.folders) {
            state.folders.firstOrNull { it.role == MailFolderRole.INBOX }
        }
        val otherStandardFolders = remember(state.folders) {
            state.folders.filter { it.role != MailFolderRole.INBOX && it.role != MailFolderRole.CUSTOM }
        }
        val customFolders = remember(state.folders) {
            state.folders.filter { it.role == MailFolderRole.CUSTOM }
        }
        val isViewingFolder = !state.isViewingStarred && state.activeLabel == null

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            inboxFolder?.let { inbox ->
                FolderDrawerItem(
                    folder = inbox,
                    selected = isViewingFolder && inbox.id == state.activeFolder?.id,
                    onClick = { onSelectFolder(inbox.id) },
                )
            }

            StarredDrawerItem(
                selected = state.isViewingStarred && state.activeLabel == null,
                starredCount = state.starredCount,
                onClick = onSelectStarred,
            )

            otherStandardFolders.forEach { folder ->
                FolderDrawerItem(
                    folder = folder,
                    selected = isViewingFolder && folder.id == state.activeFolder?.id,
                    onClick = { onSelectFolder(folder.id) },
                )
            }

            DrawerCustomFoldersSection(
                customFolders = customFolders,
                activeFolderId = if (isViewingFolder) state.activeFolder?.id else null,
                onSelectFolder = onSelectFolder,
                onCreateFolderClick = onCreateFolderClick,
                onEditFolder = onEditFolder,
            )

            DrawerLabelsSection(
                labels = state.labels,
                activeLabelId = state.activeLabel?.id,
                onSelectLabel = onSelectLabel,
                onCreateLabelClick = onCreateLabelClick,
                onEditLabel = onEditLabel,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
            NavigationDrawerItem(
                label = { Text("Settings") },
                selected = false,
                onClick = onOpenSettings,
                icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DrawerCustomFoldersSection(
    customFolders: List<MailFolder>,
    activeFolderId: String?,
    onSelectFolder: (String) -> Unit,
    onCreateFolderClick: () -> Unit,
    onEditFolder: (MailFolder) -> Unit,
) {
    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 12.dp),
    ) {
        Text(
            text = "Folders",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onCreateFolderClick) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("New")
        }
    }
    customFolders.forEach { folder ->
        CustomFolderDrawerItem(
            folder = folder,
            selected = folder.id == activeFolderId,
            onClick = { onSelectFolder(folder.id) },
            onLongClick = { onEditFolder(folder) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CustomFolderDrawerItem(
    folder: MailFolder,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        Color.Transparent
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = containerColor,
        modifier = Modifier
            .padding(NavigationDrawerItemDefaults.ItemPadding)
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(28.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 24.dp),
        ) {
            Icon(
                imageVector = folderIconForRole(folder.role),
                contentDescription = null,
                tint = contentColor,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = folder.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (folder.unreadCount > 0) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = folder.unreadCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@Composable
private fun DrawerLabelsSection(
    labels: List<MailLabel>,
    activeLabelId: String?,
    onSelectLabel: (String) -> Unit,
    onCreateLabelClick: () -> Unit,
    onEditLabel: (MailLabel) -> Unit,
) {
    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 12.dp),
    ) {
        Text(
            text = "Labels",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onCreateLabelClick) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("New")
        }
    }
    labels.forEach { label ->
        LabelDrawerItem(
            label = label,
            selected = label.id == activeLabelId,
            onClick = { onSelectLabel(label.id) },
            onLongClick = { onEditLabel(label) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LabelDrawerItem(
    label: MailLabel,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        Color.Transparent
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = containerColor,
        modifier = Modifier
            .padding(NavigationDrawerItemDefaults.ItemPadding)
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(28.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color(label.colorArgb)),
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (label.messageCount > 0) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = label.messageCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@Composable
private fun FolderDrawerHeader(
    state: InboxUiState,
    onSelectAccount: (String) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                ),
                modifier = Modifier.size(44.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.smail_logo),
                    contentDescription = "smail logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "smail",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                state.activeAccount?.let { active ->
                    Text(
                        text = active.emailAddress,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Minimalist single-account-first UI: account switcher ONLY appears if > 1 account exists.
        if (state.accounts.size > 1) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.accounts.forEach { account ->
                    FilterChip(
                        selected = account.id == state.activeAccount?.id,
                        onClick = { onSelectAccount(account.id) },
                        label = {
                            Text(
                                text = account.emailAddress.substringBefore('@'),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun StarredDrawerItem(
    selected: Boolean,
    starredCount: Int,
    onClick: () -> Unit,
) {
    NavigationDrawerItem(
        label = { Text("Starred", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        selected = selected,
        onClick = onClick,
        icon = {
            Icon(
                imageVector = if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = null,
                tint = if (selected) Color(0xFFF5A623) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        badge = {
            if (starredCount > 0) {
                Text(
                    text = starredCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        },
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}

@Composable
private fun FolderDrawerItem(
    folder: MailFolder,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationDrawerItem(
        label = { Text(folder.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        selected = selected,
        onClick = onClick,
        icon = { Icon(folderIconForRole(folder.role), contentDescription = null) },
        badge = {
            if (folder.unreadCount > 0) {
                Text(
                    text = folder.unreadCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        },
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}
