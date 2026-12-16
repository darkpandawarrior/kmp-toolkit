package dev.outboxdemo.ui.components

import androidx.compose.runtime.Composable

// The Android app reads the system "remove animations" setting here. The shared copy keeps animations on;
// ponytail: wire UIAccessibilityIsReduceMotionEnabled on iOS if this ever ships.
/** True when the person turned animations off. Always false in the shared build. */
@Composable
fun rememberReducedMotion(): Boolean = false
