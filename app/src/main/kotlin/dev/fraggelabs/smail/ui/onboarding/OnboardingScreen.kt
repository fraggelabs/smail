package dev.fraggelabs.smail.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fraggelabs.smail.R
import dev.fraggelabs.smail.domain.model.AutoconfigProgressStep
import dev.fraggelabs.smail.domain.model.MailTlsMode
import dev.fraggelabs.smail.ui.components.DiscoverySourceBadge
import dev.fraggelabs.smail.ui.components.TlsSecurityBadge
import dev.fraggelabs.smail.ui.theme.smailScaffoldContainerColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    isAddingAccount: Boolean,
    onCompleted: () -> Unit,
    onCancelAddAccount: (() -> Unit)? = null,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                OnboardingEffect.NavigateToInbox -> onCompleted()
            }
        }
    }

    Scaffold(
        containerColor = smailScaffoldContainerColor(),
        topBar = {
            if (isAddingAccount || state.step == OnboardingStep.REVIEW_AND_SIGN_IN) {
                TopAppBar(
                    title = { Text(if (isAddingAccount) "Add account" else "") },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (state.step == OnboardingStep.REVIEW_AND_SIGN_IN) {
                                    viewModel.onIntent(OnboardingIntent.BackToEmail)
                                } else {
                                    onCancelAddAccount?.invoke()
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        AnimatedContent(
            targetState = state.step,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "onboarding_step",
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .preferredFrameRate(FrameRateCategory.High),
        ) { step ->
            when (step) {
                OnboardingStep.EMAIL_ENTRY -> EmailEntryStep(state, viewModel::onIntent)
                OnboardingStep.REVIEW_AND_SIGN_IN -> ReviewAndSignInStep(state, viewModel::onIntent)
                OnboardingStep.ALIASES_OPTIONAL -> AliasesOptionalStep(state, viewModel::onIntent)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OnboardingBrandHeader() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.size(96.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.smail_logo),
                contentDescription = "smail logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "smail",
            style = MaterialTheme.typography.displayMediumEmphasized,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Standard IMAP & SMTP for custom domains. Private, scheduled, uncluttered.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SmoothLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var isFocused by remember { mutableStateOf(false) }
    val labelColor by animateColorAsState(
        targetValue = if (isFocused) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "field_label_color",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .preferredFrameRate(FrameRateCategory.High),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = labelColor,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder) },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmailEntryStep(
    state: OnboardingUiState,
    onIntent: (OnboardingIntent) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        OnboardingBrandHeader()
        Spacer(modifier = Modifier.height(32.dp))

        SmoothLabeledField(
            label = "Email address",
            value = state.email,
            onValueChange = { onIntent(OnboardingIntent.UpdateEmail(it)) },
            placeholder = "you@yourdomain.com",
            enabled = !state.isDiscovering,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
            ),
        )
        Spacer(modifier = Modifier.height(14.dp))
        SmoothLabeledField(
            label = "Display name (optional)",
            value = state.displayName,
            onValueChange = { onIntent(OnboardingIntent.UpdateDisplayName(it)) },
            placeholder = "Alex Lindqvist",
            enabled = !state.isDiscovering,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onIntent(OnboardingIntent.StartDiscovery) }),
        )

        AnimatedVisibility(visible = state.isDiscovering) {
            Column(modifier = Modifier.padding(top = 20.dp)) {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = discoveryStepLabel(state.discoveryStep),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        state.errorMessage?.let { error ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = { onIntent(OnboardingIntent.StartDiscovery) },
            enabled = !state.isDiscovering && state.email.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text("Continue")
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(
            onClick = { onIntent(OnboardingIntent.OpenManualSetup) },
            enabled = !state.isDiscovering,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text("Configure servers manually")
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReviewAndSignInStep(
    state: OnboardingUiState,
    onIntent: (OnboardingIntent) -> Unit,
) {
    var showPassword by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Text(
            text = "Verify mail servers",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Confirm these hostnames and TLS settings before signing in as ${state.email.trim()}.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(20.dp))

        ServerSummaryCard(state = state, onIntent = onIntent)

        Spacer(modifier = Modifier.height(20.dp))
        OutlinedTextField(
            value = state.password,
            onValueChange = { onIntent(OnboardingIntent.UpdatePassword(it)) },
            label = { Text("Password / App password") },
            singleLine = true,
            enabled = !state.isConnecting,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (showPassword) "Hide password" else "Show password",
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onIntent(OnboardingIntent.VerifyAndSignIn) }),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        AnimatedVisibility(visible = state.isConnecting) {
            Column(modifier = Modifier.padding(top = 16.dp)) {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Verifying TLS certificates and IMAP/SMTP login...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        state.errorMessage?.let { error ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = { onIntent(OnboardingIntent.VerifyAndSignIn) },
            enabled = !state.isConnecting && state.password.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text("Verify & Sign in")
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ServerSummaryCard(
    state: OnboardingUiState,
    onIntent: (OnboardingIntent) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            state.discoverySource?.let { source ->
                DiscoverySourceBadge(source = source)
                Spacer(modifier = Modifier.height(12.dp))
            }
            state.providerDisplayName?.takeIf { it.isNotBlank() }?.let { provider ->
                Text(
                    text = provider,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            ServerSummaryRow(
                label = "Incoming",
                host = state.imapHost.ifBlank { "Not set" },
                protocol = "IMAP",
                tlsMode = state.imapTlsMode,
                port = state.imapPort.toIntOrNull() ?: 993,
            )
            Spacer(modifier = Modifier.height(10.dp))
            ServerSummaryRow(
                label = "Outgoing",
                host = state.smtpHost.ifBlank { "Not set" },
                protocol = "SMTP",
                tlsMode = state.smtpTlsMode,
                port = state.smtpPort.toIntOrNull() ?: 465,
            )

            Spacer(modifier = Modifier.height(12.dp))
            TextButton(onClick = { onIntent(OnboardingIntent.ToggleServerEditor) }) {
                Text(if (state.showServerEditor) "Hide server settings" else "Edit server settings")
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = if (state.showServerEditor) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }

            AnimatedVisibility(visible = state.showServerEditor) {
                ServerEditorFields(state = state, onIntent = onIntent)
            }
        }
    }
}

@Composable
private fun ServerSummaryRow(
    label: String,
    host: String,
    protocol: String,
    tlsMode: MailTlsMode,
    port: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = host,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        TlsSecurityBadge(protocolPrefix = protocol, tlsMode = tlsMode, port = port)
    }
}

@Composable
private fun ServerEditorFields(
    state: OnboardingUiState,
    onIntent: (OnboardingIntent) -> Unit,
) {
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text("IMAP Server", style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.imapHost,
                onValueChange = { onIntent(OnboardingIntent.UpdateImapHost(it)) },
                label = { Text("Host") },
                singleLine = true,
                modifier = Modifier.weight(2f),
            )
            OutlinedTextField(
                value = state.imapPort,
                onValueChange = { onIntent(OnboardingIntent.UpdateImapPort(it)) },
                label = { Text("Port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
        TlsModeSelector(
            selected = state.imapTlsMode,
            onSelected = { onIntent(OnboardingIntent.UpdateImapTlsMode(it)) },
        )
        OutlinedTextField(
            value = state.imapUsername,
            onValueChange = { onIntent(OnboardingIntent.UpdateImapUsername(it)) },
            label = { Text("IMAP username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(16.dp))
        Text("SMTP Server", style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.smtpHost,
                onValueChange = { onIntent(OnboardingIntent.UpdateSmtpHost(it)) },
                label = { Text("Host") },
                singleLine = true,
                modifier = Modifier.weight(2f),
            )
            OutlinedTextField(
                value = state.smtpPort,
                onValueChange = { onIntent(OnboardingIntent.UpdateSmtpPort(it)) },
                label = { Text("Port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
        TlsModeSelector(
            selected = state.smtpTlsMode,
            onSelected = { onIntent(OnboardingIntent.UpdateSmtpTlsMode(it)) },
        )
        OutlinedTextField(
            value = state.smtpUsername,
            onValueChange = { onIntent(OnboardingIntent.UpdateSmtpUsername(it)) },
            label = { Text("SMTP username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Save sent mail to IMAP Sent", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Recommended for Purelymail, Migadu, and self-hosted SMTP.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.saveSentToImap,
                onCheckedChange = { onIntent(OnboardingIntent.UpdateSaveSentToImap(it)) },
            )
        }
    }
}

@Composable
private fun TlsModeSelector(
    selected: MailTlsMode,
    onSelected: (MailTlsMode) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        FilterChip(
            selected = selected == MailTlsMode.IMPLICIT_TLS,
            onClick = { onSelected(MailTlsMode.IMPLICIT_TLS) },
            label = { Text("Implicit TLS") },
        )
        FilterChip(
            selected = selected == MailTlsMode.STARTTLS,
            onClick = { onSelected(MailTlsMode.STARTTLS) },
            label = { Text("STARTTLS (Required)") },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AliasesOptionalStep(
    state: OnboardingUiState,
    onIntent: (OnboardingIntent) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Account connected",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Add any extra sender aliases for your custom domain (you can always edit them in Settings).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(20.dp))

        SmoothLabeledField(
            label = "Alias email (optional)",
            value = state.aliasEmailInput,
            onValueChange = { onIntent(OnboardingIntent.UpdateAliasEmail(it)) },
            placeholder = "billing@yourdomain.com",
            enabled = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        Spacer(modifier = Modifier.height(12.dp))
        SmoothLabeledField(
            label = "Alias display name (optional)",
            value = state.aliasNameInput,
            onValueChange = { onIntent(OnboardingIntent.UpdateAliasName(it)) },
            placeholder = "Billing",
            enabled = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
            ),
        )
        Spacer(modifier = Modifier.height(12.dp))
        FilledTonalButton(
            onClick = { onIntent(OnboardingIntent.AddAlias) },
            enabled = state.aliasEmailInput.isNotBlank(),
        ) {
            Icon(Icons.Outlined.AlternateEmail, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add alias")
        }

        if (state.addedAliases.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.addedAliases.forEach { alias ->
                    InputChip(
                        selected = true,
                        onClick = {},
                        label = { Text(alias) },
                    )
                }
            }
        }

        state.errorMessage?.let { error ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = { onIntent(OnboardingIntent.FinishOnboarding) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text("Open Inbox")
        }
    }
}

private fun discoveryStepLabel(step: AutoconfigProgressStep?): String = when (step) {
    AutoconfigProgressStep.CHECKING_DOMAIN -> "Checking domain HTTPS autoconfig..."
    AutoconfigProgressStep.CHECKING_DNS_SRV -> "Checking RFC 6186 DNS SRV records..."
    AutoconfigProgressStep.CHECKING_MX_RECORDS -> "Resolving MX records..."
    AutoconfigProgressStep.CHECKING_PROVIDER -> "Checking provider HTTPS autoconfig..."
    AutoconfigProgressStep.CHECKING_ISPDB -> "Checking Mozilla ISPDB (domain only)..."
    null -> "Discovering mail settings..."
}
