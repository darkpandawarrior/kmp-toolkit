package dev.outboxdemo

import dev.storeops.core.sync.ChangePage
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.RemoteApi

/** Sends to the built-in server or to the laptop one, whichever the Demo controls switch says right now. */
class SwitchableRemoteApi(
    private val builtIn: RemoteApi,
    private val laptop: RemoteApi,
    private val useLaptop: () -> Boolean,
) : RemoteApi {
    private fun current() = if (useLaptop()) laptop else builtIn

    override suspend fun push(batch: List<Op>): List<OpResult> = current().push(batch)

    override suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage = current().pull(cursor, limit)
}
