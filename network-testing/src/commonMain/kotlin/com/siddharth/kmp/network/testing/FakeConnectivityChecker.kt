package com.siddharth.kmp.network.testing

import com.siddharth.kmp.network.ConnectivityChecker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A [ConnectivityChecker] a test drives by hand: set [online] and both [isOnline] and [observeIsOnline] follow.
 *
 * [observable] picks which of the two real behaviours it imitates. `true` (the default) is a push observer like
 * the Android, iOS and JVM checkers: [observeIsOnline] emits the current value, then every change, and
 * [canObserveConnectivity] is true. `false` is the wasmJs and `AlwaysOnlineConnectivityChecker` shape: one value
 * and done, [canObserveConnectivity] false. A consumer that falls back to a timer when it cannot observe, such as
 * the outbox drain, is tested against both.
 */
class FakeConnectivityChecker(
    initiallyOnline: Boolean = true,
    private val observable: Boolean = true,
) : ConnectivityChecker {
    private val state = MutableStateFlow(initiallyOnline)

    /** The connectivity the fake reports. Assigning it is how a test goes offline or comes back. */
    var online: Boolean
        get() = state.value
        set(value) {
            state.value = value
        }

    override fun isOnline(): Boolean = state.value

    override fun observeIsOnline(): Flow<Boolean> = if (observable) state else super.observeIsOnline()

    override fun canObserveConnectivity(): Boolean = observable
}
