package dev.fraggelabs.smail.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import dev.fraggelabs.smail.domain.model.ThemeAccent

data class AccentSwatchPreview(
    val primary: Color,
    val secondary: Color,
    val label: String,
    val isGradient: Boolean = false,
)

object SmailColorPalettes {

    fun colorScheme(accent: ThemeAccent, darkTheme: Boolean): ColorScheme {
        val (light, dark) = schemesByAccent.getValue(accent)
        return if (darkTheme) dark else light
    }

    private val schemesByAccent: Map<ThemeAccent, Pair<ColorScheme, ColorScheme>> by lazy {
        mapOf(
            ThemeAccent.OCEAN to (OceanLight to OceanDark),
            ThemeAccent.FOREST to (ForestLight to ForestDark),
            ThemeAccent.INDIGO to (IndigoLight to IndigoDark),
            ThemeAccent.TERRACOTTA to (EmberLight to EmberDark),
            ThemeAccent.GRAPHITE to (GraphiteLight to GraphiteDark),
            ThemeAccent.SOLAR to (SolarLight to SolarDark),
            ThemeAccent.NEON to (NeonLight to NeonDark),
            ThemeAccent.SUNSET to (SunsetLight to SunsetDark),
            ThemeAccent.AURORA to (AuroraLight to AuroraDark),
            ThemeAccent.HYPER to (HyperLight to HyperDark),
        )
    }

    fun backdropBrush(accent: ThemeAccent, darkTheme: Boolean): Brush? = when (accent) {
        ThemeAccent.SOLAR -> Brush.verticalGradient(
            if (darkTheme) {
                listOf(Color(0xFF1D2200), Color(0xFF0E2604), Color(0xFF061603))
            } else {
                listOf(Color(0xFFFFF200), Color(0xFFD9FF00), Color(0xFF7DFF1A))
            },
        )
        ThemeAccent.NEON -> Brush.verticalGradient(
            if (darkTheme) {
                listOf(Color(0xFF060414), Color(0xFF15062E), Color(0xFF041D29))
            } else {
                listOf(Color(0xFFB8FFF4), Color(0xFFD2E4FF), Color(0xFFE9C7FF))
            },
        )
        ThemeAccent.SUNSET -> Brush.verticalGradient(
            if (darkTheme) {
                listOf(Color(0xFF280B18), Color(0xFF2F120A), Color(0xFF1B090C))
            } else {
                listOf(Color(0xFFFFD13B), Color(0xFFFF7A59), Color(0xFFFF4287))
            },
        )
        ThemeAccent.AURORA -> Brush.verticalGradient(
            if (darkTheme) {
                listOf(Color(0xFF031C26), Color(0xFF0B1738), Color(0xFF1B0B36))
            } else {
                listOf(Color(0xFF42F5DE), Color(0xFF4DB8FF), Color(0xFF7879FF))
            },
        )
        ThemeAccent.HYPER -> Brush.verticalGradient(
            if (darkTheme) {
                listOf(Color(0xFF240622), Color(0xFF160836), Color(0xFF0A0D2E))
            } else {
                listOf(Color(0xFFFF6ED4), Color(0xFFC06BFF), Color(0xFF6B7BFF))
            },
        )
        else -> null
    }

    fun preview(accent: ThemeAccent): AccentSwatchPreview = when (accent) {
        ThemeAccent.OCEAN -> AccentSwatchPreview(Color(0xFF00648A), Color(0xFF6FD6FF), "Ocean")
        ThemeAccent.FOREST -> AccentSwatchPreview(Color(0xFF0E7A45), Color(0xFF6CE6A0), "Forest")
        ThemeAccent.INDIGO -> AccentSwatchPreview(Color(0xFF3D4CE0), Color(0xFFA7B2FF), "Indigo")
        ThemeAccent.TERRACOTTA -> AccentSwatchPreview(Color(0xFFC6361D), Color(0xFFFFA58C), "Ember")
        ThemeAccent.GRAPHITE -> AccentSwatchPreview(Color(0xFF45494F), Color(0xFFC5CAD1), "Graphite")
        ThemeAccent.SOLAR -> AccentSwatchPreview(Color(0xFFFFF200), Color(0xFF7DFF1A), "Solar", isGradient = true)
        ThemeAccent.NEON -> AccentSwatchPreview(Color(0xFF00F5FF), Color(0xFFFF1CF7), "Neon", isGradient = true)
        ThemeAccent.SUNSET -> AccentSwatchPreview(Color(0xFFFFC42E), Color(0xFFFF3D7F), "Sunset", isGradient = true)
        ThemeAccent.AURORA -> AccentSwatchPreview(Color(0xFF00E5CC), Color(0xFF6C72FF), "Aurora", isGradient = true)
        ThemeAccent.HYPER -> AccentSwatchPreview(Color(0xFFFF4DC4), Color(0xFF6C3BFF), "Hyper", isGradient = true)
    }

    private val OceanLight = lightColorScheme(
        primary = Color(0xFF00648A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFC4E8FF),
        onPrimaryContainer = Color(0xFF001E2C),
        secondary = Color(0xFF3B6275),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFC8E7F8),
        onSecondaryContainer = Color(0xFF051F2B),
        tertiary = Color(0xFF565799),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE0E0FF),
        onTertiaryContainer = Color(0xFF11124C),
        surface = Color(0xFFF3F8FB),
        onSurface = Color(0xFF141B1F),
        surfaceVariant = Color(0xFFD7E3EA),
        onSurfaceVariant = Color(0xFF3C474E),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFECF4F8),
        surfaceContainer = Color(0xFFE5EEF4),
        surfaceContainerHigh = Color(0xFFDEE9F0),
        surfaceContainerHighest = Color(0xFFD6E3EC),
        outline = Color(0xFF6C7880),
        outlineVariant = Color(0xFFB5C4CE),
    )

    private val OceanDark = darkColorScheme(
        primary = Color(0xFF6FD6FF),
        onPrimary = Color(0xFF003549),
        primaryContainer = Color(0xFF004D6B),
        onPrimaryContainer = Color(0xFFC4E8FF),
        secondary = Color(0xFFA7CDE0),
        onSecondary = Color(0xFF0C3445),
        secondaryContainer = Color(0xFF244A5C),
        onSecondaryContainer = Color(0xFFC8E7F8),
        tertiary = Color(0xFFC0C1FF),
        onTertiary = Color(0xFF272867),
        tertiaryContainer = Color(0xFF3E3F7F),
        onTertiaryContainer = Color(0xFFE0E0FF),
        surface = Color(0xFF0E1418),
        onSurface = Color(0xFFE2E8EC),
        surfaceVariant = Color(0xFF3C474E),
        onSurfaceVariant = Color(0xFFBDC9D1),
        surfaceContainerLowest = Color(0xFF090F12),
        surfaceContainerLow = Color(0xFF151C21),
        surfaceContainer = Color(0xFF1B2328),
        surfaceContainerHigh = Color(0xFF242D33),
        surfaceContainerHighest = Color(0xFF2E383F),
        outline = Color(0xFF84919A),
        outlineVariant = Color(0xFF3D4B54),
    )

    private val ForestLight = lightColorScheme(
        primary = Color(0xFF0E7A45),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFA6F5C4),
        onPrimaryContainer = Color(0xFF00210F),
        secondary = Color(0xFF3E6850),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFC5EDD3),
        onSecondaryContainer = Color(0xFF072113),
        tertiary = Color(0xFF22697A),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFB4EBFA),
        onTertiaryContainer = Color(0xFF001F27),
        surface = Color(0xFFF3FAF5),
        onSurface = Color(0xFF141D17),
        surfaceVariant = Color(0xFFD7E6DB),
        onSurfaceVariant = Color(0xFF3C4B41),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFECF6EE),
        surfaceContainer = Color(0xFFE5F0E8),
        surfaceContainerHigh = Color(0xFFDEEBE2),
        surfaceContainerHighest = Color(0xFFD6E5DA),
        outline = Color(0xFF6B7B70),
        outlineVariant = Color(0xFFB4C6B9),
    )

    private val ForestDark = darkColorScheme(
        primary = Color(0xFF6CE6A0),
        onPrimary = Color(0xFF00391D),
        primaryContainer = Color(0xFF00522C),
        onPrimaryContainer = Color(0xFFA6F5C4),
        secondary = Color(0xFFA7D2B7),
        onSecondary = Color(0xFF103824),
        secondaryContainer = Color(0xFF274F39),
        onSecondaryContainer = Color(0xFFC5EDD3),
        tertiary = Color(0xFF96D1E2),
        onTertiary = Color(0xFF003642),
        tertiaryContainer = Color(0xFF044F5E),
        onTertiaryContainer = Color(0xFFB4EBFA),
        surface = Color(0xFF0E1510),
        onSurface = Color(0xFFE1E8E2),
        surfaceVariant = Color(0xFF3C4B41),
        onSurfaceVariant = Color(0xFFBDCCBF),
        surfaceContainerLowest = Color(0xFF090F0B),
        surfaceContainerLow = Color(0xFF151E18),
        surfaceContainer = Color(0xFF1B241E),
        surfaceContainerHigh = Color(0xFF242F27),
        surfaceContainerHighest = Color(0xFF2E3A32),
        outline = Color(0xFF839488),
        outlineVariant = Color(0xFF3D4E42),
    )

    private val IndigoLight = lightColorScheme(
        primary = Color(0xFF3D4CE0),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDDE0FF),
        onPrimaryContainer = Color(0xFF040D6B),
        secondary = Color(0xFF545880),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDDDEFA),
        onSecondaryContainer = Color(0xFF11153A),
        tertiary = Color(0xFF884582),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFD6F8),
        onTertiaryContainer = Color(0xFF360037),
        surface = Color(0xFFF8F7FF),
        onSurface = Color(0xFF171824),
        surfaceVariant = Color(0xFFE0DFF0),
        onSurfaceVariant = Color(0xFF434456),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF1F0FA),
        surfaceContainer = Color(0xFFEAEAF5),
        surfaceContainerHigh = Color(0xFFE3E2F0),
        surfaceContainerHighest = Color(0xFFDCDCEB),
        outline = Color(0xFF737488),
        outlineVariant = Color(0xFFC0C0D4),
    )

    private val IndigoDark = darkColorScheme(
        primary = Color(0xFFA7B2FF),
        onPrimary = Color(0xFF0B198A),
        primaryContainer = Color(0xFF2332BF),
        onPrimaryContainer = Color(0xFFDDE0FF),
        secondary = Color(0xFFBEC1EA),
        onSecondary = Color(0xFF25294F),
        secondaryContainer = Color(0xFF3C4067),
        onSecondaryContainer = Color(0xFFDDDEFA),
        tertiary = Color(0xFFF7AEED),
        onTertiary = Color(0xFF52134F),
        tertiaryContainer = Color(0xFF6D2C68),
        onTertiaryContainer = Color(0xFFFFD6F8),
        surface = Color(0xFF10111C),
        onSurface = Color(0xFFE4E4F0),
        surfaceVariant = Color(0xFF434456),
        onSurfaceVariant = Color(0xFFC4C4D8),
        surfaceContainerLowest = Color(0xFF0A0B14),
        surfaceContainerLow = Color(0xFF171825),
        surfaceContainer = Color(0xFF1D1E2C),
        surfaceContainerHigh = Color(0xFF272838),
        surfaceContainerHighest = Color(0xFF323345),
        outline = Color(0xFF8D8EA3),
        outlineVariant = Color(0xFF44455C),
    )

    private val EmberLight = lightColorScheme(
        primary = Color(0xFFC6361D),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFFDAD2),
        onPrimaryContainer = Color(0xFF410400),
        secondary = Color(0xFF7D5246),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFFFDAD0),
        onSecondaryContainer = Color(0xFF2F140C),
        tertiary = Color(0xFF8B5D00),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFDEA8),
        onTertiaryContainer = Color(0xFF2C1B00),
        surface = Color(0xFFFFF7F5),
        onSurface = Color(0xFF221816),
        surfaceVariant = Color(0xFFF4DCD6),
        onSurfaceVariant = Color(0xFF53413C),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFFEFEA),
        surfaceContainer = Color(0xFFFCE7E1),
        surfaceContainerHigh = Color(0xFFF6DFD9),
        surfaceContainerHighest = Color(0xFFF0D8D1),
        outline = Color(0xFF86716B),
        outlineVariant = Color(0xFFD9C0B9),
    )

    private val EmberDark = darkColorScheme(
        primary = Color(0xFFFF9A84),
        onPrimary = Color(0xFF660F00),
        primaryContainer = Color(0xFF961E07),
        onPrimaryContainer = Color(0xFFFFDAD2),
        secondary = Color(0xFFEBB8AA),
        onSecondary = Color(0xFF48251C),
        secondaryContainer = Color(0xFF623B30),
        onSecondaryContainer = Color(0xFFFFDAD0),
        tertiary = Color(0xFFFFC15E),
        onTertiary = Color(0xFF482E00),
        tertiaryContainer = Color(0xFF684400),
        onTertiaryContainer = Color(0xFFFFDEA8),
        surface = Color(0xFF1A100E),
        onSurface = Color(0xFFF2DFDA),
        surfaceVariant = Color(0xFF53413C),
        onSurfaceVariant = Color(0xFFD9C0B9),
        surfaceContainerLowest = Color(0xFF130B09),
        surfaceContainerLow = Color(0xFF231715),
        surfaceContainer = Color(0xFF291C19),
        surfaceContainerHigh = Color(0xFF342522),
        surfaceContainerHighest = Color(0xFF40302C),
        outline = Color(0xFFA28A84),
        outlineVariant = Color(0xFF57433E),
    )

    private val GraphiteLight = lightColorScheme(
        primary = Color(0xFF3E4248),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDCE1E8),
        onPrimaryContainer = Color(0xFF111418),
        secondary = Color(0xFF585C62),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE1E5EB),
        onSecondaryContainer = Color(0xFF16191D),
        tertiary = Color(0xFF5B5568),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE5DDF0),
        onTertiaryContainer = Color(0xFF191524),
        surface = Color(0xFFF6F7F9),
        onSurface = Color(0xFF17191C),
        surfaceVariant = Color(0xFFE0E2E6),
        onSurfaceVariant = Color(0xFF42464B),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF0F2F5),
        surfaceContainer = Color(0xFFE9ECF0),
        surfaceContainerHigh = Color(0xFFE2E5EA),
        surfaceContainerHighest = Color(0xFFDBDDE3),
        outline = Color(0xFF71757B),
        outlineVariant = Color(0xFFBEC2C8),
    )

    private val GraphiteDark = darkColorScheme(
        primary = Color(0xFFD0D5DC),
        onPrimary = Color(0xFF1C1F24),
        primaryContainer = Color(0xFF363A40),
        onPrimaryContainer = Color(0xFFDCE1E8),
        secondary = Color(0xFFC4C8CE),
        onSecondary = Color(0xFF2B2E33),
        secondaryContainer = Color(0xFF42464C),
        onSecondaryContainer = Color(0xFFE1E5EB),
        tertiary = Color(0xFFCCC2D9),
        onTertiary = Color(0xFF312B3C),
        tertiaryContainer = Color(0xFF484154),
        onTertiaryContainer = Color(0xFFE5DDF0),
        surface = Color(0xFF101214),
        onSurface = Color(0xFFE4E6E9),
        surfaceVariant = Color(0xFF42464B),
        onSurfaceVariant = Color(0xFFC3C6CC),
        surfaceContainerLowest = Color(0xFF0A0C0E),
        surfaceContainerLow = Color(0xFF181A1D),
        surfaceContainer = Color(0xFF1E2024),
        surfaceContainerHigh = Color(0xFF282B30),
        surfaceContainerHighest = Color(0xFF33363C),
        outline = Color(0xFF8C9096),
        outlineVariant = Color(0xFF454950),
    )

    // Inspired by vivid electric yellow -> acid lime gradient with razor-sharp black contrast.
    private val SolarLight = lightColorScheme(
        primary = Color(0xFF216E00),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFC8FF70),
        onPrimaryContainer = Color(0xFF0D2600),
        secondary = Color(0xFF4A5E00),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE6FA7D),
        onSecondaryContainer = Color(0xFF161E00),
        tertiary = Color(0xFF006B47),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFF9DF7C8),
        onTertiaryContainer = Color(0xFF002114),
        background = Color(0xFFFFF200),
        onBackground = Color(0xFF111400),
        surface = Color(0xFFFCFFE6),
        onSurface = Color(0xFF111400),
        surfaceVariant = Color(0xFFE6F0B4),
        onSurfaceVariant = Color(0xFF343C10),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF7FCE0),
        surfaceContainer = Color(0xFFF0F8CC),
        surfaceContainerHigh = Color(0xFFE9F5B8),
        surfaceContainerHighest = Color(0xFFE0F0A0),
        outline = Color(0xFF5A661C),
        outlineVariant = Color(0xFF8EA133),
    )

    private val SolarDark = darkColorScheme(
        primary = Color(0xFFD8FF2A),
        onPrimary = Color(0xFF152000),
        primaryContainer = Color(0xFF354D00),
        onPrimaryContainer = Color(0xFFE9FF7A),
        secondary = Color(0xFF8EFF4A),
        onSecondary = Color(0xFF0C2600),
        secondaryContainer = Color(0xFF1E4A00),
        onSecondaryContainer = Color(0xFFC8FF9B),
        tertiary = Color(0xFFFFEB3B),
        onTertiary = Color(0xFF2B2400),
        tertiaryContainer = Color(0xFF4D4200),
        onTertiaryContainer = Color(0xFFFFF6A8),
        background = Color(0xFF141800),
        onBackground = Color(0xFFF2F7D4),
        surface = Color(0xFF121704),
        onSurface = Color(0xFFF2F7D4),
        surfaceVariant = Color(0xFF364212),
        onSurfaceVariant = Color(0xFFC9D98F),
        surfaceContainerLowest = Color(0xFF0B0E02),
        surfaceContainerLow = Color(0xFF192106),
        surfaceContainer = Color(0xFF212B09),
        surfaceContainerHigh = Color(0xFF2B380D),
        surfaceContainerHighest = Color(0xFF364612),
        outline = Color(0xFF8DA63D),
        outlineVariant = Color(0xFF4E611B),
    )

    // Bold cyber neon: screaming cyan + electric magenta + high-contrast surfaces.
    private val NeonLight = lightColorScheme(
        primary = Color(0xFFB000E8),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFF3C8FF),
        onPrimaryContainer = Color(0xFF330047),
        secondary = Color(0xFF007E99),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFF9BF3FF),
        onSecondaryContainer = Color(0xFF00242D),
        tertiary = Color(0xFF267D00),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFB8FF8A),
        onTertiaryContainer = Color(0xFF0A2600),
        background = Color(0xFFB8FFF4),
        onBackground = Color(0xFF0D061A),
        surface = Color(0xFFF8F4FF),
        onSurface = Color(0xFF0D061A),
        surfaceVariant = Color(0xFFE4D8F8),
        onSurfaceVariant = Color(0xFF3A2D54),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF4EEFF),
        surfaceContainer = Color(0xFFECE2FF),
        surfaceContainerHigh = Color(0xFFE3D5FF),
        surfaceContainerHighest = Color(0xFFD9C7FF),
        outline = Color(0xFF6B5294),
        outlineVariant = Color(0xFF9E7FD1),
    )

    private val NeonDark = darkColorScheme(
        primary = Color(0xFF00F5FF),
        onPrimary = Color(0xFF002024),
        primaryContainer = Color(0xFF004F59),
        onPrimaryContainer = Color(0xFF9BF9FF),
        secondary = Color(0xFFFF42F8),
        onSecondary = Color(0xFF3B003A),
        secondaryContainer = Color(0xFF6B0069),
        onSecondaryContainer = Color(0xFFFFC7FD),
        tertiary = Color(0xFFB8FF00),
        onTertiary = Color(0xFF192600),
        tertiaryContainer = Color(0xFF344F00),
        onTertiaryContainer = Color(0xFFE1FF8A),
        background = Color(0xFF070414),
        onBackground = Color(0xFFF1EEFF),
        surface = Color(0xFF0C081E),
        onSurface = Color(0xFFF1EEFF),
        surfaceVariant = Color(0xFF2B1F4E),
        onSurfaceVariant = Color(0xFFC8BCEB),
        surfaceContainerLowest = Color(0xFF060412),
        surfaceContainerLow = Color(0xFF130D2B),
        surfaceContainer = Color(0xFF1A1238),
        surfaceContainerHigh = Color(0xFF24194A),
        surfaceContainerHighest = Color(0xFF30225E),
        outline = Color(0xFF7B68B8),
        outlineVariant = Color(0xFF473580),
    )

    // Vivid tangerine -> hot coral-pink gradient.
    private val SunsetLight = lightColorScheme(
        primary = Color(0xFFD4145A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFFD0DF),
        onPrimaryContainer = Color(0xFF400018),
        secondary = Color(0xFFC44D00),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFFFDCC4),
        onSecondaryContainer = Color(0xFF381200),
        tertiary = Color(0xFF8C4E00),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFDFB8),
        onTertiaryContainer = Color(0xFF2C1600),
        background = Color(0xFFFFD13B),
        onBackground = Color(0xFF230A11),
        surface = Color(0xFFFFF8F6),
        onSurface = Color(0xFF230A11),
        surfaceVariant = Color(0xFFFCDCD8),
        onSurfaceVariant = Color(0xFF59343A),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFFF1EE),
        surfaceContainer = Color(0xFFFFE8E4),
        surfaceContainerHigh = Color(0xFFFFDFDA),
        surfaceContainerHighest = Color(0xFFFFD5CE),
        outline = Color(0xFF9E5A63),
        outlineVariant = Color(0xFFD9959E),
    )

    private val SunsetDark = darkColorScheme(
        primary = Color(0xFFFF6B96),
        onPrimary = Color(0xFF4C001C),
        primaryContainer = Color(0xFF8A0E39),
        onPrimaryContainer = Color(0xFFFFD0DF),
        secondary = Color(0xFFFFB24D),
        onSecondary = Color(0xFF3D2000),
        secondaryContainer = Color(0xFF693900),
        onSecondaryContainer = Color(0xFFFFDFB8),
        tertiary = Color(0xFFFF8C66),
        onTertiary = Color(0xFF4D1500),
        tertiaryContainer = Color(0xFF7D2709),
        onTertiaryContainer = Color(0xFFFFDAD0),
        background = Color(0xFF200912),
        onBackground = Color(0xFFFFECEF),
        surface = Color(0xFF1D0B12),
        onSurface = Color(0xFFFFECEF),
        surfaceVariant = Color(0xFF4F2834),
        onSurfaceVariant = Color(0xFFE6BAC4),
        surfaceContainerLowest = Color(0xFF14060B),
        surfaceContainerLow = Color(0xFF261018),
        surfaceContainer = Color(0xFF301620),
        surfaceContainerHigh = Color(0xFF3C1D29),
        surfaceContainerHighest = Color(0xFF4A2533),
        outline = Color(0xFFA86C7B),
        outlineVariant = Color(0xFF663847),
    )

    // Electric turquoise -> royal blue-violet northern lights gradient.
    private val AuroraLight = lightColorScheme(
        primary = Color(0xFF006E63),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFF9CF7E8),
        onPrimaryContainer = Color(0xFF00211D),
        secondary = Color(0xFF3B4EE0),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD9DFFF),
        onSecondaryContainer = Color(0xFF040E6B),
        tertiary = Color(0xFF00658F),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFC2E8FF),
        onTertiaryContainer = Color(0xFF001E2E),
        background = Color(0xFF42F5DE),
        onBackground = Color(0xFF051A22),
        surface = Color(0xFFF3FCFC),
        onSurface = Color(0xFF051A22),
        surfaceVariant = Color(0xFFD2ECF0),
        onSurfaceVariant = Color(0xFF2B4B54),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFECF9FA),
        surfaceContainer = Color(0xFFE2F5F7),
        surfaceContainerHigh = Color(0xFFD8F0F4),
        surfaceContainerHighest = Color(0xFFCEEAF0),
        outline = Color(0xFF4B7A85),
        outlineVariant = Color(0xFF83B8C4),
    )

    private val AuroraDark = darkColorScheme(
        primary = Color(0xFF2BFFDC),
        onPrimary = Color(0xFF002621),
        primaryContainer = Color(0xFF005248),
        onPrimaryContainer = Color(0xFF9CF7E8),
        secondary = Color(0xFF9EAAFF),
        onSecondary = Color(0xFF0D1B82),
        secondaryContainer = Color(0xFF2637B5),
        onSecondaryContainer = Color(0xFFD9DFFF),
        tertiary = Color(0xFF66D4FF),
        onTertiary = Color(0xFF00354C),
        tertiaryContainer = Color(0xFF004E6E),
        onTertiaryContainer = Color(0xFFC2E8FF),
        background = Color(0xFF041620),
        onBackground = Color(0xFFE5FAFC),
        surface = Color(0xFF071722),
        onSurface = Color(0xFFE5FAFC),
        surfaceVariant = Color(0xFF1F3E4D),
        onSurfaceVariant = Color(0xFFB4DAE6),
        surfaceContainerLowest = Color(0xFF030F17),
        surfaceContainerLow = Color(0xFF0C202E),
        surfaceContainer = Color(0xFF112838),
        surfaceContainerHigh = Color(0xFF193347),
        surfaceContainerHighest = Color(0xFF224057),
        outline = Color(0xFF5D8DA3),
        outlineVariant = Color(0xFF2D5369),
    )

    // Electric hot-pink -> ultraviolet gradient.
    private val HyperLight = lightColorScheme(
        primary = Color(0xFFA800C4),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFCC7FF),
        onPrimaryContainer = Color(0xFF390045),
        secondary = Color(0xFF5333E6),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE1D8FF),
        onSecondaryContainer = Color(0xFF180066),
        tertiary = Color(0xFFD4006A),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFD1E4),
        onTertiaryContainer = Color(0xFF40001D),
        background = Color(0xFFFF6ED4),
        onBackground = Color(0xFF1E0524),
        surface = Color(0xFFFFF5FC),
        onSurface = Color(0xFF1E0524),
        surfaceVariant = Color(0xFFF3D6F5),
        onSurfaceVariant = Color(0xFF4F2B54),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFCEEFF),
        surfaceContainer = Color(0xFFF7E3FC),
        surfaceContainerHigh = Color(0xFFF1D7FA),
        surfaceContainerHighest = Color(0xFFEBCBF7),
        outline = Color(0xFF8C4E94),
        outlineVariant = Color(0xFFC487CC),
    )

    private val HyperDark = darkColorScheme(
        primary = Color(0xFFFF6BE6),
        onPrimary = Color(0xFF4A0040),
        primaryContainer = Color(0xFF7D006D),
        onPrimaryContainer = Color(0xFFFCC7FF),
        secondary = Color(0xFFB79CFF),
        onSecondary = Color(0xFF24007A),
        secondaryContainer = Color(0xFF3D19B8),
        onSecondaryContainer = Color(0xFFE1D8FF),
        tertiary = Color(0xFFFF7AB8),
        onTertiary = Color(0xFF4D0024),
        tertiaryContainer = Color(0xFF870040),
        onTertiaryContainer = Color(0xFFFFD1E4),
        background = Color(0xFF1B061E),
        onBackground = Color(0xFFFAEBF9),
        surface = Color(0xFF18071E),
        onSurface = Color(0xFFFAEBF9),
        surfaceVariant = Color(0xFF46224F),
        onSurfaceVariant = Color(0xFFDEB7E6),
        surfaceContainerLowest = Color(0xFF110414),
        surfaceContainerLow = Color(0xFF220D2A),
        surfaceContainer = Color(0xFF2B1236),
        surfaceContainerHigh = Color(0xFF361945),
        surfaceContainerHighest = Color(0xFF432154),
        outline = Color(0xFF9E64B0),
        outlineVariant = Color(0xFF5D316B),
    )
}
