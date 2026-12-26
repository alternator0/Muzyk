package pl.muzyk.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import pl.muzyk.app.model.MuzykThemeCatalog
import pl.muzyk.app.model.MuzykThemeDef
import pl.muzyk.app.model.ThemeCatalogView

val LocalMuzykThemeDef: ProvidableCompositionLocal<MuzykThemeDef> = staticCompositionLocalOf {
    MuzykThemeCatalog.findById("classic_light")
}

object MuzykThemeRules {
    fun visibleThemesForStars(totalStars: Int): ThemeCatalogView =
        MuzykThemeCatalog.visibleThemesForStars(totalStars)

    fun mysteryNextThemeHintPl(view: ThemeCatalogView): String? {
        if (view.nextLockedTheme == null) return null
        return "Tajemniczy motyw — jeszcze ${view.starsNeededForNext} ★ do odblokowania"
    }
}

private fun contrastingOnColor(background: Color): Color =
    if (background.luminance() > 0.42f) Color(0xFF0F172A) else Color(0xFFFFFFFF)

private fun MuzykThemeDef.toColorScheme(): ColorScheme {
    val primary = Color(primaryArgb)
    val secondary = Color(secondaryArgb)
    val background = Color(backgroundArgb)
    val surface = Color(surfaceArgb)
    val accent = Color(accentArgb)

    val onPrimary = contrastingOnColor(primary)
    val onSecondary = contrastingOnColor(secondary)
    val onTertiary = contrastingOnColor(accent)

    return if (isDark) {
        val onBackground = Color(0xFFF1F5F9)
        val onSurface = Color(0xFFF8FAFC)
        val onSurfaceVariant = Color(0xFFCBD5E1)
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = lerp(surface, primary, 0.28f),
            onPrimaryContainer = onSurface,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = lerp(surface, secondary, 0.26f),
            onSecondaryContainer = onSurface,
            tertiary = accent,
            onTertiary = onTertiary,
            tertiaryContainer = lerp(surface, accent, 0.24f),
            onTertiaryContainer = onSurface,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = lerp(surface, Color.White, 0.08f),
            onSurfaceVariant = onSurfaceVariant,
            surfaceContainerLowest = background,
            surfaceContainerLow = lerp(background, surface, 0.55f),
            surfaceContainer = surface,
            surfaceContainerHigh = lerp(surface, Color.White, 0.07f),
            surfaceContainerHighest = lerp(surface, Color.White, 0.13f),
            outline = Color(0xFF475569),
            outlineVariant = Color(0xFF334155)
        )
    } else {
        val onBackground = Color(0xFF0F172A)
        val onSurface = Color(0xFF0F172A)
        val onSurfaceVariant = Color(0xFF475569)
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = lerp(surface, primary, 0.16f),
            onPrimaryContainer = onSurface,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = lerp(surface, secondary, 0.16f),
            onSecondaryContainer = onSurface,
            tertiary = accent,
            onTertiary = onTertiary,
            tertiaryContainer = lerp(surface, accent, 0.20f),
            onTertiaryContainer = onSurface,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = lerp(background, primary, 0.08f),
            onSurfaceVariant = onSurfaceVariant,
            surfaceContainerLowest = surface,
            surfaceContainerLow = lerp(surface, background, 0.65f),
            surfaceContainer = background,
            surfaceContainerHigh = lerp(background, primary, 0.07f),
            surfaceContainerHighest = lerp(background, primary, 0.12f),
            outline = Color(0xFF94A3B8),
            outlineVariant = Color(0xFFCBD5E1)
        )
    }
}

@Composable
fun MuzykTheme(
    themeId: String = "classic_light",
    content: @Composable () -> Unit
) {
    val themeDef = remember(themeId) { MuzykThemeCatalog.findById(themeId) }
    val colorScheme = remember(themeDef) { themeDef.toColorScheme() }

    CompositionLocalProvider(LocalMuzykThemeDef provides themeDef) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
