package dev.outboxdemo.alive

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import dev.outboxdemo.ui.WallClock
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens
import kotlinx.coroutines.delay

private fun Context.findActivity(): ComponentActivity? =
    when (this) {
        is ComponentActivity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

/** The one Today item: the HQ banner (slides in) and the "Store is busy" strip. Nothing shows if the director is not running. */
@Composable
fun AliveSection(
    onOpenTask: (String) -> Unit,
    onOpenSync: () -> Unit = {},
) {
    val alive = Alive.current ?: return
    NotificationPrompt()
    NotificationTapOpens(alive, onOpenTask, onOpenSync)
    val hq by alive.hqBanner.collectAsState()
    var lastHq by remember { mutableStateOf<HqArrival?>(null) }
    if (hq != null) lastHq = hq
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
        AnimatedVisibility(
            visible = hq != null,
            enter = slideInVertically { -it } + expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            lastHq?.let { HqBanner(it, onOpen = { alive.dismissBanner(); onOpenTask(it.taskId) }, onDismiss = alive::dismissBanner) }
        }
        BusyStrip(alive)
    }
}

@Composable
private fun NotificationPrompt() {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(asked) {
        if (!asked && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** A tap on the HQ notification arrives as an intent extra. Open that task if the phone has it. */
@Composable
private fun NotificationTapOpens(
    alive: AliveDirector,
    onOpenTask: (String) -> Unit,
    onOpenSync: () -> Unit,
) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity) {
        fun take(intent: Intent?) {
            if (intent?.getStringExtra(AliveNotifier.EXTRA_SCREEN) == AliveNotifier.SCREEN_ACTIVITY) {
                intent.removeExtra(AliveNotifier.EXTRA_SCREEN)
                alive.openSyncRequest.value = true
            }
            val id = intent?.getStringExtra(AliveNotifier.EXTRA_TASK) ?: return
            intent.removeExtra(AliveNotifier.EXTRA_TASK)
            alive.requestOpen(id)
        }
        take(activity?.intent)
        val listener = Consumer<Intent> { take(it) }
        activity?.addOnNewIntentListener(listener)
        onDispose { activity?.removeOnNewIntentListener(listener) }
    }
    val wantsSync by alive.openSyncRequest.collectAsState()
    LaunchedEffect(wantsSync) {
        if (wantsSync) {
            alive.openSyncRequest.value = false
            onOpenSync()
        }
    }
    val wanted by alive.openRequest.collectAsState()
    val known by alive.knownIds.collectAsState()
    LaunchedEffect(wanted, known) {
        val id = wanted ?: return@LaunchedEffect
        if (id in known) {
            alive.requestOpen(null)
            alive.dismissBanner()
            onOpenTask(id)
        }
    }
}

@Composable
internal fun HqBanner(
    hq: HqArrival,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        shape = DesignTokens.Shape.button,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = DesignTokens.Spacing.l, top = DesignTokens.Spacing.s, bottom = DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(horizontal = DesignTokens.Spacing.m)) {
                Text("New from HQ: ${hq.title}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("High priority, due in 2 h", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            TextButton(onClick = onOpen, modifier = Modifier.minTouchTarget()) { Text("Open") }
            IconButton(onClick = onDismiss, modifier = Modifier.minTouchTarget()) { Icon(Icons.Outlined.Close, contentDescription = "Dismiss") }
        }
    }
}

@Composable
private fun BusyStrip(alive: AliveDirector) {
    val online by alive.online.collectAsState()
    val feed by alive.feed.collectAsState()
    var now by remember { mutableStateOf(WallClock.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = WallClock.now()
        }
    }
    BusyStripContent(online, feed, now)
}

/** The "Store is busy" card on plain values, so a screenshot test can render it without a director. */
@Composable
internal fun BusyStripContent(
    online: Boolean,
    feed: List<FeedLine>,
    now: Long,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = DesignTokens.Shape.button,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(DesignTokens.Spacing.m), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Store is busy", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            when {
                !online ->
                    Text("You're offline. You'll catch up when back online", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                feed.isEmpty() ->
                    Text("Quiet for now. Updates from your team show here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else ->
                    feed.take(3).forEach { line ->
                        val visible = remember(line.id) { MutableTransitionState(false).apply { targetState = true } }
                        AnimatedVisibility(visibleState = visible, enter = slideInVertically { -it / 2 } + expandVertically() + fadeIn()) {
                            Text(
                                "${line.text} · ${agoText((now - line.at).coerceAtLeast(0))}",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
            }
        }
    }
}

/** The demo tools rows. HQ task works even offline: it waits on the server and lands on reconnect. */
@Composable
fun AliveDemoRow() {
    val alive = Alive.current ?: return
    DemoRow("Send a task from HQ", "A High-priority task appears on the server. The phone pulls it and shows a notification.") { alive.sendHqTaskNow() }
    DemoRow("Remind me in 1 min", "A local reminder for your most urgent open task. Works offline.") { alive.remindInOneMinute() }
    DemoRow("Simulate stuck sync", "Posts the \"changes haven't reached HQ\" alert now, with Retry now.") { alive.simulateStuckSync() }
}

@Composable
private fun DemoRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().minTouchTarget().clickable(onClick = onClick).padding(horizontal = DesignTokens.Spacing.xl, vertical = DesignTokens.Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.l),
    ) {
        Icon(Icons.Outlined.Notifications, contentDescription = null)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
