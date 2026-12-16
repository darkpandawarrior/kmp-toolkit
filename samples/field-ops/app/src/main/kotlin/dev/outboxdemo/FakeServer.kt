package dev.outboxdemo

/** What the fake server says about one op. */
enum class ServerAnswer { APPLIED, DUPLICATE }

/**
 * In-process stand-in for the real backend. It remembers every opId it has applied.
 * The same opId arriving again is answered DUPLICATE and changes nothing. That is the
 * idempotency rule the real server would enforce (a unique key on the op id).
 * Pure Kotlin, no Android types, so it is unit tested on the JVM.
 */
class FakeServer {
    private val applied = LinkedHashMap<String, String>()

    /** opIds in the order the server first applied them. */
    val appliedOrder: List<String> get() = synchronized(this) { applied.keys.toList() }

    fun receive(
        opId: String,
        payload: String,
    ): ServerAnswer =
        synchronized(this) {
            if (applied.containsKey(opId)) {
                ServerAnswer.DUPLICATE
            } else {
                applied[opId] = payload
                ServerAnswer.APPLIED
            }
        }

    fun reset() = synchronized(this) { applied.clear() }
}
