package dev.outboxdemo.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.outboxdemo.Person
import dev.outboxdemo.ThemeChoice
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens

data class ProfileState(
    val person: Person,
    val theme: ThemeChoice,
    val wallpaperColours: Boolean,
    val waiting: Int,
    val onTheme: (ThemeChoice) -> Unit,
    val onWallpaperColours: (Boolean) -> Unit,
    val onHandOver: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSheet(
    state: ProfileState,
    onDismiss: () -> Unit,
) {
    val other = if (state.person == Person.ASHA) Person.RAVI else Person.ASHA
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = DesignTokens.Spacing.xl).padding(bottom = DesignTokens.Spacing.l),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.l),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.l)) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Text(state.person.initial, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimary)
                }
                Column {
                    Text(state.person.first, style = MaterialTheme.typography.titleLarge)
                    Text("Store 0142 · Morning shift", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Theme", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeChoice.entries.forEachIndexed { i, choice ->
                    SegmentedButton(
                        selected = state.theme == choice,
                        onClick = { state.onTheme(choice) },
                        shape = SegmentedButtonDefaults.itemShape(i, ThemeChoice.entries.size),
                        modifier = Modifier.minTouchTarget(),
                    ) { Text(choice.label) }
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                Row(
                    Modifier.fillMaxWidth().minTouchTarget().clickable { state.onWallpaperColours(!state.wallpaperColours) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Use wallpaper colours", style = MaterialTheme.typography.titleSmall)
                        Text("Take the app's colours from your wallpaper.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = state.wallpaperColours, onCheckedChange = state.onWallpaperColours)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Shared phone", style = MaterialTheme.typography.titleSmall)
            Text(
                "Changes already made keep their author, even after the hand-over." +
                    if (state.waiting > 0) " ${state.waiting} still waiting to send." else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = state.onHandOver, Modifier.fillMaxWidth().minTouchTarget(), shape = DesignTokens.Shape.button) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(18.dp))
                Text(if (state.person == Person.ASHA) "Hand phone to ${other.first}" else "Hand back to ${other.first}")
            }
        }
    }
}
