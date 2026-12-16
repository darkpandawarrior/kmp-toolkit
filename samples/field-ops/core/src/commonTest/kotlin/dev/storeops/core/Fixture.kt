package dev.storeops.core

import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.fake.InMemoryLocalStore
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.RemoteApi
import dev.storeops.core.sync.StoreRepository
import dev.storeops.core.sync.SyncConfig
import dev.storeops.core.sync.SyncEngine

/** 2026-12-07 10:00 IST. Tests move time by hand. */
class TestClock(var now: Long = 1_796_617_800_000L) : Clock {
    override fun nowMillis(): Long = now

    fun advance(millis: Long) {
        now += millis
    }
}

/** Wraps an api and records every batch that reaches it. */
class RecordingApi(private val inner: RemoteApi) : RemoteApi by inner {
    val batches = mutableListOf<List<Op>>()
    var pushCalls = 0

    override suspend fun push(batch: List<Op>) =
        run {
            pushCalls++
            batches += batch
            inner.push(batch)
        }
}

/** One phone: its own database, engine and repository, talking to a shared server. */
class Device(
    val name: String,
    val server: FakeStoreServer,
    val clock: TestClock,
    config: SyncConfig = SyncConfig(),
) {
    val store = InMemoryLocalStore()
    val api = RecordingApi(server)
    var ids = 0
    val engine = SyncEngine(store, api, clock, random = { 0.5 }, config = config)
    val repo = StoreRepository(store, engine, clock, deviceId = name, newId = { "$name-id-${++ids}" })
}

fun newServer(clock: TestClock) = FakeStoreServer(clock)
