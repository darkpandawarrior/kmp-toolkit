package com.siddharth.kmp.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp

/**
 * Android 12+ wallpaper-derived dynamic colour scheme, or null when unsupported (older OS, and
 * every non-Android target). Implemented per platform.
 */
@Composable
expect fun systemDynamicColorScheme(darkTheme: Boolean): ColorScheme?

/**
 * Default "square rounded" shape scheme. Every Material 3 component that reads
 * [MaterialTheme.shapes] (Card, chips, menus, text fields, FAB, dialogs, sheets) inherits it, so a
 * direction that wants another corner language passes its own `shapes` instead of editing call sites.
 */
private val BaseShapes =
    Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(16.dp),
    )

/**
 * The palette-layer theme root. Colour resolution, in priority order:
 *
 * 1. **System dynamic colours**, when [useSystemColors] is on and the platform has them (Android 12+
 *    wallpaper colours). The semantic and role layers are then derived from that scheme.
 * 2. **The curated [ThemeVariant]**: a fully hand-tuned [ColorScheme] with AA-checked accent and
 *    container triplets. This is the default path and drives the Material roles, [SemanticColors]
 *    and [RoleColors] together.
 *
 * A single-mode variant (Daybreak is light, Ember is dark) dictates its own luminance and
 * [darkTheme] is ignored. A variant carrying a day or night counterpart (Paper, Ledger, Signal,
 * Instrument, Refined Ember) honours [darkTheme]; see [ThemeVariant.followsSystem].
 *
 * Fonts are host-supplied: pass [typography] built from your own families (see [paperTypography]).
 * The toolkit never bundles a typeface.
 *
 * @param variant the curated theme to apply.
 * @param typography the type scale. Defaults to the scale the variant ships with.
 * @param shapes the corner language. Defaults to the house square-rounded scheme.
 */
@Composable
fun PaletteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    variant: ThemeVariant = ThemeVariant.DEFAULT,
    useSystemColors: Boolean = false,
    typography: Typography = typographyFor(variant),
    shapes: Shapes = BaseShapes,
    content: @Composable () -> Unit,
) {
    val isDark = if (variant.followsSystem) darkTheme else !variant.isLight
    val dynamic = if (useSystemColors) systemDynamicColorScheme(isDark) else null
    val colorScheme = dynamic ?: variant.colorScheme(isDark)

    val semanticColors =
        remember(variant, isDark, dynamic) {
            if (dynamic == null) variant.specFor(isDark).semanticColors() else derivedSemanticColors(dynamic, isDark)
        }
    val roleColors =
        remember(variant, isDark, dynamic, semanticColors) {
            if (dynamic == null) variant.specFor(isDark).roleColors() else derivedRoleColors(dynamic, semanticColors)
        }

    CompositionLocalProvider(
        LocalSemanticColors provides semanticColors,
        LocalRoleColors provides roleColors,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}

/** Bridge for the system-colour path: synthesise semantic tokens from a Material scheme. */
private fun derivedSemanticColors(
    scheme: ColorScheme,
    isDark: Boolean,
): SemanticColors =
    SemanticColors(
        warning = if (isDark) FallbackWarningDark else FallbackWarningLight,
        danger = scheme.error,
        info = if (isDark) FallbackInfoDark else FallbackInfoLight,
        success = if (isDark) FallbackSuccessDark else FallbackSuccessLight,
        accentGlow = scheme.primary,
        accentDim = scheme.inversePrimary,
        border = scheme.outline,
        surfaceRaised = scheme.surfaceContainerHigh,
        surfaceHighest = scheme.surfaceContainerHighest,
        useGlow = isDark,
    )

/**
 * The type scale a design direction ships with. Directions without one fall back to
 * [BaseTypography], so adding a variant never forces a typography decision it has no opinion about.
 */
internal fun typographyFor(variant: ThemeVariant): Typography =
    when (variant) {
        ThemeVariant.LEDGER -> LedgerTypography
        ThemeVariant.SIGNAL -> SignalTypography
        ThemeVariant.PAPER -> PaperTypography
        ThemeVariant.INSTRUMENT -> InstrumentTypography
        ThemeVariant.REFINED_EMBER -> RefinedEmberTypography
        else -> BaseTypography
    }
