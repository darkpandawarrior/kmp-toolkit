package dev.storeops.core

import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.sync.ActionResult
import dev.storeops.core.sync.ConflictPolicy
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpPayloads
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.PayloadCodec
import dev.storeops.core.sync.StopReason
import dev.storeops.core.sync.SyncConfig
import dev.storeops.core.sync.SyncEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyncEngineTest {
    private val clock = TestClock()
    private val server = newServer(clock)

    private suspend fun device(
        name: String = "phone-A",
        config: SyncConfig = SyncConfig(),
    ): Device = Device(name, server, clock, config).also { it.engine.pullOnce() }

    private suspend fun Device.status(id: String) = store.getTask(id)!!.status

    private suspend fun Device.opCount() = engine.healthNow().outboxDepth

    // ---- server seed and codec ----

    @Test
    fun theServerSeedsEightTasksAcrossAllKinds() = runTest {
        val tasks = server.allTasks()
        assertEquals(8, tasks.size)
        assertEquals(TaskKind.entries.toSet(), tasks.map { it.kind }.toSet())
        assertTrue(tasks.all { it.status == TaskStatus.ASSIGNED && it.version == 1L })
        assertTrue(tasks.any { it.isOverdue(clock.now) })
    }

    @Test
    fun theSeedCanBeAnchoredToNowSoSomeTasksAreOverdueAndSomeAreNot() = runTest {
        val h = 3_600_000L
        val anchored = FakeStoreServer(clock, seedDayStart = { it - 9 * h })
        val tasks = anchored.allTasks()
        assertEquals(8, tasks.size)
        assertTrue(tasks.any { it.isOverdue(clock.now) })
        assertTrue(tasks.any { !it.isOverdue(clock.now) && it.dueAt - clock.now < 8 * h })
        assertTrue(tasks.any { it.dueAt - clock.now > 12 * h })
    }

    @Test
    fun payloadCodecRoundTripsAwkwardText() {
        val text = "a=b&c%d\nline two, 100% ok"
        assertEquals(mapOf("text" to text, "k=1" to "v&2"), PayloadCodec.decode(PayloadCodec.encode(mapOf("text" to text, "k=1" to "v&2"))))
    }

    // ---- idempotency ----

    @Test
    fun replayingTheSameBatchReturnsDuplicateAndChangesNothing() = runTest {
        val a = device()
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        a.repo.changeStatus("task-2", TaskStatus.IN_PROGRESS)
        a.engine.drainOnce()
        val before = server.allTasks()
        val evidenceBefore = server.allEvidence()
        val cursorBefore = server.currentCursor()
        val appliedBefore = server.appliedOpCount()

        val replay = server.replayLastBatch()

        assertEquals(2, replay.size)
        assertTrue(replay.all { it is OpResult.Duplicate })
        assertEquals(before, server.allTasks())
        assertEquals(evidenceBefore, server.allEvidence())
        assertEquals(cursorBefore, server.currentCursor())
        assertEquals(appliedBefore, server.appliedOpCount())
    }

    @Test
    fun aLostAnswerIsHarmlessTheOpIsDuplicateAndLaterOpsDoNotConflict() = runTest {
        val a = device()
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        a.repo.changeStatus("task-1", TaskStatus.SUBMITTED)
        // The first op reaches the server but the phone never hears back.
        val first = a.store.pendingOps(10).first()
        server.push(listOf(first))

        val result = a.engine.drainOnce()

        assertEquals(1, result.duplicates)
        assertEquals(1, result.applied)
        assertEquals(0, result.conflicts)
        assertEquals(TaskStatus.SUBMITTED, server.task("task-1")!!.status)
        assertEquals(0, a.opCount())
    }

    // ---- ordering ----

    @Test
    fun opsLeaveInFifoOrderPerEntityAcrossBatches() = runTest {
        val a = device(config = SyncConfig(batchSize = 2))
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        a.repo.changeStatus("task-2", TaskStatus.IN_PROGRESS)
        a.repo.addNote("task-1", "first note")
        a.repo.changeStatus("task-1", TaskStatus.SUBMITTED)
        a.repo.addNote("task-2", "second note")
        val enqueued = a.store.pendingOps(10).map { it.opId }

        a.engine.drainOnce()

        val sent = a.api.batches.flatten().map { it.opId }
        assertEquals(enqueued, sent)
        assertEquals(3, a.api.batches.size)
        val task1Ops = a.api.batches.flatten().filter { it.entityId == "task-1" }.map { it.kind }
        assertEquals(listOf(OpKind.TRANSITION, OpKind.ADD_NOTE, OpKind.TRANSITION), task1Ops)
        assertEquals(TaskStatus.SUBMITTED, server.task("task-1")!!.status)
        assertEquals(TaskStatus.IN_PROGRESS, server.task("task-2")!!.status)
        assertEquals(0, a.opCount())
    }

    // ---- failures ----

    @Test
    fun aTransientFailureStopsTheDrainAndBacksOffWithJitter() = runTest {
        val a = device()
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        a.repo.addNote("task-1", "note")
        server.failNextPush(2)

        val first = a.engine.drainOnce()
        val stop1 = first.stopped as StopReason.TransientFailure
        // random = 0.5, first failure: 2000 ms base, equal jitter = 1000 + 500
        assertEquals(clock.now + 1_500, stop1.retryAt)
        assertEquals(2, a.opCount())
        assertEquals(1, a.store.pendingOps(10).first().attempts)
        assertEquals(1, a.api.pushCalls)

        // Still inside the window: no call reaches the server.
        val second = a.engine.drainOnce()
        assertTrue(second.stopped is StopReason.BackingOff)
        assertEquals(1, a.api.pushCalls)

        // Window over: second failure doubles the wait (4000 ms base: 2000 + 1000).
        clock.advance(1_500)
        val third = a.engine.drainOnce().stopped as StopReason.TransientFailure
        assertEquals(clock.now + 3_000, third.retryAt)
        assertEquals(2, a.api.pushCalls)

        clock.advance(3_000)
        val ok = a.engine.drainOnce()
        assertNull(ok.stopped)
        assertEquals(2, ok.applied)
        assertEquals(0, a.opCount())
        assertNull(a.engine.healthNow().lastError)
    }

    @Test
    fun aForcedDrainIgnoresTheBackoffWindow() = runTest {
        val a = device()
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        server.failNextPush(1)
        a.engine.drainOnce()
        val forced = a.engine.drainOnce(force = true)
        assertNull(forced.stopped)
        assertEquals(1, forced.applied)
    }

    @Test
    fun aPermanentRejectionIsDeadLetteredAndTheDrainContinues() = runTest {
        val a = device()
        // Built by hand: the repository would have refused this jump, but a bad op can still reach the outbox.
        val bad = Op("bad-op", "task-1", OpKind.TRANSITION, 1, OpPayloads.transition(TaskStatus.SUBMITTED), clock.now)
        a.store.applyLocalChange(a.store.getTask("task-1")!!.copy(status = TaskStatus.SUBMITTED), bad)
        a.repo.changeStatus("task-2", TaskStatus.IN_PROGRESS)
        val events = mutableListOf<SyncEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { a.engine.events.toList(events) }

        val result = a.engine.syncNow()

        assertEquals(1, result.drain.deadLettered)
        assertEquals(1, result.drain.applied)
        assertEquals(TaskStatus.IN_PROGRESS, server.task("task-2")!!.status)
        val health = a.engine.healthNow()
        assertEquals(0, health.outboxDepth)
        assertEquals(1, health.deadLetters)
        assertTrue(events.any { it is SyncEvent.OpDeadLettered && it.opId == "bad-op" })
        // The phone's wrong guess is gone after the pull: it shows what the server has.
        assertEquals(TaskStatus.ASSIGNED, a.status("task-1"))
    }

    @Test
    fun anOpThatKeepsFailingIsDeadLetteredOnceAttemptsPassTheLimit() = runTest {
        val a = device(config = SyncConfig(maxAttempts = 2))
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        server.failNextPush(10)
        a.engine.drainOnce(force = true)
        a.engine.drainOnce(force = true)
        assertEquals(1, a.opCount())
        a.engine.drainOnce(force = true)
        val health = a.engine.healthNow()
        assertEquals(0, health.outboxDepth)
        assertEquals(1, health.deadLetters)
    }

    // ---- conflicts ----

    @Test
    fun aStaleBaseVersionConflictsTakesTheServerTaskAndTellsTheUser() = runTest {
        val a = device()
        val events = mutableListOf<SyncEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { a.engine.events.toList(events) }
        a.repo.changeStatus("task-2", TaskStatus.IN_PROGRESS)
        a.repo.addNote("task-2", "stock is in the backroom")
        a.repo.changeStatus("task-2", TaskStatus.SUBMITTED)
        assertTrue(server.simulateManagerEdit("task-2"))

        val result = a.engine.syncNow()

        assertEquals(1, result.drain.conflicts)
        val serverTask = server.task("task-2")!!
        assertEquals(serverTask, a.store.getTask("task-2"))
        assertEquals(TaskStatus.ASSIGNED, serverTask.status)
        assertEquals("Ravi M.", serverTask.assignee)
        val conflict = events.filterIsInstance<SyncEvent.ConflictResolved>().single()
        assertEquals("task-2", conflict.taskId)
        assertEquals(1, conflict.droppedLocalOps)
        assertTrue(conflict.message.contains(serverTask.title))
        assertTrue(conflict.message.contains("Ravi M."))
        assertTrue(conflict.message.contains("IN_PROGRESS"))
        // The later status change is dropped. The note is evidence, so it still goes through.
        assertEquals(0, a.opCount())
        assertEquals(1, server.allEvidence().size)
        assertEquals(TaskStatus.ASSIGNED, server.task("task-2")!!.status)
    }

    // ---- pull ----

    @Test
    fun pullAppliesUpsertsAndTombstonesAndAdvancesTheCursorTogether() = runTest {
        val a = Device("phone-A", server, clock, SyncConfig(pullLimit = 3))
        val first = a.engine.pullOnce()
        assertEquals(3, first.pages)
        assertEquals(8, first.upserts)
        assertEquals("8", a.store.cursor())
        assertEquals(8, a.store.observeTasks().first().size)

        server.cancelTask("task-8")
        server.simulateManagerEdit("task-3")
        val second = a.engine.pullOnce()

        assertEquals(1, second.tombstones)
        assertEquals(1, second.upserts)
        assertNull(a.store.getTask("task-8"))
        assertEquals(2L, a.store.getTask("task-3")!!.version)
        assertEquals(7, a.store.observeTasks().first().size)
        assertEquals(server.currentCursor(), a.store.cursor())
    }

    @Test
    fun aPullThatFailsLeavesTheCursorAlone() = runTest {
        val a = device()
        val cursor = a.store.cursor()
        server.setOnline(false)
        val r = a.engine.pullOnce()
        assertNotNull(r.failure)
        assertEquals(cursor, a.store.cursor())
    }

    @Test
    fun theManagerApprovesAndThePullBringsBackApproved() = runTest {
        val a = device()
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        a.repo.changeStatus("task-1", TaskStatus.SUBMITTED)
        a.engine.syncNow()
        assertEquals(TaskStatus.SUBMITTED, a.status("task-1"))
        assertTrue(server.approve("task-1"))
        a.engine.syncNow()
        assertEquals(TaskStatus.APPROVED, a.status("task-1"))
        assertEquals(4L, a.store.getTask("task-1")!!.version)
        // A rejection comes back too, and the phone may restart the work.
        a.repo.changeStatus("task-3", TaskStatus.IN_PROGRESS)
        a.repo.changeStatus("task-3", TaskStatus.SUBMITTED)
        a.engine.syncNow()
        server.reject("task-3")
        a.engine.syncNow()
        assertEquals(TaskStatus.REJECTED, a.status("task-3"))
        assertEquals(ActionResult.Done, a.repo.changeStatus("task-3", TaskStatus.IN_PROGRESS))
    }

    // ---- shelf counts and evidence ----

    @Test
    fun twoShelfCountObservationsFromTwoDevicesBothSurvive() = runTest {
        val a = device("phone-A")
        val b = device("phone-B")
        a.repo.changeStatus("task-4", TaskStatus.IN_PROGRESS)
        a.engine.syncNow()
        b.engine.syncNow()
        a.repo.addShelfCount("task-4", "OIL-1L", 9)
        clock.advance(60_000)
        b.repo.addShelfCount("task-4", "OIL-1L", 12)
        a.engine.syncNow()
        b.engine.syncNow()
        a.engine.syncNow()

        val onServer = server.allEvidence().map { it.evidence as Evidence.ShelfCount }
        assertEquals(listOf(9, 12), onServer.map { it.observedQty })
        val latest = server.currentShelfCounts().getValue("OIL-1L")
        assertEquals(12, (latest.evidence as Evidence.ShelfCount).observedQty)
        assertEquals("phone-B", latest.deviceId)
        // Each phone holds both observations, nobody overwrote anybody.
        for (d in listOf(a, b)) {
            val held = d.store.observeEvidence("task-4").first().map { (it.evidence as Evidence.ShelfCount).observedQty }
            assertEquals(listOf(9, 12), held)
        }
    }

    @Test
    fun latestShelfCountTiesAreBrokenTheSameWayEverywhere() {
        val t = 1_000L
        fun item(id: String, qty: Int) = dev.storeops.core.domain.EvidenceItem(id, "t", "d", t, Evidence.ShelfCount("S", qty, t))
        val one = ConflictPolicy.latestShelfCounts(listOf(item("a", 1), item("b", 2)))
        val two = ConflictPolicy.latestShelfCounts(listOf(item("b", 2), item("a", 1)))
        assertEquals(one, two)
    }

    @Test
    fun theRepositoryRefusesAnIllegalMoveAndWritesNothing() = runTest {
        val a = device()
        val r = a.repo.changeStatus("task-1", TaskStatus.SUBMITTED)
        assertTrue(r is ActionResult.NotAllowed)
        val approve = a.repo.changeStatus("task-1", TaskStatus.APPROVED)
        assertTrue(approve is ActionResult.NotAllowed)
        val early = a.repo.addNote("task-1", "too early")
        assertTrue(early is ActionResult.NotAllowed)
        assertEquals(ActionResult.TaskNotFound, a.repo.changeStatus("nope", TaskStatus.IN_PROGRESS))
        assertEquals(0, a.opCount())
        assertEquals(TaskStatus.ASSIGNED, a.status("task-1"))
    }

    @Test
    fun theLocalWriteTouchesTaskEvidenceAndOutboxTogether() = runTest {
        val a = device()
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        a.repo.addBarcodeScan("task-1", "8901234567890", "EAN-13")
        val evidence = a.store.observeEvidence("task-1").first()
        val ops = a.store.pendingOps(10)
        assertEquals(TaskStatus.IN_PROGRESS, a.status("task-1"))
        assertEquals(1, evidence.size)
        assertEquals(listOf(OpKind.TRANSITION, OpKind.ADD_BARCODE_SCAN), ops.map { it.kind })
        assertEquals(evidence.single().evidenceId, OpPayloads.decodeEvidence(ops[1])!!.evidenceId)
    }

    // ---- health ----

    @Test
    fun syncHealthNumbersAreCorrect() = runTest {
        val a = device()
        val afterFirstPull = a.engine.healthNow()
        assertEquals(0, afterFirstPull.outboxDepth)
        assertNull(afterFirstPull.oldestPendingAgeMillis)
        assertEquals(clock.now, afterFirstPull.lastSuccessfulSyncAt)

        val start = clock.now
        a.repo.changeStatus("task-1", TaskStatus.IN_PROGRESS)
        clock.advance(1_000)
        a.repo.addNote("task-1", "one")
        clock.advance(1_000)
        a.repo.addNote("task-1", "two")
        clock.advance(8_000)
        server.failNextPush(1, "simulated 503")
        a.engine.drainOnce()

        val h = a.engine.healthNow()
        assertEquals(3, h.outboxDepth)
        assertEquals(10_000L, h.oldestPendingAgeMillis)
        assertEquals(0, h.deadLetters)
        assertEquals("simulated 503", h.lastError)
        assertEquals(start, h.lastSuccessfulSyncAt)

        clock.advance(5_000)
        a.engine.syncNow(force = true)
        val done = a.engine.healthNow()
        assertEquals(0, done.outboxDepth)
        assertNull(done.oldestPendingAgeMillis)
        assertNull(done.lastError)
        assertEquals(clock.now, done.lastSuccessfulSyncAt)
    }
}
