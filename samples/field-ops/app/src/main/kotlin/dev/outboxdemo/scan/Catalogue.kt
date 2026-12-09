package dev.outboxdemo.scan

/** One product this store sells. Prices are in paise so nothing here uses floating point. */
data class Sku(
    val code: String,
    val name: String,
    val systemPricePaise: Long,
)

/** A small seeded catalogue. A real app would sync this from the store system. */
object Catalogue {
    val all: List<Sku> =
        listOf(
            Sku("8904708857138", "Sunflower oil 1 L", 19_900),
            Sku("8901012000458", "Corn flakes 475 g", 21_500),
            Sku("8901012000526", "Salted butter 500 g", 28_000),
            Sku("8902304000613", "Glucose biscuits 2 pack", 9_900),
            Sku("8901012000830", "Detergent powder 1 kg", 14_900),
            Sku("8903301000941", "Chocolate dessert cup", 4_500),
            Sku("8901012001066", "Baby diapers medium 40", 69_900),
        )

    /** UPC-A is an EAN-13 with a leading zero, so a 12-digit read still finds its product. */
    fun find(code: String): Sku? {
        val c = if (code.length == 12) "0$code" else code
        return all.firstOrNull { it.code == c }
    }

    fun findByName(text: String): Sku? = all.firstOrNull { text.contains(it.name, ignoreCase = true) }
}

fun formatRupees(paise: Long): String = "Rs %d.%02d".format(paise / 100, paise % 100)

/** What text recognition read off a shelf-edge label. */
data class LabelReading(
    val pricePaise: Long?,
    val nameLine: String?,
)

object LabelParser {
    private val withCurrency = Regex("""(?:Rs\.?|INR|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)

    /** Fallback when OCR drops the currency mark: a lone amount with two decimals, like 189.00. */
    private val bareAmount = Regex("""(?<![0-9.])([0-9]{1,6}\.[0-9]{2})(?![0-9])""")

    fun parse(text: String): LabelReading {
        val m = withCurrency.find(text) ?: bareAmount.find(text)
        val price = m?.groupValues?.get(1)?.let(::toPaise)
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val name =
            Catalogue.findByName(text)?.name
                ?: lines.firstOrNull { l -> l.count { it.isLetter() } >= 3 && !withCurrency.containsMatchIn(l) && !bareAmount.containsMatchIn(l) }
        return LabelReading(price, name)
    }

    fun toPaise(amount: String): Long? {
        val parts = amount.replace(",", "").split(".")
        val rupees = parts[0].toLongOrNull() ?: return null
        val paise = parts.getOrNull(1)?.padEnd(2, '0')?.take(2)?.toLongOrNull() ?: 0L
        return rupees * 100 + paise
    }
}
