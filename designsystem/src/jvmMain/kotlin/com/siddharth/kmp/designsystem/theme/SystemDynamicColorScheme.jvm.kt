package com.siddharth.kmp.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

/** No wallpaper-derived colour source on this target; the curated variant always applies. */
@Composable
actual fun systemDynamicColorScheme(darkTheme: Boolean): ColorScheme? = null
