package dev.fraggelabs.smail.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.fraggelabs.smail.domain.model.ThemeAccent

val LocalIsDarkTheme = staticCompositionLocalOf { false }
val LocalThemeBackdropBrush = staticCompositionLocalOf<Brush?> { null }

@Composable
fun smailScaffoldContainerColor(): Color =
    if (LocalThemeBackdropBrush.current != null) {
        Color.Transparent
    } else {
        MaterialTheme.colorScheme.background
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SmailTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    accent: ThemeAccent = ThemeAccent.OCEAN,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = remember(context, darkTheme, dynamicColor, accent) {
        when {
            dynamicColor && darkTheme -> dynamicDarkColorScheme(context)
            dynamicColor && !darkTheme -> dynamicLightColorScheme(context)
            else -> SmailColorPalettes.colorScheme(accent = accent, darkTheme = darkTheme)
        }
    }
    val backdropBrush = remember(darkTheme, dynamicColor, accent) {
        if (dynamicColor) null else SmailColorPalettes.backdropBrush(accent = accent, darkTheme = darkTheme)
    }

    CompositionLocalProvider(
        LocalIsDarkTheme provides darkTheme,
        LocalThemeBackdropBrush provides backdropBrush,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
