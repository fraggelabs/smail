package dev.fraggelabs.smail.ui.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fraggelabs.smail.BuildConfig
import dev.fraggelabs.smail.domain.model.Account
import dev.fraggelabs.smail.domain.model.SenderAlias
import dev.fraggelabs.smail.domain.model.SyncInterval
import dev.fraggelabs.smail.domain.model.ThemeAccent
import dev.fraggelabs.smail.domain.model.ThemeMode
import dev.fraggelabs.smail.ui.components.SmailHaptics
import dev.fraggelabs.smail.ui.components.TlsSecurityBadge
import dev.fraggelabs.smail.ui.theme.SmailColorPalettes
import dev.fraggelabs.smail.ui.theme.smailScaffoldContainerColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onAddAccount: () -> Unit,
    onAllAccountsRemoved: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SettingsEffect.ShowSnackbar -> snackbarHostState.showSnackbar(effect.message)
                SettingsEffect.AllAccountsRemoved -> onAllAccountsRemoved()
            }
        }
    }

    Scaffold(
        containerColor = smailScaffoldContainerColor(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SyncSettingsCard(state = state, onIntent = viewModel::onIntent)
            AppearanceSettingsCard(state = state, onIntent = viewModel::onIntent)
            PrivacySettingsCard(state = state, onIntent = viewModel::onIntent)
            AccountsSettingsCard(
                accounts = state.accounts,
                onIntent = viewModel::onIntent,
                onAddAccount = onAddAccount,
            )
            AboutFooterCard()
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    state.managingAliasesAccount?.let { account ->
        ManageAliasesSheet(
            account = account,
            aliases = state.managedAliases,
            newEmail = state.newAliasEmail,
            newDisplayName = state.newAliasDisplayName,
            errorMessage = state.aliasError,
            onIntent = viewModel::onIntent,
        )
    }

    state.accountPendingDeletion?.let { account ->
        AlertDialog(
            onDismissRequest = { viewModel.onIntent(SettingsIntent.DismissRemoveAccount) },
            title = { Text("Remove account?") },
            text = {
                Text(
                    "All locally cached mail and encrypted credentials for ${account.emailAddress} " +
                        "will be wiped from this device. Mail on your server is not affected.",
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.onIntent(SettingsIntent.ConfirmRemoveAccount) }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                Button(onClick = { viewModel.onIntent(SettingsIntent.DismissRemoveAccount) }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SyncSettingsCard(
    state: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
) {
    SettingsSectionCard(title = "Scheduled Sync") {
        Text(
            text = "Background check interval (WorkManager — zero push, zero IDLE)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))

        val view = LocalView.current
        val intervals = SyncInterval.entries
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            modifier = Modifier
                .fillMaxWidth()
                .preferredFrameRate(FrameRateCategory.High),
        ) {
            intervals.forEachIndexed { idx, interval ->
                val weight = if (interval == SyncInterval.MANUAL) 1.35f else 1f
                ToggleButton(
                    checked = state.settings.syncInterval == interval,
                    onCheckedChange = {
                        SmailHaptics.segmentTick(view)
                        onIntent(SettingsIntent.SetSyncInterval(interval))
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    shapes = when (idx) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        intervals.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    modifier = Modifier.weight(weight),
                ) {
                    Text(
                        text = syncIntervalLabel(interval),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppearanceSettingsCard(
    state: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
) {
    SettingsSectionCard(title = "Appearance") {
        val view = LocalView.current
        val modes = ThemeMode.entries
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            modifier = Modifier
                .fillMaxWidth()
                .preferredFrameRate(FrameRateCategory.High),
        ) {
            modes.forEachIndexed { idx, mode ->
                ToggleButton(
                    checked = state.settings.themeMode == mode,
                    onCheckedChange = {
                        SmailHaptics.segmentTick(view)
                        onIntent(SettingsIntent.SetThemeMode(mode))
                    },
                    shapes = when (idx) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when (mode) {
                            ThemeMode.SYSTEM -> "System"
                            ThemeMode.LIGHT -> "Light"
                            ThemeMode.DARK -> "Dark"
                        },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        SettingsSwitchRow(
            title = "Dynamic color",
            subtitle = "Adapt Material 3 Expressive palette to your wallpaper.",
            checked = state.settings.dynamicColor,
            onCheckedChange = { onIntent(SettingsIntent.SetDynamicColor(it)) },
        )
        if (state.isLoaded && !state.settings.dynamicColor) {
            AccentColorPicker(
                selected = state.settings.themeAccent,
                onSelect = {
                    SmailHaptics.segmentTick(view)
                    onIntent(SettingsIntent.SetThemeAccent(it))
                },
            )
        }
    }
}

@Composable
private fun AccentColorPicker(
    selected: ThemeAccent,
    onSelect: (ThemeAccent) -> Unit,
) {
    val classicAccents = remember { ThemeAccent.entries.filter { !SmailColorPalettes.preview(it).isGradient } }
    val vibrantAccents = remember { ThemeAccent.entries.filter { SmailColorPalettes.preview(it).isGradient } }

    Column(modifier = Modifier.padding(top = 14.dp)) {
        Text(
            text = "Solid palettes",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        AccentSwatchRow(accents = classicAccents, selected = selected, onSelect = onSelect)

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Vibrant & Gradient",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        AccentSwatchRow(accents = vibrantAccents, selected = selected, onSelect = onSelect)
    }
}

@Composable
private fun AccentSwatchRow(
    accents: List<ThemeAccent>,
    selected: ThemeAccent,
    onSelect: (ThemeAccent) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .preferredFrameRate(FrameRateCategory.High),
    ) {
        accents.forEach { accent ->
            AccentSwatchItem(
                accent = accent,
                selected = accent == selected,
                onClick = { onSelect(accent) },
            )
        }
    }
}

@Composable
private fun AccentSwatchItem(
    accent: ThemeAccent,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val preview = remember(accent) { SmailColorPalettes.preview(accent) }
    val gradientBrush = remember(accent) {
        if (preview.isGradient) {
            Brush.verticalGradient(listOf(preview.primary, preview.secondary))
        } else {
            null
        }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Surface(
            shape = CircleShape,
            border = if (selected) {
                BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary)
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
            modifier = Modifier.size(46.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
                    .clip(CircleShape),
            ) {
                if (gradientBrush != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(gradientBrush),
                    )
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .background(preview.primary),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .background(preview.secondary),
                        )
                    }
                }
                if (selected) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.68f)),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = "${preview.label} selected",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = preview.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun PrivacySettingsCard(
    state: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
) {
    SettingsSectionCard(title = "Privacy & Security") {
        SettingsSwitchRow(
            title = "Block remote images by default",
            subtitle = "Stops tracking pixels until you explicitly tap Load on a message.",
            checked = state.settings.blockRemoteImagesByDefault,
            onCheckedChange = { onIntent(SettingsIntent.SetBlockRemoteImages(it)) },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        SettingsSwitchRow(
            title = "Warn on suspicious links",
            subtitle = "Confirm before opening mismatched, Punycode, or HTTP links.",
            checked = state.settings.confirmSuspiciousLinks,
            onCheckedChange = { onIntent(SettingsIntent.SetConfirmSuspiciousLinks(it)) },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        SettingsSwitchRow(
            title = "Block screenshots",
            subtitle = "Applies FLAG_SECURE to hide mail content from screen capture and Recents.",
            checked = state.settings.blockScreenshots,
            onCheckedChange = { onIntent(SettingsIntent.SetBlockScreenshots(it)) },
        )
    }
}

@Composable
private fun AccountsSettingsCard(
    accounts: List<Account>,
    onIntent: (SettingsIntent) -> Unit,
    onAddAccount: () -> Unit,
) {
    SettingsSectionCard(title = "Accounts & Aliases") {
        accounts.forEachIndexed { idx, account ->
            if (idx > 0) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            }
            AccountSummaryBlock(account = account, onIntent = onIntent)
        }
        Spacer(modifier = Modifier.height(12.dp))
        FilledTonalButton(
            onClick = onAddAccount,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add account")
        }
    }
}

@Composable
private fun AccountSummaryBlock(
    account: Account,
    onIntent: (SettingsIntent) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = account.emailAddress,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TlsSecurityBadge("IMAP", account.imapTlsMode, account.imapPort)
            TlsSecurityBadge("SMTP", account.smtpTlsMode, account.smtpPort)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${account.imapHost} · ${account.smtpHost}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        SettingsSwitchRow(
            title = "Save sent mail to IMAP Sent",
            subtitle = "Append sent messages to your server's Sent folder.",
            checked = account.saveSentToImap,
            onCheckedChange = { onIntent(SettingsIntent.SetSaveSentToImap(account.id, it)) },
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onIntent(SettingsIntent.OpenAliasManager(account)) }) {
                Icon(Icons.Outlined.AlternateEmail, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Aliases")
            }
            TextButton(onClick = { onIntent(SettingsIntent.RequestRemoveAccount(account)) }) {
                Text("Sign out", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun AboutFooterCard() {
    SettingsSectionCard(title = "About") {
        Text(
            text = "smail ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Free & Open-Source Software (GPL-3.0-or-later). " +
                "Zero Google Play Services, zero Firebase, zero analytics.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManageAliasesSheet(
    account: Account,
    aliases: List<SenderAlias>,
    newEmail: String,
    newDisplayName: String,
    errorMessage: String?,
    onIntent: (SettingsIntent) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = { onIntent(SettingsIntent.CloseAliasManager) }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Text(text = "Sender aliases", style = MaterialTheme.typography.titleLarge)
            Text(
                text = account.emailAddress,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(14.dp))

            aliases.forEach { alias ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(alias.emailAddress, style = MaterialTheme.typography.bodyMedium)
                        if (alias.displayName.isNotBlank()) {
                            Text(
                                text = alias.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!alias.isDefault) {
                        IconButton(onClick = { onIntent(SettingsIntent.DeleteAlias(alias.id)) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete alias")
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            OutlinedTextField(
                value = newEmail,
                onValueChange = { onIntent(SettingsIntent.UpdateNewAliasEmail(it)) },
                label = { Text("New alias email") },
                placeholder = { Text("shop@yourdomain.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = newDisplayName,
                onValueChange = { onIntent(SettingsIntent.UpdateNewAliasName(it)) },
                label = { Text("Display name (optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            errorMessage?.let { err ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = { onIntent(SettingsIntent.AddAlias) },
                enabled = newEmail.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Add alias")
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val view = LocalView.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = { next ->
                SmailHaptics.toggle(view, next)
                onCheckedChange(next)
            },
        )
    }
}

private fun syncIntervalLabel(interval: SyncInterval): String = when (interval) {
    SyncInterval.MANUAL -> "Manual"
    SyncInterval.MINUTES_15 -> "15m"
    SyncInterval.MINUTES_30 -> "30m"
    SyncInterval.HOURS_1 -> "1h"
    SyncInterval.HOURS_4 -> "4h"
}
