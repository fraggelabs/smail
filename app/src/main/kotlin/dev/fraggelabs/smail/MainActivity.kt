package dev.fraggelabs.smail

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.preferredFrameRate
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
import dev.fraggelabs.smail.ui.theme.LocalThemeBackdropBrush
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

            // Keep system status bar and navigation bar icon contrast synced with in-app theme mode.
            LaunchedEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }

            SmailTheme(
                darkTheme = darkTheme,
                dynamicColor = appState.settings.dynamicColor,
                accent = appState.settings.themeAccent,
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
    val handleRootExitBack = rememberDoubleBackExitHandler()
    RequestNotificationsOnInbox(isAtInbox = backStack.lastOrNull() == SmailDestination.Inbox)

    Box(modifier = rememberRootBackdropModifier()) {
        NavDisplay(
            backStack = backStack,
            modifier = Modifier
                .fillMaxSize()
                .preferredFrameRate(FrameRateCategory.High),
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            transitionSpec = { navPushTransition() },
            popTransitionSpec = { navPopTransition() },
            predictivePopTransitionSpec = { swipeEdge -> navPredictivePopTransition(swipeEdge) },
            onBack = {
                if (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
            },
            entryProvider = entryProvider {
                entry<SmailDestination.Onboarding> { route ->
                    if (!route.isAddingAccount) {
                        BackHandler(enabled = true, onBack = handleRootExitBack)
                    }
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
                        onRootBackPress = handleRootExitBack,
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
}

@Composable
private fun rememberDoubleBackExitHandler(): () -> Unit {
    val context = LocalContext.current
    val activity = context as? Activity
    var lastBackPressAtMs by remember { mutableLongStateOf(0L) }
    return {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressAtMs <= EXIT_BACK_WINDOW_MS) {
            activity?.finish()
        } else {
            lastBackPressAtMs = now
            Toast.makeText(context, "Press back again to exit", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun rememberRootBackdropModifier(): Modifier {
    val backdropBrush = LocalThemeBackdropBrush.current
    return if (backdropBrush != null) {
        Modifier
            .fillMaxSize()
            .background(backdropBrush)
    } else {
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    }
}

private fun navPushTransition(): ContentTransform {
    val enter = slideInHorizontally(
        animationSpec = tween(NAV_TRANSITION_MS, easing = FastOutSlowInEasing),
        initialOffsetX = { fullWidth -> fullWidth / 6 },
    ) + fadeIn(animationSpec = tween(NAV_FADE_MS))
    val exit = fadeOut(animationSpec = tween(NAV_EXIT_FADE_MS))
    return enter togetherWith exit
}

private fun navPopTransition(): ContentTransform {
    val enter = fadeIn(animationSpec = tween(NAV_FADE_MS))
    val exit = slideOutHorizontally(
        animationSpec = tween(NAV_POP_MS, easing = FastOutSlowInEasing),
        targetOffsetX = { fullWidth -> fullWidth / 5 },
    ) + fadeOut(animationSpec = tween(NAV_POP_FADE_MS))
    return enter togetherWith exit
}

private fun navPredictivePopTransition(swipeEdge: Int): ContentTransform {
    val direction = if (swipeEdge == EDGE_RIGHT) -1 else 1
    val enter = fadeIn(animationSpec = tween(NAV_FADE_MS))
    val exit = slideOutHorizontally(
        animationSpec = tween(NAV_POP_MS, easing = FastOutSlowInEasing),
        targetOffsetX = { fullWidth -> direction * (fullWidth / 4) },
    ) + fadeOut(animationSpec = tween(NAV_POP_FADE_MS))
    return enter togetherWith exit
}

private const val EXIT_BACK_WINDOW_MS = 2000L
private const val NAV_TRANSITION_MS = 240
private const val NAV_POP_MS = 220
private const val NAV_FADE_MS = 190
private const val NAV_EXIT_FADE_MS = 140
private const val NAV_POP_FADE_MS = 170
private const val EDGE_RIGHT = 1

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
