package dev.outboxdemo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SignalWifiStatusbarConnectedNoInternet4
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens

data class DemoControls(
    val online: Boolean,
    val managerTarget: String?,
    val canReplay: Boolean,
    val onOnline: (Boolean) -> Unit,
    val onManagerEdit: () -> Unit,
    val onFailNext: () -> Unit,
    val onReplay: () -> Unit,
    val onReset: () -> Unit,
    val onPlayScenario: () -> Unit = {},
    val laptopServer: Boolean = false,
    val onLaptopServer: (Boolean) -> Unit = {},
    val stockWaiting: Int = 0,
    val onRemoveButter: () -> Unit = {},
    val flaky: Boolean = false,
    val onFlaky: (Boolean) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DemoControlsSheet(
    controls: DemoControls,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = DesignTokens.Spacing.l),
        ) {
            Text("Demo controls", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = DesignTokens.Spacing.xl))
            Text(
                "These stand in for things that happen outside the phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = DesignTokens.Spacing.xl, vertical = DesignTokens.Spacing.xs),
            )
            ControlRow(
                icon = Icons.Outlined.CloudOff,
                title = "Offline",
                subtitle = "Pretend the phone has no signal. Work keeps being saved here.",
                trailing = { Switch(checked = !controls.online, onCheckedChange = { controls.onOnline(!it) }) },
                onClick = { controls.onOnline(!controls.online) },
            )
            HorizontalDivider(Modifier.padding(horizontal = DesignTokens.Spacing.xl), color = MaterialTheme.colorScheme.outlineVariant)
            ControlRow(
                icon = Icons.Outlined.SignalWifiStatusbarConnectedNoInternet4,
                title = "Flaky network",
                subtitle = "Some sends fail, some are applied but the reply is lost, and every call is slower. Watch the retries on Today.",
                trailing = { Switch(checked = controls.flaky, onCheckedChange = controls.onFlaky) },
                onClick = { controls.onFlaky(!controls.flaky) },
            )
            ControlRow(
                icon = Icons.Outlined.ManageAccounts,
                title = "Simulate manager edit",
                subtitle = if (controls.managerTarget != null) "Changes \"${controls.managerTarget}\" on the server. Finish it on this phone to see a conflict." else "No open task to edit.",
                enabled = controls.managerTarget != null,
                onClick = controls.onManagerEdit,
            )
            ControlRow(
                icon = Icons.Outlined.ContentCopy,
                title = "Replay last batch",
                subtitle = "Send the same changes again. The server answers DUPLICATE and changes nothing.",
                enabled = controls.canReplay,
                onClick = controls.onReplay,
            )
            ControlRow(
                icon = Icons.Outlined.ErrorOutline,
                title = "Fail the next send",
                subtitle = "The server errors once. The phone waits, then tries again.",
                onClick = controls.onFailNext,
            )
            HorizontalDivider(Modifier.padding(horizontal = DesignTokens.Spacing.xl), color = MaterialTheme.colorScheme.outlineVariant)
            ControlRow(
                icon = Icons.Outlined.Dns,
                title = "Sync with laptop server",
                subtitle = "Use the server running on your laptop instead of the built-in one. Off unless you start it.",
                trailing = { Switch(checked = controls.laptopServer, onCheckedChange = controls.onLaptopServer) },
                onClick = { controls.onLaptopServer(!controls.laptopServer) },
            )
            ControlRow(
                icon = Icons.Outlined.Inventory2,
                title = "Asha removes 2 butter",
                subtitle =
                    if (!controls.laptopServer) "Turn on the laptop server first."
                    else if (controls.stockWaiting > 0) "${controls.stockWaiting} waiting to send. Saved on this phone."
                    else "Saved on this phone first, sent with the next sync. Works offline.",
                enabled = controls.laptopServer,
                onClick = controls.onRemoveButter,
            )
            ControlRow(
                icon = Icons.Outlined.Groups,
                title = "Play: two people, last units",
                subtitle = "Two phones, one shelf with 3 left. Step through who wins when both are offline.",
                onClick = controls.onPlayScenario,
            )
            dev.outboxdemo.alive.AliveDemoRow()
            ControlRow(
                icon = Icons.Outlined.RestartAlt,
                title = "Reset demo",
                subtitle = "Clear this phone and the fake server. Fresh tasks come back.",
                onClick = controls.onReset,
            )
        }
    }
}

@Composable
private fun ControlRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val alpha = if (enabled) 1f else 0.4f
    Row(
        Modifier
            .fillMaxWidth()
            .minTouchTarget()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = DesignTokens.Spacing.xl, vertical = DesignTokens.Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.l),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha), modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        }
        trailing?.invoke()
    }
}
