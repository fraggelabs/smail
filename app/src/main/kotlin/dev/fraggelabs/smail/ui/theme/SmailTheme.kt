package dev.fraggelabs.smail.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val FallbackLightColors = lightColorScheme(
    primary = Color(0xFF35597A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD2E4F8),
    onPrimaryContainer = Color(0xFF0A1F33),
    secondary = Color(0xFF53606E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD7E4F3),
    onSecondaryContainer = Color(0xFF111D29),
    surface = Color(0xFFF8F9FB),
    onSurface = Color(0xFF191C1F),
    surfaceVariant = Color(0xFFE0E5EC),
    onSurfaceVariant = Color(0xFF43484E),
)

private val FallbackDarkColors = darkColorScheme(
    primary = Color(0xFFA0CAEE),
    onPrimary = Color(0xFF003253),
    primaryContainer = Color(0xFF1B4262),
    onPrimaryContainer = Color(0xFFD2E4F8),
    secondary = Color(0xFFBBC8D7),
    onSecondary = Color(0xFF25323E),
    secondaryContainer = Color(0xFF3C4856),
    onSecondaryContainer = Color(0xFFD7E4F3),
    surface = Color(0xFF111417),
    onSurface = Color(0xFFE2E5EA),
    surfaceVariant = Color(0xFF43484E),
    onSurfaceVariant = Color(0xFFC3C7CE),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SmailTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = remember(context, darkTheme, dynamicColor) {
        when {
            dynamicColor && darkTheme -> dynamicDarkColorScheme(context)
            dynamicColor && !darkTheme -> dynamicLightColorScheme(context)
            darkTheme -> FallbackDarkColors
            else -> FallbackLightColors
        }
    }

    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
