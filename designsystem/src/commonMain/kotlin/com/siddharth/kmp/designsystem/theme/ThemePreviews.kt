package com.siddharth.kmp.designsystem.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.siddharth.kmp.designsystem.DesignTokens
import com.siddharth.kmp.designsystem.StatusPill
import com.siddharth.kmp.designsystem.StatusTone

// Goldens for the palette layer: one preview per curated variant. A variant that ships both faces
// (Paper, Ledger, Signal, Instrument, Refined Ember) renders day and night side by side; a
// single-mode variant renders its one face. Generated into screenshot tests by Roborazzi, like the
// rest of DesignSystemPreviews.kt, so a new variant is covered once it has a preview here.

@Composable
private fun VariantSample(
    variant: ThemeVariant,
    dark: Boolean,
) {
    PaletteTheme(darkTheme = dark, variant = variant) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.padding(DesignTokens.Spacing.m),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
            ) {
                Text(variant.label, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    "Sync state and status read the same in every variant.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                    StatusPill("Synced", StatusTone.Success)
                    StatusPill("Queued", StatusTone.Info)
                }
                RoleRow()
                Button(onClick = {}) { Text("Submit") }
            }
        }
    }
}

@Composable
private fun RoleRow() {
    val roles = ThemeRoles
    val swatches: List<Pair<String, Color>> =
        listOf(
            "money" to roles.money,
            "approved" to roles.approved,
            "pending" to roles.pending,
            "rejected" to roles.rejected,
            "queued" to roles.offlineQueued,
            "live" to roles.activeTracking,
        )
    Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        swatches.forEach { (_, color) ->
            Box(Modifier.size(20.dp).clip(CircleShape).background(color))
        }
    }
}

@Composable
private fun VariantPreview(variant: ThemeVariant) {
    if (variant.followsSystem) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) { VariantSample(variant, dark = false) }
            Box(Modifier.weight(1f).fillMaxHeight()) { VariantSample(variant, dark = true) }
        }
    } else {
        VariantSample(variant, dark = !variant.isLight)
    }
}

@Preview
@Composable
private fun EmberThemePreview() = VariantPreview(ThemeVariant.EMBER)

@Preview
@Composable
private fun MatrixThemePreview() = VariantPreview(ThemeVariant.MATRIX)

@Preview
@Composable
private fun AmoledThemePreview() = VariantPreview(ThemeVariant.AMOLED)

@Preview
@Composable
private fun IonThemePreview() = VariantPreview(ThemeVariant.ION)

@Preview
@Composable
private fun DaybreakThemePreview() = VariantPreview(ThemeVariant.DAYBREAK)

@Preview
@Composable
private fun InstrumentThemePreview() = VariantPreview(ThemeVariant.INSTRUMENT)

@Preview
@Composable
private fun SignalThemePreview() = VariantPreview(ThemeVariant.SIGNAL)

@Preview
@Composable
private fun LedgerThemePreview() = VariantPreview(ThemeVariant.LEDGER)

@Preview
@Composable
private fun PaperThemePreview() = VariantPreview(ThemeVariant.PAPER)

@Preview
@Composable
private fun RefinedEmberThemePreview() = VariantPreview(ThemeVariant.REFINED_EMBER)
