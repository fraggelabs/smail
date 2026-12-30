package dev.fraggelabs.smail

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dagger.hilt.android.AndroidEntryPoint
import dev.fraggelabs.smail.domain.model.ThemeMode
import dev.fraggelabs.smail.navigation.SmailDestination
import dev.fraggelabs.smail.ui.composer.ComposerScreen
import dev.fraggelabs.smail.ui.inbox.InboxScreen
import dev.fraggelabs.smail.ui.onboarding.OnboardingScreen
import dev.fraggelabs.smail.ui.reader.ReaderScreen
import dev.fraggelabs.smail.ui.settings.SettingsScreen
import dev.fraggelabs.smail.ui.theme.SmailTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val mainViewModel: MainViewModel = hiltViewModel()
            val appState by mainViewModel.appState.collectAsStateWithLifecycle()

            LaunchedEffect(appState.settings.blockScreenshots) {
                if (appState.settings.blockScreenshots) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            val darkTheme = when (appState.settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            SmailTheme(
                darkTheme = darkTheme,
                dynamicColor = appState.settings.dynamicColor,
            ) {
                if (appState.isReady) {
                    SmailRootNavigation(initialHasAccounts = appState.hasAccounts)
                }
            }
        }
    }
}

@Composable
private fun SmailRootNavigation(initialHasAccounts: Boolean) {
    val startDestination: SmailDestination = if (initialHasAccounts) {
        SmailDestination.Inbox
    } else {
        SmailDestination.Onboarding(isAddingAccount = false)
    }
    val backStack = rememberNavBackStack(startDestination)
    RequestNotificationsOnInbox(isAtInbox = backStack.lastOrNull() == SmailDestination.Inbox)

    NavDisplay(
        backStack = backStack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        onBack = {
            if (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
        },
        entryProvider = entryProvider {
            entry<SmailDestination.Onboarding> { route ->
                OnboardingScreen(
                    isAddingAccount = route.isAddingAccount,
                    onCompleted = {
                        backStack.clear()
                        backStack.add(SmailDestination.Inbox)
                    },
                    onCancelAddAccount = if (route.isAddingAccount) {
                        { backStack.removeLastOrNull() }
                    } else {
                        null
                    },
                )
            }
            entry<SmailDestination.Inbox> {
                InboxScreen(
                    onOpenMessage = { messageId -> backStack.add(SmailDestination.Reader(messageId)) },
                    onComposeNew = { accountId -> backStack.add(SmailDestination.Composer(accountId)) },
                    onOpenSettings = { backStack.add(SmailDestination.Settings) },
                )
            }
            entry<SmailDestination.Reader> { route ->
                ReaderScreen(
                    messageId = route.messageId,
                    onBack = { backStack.removeLastOrNull() },
                    onReply = { accountId, replyToMessageId, mode ->
                        backStack.add(
                            SmailDestination.Composer(
                                accountId = accountId,
                                replyToMessageId = replyToMessageId,
                                mode = mode,
                            ),
                        )
                    },
                )
            }
            entry<SmailDestination.Composer> { route ->
                ComposerScreen(
                    accountId = route.accountId,
                    replyToMessageId = route.replyToMessageId,
                    mode = route.mode,
                    onClose = { backStack.removeLastOrNull() },
                )
            }
            entry<SmailDestination.Settings> {
                SettingsScreen(
                    onBack = { backStack.removeLastOrNull() },
                    onAddAccount = { backStack.add(SmailDestination.Onboarding(isAddingAccount = true)) },
                    onAllAccountsRemoved = {
                        backStack.clear()
                        backStack.add(SmailDestination.Onboarding(isAddingAccount = false))
                    },
                )
            }
        },
    )
}

@Composable
private fun RequestNotificationsOnInbox(isAtInbox: Boolean) {
    val context = LocalContext.current
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {},
    )
    LaunchedEffect(isAtInbox) {
        if (isAtInbox) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
