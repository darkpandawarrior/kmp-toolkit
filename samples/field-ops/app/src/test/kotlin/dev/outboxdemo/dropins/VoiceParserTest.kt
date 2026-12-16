package dev.outboxdemo.dropins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceParserTest {
    private fun count(s: String) = parseVoiceCount(s)?.count

    @Test fun digits() = assertEquals(12, count("12"))

    @Test fun digitsWithUnitWord() = assertEquals(12, count("12 units"))

    @Test fun wordsUnderTwenty() {
        assertEquals(0, count("zero"))
        assertEquals(7, count("seven"))
        assertEquals(12, count("twelve"))
        assertEquals(19, count("nineteen"))
    }

    @Test fun tensAndCompounds() {
        assertEquals(20, count("twenty"))
        assertEquals(45, count("forty five"))
        assertEquals(45, count("forty-five"))
        assertEquals(99, count("ninety nine"))
    }

    @Test fun hundred() {
        assertEquals(100, count("one hundred"))
        assertEquals(100, count("a hundred"))
        assertEquals(100, count("100"))
    }

    @Test fun countWithDamagedNote() {
        val r = parseVoiceCount("12 units, two damaged")
        assertEquals(12, r?.count)
        assertEquals("2 damaged", r?.note)
    }

    @Test fun multipleNotes() {
        val r = parseVoiceCount("forty five with 3 expired and one missing")
        assertEquals(45, r?.count)
        assertEquals("3 expired, 1 missing", r?.note)
    }

    @Test fun noteBeforeNumber() {
        val r = parseVoiceCount("eight, damaged two")
        assertEquals(8, r?.count)
        assertEquals("2 damaged", r?.note)
    }

    @Test fun bareFlagIsANoteWithoutCount() {
        val r = parseVoiceCount("some missing")
        assertNull(r?.count)
        assertEquals("missing", r?.note)
    }

    @Test fun nothingUseful() = assertNull(parseVoiceCount("hello there"))
}
