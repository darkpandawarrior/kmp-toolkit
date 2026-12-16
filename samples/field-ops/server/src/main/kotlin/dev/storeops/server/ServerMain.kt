package dev.storeops.server

import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.Clock
import kotlinx.coroutines.runBlocking

/** `scripts/server.sh [port]`. Port 8080 by default. Binds all interfaces so an emulator or a phone can reach it. */
fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toIntOrNull() ?: 8080
    val clock = Clock { System.currentTimeMillis() }
    // Same seed shift as the phone demo, so some tasks are overdue and some are due soon.
    val store = FakeStoreServer(clock, seedDayStart = { now -> now - 9 * 3_600_000L })
    runBlocking { store.seedStock(DEMO_SKU, SHELF_AT_START) }
    val server = StoreHttpServer(store, port) { println("${java.time.LocalTime.now().withNano(0)}  $it") }
    server.start()
    println("Store server on http://localhost:${server.port}  (emulator: http://10.0.2.2:${server.port})")
    println("Butter 500 g has $SHELF_AT_START on the shelf. Ctrl-C to stop. Reset: POST /v1/admin/reset")
    Thread.currentThread().join()
}
