package dev.storeops.server

import dev.storeops.core.domain.AdjustmentReason
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.fake.InMemoryLocalStore
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.RemoteUnavailable
import dev.storeops.core.sync.StockDesk
import dev.storeops.core.sync.StockOpResult
import dev.storeops.core.sync.StoreRepository
import dev.storeops.core.sync.SyncEngine
import dev.storeops.remote.HttpRemoteApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The real HTTP server on a free port, called by the real HTTP client. No mocks between them. */
class StoreHttpServerTest {
    private val clock = Clock { System.currentTimeMillis() }
    private val store = FakeStoreServer(clock)
    private lateinit var server: StoreHttpServer
    private lateinit var api: HttpRemoteApi

    @Before
    fun up() {
        runBlocking { store.seedStock(DEMO_SKU, SHELF_AT_START) }
        server = StoreHttpServer(store, 0)
        server.start()
        api = HttpRemoteApi("http://localhost:${server.port}")
    }

    @After
    fun down() = server.stop()

    @Test
    fun healthAnswers() =
        runBlocking {
            assertEquals(true, api.health()["ok"])
        }

    @Test
    fun twoPhonesRemovingTheLastUnitsOverHttpAreBothAcceptedAndStockGoesNegative() =
        runBlocking {
            val asha = StockDesk("asha", clock)
            val ravi = StockDesk("ravi", clock)
            asha.removeStock(DEMO_SKU, 2, AdjustmentReason.REMOVED, "Asha")
            ravi.removeStock(DEMO_SKU, 2, AdjustmentReason.REMOVED, "Ravi")
            assertEquals(1, ravi.sync(api).accepted)
            assertEquals(1, api.stockStatus(DEMO_SKU)["onHand"].let { (it as Number).toInt() })
            assertEquals(1, asha.sync(api).accepted)
            val status = api.stockStatus(DEMO_SKU)
            assertEquals(-1, (status["onHand"] as Number).toInt())
            assertEquals(listOf("Recount butter 500 g, system shows -1"), status["recounts"])
            // The recount is also a task, so any phone that pulls gets it.
            assertTrue(api.pull(null, 100).upserts.any { it.title == "Recount butter 500 g, system shows -1" })
        }

    @Test
    fun reservationsAreDecidedInTheOrderRequestsReachTheServer() =
        runBlocking {
            val asha = StockDesk("asha", clock)
            val ravi = StockDesk("ravi", clock)
            val first = asha.reserve(DEMO_SKU, 2, "Asha")
            val second = ravi.reserve(DEMO_SKU, 2, "Ravi")
            // Ravi's request reaches the server first, so he wins although Asha asked first.
            ravi.sync(api)
            asha.sync(api)
            assertTrue(ravi.answer(second) is StockOpResult.Confirmed)
            assertEquals(StockOpResult.Rejected("only 1 left"), asha.answer(first))
        }

    @Test
    fun aRetriedBatchIsAnsweredOnceNotTwice() =
        runBlocking {
            val ravi = StockDesk("ravi", clock)
            ravi.removeStock(DEMO_SKU, 1, AdjustmentReason.REMOVED, "Ravi")
            val request = dev.storeops.core.sync.StockSyncRequest("ravi", clock.nowMillis(), ravi.pendingOps())
            api.pushStock(request)
            val again = api.pushStock(request)
            assertTrue(again.results.single() is StockOpResult.Duplicate)
            assertEquals(2, (api.stockStatus(DEMO_SKU)["onHand"] as Number).toInt())
        }

    @Test
    fun theTaskEngineSyncsOverHttpToo() =
        runBlocking {
            val local = InMemoryLocalStore()
            val engine = SyncEngine(local, api, clock)
            val repo = StoreRepository(local, engine, clock, deviceId = "ravi-laptop")
            engine.syncNow(force = true)
            val tasks = repo.tasks.first()
            assertEquals(8, tasks.size)
            val target = tasks.first { it.status == TaskStatus.ASSIGNED }
            repo.changeStatus(target.id, TaskStatus.IN_PROGRESS)
            val result = engine.syncNow(force = true)
            assertEquals(1, result.drain.applied)
            assertEquals(TaskStatus.IN_PROGRESS, store.task(target.id)?.status)
            assertNotNull(repo.task(target.id).first())
        }

    @Test
    fun aServerThatIsNotThereIsRemoteUnavailableSoWorkStaysQueued() {
        val dead = HttpRemoteApi("http://localhost:1", connectTimeoutMillis = 500)
        assertThrows(RemoteUnavailable::class.java) { runBlocking { dead.health() } }
    }

    @Test
    fun resetPutsTheShelfBackToThree() =
        runBlocking {
            val ravi = StockDesk("ravi", clock)
            ravi.removeStock(DEMO_SKU, 3, AdjustmentReason.REMOVED, "Ravi")
            ravi.sync(api)
            api.reset()
            assertEquals(3, (api.stockStatus(DEMO_SKU)["onHand"] as Number).toInt())
        }
}
