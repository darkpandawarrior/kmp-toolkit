package dev.outboxdemo.ui

/**
 * The time the screens read. Production reads the system clock. The screenshot baselines freeze it, because a label
 * like "14 h overdue" changes with the real time of day and a pixel comparison cannot survive that.
 */
internal object WallClock {
    @Volatile
    var source: () -> Long = System::currentTimeMillis

    fun now(): Long = source()
}
