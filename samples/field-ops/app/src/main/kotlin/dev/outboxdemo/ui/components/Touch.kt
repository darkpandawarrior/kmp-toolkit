// Copied from the owner's kmp-toolkit:
//   kmp-toolkit/designsystem/src/commonMain/kotlin/com/siddharth/kmp/designsystem/Touch.kt
// Package changed only.
package dev.outboxdemo.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import dev.outboxdemo.ui.theme.DesignTokens

/** Grows the layout box to at least 48 dp in both axes. Centre the visible content in the caller. */
fun Modifier.minTouchTarget(): Modifier = sizeIn(minWidth = DesignTokens.Size.minTouch, minHeight = DesignTokens.Size.minTouch)

/** [clickable] with an explicit [role] and [onClickLabel], on a [minTouchTarget]-sized box. */
fun Modifier.accessibleClickable(
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier = minTouchTarget().clickable(onClickLabel = onClickLabel, role = role, onClick = onClick)
