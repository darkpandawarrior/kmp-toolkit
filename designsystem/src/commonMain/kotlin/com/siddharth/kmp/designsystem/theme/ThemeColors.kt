package com.siddharth.kmp.designsystem.theme

import androidx.compose.ui.graphics.Color

// ─────────────────────────────────────────────────────────────────────────────────────────────
// Fallback semantic tokens for the system-colour path.
//
// A Material `ColorScheme` carries error but has no warning/info/success, so `derivedSemanticColors` (PaletteTheme.kt)
// has to supply them. These are the design system's values for that fallback and belong here with
// the rest of the palette — inline in PaletteTheme.kt they were six hex literals that had escaped
// the design system. Not deprecated: nothing in Material derives them, so there is no role to
// forward to.
// ─────────────────────────────────────────────────────────────────────────────────────────────

internal val FallbackWarningDark = Color(0xFFF2C14E)
internal val FallbackWarningLight = Color(0xFFB8860B)
internal val FallbackInfoDark = Color(0xFF5BA8F5)
internal val FallbackInfoLight = Color(0xFF1C6FD6)
internal val FallbackSuccessDark = Color(0xFF46C46B)
internal val FallbackSuccessLight = Color(0xFF1C8F52)
