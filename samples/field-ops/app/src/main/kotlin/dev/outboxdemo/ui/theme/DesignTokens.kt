// Copied and trimmed from the owner's Doori repo:
//   Doori/core/ui/src/commonMain/kotlin/com/mileway/core/ui/theme/DesignTokens.kt
// Kept: Spacing, Shape, Motion. Dropped: status colours, card sizes, direction themes. Package changed only.
// Size.minTouch (48 dp) follows kmp-toolkit designsystem DesignTokens.Size.minTouch.
package dev.outboxdemo.ui.theme

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

object DesignTokens {
    /** Spacing scale in 4 dp steps. */
    object Spacing {
        val xs = 4.dp
        val s = 8.dp
        val m = 12.dp
        val l = 16.dp
        val xl = 24.dp
        val xxl = 32.dp
        val screenHorizontal = 16.dp
        val sectionSpacing = 24.dp
    }

    object Shape {
        val button = RoundedCornerShape(12.dp)
        val chip = RoundedCornerShape(8.dp)
        val badge = RoundedCornerShape(8.dp)
        val roundedMd = RoundedCornerShape(16.dp)
        val roundedLg = RoundedCornerShape(16.dp)
        val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    }

    object Size {
        /** Smallest tappable box. */
        val minTouch = 48.dp
    }

    object Motion {
        const val QUICK = 120
        const val STANDARD = 220
        const val DELIBERATE = 400
        val standardEasing: Easing = FastOutSlowInEasing
    }
}
