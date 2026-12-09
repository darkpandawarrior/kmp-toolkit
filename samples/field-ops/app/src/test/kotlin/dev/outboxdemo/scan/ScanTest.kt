package dev.outboxdemo.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanTest {
    @Test
    fun checkDigitMatchesKnownCodes() {
        assertEquals(8, Ean13.checkDigit("890470885713"))
        assertEquals(1, Ean13.checkDigit("400638133393"))
        assertEquals(0, Ean13.checkDigit("501234567890"))
    }

    @Test
    fun validityNeedsThirteenDigitsAndTheRightCheckDigit() {
        assertTrue(Ean13.isValid("8904708857138"))
        assertFalse(Ean13.isValid("8904708857139"))
        assertFalse(Ean13.isValid("890470885713"))
        assertFalse(Ean13.isValid("89047088571a8"))
    }

    @Test
    fun everyCatalogueCodeIsAValidEan13() {
        Catalogue.all.forEach { assertTrue(it.code, Ean13.isValid(it.code)) }
    }

    @Test
    fun modulesHaveTheEan13Shape() {
        val m = Ean13.modules("4006381333931")
        assertEquals(95, m.size)
        assertEquals(listOf(true, false, true), m.take(3))
        assertEquals(listOf(true, false, true), m.takeLast(3))
        // Middle guard sits after the start guard (3) and six 7-module digits (42).
        assertEquals(listOf(false, true, false, true, false), m.subList(45, 50))
        // First digit 4 means digits 2 to 7 are L G L L G G, so the second digit '0' is the L code 0001101.
        assertEquals("0001101", m.subList(3, 10).joinToString("") { if (it) "1" else "0" })
    }

    @Test
    fun rightHandCodesStartDarkAndEndLight() {
        val m = Ean13.modules("8904708857138")
        for (digit in 0 until 6) {
            val bits = m.subList(50 + digit * 7, 57 + digit * 7)
            assertTrue(bits.first())
            assertFalse(bits.last())
        }
    }

    @Test
    fun priceIsReadFromRupeeMarkers() {
        assertEquals(18_900L, LabelParser.parse("Sunflower oil 1 L\nRs 189.00\n8904708857138").pricePaise)
        assertEquals(18_900L, LabelParser.parse("Rs.189").pricePaise)
        assertEquals(125_050L, LabelParser.parse("INR 1,250.50").pricePaise)
        assertEquals(18_900L, LabelParser.parse("₹189.00").pricePaise)
    }

    @Test
    fun priceFallsBackToABareAmountAndIsNullWhenAbsent() {
        assertEquals(18_900L, LabelParser.parse("Sunflower oil\n189.00").pricePaise)
        assertNull(LabelParser.parse("Sunflower oil 1 L").pricePaise)
    }

    @Test
    fun nameLineMatchesTheCatalogueFirst() {
        assertEquals("Sunflower oil 1 L", LabelParser.parse("SALE\nsunflower oil 1 l\nRs 189.00").nameLine)
        assertEquals("Mystery spread", LabelParser.parse("Rs 50.00\nMystery spread").nameLine)
    }

    @Test
    fun aCatalogueCodeIsFoundAndUnknownCodesFindNothing() {
        assertEquals("Sunflower oil 1 L", Catalogue.find("8904708857138")?.name)
        assertNull(Catalogue.find("904708857138"))
        assertNull(Catalogue.find("4006381333931"))
    }

    @Test
    fun rupeesFormatWithTwoDecimals() {
        assertEquals("Rs 189.00", formatRupees(18_900))
        assertEquals("Rs 45.05", formatRupees(4_505))
    }
}
