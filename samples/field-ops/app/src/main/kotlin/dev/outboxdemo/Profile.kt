package dev.outboxdemo

import android.content.Context
import dev.storeops.core.sync.OpKind

/** The two people who share the phone on a shift. Kept local to the app: the wire format has no author. */
enum class Person(val first: String, val initial: String) {
    ASHA("Asha", "A"),
    RAVI("Ravi", "R"),
}

enum class ThemeChoice(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

/** Persisted look and user choice. SharedPreferences: DataStore is not a dependency of this app. */
class ProfilePrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("profile", Context.MODE_PRIVATE)

    var person: Person
        get() = Person.entries.firstOrNull { it.name == prefs.getString("person", null) } ?: Person.ASHA
        set(v) = prefs.edit().putString("person", v.name).apply()

    var theme: ThemeChoice
        get() = ThemeChoice.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeChoice.SYSTEM
        set(v) = prefs.edit().putString("theme", v.name).apply()

    var wallpaperColours: Boolean
        get() = prefs.getBoolean("dynamic", false)
        set(v) = prefs.edit().putBoolean("dynamic", v).apply()
}

/** How the server answered one change, as the outbox strip shows it. */
enum class ResultKind { APPLIED, ALREADY, NEEDS_YOU }

/** One small token in the Outbox strip. [result] is null while the change is still waiting or being sent. */
data class OutboxToken(
    val opId: String,
    val kind: OpKind,
    val author: Person,
    val result: ResultKind?,
)

/** Everything the Outbox strip draws. [retryAt] is 0 when no retry is scheduled. */
data class OutboxUi(
    val tokens: List<OutboxToken> = emptyList(),
    val syncing: Boolean = false,
    val retryAt: Long = 0,
    val sent: Int = 0,
    val repeats: Int = 0,
    val doubled: Int = 0,
    val waiting: Int = 0,
)
