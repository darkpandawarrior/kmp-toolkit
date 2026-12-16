// Turns what a person says into a count and a note. Pure Kotlin so it can be unit tested without a phone.
//   "twelve"                      -> count 12
//   "12 units, two damaged"       -> count 12, note "2 damaged"
//   "forty five with 3 expired and one missing" -> count 45, note "3 expired, 1 missing"
package dev.outboxdemo.dropins

data class VoiceCount(
    val count: Int?,
    val note: String?,
)

private val units =
    mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
        "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
    )
private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fourty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
private val flags = mapOf("damaged" to "damaged", "damage" to "damaged", "missing" to "missing", "expired" to "expired")

/** A number found in the words: [value] spans tokens [start] until [end] (exclusive). */
private data class Found(
    val value: Int,
    val start: Int,
    val end: Int,
)

private fun numberAt(
    t: List<String>,
    i: Int,
): Found? {
    val w = t[i]
    if (w.all { it.isDigit() } && w.length <= 4) return Found(w.toInt(), i, i + 1)
    if ((w == "a" || w == "one") && t.getOrNull(i + 1) == "hundred") return Found(100, i, i + 2)
    if (w == "hundred") return Found(100, i, i + 1)
    tens[w]?.let { ten ->
        val u = t.getOrNull(i + 1)?.let { units[it] }
        return if (u != null && u in 1..9) Found(ten + u, i, i + 2) else Found(ten, i, i + 1)
    }
    return units[w]?.let { Found(it, i, i + 1) }
}

/** Null when nothing countable was said. */
fun parseVoiceCount(spoken: String): VoiceCount? {
    val t =
        spoken
            .lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(' ')
            .filter { it.isNotEmpty() }
    val numbers = mutableListOf<Found>()
    var i = 0
    while (i < t.size) {
        val f = numberAt(t, i)
        if (f != null) {
            numbers += f
            i = f.end
        } else {
            i++
        }
    }
    val used = mutableSetOf<Found>()
    val notes = mutableListOf<String>()
    t.forEachIndexed { k, w ->
        val label = flags[w] ?: return@forEachIndexed
        val before = numbers.firstOrNull { it.end == k && it !in used }
        val after = numbers.firstOrNull { it.start == k + 1 && it !in used && flags.containsKey(t.getOrNull(it.end)).not() }
        // "eight damaged two": the first number is the count, so the flag takes the one after it.
        val n = if (before != null && after != null && before == numbers.first()) after else before ?: after
        if (n != null) used += n
        notes += if (n != null) "${n.value} $label" else label
    }
    val count = numbers.firstOrNull { it !in used }?.value
    if (count == null && notes.isEmpty()) return null
    return VoiceCount(count, notes.takeIf { it.isNotEmpty() }?.joinToString(", "))
}
