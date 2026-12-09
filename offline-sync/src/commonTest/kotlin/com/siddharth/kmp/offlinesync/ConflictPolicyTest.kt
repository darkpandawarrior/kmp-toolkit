package com.siddharth.kmp.offlinesync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConflictPolicyTest {
    @Test
    fun aKindThatIsNotListedIsAppendOnlySoItNeverBlocksTheQueue() {
        assertEquals(ConflictRule.APPEND_ONLY, testPolicy.rule("something-new"))
        assertFalse(testPolicy.needsVersionCheck("something-new"))
        assertFalse(ConflictPolicy.AppendOnly.needsVersionCheck(RENAME))
    }

    @Test
    fun onlyTheServerOwnedKindsAreVersionChecked() {
        assertTrue(testPolicy.needsVersionCheck(RENAME))
        assertFalse(testPolicy.needsVersionCheck(NOTE))
        assertEquals(listOf(RENAME), testPolicy.versionCheckedKinds)
    }

    @Test
    fun latestPerKeyTiesAreBrokenTheSameWayInEveryOrder() {
        val t = 1_000L

        fun note(
            id: String,
            text: String,
        ) = Note(id, "sku-1", text, t, "d")
        val a = note("a", "1")
        val b = note("b", "2")

        val one = ConflictPolicy.latestPerKey(listOf(a, b), { it.docId }, { it.observedAt }, { it.id })
        val two = ConflictPolicy.latestPerKey(listOf(b, a), { it.docId }, { it.observedAt }, { it.id })

        assertEquals(one, two)
        assertEquals("b", one.getValue("sku-1").id)
    }

    @Test
    fun latestPerKeyPrefersTheNewerObservationAndSkipsItemsWithoutAKey() {
        val old = Note("z", "sku-1", "old", 1, "d")
        val new = Note("a", "sku-1", "new", 2, "d")
        val other = Note("m", "sku-2", "other", 1, "d")

        val latest =
            ConflictPolicy.latestPerKey(
                listOf(old, new, other),
                key = { if (it.id == "m") null else it.docId },
                observedAt = { it.observedAt },
                tieBreak = { it.id },
            )

        assertEquals(mapOf("sku-1" to new), latest)
    }
}
