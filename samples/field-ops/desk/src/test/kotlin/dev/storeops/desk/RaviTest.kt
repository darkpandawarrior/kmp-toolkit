package dev.storeops.desk

import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.Clock
import dev.storeops.server.DEMO_SKU
import dev.storeops.server.SHELF_AT_START
import dev.storeops.server.StoreHttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Each command is a fresh object, like a fresh process, so the saved file is what carries the state. */
class RaviTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = System.currentTimeMillis()
    private val store = FakeStoreServer(Clock { System.currentTimeMillis() })
    private lateinit var server: StoreHttpServer
    private lateinit var file: java.io.File

    @Before
    fun up() {
        runBlocking { store.seedStock(DEMO_SKU, SHELF_AT_START) }
        server = StoreHttpServer(store, 0).also { it.start() }
        file = tmp.newFolder().resolve("state.json")
    }

    @After
    fun down() = server.stop()

    private fun ravi(vararg args: String) = Ravi("http://localhost:${server.port}", file, now).run(args.toList())

    @Test
    fun offlineRemovalIsSavedAcrossCommandsAndNothingIsSentUntilOnline() {
        ravi("offline")
        assertTrue(ravi("remove", "butter", "2").contains("Removed 2 butter-500g"))
        assertTrue(ravi("sync").contains("nothing was sent"))
        assertEquals(3, runBlocking { store.stockLevel(DEMO_SKU).onHand })
        ravi("online")
        assertTrue(ravi("sync").startsWith("Sent 1: 1 accepted"))
        assertEquals(1, runBlocking { store.stockLevel(DEMO_SKU).onHand })
    }

    @Test
    fun aSecondSyncDoesNotSendTheSameChangeAgain() {
        ravi("remove", "butter", "1")
        ravi("sync")
        assertTrue(ravi("sync").startsWith("Nothing is waiting"))
        assertEquals(2, runBlocking { store.stockLevel(DEMO_SKU).onHand })
    }

    @Test
    fun aWrongClockMakesTheCountNeedReview() {
        ravi("clock", "+3h")
        ravi("count", "butter", "4")
        assertTrue(ravi("sync").contains("needs review"))
        assertEquals(3, runBlocking { store.stockLevel(DEMO_SKU).onHand })
    }

    @Test
    fun statusShowsTheServerShelf() {
        ravi("remove", "butter", "2")
        ravi("sync")
        assertTrue(ravi("status").contains("butter 500 g has 1 on the shelf"))
    }

    @Test
    fun anUnknownCommandIsAnError() {
        assertTrue(ravi("dance").startsWith("Error"))
    }
}
