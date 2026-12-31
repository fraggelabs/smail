package dev.fraggelabs.smail.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import dev.fraggelabs.smail.domain.model.ThemeAccent

data class AccentSwatchPreview(
    val primary: Color,
    val container: Color,
    val label: String,
)

object SmailColorPalettes {

    fun colorScheme(accent: ThemeAccent, darkTheme: Boolean): ColorScheme = when (accent) {
        ThemeAccent.OCEAN -> if (darkTheme) OceanDark else OceanLight
        ThemeAccent.FOREST -> if (darkTheme) ForestDark else ForestLight
        ThemeAccent.INDIGO -> if (darkTheme) IndigoDark else IndigoLight
        ThemeAccent.TERRACOTTA -> if (darkTheme) TerracottaDark else TerracottaLight
        ThemeAccent.GRAPHITE -> if (darkTheme) GraphiteDark else GraphiteLight
    }

    fun preview(accent: ThemeAccent): AccentSwatchPreview = when (accent) {
        ThemeAccent.OCEAN -> AccentSwatchPreview(Color(0xFF1B5E7A), Color(0xFF8BCEEC), "Ocean")
        ThemeAccent.FOREST -> AccentSwatchPreview(Color(0xFF2F6A4A), Color(0xFF9BD5AF), "Forest")
        ThemeAccent.INDIGO -> AccentSwatchPreview(Color(0xFF4E56A3), Color(0xFFBDC2FF), "Indigo")
        ThemeAccent.TERRACOTTA -> AccentSwatchPreview(Color(0xFF9A4523), Color(0xFFFFB59E), "Clay")
        ThemeAccent.GRAPHITE -> AccentSwatchPreview(Color(0xFF4A4E54), Color(0xFFC5CAD1), "Graphite")
    }

    private val OceanLight = lightColorScheme(
        primary = Color(0xFF1B5E7A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCBE6F7),
        onPrimaryContainer = Color(0xFF001E2B),
        secondary = Color(0xFF4D616C),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD0E6F2),
        onSecondaryContainer = Color(0xFF091E27),
        tertiary = Color(0xFF5D5B7D),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE3DFFF),
        onTertiaryContainer = Color(0xFF1A1836),
        surface = Color(0xFFF6FAFC),
        onSurface = Color(0xFF171C1F),
        surfaceVariant = Color(0xFFDCE3E8),
        onSurfaceVariant = Color(0xFF41484D),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF0F4F7),
        surfaceContainer = Color(0xFFEAEFF2),
        surfaceContainerHigh = Color(0xFFE4E9EC),
        surfaceContainerHighest = Color(0xFFDFE4E7),
        outline = Color(0xFF71787D),
        outlineVariant = Color(0xFFC0C7CD),
    )

    private val OceanDark = darkColorScheme(
        primary = Color(0xFF8BCEEC),
        onPrimary = Color(0xFF003549),
        primaryContainer = Color(0xFF004C69),
        onPrimaryContainer = Color(0xFFCBE6F7),
        secondary = Color(0xFFB4CAD6),
        onSecondary = Color(0xFF1F333D),
        secondaryContainer = Color(0xFF364954),
        onSecondaryContainer = Color(0xFFD0E6F2),
        tertiary = Color(0xFFC6C2EA),
        onTertiary = Color(0xFF2E2D4D),
        tertiaryContainer = Color(0xFF454364),
        onTertiaryContainer = Color(0xFFE3DFFF),
        surface = Color(0xFF101417),
        onSurface = Color(0xFFDFE3E6),
        surfaceVariant = Color(0xFF41484D),
        onSurfaceVariant = Color(0xFFC0C7CD),
        surfaceContainerLowest = Color(0xFF0B0F11),
        surfaceContainerLow = Color(0xFF171C1F),
        surfaceContainer = Color(0xFF1C2023),
        surfaceContainerHigh = Color(0xFF262B2E),
        surfaceContainerHighest = Color(0xFF313538),
        outline = Color(0xFF8B9297),
        outlineVariant = Color(0xFF41484D),
    )

    private val ForestLight = lightColorScheme(
        primary = Color(0xFF2F6A4A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFB4F1C9),
        onPrimaryContainer = Color(0xFF002111),
        secondary = Color(0xFF4F6355),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD2E8D6),
        onSecondaryContainer = Color(0xFF0D1F14),
        tertiary = Color(0xFF3B6470),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFBFE9F8),
        onTertiaryContainer = Color(0xFF001F27),
        surface = Color(0xFFF6FBF6),
        onSurface = Color(0xFF181D19),
        surfaceVariant = Color(0xFFDCE5DC),
        onSurfaceVariant = Color(0xFF414942),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF0F5F0),
        surfaceContainer = Color(0xFFEAEFEA),
        surfaceContainerHigh = Color(0xFFE4EAE4),
        surfaceContainerHighest = Color(0xFFDFE4DF),
        outline = Color(0xFF717972),
        outlineVariant = Color(0xFFC0C9C0),
    )

    private val ForestDark = darkColorScheme(
        primary = Color(0xFF99D5AE),
        onPrimary = Color(0xFF003920),
        primaryContainer = Color(0xFF145133),
        onPrimaryContainer = Color(0xFFB4F1C9),
        secondary = Color(0xFFB6CCBA),
        onSecondary = Color(0xFF223528),
        secondaryContainer = Color(0xFF384B3E),
        onSecondaryContainer = Color(0xFFD2E8D6),
        tertiary = Color(0xFFA3CDDB),
        onTertiary = Color(0xFF033541),
        tertiaryContainer = Color(0xFF224C58),
        onTertiaryContainer = Color(0xFFBFE9F8),
        surface = Color(0xFF101511),
        onSurface = Color(0xFFDFE4DF),
        surfaceVariant = Color(0xFF414942),
        onSurfaceVariant = Color(0xFFC0C9C0),
        surfaceContainerLowest = Color(0xFF0B0F0C),
        surfaceContainerLow = Color(0xFF181D19),
        surfaceContainer = Color(0xFF1C211D),
        surfaceContainerHigh = Color(0xFF262B27),
        surfaceContainerHighest = Color(0xFF313632),
        outline = Color(0xFF8A938B),
        outlineVariant = Color(0xFF414942),
    )

    private val IndigoLight = lightColorScheme(
        primary = Color(0xFF4E56A3),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFE0E0FF),
        onPrimaryContainer = Color(0xFF060E5D),
        secondary = Color(0xFF5B5D72),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE0E0F9),
        onSecondaryContainer = Color(0xFF181A2C),
        tertiary = Color(0xFF77536C),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFD7F0),
        onTertiaryContainer = Color(0xFF2D1227),
        surface = Color(0xFFFBF8FF),
        onSurface = Color(0xFF1B1B21),
        surfaceVariant = Color(0xFFE3E1EC),
        onSurfaceVariant = Color(0xFF46464F),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF5F2FA),
        surfaceContainer = Color(0xFFEFEDF5),
        surfaceContainerHigh = Color(0xFFE9E7EF),
        surfaceContainerHighest = Color(0xFFE3E1E9),
        outline = Color(0xFF777680),
        outlineVariant = Color(0xFFC7C5D0),
    )

    private val IndigoDark = darkColorScheme(
        primary = Color(0xFFBDC2FF),
        onPrimary = Color(0xFF1E2672),
        primaryContainer = Color(0xFF363E89),
        onPrimaryContainer = Color(0xFFE0E0FF),
        secondary = Color(0xFFC4C5DD),
        onSecondary = Color(0xFF2D2F42),
        secondaryContainer = Color(0xFF434559),
        onSecondaryContainer = Color(0xFFE0E0F9),
        tertiary = Color(0xFFE6B9D6),
        onTertiary = Color(0xFF45263D),
        tertiaryContainer = Color(0xFF5D3C54),
        onTertiaryContainer = Color(0xFFFFD7F0),
        surface = Color(0xFF12131A),
        onSurface = Color(0xFFE3E1E9),
        surfaceVariant = Color(0xFF46464F),
        onSurfaceVariant = Color(0xFFC7C5D0),
        surfaceContainerLowest = Color(0xFF0D0E14),
        surfaceContainerLow = Color(0xFF1B1B21),
        surfaceContainer = Color(0xFF1F1F26),
        surfaceContainerHigh = Color(0xFF292930),
        surfaceContainerHighest = Color(0xFF34343B),
        outline = Color(0xFF91909A),
        outlineVariant = Color(0xFF46464F),
    )

    private val TerracottaLight = lightColorScheme(
        primary = Color(0xFF9A4523),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFFDBD0),
        onPrimaryContainer = Color(0xFF390C00),
        secondary = Color(0xFF77574D),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFFFDBD0),
        onSecondaryContainer = Color(0xFF2C150E),
        tertiary = Color(0xFF6B5D2F),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFF5E1A7),
        onTertiaryContainer = Color(0xFF231B00),
        surface = Color(0xFFFFF8F6),
        onSurface = Color(0xFF231917),
        surfaceVariant = Color(0xFFF5DDD6),
        onSurfaceVariant = Color(0xFF53433E),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFFF1EC),
        surfaceContainer = Color(0xFFFCEAE5),
        surfaceContainerHigh = Color(0xFFF6E4DF),
        surfaceContainerHighest = Color(0xFFF0DFDA),
        outline = Color(0xFF85736E),
        outlineVariant = Color(0xFFD8C2BC),
    )

    private val TerracottaDark = darkColorScheme(
        primary = Color(0xFFFFB59E),
        onPrimary = Color(0xFF5C1900),
        primaryContainer = Color(0xFF7C2E0E),
        onPrimaryContainer = Color(0xFFFFDBD0),
        secondary = Color(0xFFE7BDB1),
        onSecondary = Color(0xFF442A22),
        secondaryContainer = Color(0xFF5D4037),
        onSecondaryContainer = Color(0xFFFFDBD0),
        tertiary = Color(0xFFD8C58D),
        onTertiary = Color(0xFF3B2F05),
        tertiaryContainer = Color(0xFF52451A),
        onTertiaryContainer = Color(0xFFF5E1A7),
        surface = Color(0xFF1A110F),
        onSurface = Color(0xFFF0DFDA),
        surfaceVariant = Color(0xFF53433E),
        onSurfaceVariant = Color(0xFFD8C2BC),
        surfaceContainerLowest = Color(0xFF140C0A),
        surfaceContainerLow = Color(0xFF231917),
        surfaceContainer = Color(0xFF271D1B),
        surfaceContainerHigh = Color(0xFF322825),
        surfaceContainerHighest = Color(0xFF3D322F),
        outline = Color(0xFFA08C87),
        outlineVariant = Color(0xFF53433E),
    )

    private val GraphiteLight = lightColorScheme(
        primary = Color(0xFF4A4E54),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDFE3EA),
        onPrimaryContainer = Color(0xFF15181C),
        secondary = Color(0xFF5C6066),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE2E6EC),
        onSecondaryContainer = Color(0xFF191C20),
        tertiary = Color(0xFF605B67),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE7DFEE),
        onTertiaryContainer = Color(0xFF1D1923),
        surface = Color(0xFFF9F9FA),
        onSurface = Color(0xFF1A1C1E),
        surfaceVariant = Color(0xFFE1E2E5),
        onSurfaceVariant = Color(0xFF44474B),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF3F4F6),
        surfaceContainer = Color(0xFFEDEEF0),
        surfaceContainerHigh = Color(0xFFE7E8EA),
        surfaceContainerHighest = Color(0xFFE1E2E5),
        outline = Color(0xFF74777B),
        outlineVariant = Color(0xFFC4C6CA),
    )

    private val GraphiteDark = darkColorScheme(
        primary = Color(0xFFC5CAD1),
        onPrimary = Color(0xFF212428),
        primaryContainer = Color(0xFF383C42),
        onPrimaryContainer = Color(0xFFDFE3EA),
        secondary = Color(0xFFC6CACF),
        onSecondary = Color(0xFF2D3035),
        secondaryContainer = Color(0xFF44474D),
        onSecondaryContainer = Color(0xFFE2E6EC),
        tertiary = Color(0xFFCBC3D2),
        onTertiary = Color(0xFF322D38),
        tertiaryContainer = Color(0xFF48434F),
        onTertiaryContainer = Color(0xFFE7DFEE),
        surface = Color(0xFF121315),
        onSurface = Color(0xFFE2E3E5),
        surfaceVariant = Color(0xFF44474B),
        onSurfaceVariant = Color(0xFFC4C6CA),
        surfaceContainerLowest = Color(0xFF0D0E10),
        surfaceContainerLow = Color(0xFF1A1C1E),
        surfaceContainer = Color(0xFF1E2022),
        surfaceContainerHigh = Color(0xFF282A2D),
        surfaceContainerHighest = Color(0xFF333538),
        outline = Color(0xFF8E9195),
        outlineVariant = Color(0xFF44474B),
    )
}
