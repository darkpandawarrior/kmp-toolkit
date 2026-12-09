package com.siddharth.kmp.offlinesync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Ported from outbox-demo :core SyncEngineTest. The store-ops domain (tasks, evidence, shelf counts) is
// replaced by a Doc with a version and an append-only Note; the behaviour under test is the same.
@OptIn(ExperimentalCoroutinesApi::class)
class SyncEngineTest {
    private val clock = TestClock()
    private val server = FakeServer(clock)

    private suspend fun device(
        name: String = "phone-A",
        config: SyncConfig = SyncConfig(),
    ): Device = Device(name, server, clock, config).also { it.engine.pullOnce() }

    private suspend fun Device.opCount() = engine.healthNow().outboxDepth

    // ---- idempotency ----

    @Test
    fun replayingTheSameBatchReturnsDuplicateAndChangesNothing() =
        runTest {
            val a = device()
            a.rename("doc-1", "One")
            a.rename("doc-2", "Two")
            a.engine.drainOnce()
            val before = server.allDocs()
            val notesBefore = server.allNotes()
            val cursorBefore = server.currentCursor()
            val appliedBefore = server.appliedOpCount()

            val replay = server.replayLastBatch()

            assertEquals(2, replay.size)
            assertTrue(replay.all { it is OpResult.Duplicate })
            assertEquals(before, server.allDocs())
            assertEquals(notesBefore, server.allNotes())
            assertEquals(cursorBefore, server.currentCursor())
            assertEquals(appliedBefore, server.appliedOpCount())
        }

    @Test
    fun aLostAnswerIsHarmlessTheOpIsDuplicateAndLaterOpsDoNotConflict() =
        runTest {
            val a = device()
            a.rename("doc-1", "First")
            a.rename("doc-1", "Second")
            // The first op reaches the server but the phone never hears back.
            val first = a.store.pendingOps(10).first()
            server.push(listOf(first))

            val result = a.engine.drainOnce()

            assertEquals(1, result.duplicates)
            assertEquals(1, result.applied)
            assertEquals(0, result.conflicts)
            assertEquals("Second", server.doc("doc-1")!!.title)
            assertEquals(3L, server.doc("doc-1")!!.version)
            assertEquals(0, a.opCount())
        }

    // ---- ordering ----

    @Test
    fun opsLeaveInFifoOrderPerEntityAcrossBatches() =
        runTest {
            val a = device(config = SyncConfig(batchSize = 2))
            a.rename("doc-1", "A1")
            a.rename("doc-2", "B1")
            a.addNote("doc-1", "first note")
            a.rename("doc-1", "A2")
            a.addNote("doc-2", "second note")
            val enqueued = a.store.pendingOps(10).map { it.opId }

            a.engine.drainOnce()

            val sent =
                a.api.batches
                    .flatten()
                    .map { it.opId }
            assertEquals(enqueued, sent)
            assertEquals(3, a.api.batches.size)
            val doc1Ops =
                a.api.batches
                    .flatten()
                    .filter { it.entityId == "doc-1" }
                    .map { it.kind }
            assertEquals(listOf(RENAME, NOTE, RENAME), doc1Ops)
            assertEquals("A2", server.doc("doc-1")!!.title)
            assertEquals("B1", server.doc("doc-2")!!.title)
            assertEquals(0, a.opCount())
        }

    @Test
    fun aVersionCheckedOpHoldsBackLaterOpsOfItsEntityButNotOtherEntities() =
        runTest {
            val a = device()
            a.rename("doc-1", "A1")
            a.rename("doc-1", "A2")
            a.addNote("doc-2", "elsewhere")

            a.engine.drainOnce()

            // First pass: rename A1 and the doc-2 note. A2 waited for the new version of doc-1.
            assertEquals(
                listOf(RENAME, NOTE),
                a.api.batches
                    .first()
                    .map { it.kind },
            )
            assertEquals(2, a.api.batches.size)
        }

    // ---- failures ----

    @Test
    fun aTransientFailureStopsTheDrainAndBacksOffWithJitter() =
        runTest {
            val a = device()
            a.rename("doc-1", "One")
            a.addNote("doc-1", "note")
            server.failNextPush(2)

            val first = a.engine.drainOnce()
            val stop1 = first.stopped as StopReason.TransientFailure
            // random = 0.5, first failure: 2000 ms base, equal jitter = 1000 + 500
            assertEquals(clock.now + 1_500, stop1.retryAt)
            assertEquals(2, a.opCount())
            assertEquals(
                1,
                a.store
                    .pendingOps(10)
                    .first()
                    .attempts,
            )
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
    fun backoffDoublesUpToTheCapAndJitterStaysInTheUpperHalf() {
        val low = SyncEngine(newStore(), FakeServer(clock), clock, random = { 0.0 })
        val high = SyncEngine(newStore(), FakeServer(clock), clock, random = { 0.999999 })

        assertEquals(1_000, low.backoffMillis(1))
        assertEquals(2_000, low.backoffMillis(2))
        // 2000 * 2^5 = 64000, capped at 60000: the floor of the jitter range is half the cap.
        assertEquals(30_000, low.backoffMillis(6))
        assertEquals(30_000, low.backoffMillis(1_000))
        assertTrue(high.backoffMillis(1) in 1_000..1_999)
        assertTrue(high.backoffMillis(1_000) in 30_000..59_999)
    }

    @Test
    fun aForcedDrainIgnoresTheBackoffWindow() =
        runTest {
            val a = device()
            a.rename("doc-1", "One")
            server.failNextPush(1)
            a.engine.drainOnce()
            val forced = a.engine.drainOnce(force = true)
            assertNull(forced.stopped)
            assertEquals(1, forced.applied)
        }

    @Test
    fun aPermanentRejectionIsDeadLetteredAndTheDrainContinues() =
        runTest {
            val a = device()
            a.rename("doc-1", "") // the server refuses a blank title for good
            a.rename("doc-2", "Two")
            val events = mutableListOf<SyncEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { a.engine.events.toList(events) }

            val result = a.engine.syncNow()

            assertEquals(1, result.drain.deadLettered)
            assertEquals(1, result.drain.applied)
            assertEquals("Two", server.doc("doc-2")!!.title)
            val health = a.engine.healthNow()
            assertEquals(0, health.outboxDepth)
            assertEquals(1, health.deadLetters)
            assertTrue(events.any { it is SyncEvent.OpDeadLettered && it.entityId == "doc-1" })
            // The phone's wrong guess is gone after the pull: it shows what the server has.
            assertEquals("Doc 1", a.store.entity("doc-1")!!.title)
        }

    @Test
    fun anOpThatKeepsFailingIsDeadLetteredOnceAttemptsPassTheLimit() =
        runTest {
            val a = device(config = SyncConfig(maxAttempts = 2))
            a.rename("doc-1", "One")
            server.failNextPush(10)
            a.engine.drainOnce(force = true)
            a.engine.drainOnce(force = true)
            assertEquals(1, a.opCount())
            a.engine.drainOnce(force = true)
            val health = a.engine.healthNow()
            assertEquals(0, health.outboxDepth)
            assertEquals(1, health.deadLetters)
        }

    @Test
    fun aDeadLetterCanBeRequeuedAndThenGoesThrough() =
        runTest {
            val a = device(config = SyncConfig(maxAttempts = 0))
            a.rename("doc-1", "One")
            server.failNextPush(1)
            a.engine.drainOnce(force = true)
            assertEquals(1, a.engine.healthNow().deadLetters)
            val dead =
                a.store
                    .observeOutbox()
                    .first()
                    .single()

            a.store.requeueDeadLetter(dead.op.opId)
            val result = a.engine.drainOnce(force = true)

            assertEquals(1, result.applied)
            assertEquals("One", server.doc("doc-1")!!.title)
        }

    @Test
    fun aServerThatAnswersTheWrongNumberOfResultsIsATransientFailure() =
        runTest {
            val short =
                object : RemoteApi<Doc, Note> by server {
                    override suspend fun push(batch: List<Op>): List<OpResult<Doc>> = emptyList()
                }
            val store = newStore()
            val engine = SyncEngine(store, short, clock, testPolicy, random = { 0.5 })
            engine.pullOnce()
            val doc = Doc("x", "X", "me", 1)
            store.applyLocalChange(doc, Op("op-1", "x", NOTE, 1, "n", clock.now))

            val stop = engine.drainOnce().stopped as StopReason.TransientFailure

            assertTrue(stop.message.contains("0 results for 1 ops"))
            assertEquals(1, store.pendingOps(10).size)
        }

    // ---- conflicts ----

    @Test
    fun aStaleBaseVersionConflictsTakesTheServerDocAndTellsTheUser() =
        runTest {
            val a = device()
            val events = mutableListOf<SyncEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { a.engine.events.toList(events) }
            a.rename("doc-2", "Mine")
            a.addNote("doc-2", "stock is in the backroom")
            a.rename("doc-2", "Mine again")
            assertTrue(server.simulateManagerEdit("doc-2"))

            val result = a.engine.syncNow()

            assertEquals(1, result.drain.conflicts)
            val serverDoc = server.doc("doc-2")!!
            assertEquals(serverDoc, a.store.entity("doc-2"))
            assertEquals("Ravi M.", serverDoc.assignee)
            val conflict = events.filterIsInstance<SyncEvent.ConflictResolved>().single()
            assertEquals("doc-2", conflict.entityId)
            assertEquals(1, conflict.droppedLocalOps)
            assertTrue(conflict.message.contains("Ravi M."))
            assertTrue(conflict.message.contains(RENAME))
            // The later rename is dropped. The note is append-only, so it still goes through.
            assertEquals(0, a.opCount())
            assertEquals(1, server.allNotes().size)
            assertEquals("Doc 2 (edited)", server.doc("doc-2")!!.title)
        }

    // ---- pull ----

    @Test
    fun pullAppliesUpsertsAndTombstonesAndAdvancesTheCursorTogether() =
        runTest {
            val a = Device("phone-A", server, clock, SyncConfig(pullLimit = 3))
            val first = a.engine.pullOnce()
            assertEquals(3, first.pages)
            assertEquals(8, first.upserts)
            assertEquals("8", a.store.cursor())
            assertEquals(
                8,
                a.store
                    .observeEntities()
                    .first()
                    .size,
            )

            server.remove("doc-8")
            server.simulateManagerEdit("doc-3")
            val second = a.engine.pullOnce()

            assertEquals(1, second.tombstones)
            assertEquals(1, second.upserts)
            assertNull(a.store.entity("doc-8"))
            assertEquals(2L, a.store.entity("doc-3")!!.version)
            assertEquals(
                7,
                a.store
                    .observeEntities()
                    .first()
                    .size,
            )
            assertEquals(server.currentCursor(), a.store.cursor())
        }

    @Test
    fun aPullThatFailsLeavesTheCursorAlone() =
        runTest {
            val a = device()
            val cursor = a.store.cursor()
            server.setOnline(false)
            val r = a.engine.pullOnce()
            assertNotNull(r.failure)
            assertEquals(cursor, a.store.cursor())
        }

    @Test
    fun aPullDoesNotOverwriteADocThatStillHasAVersionCheckedOpWaiting() =
        runTest {
            val a = device()
            a.rename("doc-1", "Mine")
            server.simulateManagerEdit("doc-1")

            a.engine.pullOnce()

            assertEquals("Mine", a.store.entity("doc-1")!!.title)
        }

    // ---- append-only data ----

    @Test
    fun twoDevicesAppendingNotesToTheSameDocBothSurviveOnEveryDevice() =
        runTest {
            val a = device("phone-A")
            val b = device("phone-B")
            a.addNote("doc-4", "nine on the shelf")
            clock.advance(60_000)
            b.addNote("doc-4", "twelve on the shelf")
            a.engine.syncNow()
            b.engine.syncNow()
            a.engine.syncNow()

            assertEquals(listOf("nine on the shelf", "twelve on the shelf"), server.allNotes().map { it.text })
            // Each phone holds both observations, nobody overwrote anybody.
            for (d in listOf(a, b)) {
                val held =
                    d.store
                        .observeAttachments("doc-4")
                        .first()
                        .map { it.text }
                assertEquals(listOf("nine on the shelf", "twelve on the shelf"), held.sorted())
            }
        }

    // ---- health ----

    @Test
    fun syncHealthNumbersAreCorrect() =
        runTest {
            val a = device()
            val afterFirstPull = a.engine.healthNow()
            assertEquals(0, afterFirstPull.outboxDepth)
            assertNull(afterFirstPull.oldestPendingAgeMillis)
            assertEquals(clock.now, afterFirstPull.lastSuccessfulSyncAt)

            val start = clock.now
            a.rename("doc-1", "One")
            clock.advance(1_000)
            a.addNote("doc-1", "one")
            clock.advance(1_000)
            a.addNote("doc-1", "two")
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
