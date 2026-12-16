package com.siddharth.kmp.designsystem

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

private fun liveRegion(mode: LiveRegionMode) =
    SemanticsMatcher("liveRegion is $mode") { it.config.getOrNull(SemanticsProperties.LiveRegion) == mode }

/** Renders [StatusBanner] for real: the word, the message, the two buttons, and the live region. */
@OptIn(ExperimentalTestApi::class)
class StatusBannerUiTest {
    @Test
    fun theHeadlineIsTheToneWordUntilATitleReplacesIt() =
        runComposeUiTest {
            setContent { StatusBanner(message = "Saved.", tone = StatusTone.Success) }
            onNodeWithText("Success").assertIsDisplayed()
            onNodeWithText("Saved.").assertIsDisplayed()
        }

    @Test
    fun aTitleReplacesTheDefaultWord() =
        runComposeUiTest {
            setContent { StatusBanner(message = "Changes will send later.", tone = StatusTone.Neutral, title = "Offline") }
            onNodeWithText("Offline").assertIsDisplayed()
            onAllNodes(hasText("Status")).assertCountEquals(0)
        }

    @Test
    fun theActionFiresOnceAndTheDismissButtonIsLabelled() =
        runComposeUiTest {
            var actions = 0
            var dismissals = 0
            setContent {
                StatusBanner(
                    message = "Could not send.",
                    tone = StatusTone.Danger,
                    actionLabel = "Retry",
                    onAction = { actions++ },
                    dismissLabel = "Close banner",
                    onDismiss = { dismissals++ },
                )
            }

            onNodeWithText("Retry").assertHasClickAction().performClick()
            onNodeWithContentDescription("Close banner").assertHasClickAction().performClick()

            assertEquals(1, actions)
            assertEquals(1, dismissals)
        }

    @Test
    fun withoutCallbacksThereAreNoButtons() =
        runComposeUiTest {
            setContent { StatusBanner(message = "FYI.", tone = StatusTone.Info) }
            onAllNodes(hasClickAction()).assertCountEquals(0)
            onAllNodes(hasContentDescription("Dismiss")).assertCountEquals(0)
        }

    @Test
    fun anErrorIsAnnouncedAssertivelyAndTheRestPolitely() =
        runComposeUiTest {
            setContent {
                StatusBanner(message = "Failed.", tone = StatusTone.Danger)
                StatusBanner(message = "Heads up.", tone = StatusTone.Warning)
            }
            onAllNodes(liveRegion(LiveRegionMode.Assertive)).assertCountEquals(1)
            onAllNodes(liveRegion(LiveRegionMode.Polite)).assertCountEquals(1)
        }
}
