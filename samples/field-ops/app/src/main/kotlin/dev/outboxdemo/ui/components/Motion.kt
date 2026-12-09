// The reduced-motion idea follows kmp-toolkit designsystem (LocalReducedMotion). Here it is read from the
// system "remove animations" setting (animator duration scale 0) instead of a toolkit CompositionLocal.
package dev.outboxdemo.ui.components

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext

/** True when the person turned animations off in system settings. */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** A tiny squeeze while the finger is down, so cards feel alive. Off when animations are off. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val reduced = rememberReducedMotion()
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed && !reduced) 0.98f else 1f, tween(if (reduced) 0 else 90), label = "press")
    return scale(s)
}
