package dev.outboxdemo.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.outboxdemo.BannerState
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.store

/**
 * The one-time offline notice. The app provides the real banner only while the first offline write is being
 * explained, and [BannerState.Hidden] otherwise, so screens can always draw it without any logic.
 */
val LocalNotice = compositionLocalOf<BannerState> { BannerState.Hidden }

/** The avatar in the top bar. Provided by the app, null in previews. */
class ProfileChip(val initial: String, val onClick: () -> Unit)

val LocalProfile = compositionLocalOf<ProfileChip?> { null }

@Composable
fun OfflineNotice() = ConnectivityBanner(LocalNotice.current)

/** Compact status in the app bar. Hidden when everything is synced. */
@Composable
fun ConnectivityPill(
    state: BannerState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val visible = state != BannerState.Hidden
    // Keep the last visible content while the pill animates out.
    val shown = remember { arrayOf<BannerState>(BannerState.Synced) }
    if (visible) shown[0] = state
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(if (reduced) 0 else DesignTokens.Motion.STANDARD)) + scaleIn(tween(if (reduced) 0 else DesignTokens.Motion.STANDARD), initialScale = 0.85f),
        exit = fadeOut(tween(if (reduced) 0 else DesignTokens.Motion.DELIBERATE)) + scaleOut(tween(if (reduced) 0 else DesignTokens.Motion.DELIBERATE), targetScale = 0.85f),
    ) {
        AnimatedContent(
            targetState = shown[0],
            transitionSpec = { fadeIn(tween(if (reduced) 0 else DesignTokens.Motion.STANDARD)) togetherWith fadeOut(tween(if (reduced) 0 else DesignTokens.Motion.QUICK)) },
            contentKey = { it::class },
            label = "pill",
        ) { s ->
            val colors = MaterialTheme.store
            val text =
                when (s) {
                    is BannerState.Offline -> if (s.pending > 0) "Offline · ${s.pending} waiting" else "Offline"
                    is BannerState.Syncing -> "Syncing"
                    else -> "Synced"
                }
            val tone =
                when (s) {
                    is BannerState.Offline -> colors.pending
                    is BannerState.Syncing -> colors.active
                    else -> colors.synced
                }
            val icon =
                when (s) {
                    is BannerState.Offline -> Icons.Outlined.CloudOff
                    is BannerState.Syncing -> Icons.Outlined.CloudUpload
                    else -> Icons.Outlined.CloudDone
                }
            Box(Modifier.minTouchTarget(), contentAlignment = Alignment.Center) {
                Surface(
                    onClick = onClick,
                    color = tone.bg,
                    shape = DesignTokens.Shape.badge,
                    modifier = Modifier.semantics { contentDescription = "$text. Open activity"; liveRegion = LiveRegionMode.Polite },
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (s is BannerState.Syncing) {
                            WavySpinner(tone.fg)
                        } else {
                            Icon(icon, contentDescription = null, tint = tone.fg, modifier = Modifier.size(16.dp))
                        }
                        Text(text, style = MaterialTheme.typography.labelMedium, color = tone.fg)
                    }
                }
            }
        }
    }
}

/** Top bar shared by the four destinations: store context, the status pill, and an overflow with Demo controls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoreTopBar(
    title: String,
    subtitle: String?,
    banner: BannerState,
    onOpenSync: () -> Unit,
    onOpenDemoControls: () -> Unit,
    extraActions: @Composable RowScope.() -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack, Modifier.minTouchTarget()) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
        actions = {
            extraActions()
            ConnectivityPill(banner, onOpenSync)
            LocalProfile.current?.let { p ->
                Box(Modifier.minTouchTarget(), contentAlignment = Alignment.Center) {
                    Surface(
                        onClick = p.onClick,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp).semantics { contentDescription = "Profile and settings" },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(p.initial, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }, Modifier.minTouchTarget()) { Icon(Icons.Outlined.MoreVert, contentDescription = "More options") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Demo controls") },
                        onClick = {
                            menuOpen = false
                            onOpenDemoControls()
                        },
                    )
                }
            }
        },
    )
}
