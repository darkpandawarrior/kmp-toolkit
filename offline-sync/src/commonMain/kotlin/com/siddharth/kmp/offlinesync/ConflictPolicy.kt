package com.siddharth.kmp.offlinesync

enum class ConflictRule {
    /** The server owns the value. A write carries the version it was based on; a stale write loses. */
    SERVER_OWNED_VERSION_CHECK,

    /** Every observation is kept. The "current" value per key is the latest by observation time. Nobody is overwritten. */
    KEEP_ALL_LATEST_BY_OBSERVED_AT,

    /** Only ever added. Nothing to conflict with. */
    APPEND_ONLY,

    /** The server's copy replaces the phone's copy. The phone never writes it. */
    SERVER_WINS,
}

/**
 * The conflict policy per kind of operation, as data. Both the engine and a server read the same table.
 * A kind that is not listed gets [defaultRule], which is [ConflictRule.APPEND_ONLY]: unknown kinds never
 * block the queue.
 */
class ConflictPolicy(
    private val rules: Map<String, ConflictRule>,
    private val defaultRule: ConflictRule = ConflictRule.APPEND_ONLY,
) {
    fun rule(kind: String): ConflictRule = rules[kind] ?: defaultRule

    fun needsVersionCheck(kind: String): Boolean = rule(kind) == ConflictRule.SERVER_OWNED_VERSION_CHECK

    /** The kinds a stale write can lose. A store uses this to find the ops a conflict drops. */
    val versionCheckedKinds: List<String> =
        rules.filterValues { it == ConflictRule.SERVER_OWNED_VERSION_CHECK }.keys.sorted()

    companion object {
        /** Everything append-only: the engine never holds a later op back and never drops one. */
        val AppendOnly = ConflictPolicy(emptyMap())

        /**
         * The latest item per key by [observedAt]; a tie goes to the larger [tieBreak] so every device agrees
         * without talking to the others. Use it for [ConflictRule.KEEP_ALL_LATEST_BY_OBSERVED_AT] data.
         */
        fun <T> latestPerKey(
            items: Collection<T>,
            key: (T) -> String?,
            observedAt: (T) -> Long,
            tieBreak: (T) -> String,
        ): Map<String, T> {
            val out = LinkedHashMap<String, T>()
            for (item in items) {
                val k = key(item) ?: continue
                val current = out[k]
                if (current == null || isNewer(item, current, observedAt, tieBreak)) out[k] = item
            }
            return out
        }

        private fun <T> isNewer(
            a: T,
            b: T,
            observedAt: (T) -> Long,
            tieBreak: (T) -> String,
        ): Boolean {
            val x = observedAt(a)
            val y = observedAt(b)
            return x > y || (x == y && tieBreak(a) > tieBreak(b))
        }
    }
}
