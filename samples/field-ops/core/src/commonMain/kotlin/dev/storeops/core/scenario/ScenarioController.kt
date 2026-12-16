package dev.storeops.core.scenario

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Holds one running scenario for the screen: which one, the current frame, and auto-play. It lives in the view
 * model, so turning the phone does not lose your place. [onRecount] is called once per run, on the step where the
 * recount should land on the real Today list.
 */
class ScenarioController(
    private val scope: CoroutineScope,
    private val autoDelayMillis: Long = 2600,
    private val onRecount: suspend (RecountView) -> Unit = {},
) {
    private val lock = Mutex()
    private var player: ScenarioPlayer? = null
    private var autoJob: Job? = null
    private var recountSent = false

    private val _kind = MutableStateFlow(ScenarioKind.LAST_UNITS)
    val kind: StateFlow<ScenarioKind> = _kind

    private val _frame = MutableStateFlow<ScenarioFrame?>(null)
    val frame: StateFlow<ScenarioFrame?> = _frame

    private val _auto = MutableStateFlow(false)
    val auto: StateFlow<Boolean> = _auto

    /** Shows the starting picture of [kind]. Stops auto-play. */
    fun open(kind: ScenarioKind = _kind.value) {
        stopAuto()
        scope.launch {
            lock.withLock {
                _kind.value = kind
                recountSent = false
                val p = ScenarioPlayer.create(kind)
                player = p
                _frame.value = p.frame()
            }
        }
    }

    fun next() {
        scope.launch { step() }
    }

    fun restart() {
        stopAuto()
        scope.launch {
            lock.withLock {
                val p = player ?: return@withLock
                recountSent = false
                _frame.value = p.restart()
            }
        }
    }

    fun toggleAuto() {
        if (_auto.value) {
            stopAuto()
            return
        }
        _auto.value = true
        autoJob =
            scope.launch {
                // Starting over from the end is what a person pressing Auto-play on a finished story expects.
                if (_frame.value?.atEnd == true) {
                    lock.withLock {
                        recountSent = false
                        player?.let { _frame.value = it.restart() }
                    }
                }
                while (true) {
                    delay(autoDelayMillis)
                    if (!step()) break
                }
                _auto.value = false
            }
    }

    /** Leaving the screen. The run is kept, so coming back shows the same place. */
    fun stopAuto() {
        autoJob?.cancel()
        autoJob = null
        _auto.value = false
    }

    /** Returns true while there is still a step after this one. */
    private suspend fun step(): Boolean =
        lock.withLock {
            val p = player ?: return@withLock false
            val f = p.next()
            _frame.value = f
            if (f.addRecountToToday && !recountSent) {
                recountSent = true
                f.recount?.let { onRecount(it) }
            }
            p.canNext
        }
}
