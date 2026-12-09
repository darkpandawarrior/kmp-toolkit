package com.siddharth.kmp.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Design tokens — the single source of spacing / shape / size values. Consume these instead of
 * hard-coded dp so the whole fleet shares one visual rhythm (4dp scale).
 */
object DesignTokens {
    object Spacing {
        val xxs = 2.dp
        val xs = 4.dp
        val s = 8.dp
        val m = 12.dp
        val l = 16.dp
        val xl = 20.dp
        val xxl = 24.dp
        val huge = 32.dp
        val screen = 16.dp
        val section = 24.dp

        /** Max readable content width for the centered dashboard columns. */
        val contentMaxWidth = 1080.dp
    }

    object Shape {
        val chip = RoundedCornerShape(10.dp)
        val card = RoundedCornerShape(16.dp)
        val cardLg = RoundedCornerShape(20.dp)
        val hero = RoundedCornerShape(24.dp)
        val badge = RoundedCornerShape(8.dp)
        val monogram = RoundedCornerShape(10.dp)
    }

    object Size {
        val monogram = 36.dp
        val monogramLg = 44.dp
        val iconInline = 16.dp
        val icon = 20.dp
        val iconLg = 24.dp
        val iconXl = 28.dp
        val minTouch = 48.dp
        val railWidth = 88.dp
        val barTrackHeight = 8.dp

        /** Minimum height for a KPI/stat card so a row of them stays visually even. */
        val statCardMin = 96.dp

        /** Square edge for a tappable action tile (Ops maintenance actions, quick-action grid). */
        val actionTile = 72.dp

        /** Avatar/thumbnail sizes used in list rows and report headers. */
        val avatar = 40.dp
        val avatarLg = 56.dp
    }

    /**
     * Elevation scale. The app is a flat, bordered, dark-first surface system (cards use a 1dp
     * outline, not a drop shadow) — so most surfaces sit at [flat]. Raised values are reserved for
     * genuinely floating layers (menus, bottom sheets, snackbars) where a shadow reads correctly.
     */
    object Elevation {
        val flat = 0.dp
        val raised = 1.dp
        val floating = 3.dp
        val overlay = 8.dp
    }

    /**
     * Motion tokens: the ONE duration scale for the family, 120 / 220 / 420 ms (the SINC-P design
     * language scale, replacing the 90/160/240/360 set and the five app-local scales). Quick,
     * low-drama motion that only explains a state change. Honour reduced motion through the single
     * [LocalReducedMotion]; do not declare another. [MotionTokens] stays the M3-spec set for
     * surfaces that must match the spec exactly.
     */
    object Motion {
        /** Micro feedback: focus, press, chip and indicator changes. */
        const val FAST_MS = 120

        /** The default: screen enter/exit, counters, expanding content. */
        const val MEDIUM_MS = 220

        /** Large or emphasised moves: hero reveals, full-surface transitions. */
        const val SLOW_MS = 420
    }
}
