package com.siddharth.kmp.offlineoutbox.testing

import com.siddharth.kmp.offlineoutbox.DraftStatus
import com.siddharth.kmp.offlineoutbox.RoomChangeBus
import com.siddharth.kmp.offlineoutbox.RoomSubmitOutbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomSubmitOutboxTest {
    @Test
    fun enqueue_then_markSubmitted_updatesStatus() =
        runTest {
            val outbox = RoomSubmitOutbox(InMemorySubmitDraftDao(), Json, Int.serializer())

            outbox.enqueue("form", "key1", 42)
            outbox.markSubmitted("form", "key1")

            val entry = outbox.drafts("form").first().single()
            assertEquals(DraftStatus.SUBMITTED, entry.status)
            assertEquals(42, entry.payload)
        }

    @Test
    fun markFailed_setsErrorMessage() =
        runTest {
            val outbox = RoomSubmitOutbox(InMemorySubmitDraftDao(), Json, Int.serializer())

            outbox.enqueue("form", "key1", 7)
            outbox.markFailed("form", "key1", "network down")

            val entry = outbox.drafts("form").first().single()
            assertEquals(DraftStatus.FAILED, entry.status)
            assertEquals("network down", entry.errorMessage)
        }

    @Test
    fun clear_removesAllDraftsForFormKey() =
        runTest {
            val outbox = RoomSubmitOutbox(InMemorySubmitDraftDao(), Json, Int.serializer())

            outbox.enqueue("form", "key1", 1)
            outbox.enqueue("form", "key2", 2)
            outbox.clear("form")

            assertTrue(outbox.drafts("form").first().isEmpty())
        }

    @Test
    fun changeBus_notify_emitsTableSet() =
        runTest {
            val received = mutableListOf<Set<String>>()
            val outbox = RoomSubmitOutbox(InMemorySubmitDraftDao(), Json, Int.serializer())
            val job =
                launch(Dispatchers.Unconfined) {
                    RoomChangeBus.changes.collect { received += it }
                }
            outbox.enqueue("form", "key1", 1)
            job.cancel()
            assertEquals(setOf("submit_drafts"), received.last())
        }
}
