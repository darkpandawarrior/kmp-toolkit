package com.siddharth.kmp.designsystem.theme

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The load-bearing properties of the three-layer theme system. If any of these break, a design
 * direction stops applying and the app goes back to looking incoherent no matter which theme is
 * chosen — which is the exact failure this system exists to prevent.
 */
class ThemeLayersTest {
    private val variants = ThemeVariant.entries

    // ── Layer 2: SEMANTIC ─────────────────────────────────────────────────────────────────────

    @Test
    fun everyDirectionProducesItsOwnRoles() {
        // The whole point: picking a direction must move the product's colours. If two directions
        // agreed on every role, one of them was rendering the other's palette.
        val moneys = variants.map { it.spec.roleColors().money }.toSet()
        assertEquals(
            variants.map { it.spec.accent }.toSet().size,
            moneys.size,
            "money must track each direction's accent, not a fixed hex",
        )
        assertTrue(
            variants.map { it.spec.roleColors() }.toSet().size > 1,
            "role bundles collapsed to one — the semantic layer is theme-blind",
        )
    }

    @Test
    fun policyViolationSitsBetweenPendingAndRejected() {
        // It must be its own signal: a policy flag is not "rejected" (nobody decided yet) and not
        // plain "pending" (something is wrong). Distinct from both, on every direction.
        variants.forEach { v ->
            val r = v.spec.roleColors()
            assertNotEquals(r.pending, r.policyViolation, "${v.id}: policyViolation == pending")
            assertNotEquals(r.rejected, r.policyViolation, "${v.id}: policyViolation == rejected")
            // Derived at pending's tone, so it never becomes the least-legible thing on the screen.
            assertToneEquals(r.pending, r.policyViolation, "${v.id} policyViolation")
        }
    }

    @Test
    fun offlineQueuedIsQuieterThanInformational() {
        // Queued is a normal offline-first state, not an alert: same hue family, visibly calmer.
        variants.forEach { v ->
            val r = v.spec.roleColors()
            assertTrue(
                r.offlineQueued.hct().chroma < r.informational.hct().chroma,
                "${v.id}: offlineQueued is not muted relative to informational",
            )
            assertToneEquals(r.informational, r.offlineQueued, "${v.id} offlineQueued")
        }
    }

    @Test
    fun stoppingIsDestructiveAndLiveIsNot() {
        // The live_drive stop button rendered the same red under all five directions because it was
        // a hex. destructive follows each direction's danger; activeTracking follows its glow ramp.
        assertTrue(
            variants.map { it.spec.roleColors().destructive }.toSet().size > 1,
            "destructive is identical on every direction — still theme-blind",
        )
        assertTrue(
            variants.map { it.spec.roleColors().activeTracking }.toSet().size > 1,
            "activeTracking is identical on every direction — still theme-blind",
        )
    }

    @Test
    fun onFilledPicksTheReadableForeground() {
        variants.forEach { v ->
            val r = v.spec.roleColors()
            listOf(r.money, r.approved, r.pending, r.rejected, r.destructive).forEach { fill ->
                val fg = ThemeRoles.onFilled(fill)
                assertTrue(
                    abs(fg.tone() - fill.tone()) > 40.0,
                    "${v.id}: onFilled returned a foreground within 40 tone of its fill",
                )
            }
        }
    }

    private fun assertToneEquals(
        expected: androidx.compose.ui.graphics.Color,
        actual: androidx.compose.ui.graphics.Color,
        label: String,
    ) {
        // 1.5 tone ≈ the rounding an 8-bit sRGB round-trip through HCT can introduce.
        assertTrue(
            abs(expected.tone() - actual.tone()) <= 1.5,
            "$label: tone drifted ${expected.tone()} → ${actual.tone()}",
        )
    }
}
