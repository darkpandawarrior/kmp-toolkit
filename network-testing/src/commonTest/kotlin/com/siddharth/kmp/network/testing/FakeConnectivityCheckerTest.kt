package com.siddharth.kmp.network.testing

import com.siddharth.kmp.network.ConnectivityChecker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class FakeConnectivityCheckerTest {
    @Test
    fun starts_online_and_follows_the_online_property() {
        val checker: ConnectivityChecker = FakeConnectivityChecker()
        assertTrue(checker.isOnline())

        (checker as FakeConnectivityChecker).online = false

        assertFalse(checker.isOnline())
    }

    @Test
    fun can_start_offline() {
        assertFalse(FakeConnectivityChecker(initiallyOnline = false).isOnline())
    }

    @Test
    fun an_observable_fake_pushes_the_current_value_then_every_change() =
        runTest(UnconfinedTestDispatcher()) {
            val checker = FakeConnectivityChecker(initiallyOnline = false)
            val seen = mutableListOf<Boolean>()
            val job = launch { checker.observeIsOnline().take(3).toList(seen) }

            checker.online = true
            checker.online = false
            job.join()

            assertTrue(checker.canObserveConnectivity())
            assertEquals(listOf(false, true, false), seen)
        }

    @Test
    fun a_non_observable_fake_is_a_single_shot_and_says_so() =
        runTest {
            val checker = FakeConnectivityChecker(initiallyOnline = true, observable = false)

            assertFalse(checker.canObserveConnectivity())
            assertTrue(checker.observeIsOnline().first())

            checker.online = false
            assertFalse(checker.observeIsOnline().first())
        }
}
