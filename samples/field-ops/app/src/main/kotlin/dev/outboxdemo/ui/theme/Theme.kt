// Theme structure (colour scheme + semantic colours via CompositionLocal + type scale) follows the owner's
// Doori theme: Doori/core/ui/.../theme/MilewayTheme.kt, MilewaySemanticColors.kt and Type.kt.
// The palette is new: deep teal-green, warm neutral surfaces, amber / coral / green / blue-grey for sync states.
package dev.outboxdemo.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** A foreground colour and the soft fill that goes behind it. */
@Immutable
data class Tone(
    val fg: Color,
    val bg: Color,
)

/** Meaning colours that Material's scheme does not have. Same names in light and dark. */
@Immutable
data class StoreColors(
    /** Offline, waiting, saved on the phone. */
    val pending: Tone,
    /** Synced, applied, done. */
    val synced: Tone,
    /** Already applied, ignored safely. */
    val duplicate: Tone,
    /** Conflict, dead letter, needs attention. */
    val attention: Tone,
    /** Syncing right now. */
    val active: Tone,
)

private val LightStoreColors =
    StoreColors(
        pending = Tone(Color(0xFF8A5100), Color(0xFFFFE8C2)),
        synced = Tone(Color(0xFF1B6B36), Color(0xFFD3F0D8)),
        duplicate = Tone(Color(0xFF42566F), Color(0xFFDCE4EE)),
        attention = Tone(Color(0xFFA83A33), Color(0xFFFFDAD4)),
        active = Tone(Color(0xFF0B5F52), Color(0xFFC3EFE4)),
    )

private val DarkStoreColors =
    StoreColors(
        pending = Tone(Color(0xFFFFC266), Color(0xFF4A3300)),
        synced = Tone(Color(0xFF8FDB9F), Color(0xFF0E3A1B)),
        duplicate = Tone(Color(0xFFB6C7DC), Color(0xFF2B3A4D)),
        attention = Tone(Color(0xFFFFB4A8), Color(0xFF5E1A12)),
        active = Tone(Color(0xFF7FD7C2), Color(0xFF00382F)),
    )

val LocalStoreColors = staticCompositionLocalOf { LightStoreColors }

val MaterialTheme.store: StoreColors
    @Composable get() = LocalStoreColors.current

private val LightScheme: ColorScheme =
    lightColorScheme(
        primary = Color(0xFF0F6B5C),
        inversePrimary = Color(0xFF7FD7C2),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFC3EFE4),
        onPrimaryContainer = Color(0xFF00201A),
        secondary = Color(0xFF4A635C),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFCCE8DF),
        onSecondaryContainer = Color(0xFF06201A),
        tertiary = Color(0xFF8A5100),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFE8C2),
        onTertiaryContainer = Color(0xFF2C1700),
        error = Color(0xFFA83A33),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD4),
        onErrorContainer = Color(0xFF410002),
        background = Color(0xFFFAF8F3),
        onBackground = Color(0xFF1C1C18),
        surface = Color(0xFFFAF8F3),
        onSurface = Color(0xFF1C1C18),
        surfaceVariant = Color(0xFFE6E3D8),
        onSurfaceVariant = Color(0xFF4A4A42),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF6F3EC),
        surfaceContainer = Color(0xFFF1EEE6),
        surfaceContainerHigh = Color(0xFFEBE7DE),
        surfaceContainerHighest = Color(0xFFE4E0D6),
        outline = Color(0xFF7A7A6E),
        outlineVariant = Color(0xFFCFCBBE),
    )

private val DarkScheme: ColorScheme =
    darkColorScheme(
        primary = Color(0xFF7FD7C2),
        inversePrimary = Color(0xFF0F6B5C),
        onPrimary = Color(0xFF00382F),
        primaryContainer = Color(0xFF005144),
        onPrimaryContainer = Color(0xFFC3EFE4),
        secondary = Color(0xFFB0CCC3),
        onSecondary = Color(0xFF1C352E),
        secondaryContainer = Color(0xFF334B44),
        onSecondaryContainer = Color(0xFFCCE8DF),
        tertiary = Color(0xFFFFC266),
        onTertiary = Color(0xFF4A2900),
        tertiaryContainer = Color(0xFF4A3300),
        onTertiaryContainer = Color(0xFFFFE8C2),
        error = Color(0xFFFFB4A8),
        onError = Color(0xFF561E18),
        errorContainer = Color(0xFF5E1A12),
        onErrorContainer = Color(0xFFFFDAD4),
        background = Color(0xFF151713),
        onBackground = Color(0xFFE5E2DA),
        surface = Color(0xFF151713),
        onSurface = Color(0xFFE5E2DA),
        surfaceVariant = Color(0xFF42453C),
        onSurfaceVariant = Color(0xFFC6C8BB),
        surfaceContainerLowest = Color(0xFF0F110E),
        surfaceContainerLow = Color(0xFF1B1D18),
        surfaceContainer = Color(0xFF1F221C),
        surfaceContainerHigh = Color(0xFF292C25),
        surfaceContainerHighest = Color(0xFF34372F),
        outline = Color(0xFF90927F),
        outlineVariant = Color(0xFF42453C),
    )

/** Rounded squares, never pills: 4, 8, 12, 16, 24 dp. */
private val StoreShapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(24.dp),
    )

private val StoreTypography =
    Typography(
        headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
        titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
        titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
        titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
        labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
        labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
    )

/** For op ids, EAN codes and other values a person may read out. */
val CodeStyle = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.4.sp)

@Composable
fun StoreTheme(
    dark: Boolean = isSystemInDarkTheme(),
    wallpaperColours: Boolean = false,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    val context = LocalContext.current
    val scheme =
        if (wallpaperColours && Build.VERSION.SDK_INT >= 31) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (dark) DarkScheme else LightScheme
        }
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
            window.decorView.setBackgroundColor(scheme.background.toArgb())
        }
    }
    CompositionLocalProvider(LocalStoreColors provides if (dark) DarkStoreColors else LightStoreColors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = StoreTypography,
            shapes = StoreShapes,
            content = content,
        )
    }
}
