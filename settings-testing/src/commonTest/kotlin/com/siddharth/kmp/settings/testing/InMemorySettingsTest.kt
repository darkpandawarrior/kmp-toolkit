package com.siddharth.kmp.settings.testing

import com.russhwolf.settings.ObservableSettings
import com.russhwolf.settings.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InMemorySettingsTest {
    @Test
    fun is_usable_wherever_a_Settings_is_expected() {
        val settings: Settings = InMemorySettings()

        settings.putString("name", "ada")
        settings.putInt("count", 3)

        assertEquals("ada", settings.getString("name", ""))
        assertEquals(3, settings.getInt("count", 0))
        assertEquals(setOf("name", "count"), settings.keys)
    }

    @Test
    fun initial_values_are_readable_and_a_missing_key_gives_null_or_the_default() {
        val settings = inMemorySettings("token" to "abc", "retries" to 2)

        assertEquals("abc", settings.getStringOrNull("token"))
        assertEquals(2, settings.getInt("retries", -1))
        assertNull(settings.getStringOrNull("missing"))
        assertEquals(7, settings.getInt("missing", 7))
    }

    @Test
    fun remove_and_clear_forget_values() {
        val settings = inMemorySettings("a" to "1", "b" to "2")

        settings.remove("a")
        assertFalse(settings.hasKey("a"))
        assertTrue(settings.hasKey("b"))

        settings.clear()
        assertEquals(0, settings.size)
    }

    @Test
    fun is_observable_so_listeners_see_writes() {
        val settings: ObservableSettings = InMemorySettings()
        val seen = mutableListOf<String?>()
        val listener = settings.addStringOrNullListener("name") { seen += it }

        settings.putString("name", "ada")
        settings.remove("name")
        listener.deactivate()
        settings.putString("name", "ignored")

        assertEquals(listOf("ada", null), seen)
    }
}
