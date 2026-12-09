package dev.outboxdemo.scan

/**
 * EAN-13 encoding, pure Kotlin (no Android), so it is unit-tested on the JVM.
 * Used to draw a real, scannable barcode for the "Try a sample label" path.
 */
object Ean13 {
    private val L =
        listOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")

    /** G is the right-hand R code read backwards; R is L with every bit flipped. */
    private val R = L.map { code -> code.map { if (it == '0') '1' else '0' }.joinToString("") }
    private val G = R.map { it.reversed() }

    /** Which of L or G encodes digits 2 to 7, chosen by the first digit. */
    private val PARITY =
        listOf("LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL")

    fun checkDigit(first12: String): Int {
        require(first12.length == 12 && first12.all { it.isDigit() }) { "Need 12 digits" }
        val sum = first12.mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 1 else 3 }.sum()
        return (10 - sum % 10) % 10
    }

    fun isValid(code: String): Boolean = code.length == 13 && code.all { it.isDigit() } && checkDigit(code.take(12)) == code.last() - '0'

    /** 95 modules, true for a dark bar: start guard, 6 digits, middle guard, 6 digits, end guard. */
    fun modules(code: String): List<Boolean> {
        require(isValid(code)) { "Not a valid EAN-13: $code" }
        val parity = PARITY[code[0] - '0']
        val bits = StringBuilder("101")
        for (i in 0 until 6) {
            val d = code[i + 1] - '0'
            bits.append(if (parity[i] == 'L') L[d] else G[d])
        }
        bits.append("01010")
        for (i in 7 until 13) bits.append(R[code[i] - '0'])
        bits.append("101")
        return bits.map { it == '1' }
    }
}
