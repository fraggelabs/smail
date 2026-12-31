package dev.fraggelabs.smail.ui.inbox

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fraggelabs.smail.R
import dev.fraggelabs.smail.domain.model.MailFolder
import dev.fraggelabs.smail.domain.model.MailFolderRole
import dev.fraggelabs.smail.domain.model.MessageSummary
import dev.fraggelabs.smail.ui.components.EmptyStateView
import dev.fraggelabs.smail.ui.components.HardenedWebViewPool
import dev.fraggelabs.smail.ui.components.RelativeTimeFormatter
import dev.fraggelabs.smail.ui.components.SenderMonogramAvatar
import dev.fraggelabs.smail.ui.theme.LocalIsDarkTheme
import dev.fraggelabs.smail.ui.theme.smailScaffoldContainerColor
import kotlinx.coroutines.launch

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
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val isFabExpanded by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 60 }
    }

    LaunchedEffect(Unit) {
        HardenedWebViewPool.prewarm(context)
    }

    InboxBackHandler(
        drawerState = drawerState,
        isSearchActive = state.isSearchActive,
        onCloseDrawer = { scope.launch { drawerState.close() } },
        onCloseSearch = { viewModel.onIntent(InboxIntent.SetSearchActive(false)) },
        onRootBackPress = onRootBackPress,
    )

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is InboxEffect.ShowSnackbar -> snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            FolderDrawerContent(
                drawerState = drawerState,
                state = state,
                onSelectAccount = { id -> viewModel.onIntent(InboxIntent.SelectAccount(id)) },
                onSelectFolder = { id ->
                    viewModel.onIntent(InboxIntent.SelectFolder(id))
                    scope.launch { drawerState.close() }
                },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                },
            )
        },
    ) {
        Scaffold(
            containerColor = smailScaffoldContainerColor(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                InboxSearchTopBar(
                    folderTitle = state.activeFolder?.displayName ?: "Inbox",
                    isSearchActive = state.isSearchActive,
                    query = state.searchQuery,
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onSearchActivate = { viewModel.onIntent(InboxIntent.SetSearchActive(true)) },
                    onSearchClose = { viewModel.onIntent(InboxIntent.SetSearchActive(false)) },
                    onQueryChange = { viewModel.onIntent(InboxIntent.UpdateSearchQuery(it)) },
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
                onIntent = viewModel::onIntent,
                onOpenMessage = onOpenMessage,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }

    if (state.showReauthPrompt) {
        KeystoreRecoverySheet(
            accountEmail = state.activeAccount?.emailAddress.orEmpty(),
            password = state.reauthPasswordInput,
            isLoading = state.isRecoveringVault,
            errorMessage = state.reauthError,
            onPasswordChange = { viewModel.onIntent(InboxIntent.UpdateReauthPassword(it)) },
            onSubmit = { viewModel.onIntent(InboxIntent.SubmitReauth) },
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
    modifier: Modifier = Modifier,
) {
    val isFilteringSearch = state.isSearchActive && state.searchQuery.isNotBlank()
    val displayedMessages = if (isFilteringSearch) state.searchResults else state.messages
    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = { onIntent(InboxIntent.Refresh) },
        modifier = modifier,
    ) {
        if (displayedMessages.isEmpty()) {
            EmptyStateView(
                icon = if (isFilteringSearch) Icons.Outlined.Search else Icons.Outlined.Inbox,
                title = if (isFilteringSearch) "No matching messages" else "All caught up",
                subtitle = if (isFilteringSearch) {
                    "Offline search checks subjects, senders, recipients, and downloaded message bodies."
                } else {
                    "Pull down to check for new mail in ${state.activeFolder?.displayName ?: "Inbox"}."
                },
                actionLabel = if (!isFilteringSearch) "Check now" else null,
                onAction = if (!isFilteringSearch) {
                    { onIntent(InboxIntent.Refresh) }
                } else {
                    null
                },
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
                items(displayedMessages, key = { it.id }) { message ->
                    SwipeableMessageRow(
                        message = message,
                        isDarkTheme = isDarkTheme,
                        onClick = { onOpenMessage(message.id) },
                        onToggleRead = { onIntent(InboxIntent.ToggleRead(message)) },
                        onArchiveOrDelete = { onIntent(InboxIntent.ArchiveOrDelete(message)) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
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
    onToggleRead: () -> Unit,
    onArchiveOrDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState()

    LaunchedEffect(dismissState.currentValue) {
        when (dismissState.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> {
                onToggleRead()
                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.EndToStart -> {
                onArchiveOrDelete()
                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.clip(RoundedCornerShape(18.dp)),
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val bgColor by animateColorAsState(
                targetValue = when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.primaryContainer
                    SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.secondaryContainer
                    SwipeToDismissBoxValue.Settled -> Color.Transparent
                },
                label = "swipe_bg",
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
                        imageVector = if (message.isRead) {
                            Icons.Outlined.MarkEmailUnread
                        } else {
                            Icons.Outlined.MarkEmailRead
                        },
                        contentDescription = "Toggle read",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                } else if (direction == SwipeToDismissBoxValue.EndToStart) {
                    Icon(
                        imageVector = Icons.Outlined.Archive,
                        contentDescription = "Archive",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        },
        content = {
            MessageRowContent(
                message = message,
                isDarkTheme = isDarkTheme,
                onClick = onClick,
            )
        },
    )
}

@Composable
private fun MessageRowContent(
    message: MessageSummary,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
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
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 13.dp),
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
            }
        }
    }
}

@Composable
private fun MessageSenderHeader(message: MessageSummary, isUnread: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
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

        val standardFolders = remember(state.folders) {
            state.folders.filter { it.role != MailFolderRole.CUSTOM }
        }
        val customFolders = remember(state.folders) {
            state.folders.filter { it.role == MailFolderRole.CUSTOM }
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(standardFolders, key = { it.id }) { folder ->
                FolderDrawerItem(
                    folder = folder,
                    selected = folder.id == state.activeFolder?.id,
                    onClick = { onSelectFolder(folder.id) },
                )
            }
            if (customFolders.isNotEmpty()) {
                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
                    Text(
                        text = "Folders",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                    )
                }
                items(customFolders, key = { it.id }) { folder ->
                    FolderDrawerItem(
                        folder = folder,
                        selected = folder.id == state.activeFolder?.id,
                        onClick = { onSelectFolder(folder.id) },
                    )
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        NavigationDrawerItem(
            label = { Text("Settings") },
            selected = false,
            onClick = onOpenSettings,
            icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
        )
        Spacer(modifier = Modifier.height(12.dp))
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
private fun FolderDrawerItem(
    folder: MailFolder,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationDrawerItem(
        label = { Text(folder.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        selected = selected,
        onClick = onClick,
        icon = { Icon(iconForFolderRole(folder.role), contentDescription = null) },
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KeystoreRecoverySheet(
    accountEmail: String,
    password: String,
    isLoading: Boolean,
    errorMessage: String?,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = {}) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Re-enter your mail password",
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Device security keys changed for $accountEmail. " +
                    "Re-enter your password to recreate encrypted credential storage and resume syncing.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = { Text("Password / App password") },
                singleLine = true,
                enabled = !isLoading,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            if (isLoading) {
                Spacer(modifier = Modifier.height(12.dp))
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            errorMessage?.let { err ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onSubmit,
                enabled = !isLoading && password.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text("Verify & Restore")
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private fun iconForFolderRole(role: MailFolderRole): ImageVector = when (role) {
    MailFolderRole.INBOX -> Icons.Outlined.Inbox
    MailFolderRole.SENT -> Icons.AutoMirrored.Outlined.Send
    MailFolderRole.DRAFTS -> Icons.Outlined.Drafts
    MailFolderRole.ARCHIVE -> Icons.Outlined.Archive
    MailFolderRole.TRASH -> Icons.Outlined.Delete
    MailFolderRole.JUNK -> Icons.Outlined.Report
    MailFolderRole.CUSTOM -> Icons.Outlined.Folder
}
