// Banner idea (a tinted strip under the app bar that changes with state) follows Doori's BannerHost:
//   Doori/core/ui/src/commonMain/kotlin/com/mileway/core/ui/components/banner/BannerHost.kt
// Written new for the three sync states.
package dev.outboxdemo.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.outboxdemo.BannerState
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.Tone
import dev.outboxdemo.ui.theme.store

@Composable
fun ConnectivityBanner(
    state: BannerState,
    modifier: Modifier = Modifier,
) {
    val visible = state != BannerState.Hidden
    // Keep the last visible content while the banner animates out.
    val shown = remember { arrayOf<BannerState>(BannerState.Synced) }
    if (visible) shown[0] = state
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(tween(DesignTokens.Motion.STANDARD)) + fadeIn(tween(DesignTokens.Motion.STANDARD)),
        exit = shrinkVertically(tween(DesignTokens.Motion.DELIBERATE)) + fadeOut(tween(DesignTokens.Motion.DELIBERATE)),
    ) {
        AnimatedContent(
            targetState = shown[0],
            transitionSpec = { fadeIn(tween(DesignTokens.Motion.STANDARD)) togetherWith fadeOut(tween(DesignTokens.Motion.QUICK)) },
            contentKey = { it::class },
            label = "banner",
        ) { s -> BannerBody(s) }
    }
}

@Composable
private fun BannerBody(state: BannerState) {
    val colors = MaterialTheme.store
    val (tone, icon, text) = bannerContent(state, colors.pending, colors.active, colors.synced)
    Surface(color = tone.bg, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Column {
            Row(
                Modifier.padding(horizontal = DesignTokens.Spacing.l, vertical = DesignTokens.Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
            ) {
                Icon(icon, contentDescription = null, tint = tone.fg, modifier = Modifier.size(22.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = tone.fg)
            }
            if (state is BannerState.Syncing) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = tone.fg, trackColor = tone.fg.copy(alpha = 0.18f))
            }
        }
    }
}

private fun bannerContent(
    state: BannerState,
    pending: Tone,
    active: Tone,
    synced: Tone,
): Triple<Tone, ImageVector, String> =
    when (state) {
        is BannerState.Offline -> {
            val n = state.pending
            val saved =
                when (n) {
                    0 -> "Changes you make are saved on this phone"
                    1 -> "1 change is saved on this phone"
                    else -> "$n changes are saved on this phone"
                }
            Triple(pending, Icons.Outlined.CloudOff, "You're offline. $saved and will sync automatically.")
        }
        is BannerState.Syncing -> Triple(active, Icons.Outlined.CloudUpload, "Syncing ${state.pending} ${if (state.pending == 1) "change" else "changes"}")
        BannerState.Synced, BannerState.Hidden -> Triple(synced, Icons.Outlined.CloudDone, "All changes synced, just now")
    }
