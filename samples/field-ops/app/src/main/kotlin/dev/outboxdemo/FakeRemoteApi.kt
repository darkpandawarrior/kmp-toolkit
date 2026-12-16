package dev.outboxdemo

import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.ChangePage
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.RemoteApi
import dev.storeops.core.sync.RemoteUnavailable
import kotlinx.coroutines.delay
import kotlin.random.Random

/** What a flaky network does to one push. */
enum class Fault {
    NONE,

    /** The request never reaches the server. */
    DROPPED,

    /** The server applies the batch, then the reply is lost on the way back. The retry gets DUPLICATE. */
    LOST_REPLY,
}

/**
 * The Demo tools "Flaky network" switch. About 15% of pushes are dropped and about 20% are applied but their
 * reply is lost (so about a third fail), and every call takes 300 to 900 ms. Seeded, so a run can be repeated. The first push after
 * the switch is turned on always loses its reply, so the idempotency story shows up every time.
 */
class FlakyNetwork(
    seed: Long = 7,
) {
    private val random = Random(seed)

    @Volatile var enabled: Boolean = false
        set(value) {
            if (value && !field) guaranteeLoss = true
            field = value
        }

    @Volatile private var guaranteeLoss = true

    @Synchronized
    fun nextFault(): Fault {
        if (!enabled) return Fault.NONE
        if (guaranteeLoss) {
            guaranteeLoss = false
            return Fault.LOST_REPLY
        }
        val r = random.nextDouble()
        return when {
            r < 0.15 -> Fault.DROPPED
            r < 0.35 -> Fault.LOST_REPLY
            else -> Fault.NONE
        }
    }

    @Synchronized
    fun nextLatency(): Long = 300L + random.nextLong(601)
}

/** RemoteApi over the in-process fake server, with a pause so the "sending" state is visible on screen. */
class FakeRemoteApi(
    private val server: FakeStoreServer,
    private val latencyMillis: Long = 400,
    private val flaky: FlakyNetwork = FlakyNetwork(),
    private val pause: suspend (Long) -> Unit = { delay(it) },
) : RemoteApi {
    private fun latency() = if (flaky.enabled) flaky.nextLatency() else latencyMillis

    override suspend fun push(batch: List<Op>): List<OpResult> {
        pause(latency())
        // An empty batch has nothing to lose, so it must not use up a fault.
        val fault = if (batch.isEmpty()) Fault.NONE else flaky.nextFault()
        if (fault == Fault.DROPPED) throw RemoteUnavailable("Network error, nothing was sent")
        val results = server.push(batch)
        if (fault == Fault.LOST_REPLY) throw RemoteUnavailable("Network error, the reply was lost")
        return results
    }

    override suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage {
        pause(latency())
        return server.pull(cursor, limit)
    }
}
