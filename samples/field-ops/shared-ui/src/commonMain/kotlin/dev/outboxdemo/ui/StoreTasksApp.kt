package dev.outboxdemo.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.outboxdemo.AppModel
import dev.outboxdemo.ui.theme.StoreTheme
import dev.storeops.core.domain.TaskStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * The whole app: Today, and the two-people scenario one tap away. [autoDemo] scripts a walk through both with no
 * touches (offline, two tasks done, back online, then the scenario on auto-play), for recording on a simulator.
 */
@Composable
fun StoreTasksApp(autoDemo: Boolean = false) {
    val scope = rememberCoroutineScope()
    val model = remember { AppModel(scope, scenarioAutoDelayMillis = if (autoDemo) 1500 else 2600) }
    val snackbar = remember { SnackbarHostState() }
    var scenarioOpen by remember { mutableStateOf(false) }

    StoreTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            if (scenarioOpen) {
                ScenarioScreen(
                    controller = model.scenario,
                    snackbar = snackbar,
                    onBack = { scenarioOpen = false },
                    onOpenToday = { scenarioOpen = false },
                )
            } else {
                TodayScreen(model, onOpenScenario = {
                    model.scenario.open()
                    scenarioOpen = true
                })
            }
        }
    }

    if (autoDemo) {
        LaunchedEffect(model) {
            // The MARK lines go to stdout so scripts/ios-demo.sh can take a screenshot the moment each state is on screen.
            delay(2_500)
            println("MARK:today")
            delay(1_500)
            model.setOnline(false)
            delay(1_500)
            repeat(2) {
                val t = model.tasks.value.first { it.status == TaskStatus.ASSIGNED }
                model.advance(t)
                delay(600)
                model.advance(model.tasks.value.first { it.id == t.id })
                delay(800)
            }
            delay(800)
            println("MARK:offline-pending")
            delay(1_200)
            model.setOnline(true)
            model.pending.first { it == 0 }
            delay(1_200)
            println("MARK:synced")
            delay(1_200)
            model.scenario.open()
            scenarioOpen = true
            delay(2_000)
            model.scenario.toggleAuto()
            model.scenario.frame.first { f -> f != null && f.step >= f.stepCount / 2 }
            delay(600)
            println("MARK:two-people")
            model.scenario.frame.first { it?.atEnd == true }
            delay(2_000)
            scenarioOpen = false
            delay(1_500)
            println("MARK:recount")
            delay(2_500)
            println("MARK:end")
        }
    }
}
