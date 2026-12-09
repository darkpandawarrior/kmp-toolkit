// A step-through of the scarce-stock cases (CORE.md, "Scarce stock and clocks"). Nothing here is canned: each step
// calls the real StockDesk on a phone and the real FakeStoreServer, and every frame is read back from them.
package dev.storeops.core.scenario

import dev.storeops.core.domain.AdjustmentReason
import dev.storeops.core.domain.ReconciliationStatus
import dev.storeops.core.domain.StockRecordKind
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.RemoteUnavailable
import dev.storeops.core.sync.StockApi
import dev.storeops.core.sync.StockDesk
import dev.storeops.core.sync.StockOp
import dev.storeops.core.sync.StockOpResult
import dev.storeops.core.sync.StockSyncRequest
import dev.storeops.core.sync.StockSyncResponse

enum class ScenarioKind(val tabLabel: String) {
    LAST_UNITS("Last units"),
    RESERVE("Reserve the last 2"),
    WRONG_CLOCK("Wrong phone clock"),
}

enum class LineState { WAITING, ACCEPTED, NOT_CONFIRMED_YET, CONFIRMED, NOT_CONFIRMED, NEEDS_REVIEW }

/** One thing a person did on a phone, and what the server has said about it so far. */
data class PhoneLine(
    val text: String,
    /** The time on that phone's own clock when it was done. */
    val time: String,
    val state: LineState,
    /** Plain words for [state], for example "Accepted" or "Only 1 left, not confirmed". */
    val status: String,
    val note: String? = null,
)

data class PhoneView(
    val name: String,
    val online: Boolean,
    /** What this phone's clock reads right now. */
    val clock: String,
    /** Set only when the scenario has made this clock wrong, for example "3 h ahead". */
    val clockNote: String?,
    /** What this phone believes the shelf holds. It only learns the truth when it syncs. */
    val shelf: Int,
    val shelfLabel: String,
    val lines: List<PhoneLine>,
)

data class ShelfView(
    val product: String,
    val onHand: Int,
    val held: Int,
    val reviewNotes: List<String>,
)

/** A phone talking to the server in this step. [label] says what it sends. */
data class ArrowView(
    val phone: Int,
    val label: String,
)

data class RecountView(
    val title: String,
    val sku: String,
    val onHand: Int,
)

data class ScenarioFrame(
    val kind: ScenarioKind,
    /** Steps shown so far. 0 is the starting picture. */
    val step: Int,
    val stepCount: Int,
    /** The server's time for this step, for example "10:40". */
    val time: String,
    val heading: String,
    val explanation: String,
    val phones: List<PhoneView>,
    val shelf: ShelfView,
    val arrow: ArrowView?,
    val recount: RecountView?,
    /** True on the step where the recount should be put on the real Today list. */
    val addRecountToToday: Boolean,
) {
    val atEnd: Boolean get() = step >= stepCount
}

/** Plays one scenario. Not thread-safe: call from one coroutine at a time (the controller does). */
class ScenarioPlayer private constructor(
    val kind: ScenarioKind,
    private val script: Script,
    private var world: World,
) {
    var applied: Int = 0
        private set

    val stepCount: Int get() = script.steps.size
    val canNext: Boolean get() = applied < script.steps.size

    suspend fun frame(): ScenarioFrame = world.frame(kind, script, applied)

    suspend fun next(): ScenarioFrame {
        if (canNext) {
            script.steps[applied].runAt(world)
            applied++
        }
        return frame()
    }

    /** Throws the old run away: a new server, new phones, same story. */
    suspend fun restart(): ScenarioFrame {
        world = World.create(kind)
        applied = 0
        return frame()
    }

    companion object {
        suspend fun create(kind: ScenarioKind): ScenarioPlayer = ScenarioPlayer(kind, scriptFor(kind), World.create(kind))
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The scripts

private const val SKU = "butter-500g"
private const val PRODUCT = "Butter 500 g"
private const val SHELF_AT_START = 3
private const val BASE = 1_796_617_800_000L // 10:00 on an arbitrary day. Only the time of day is ever shown.
private const val MINUTE = 60_000L
private const val ASHA = 0
private const val RAVI = 1

private class Step(
    val minute: Int,
    val heading: String,
    val explanation: String,
    val arrowPhone: Int? = null,
    val arrowLabel: String = "",
    val recountToday: Boolean = false,
    val action: suspend (World) -> Unit,
)

private class Script(
    val intro: String,
    val steps: List<Step>,
)

private fun scriptFor(kind: ScenarioKind): Script =
    when (kind) {
        ScenarioKind.LAST_UNITS ->
            Script(
                intro = "Butter has 3 on the shelf. Asha and Ravi each have a phone that works without signal.",
                steps =
                    listOf(
                        Step(0, "Both go offline", "Both phones lose signal. They keep working and save everything on the phone.") {
                            it.asha.online = false
                            it.ravi.online = false
                        },
                        Step(2, "Asha removes 2", "Asha takes 2 off the shelf. Her phone saves it and now shows 1. Nothing is sent yet.") {
                            it.asha.remove(2)
                        },
                        Step(30, "Ravi removes 2", "Ravi cannot see Asha's change. His phone still showed 3, so he takes 2 as well and sees 1.") {
                            it.ravi.remove(2)
                        },
                        Step(
                            40,
                            "Ravi syncs",
                            "Ravi gets signal and sends. The server accepts it, because he really took them. Shelf is now 1.",
                            RAVI,
                            "Removed 2",
                        ) {
                            it.ravi.online = true
                            it.ravi.sync()
                        },
                        Step(
                            305,
                            "Asha syncs",
                            "Asha gets signal hours later. Her removal happened too, so it is accepted. Shelf is now -1.",
                            ASHA,
                            "Removed 2",
                        ) {
                            it.asha.online = true
                            it.asha.sync()
                        },
                        Step(
                            305,
                            "A recount opens",
                            "A shelf below zero means someone has to look. The server opens a recount task and it lands in Today.",
                            recountToday = true,
                        ) {},
                    ),
            )
        ScenarioKind.RESERVE ->
            Script(
                intro = "Butter has 3 on the shelf. Each person wants to hold 2 for a customer, and there is only enough for one.",
                steps =
                    listOf(
                        Step(0, "Both go offline", "Both phones lose signal. They keep working and save everything on the phone.") {
                            it.asha.online = false
                            it.ravi.online = false
                        },
                        Step(5, "Asha asks for 2", "Asha asks to hold 2. Her phone says not confirmed yet, because only the server can promise stock.") {
                            it.asha.reserve(2)
                        },
                        Step(20, "Ravi asks for 2", "Ravi asks to hold 2 as well. His phone also says not confirmed yet.") {
                            it.ravi.reserve(2)
                        },
                        Step(
                            30,
                            "Ravi reaches the server",
                            "Ravi's request arrives first. The server confirms his 2, and only 1 is left.",
                            RAVI,
                            "Hold 2",
                        ) {
                            it.ravi.online = true
                            it.ravi.sync()
                        },
                        Step(
                            45,
                            "Asha reaches the server",
                            "Asha asked first but arrives second. The server says only 1 is left, so her hold is not confirmed.",
                            ASHA,
                            "Hold 2",
                        ) {
                            it.asha.online = true
                            it.asha.sync()
                        },
                    ),
            )
        ScenarioKind.WRONG_CLOCK ->
            Script(
                intro = "Butter has 3 on the shelf. Ravi's phone clock is 3 hours fast: it reads 13:00 when it is 10:00.",
                steps =
                    listOf(
                        Step(10, "Ravi loses signal", "Ravi's phone goes offline. It keeps working, with its clock 3 hours fast.") {
                            it.ravi.online = false
                        },
                        Step(
                            20,
                            "Asha counts 2",
                            "Asha counts 2 on the shelf and sends it. The server takes it as the latest count. Shelf is 2.",
                            ASHA,
                            "Counted 2",
                        ) {
                            it.asha.count(2)
                            it.asha.sync()
                        },
                        Step(30, "Ravi counts 4", "Ravi counts 4. His phone stamps the count with its own clock, so it says 13:30.") {
                            it.ravi.count(4)
                        },
                        Step(
                            35,
                            "Ravi syncs",
                            "The server sees his clock is hours ahead. It keeps the count, marks it Needs review, and does not use it. Shelf stays 2.",
                            RAVI,
                            "Counted 4",
                        ) {
                            it.ravi.online = true
                            it.ravi.sync()
                        },
                    ),
            )
    }

// ---------------------------------------------------------------------------------------------------------------------
// The world: one server, two phones

private class MutableClock(
    var now: Long,
) : Clock {
    override fun nowMillis(): Long = now
}

/** A phone's connection. The server has one global offline switch, so each phone gets its own. */
private class Link(
    private val server: StockApi,
) : StockApi {
    var online = true

    override suspend fun pushStock(request: StockSyncRequest): StockSyncResponse {
        if (!online) throw RemoteUnavailable("offline")
        return server.pushStock(request)
    }
}

private class Line(
    val opId: String,
    val text: String,
    val doneAt: Long,
    val reserve: Boolean,
)

private class Phone(
    val name: String,
    private val skewMillis: Long,
    private val world: World,
    private val reserveMode: Boolean,
) {
    private val link = Link(world.server)
    private var n = 0
    private val desk = StockDesk(name.lowercase(), Clock { world.clock.now + skewMillis }, newId = { "${name.lowercase()}-${++n}" })
    private val lines = ArrayList<Line>()
    private var known = SHELF_AT_START

    var online: Boolean
        get() = link.online
        set(value) {
            link.online = value
        }

    private fun now() = world.clock.now + skewMillis

    fun remove(qty: Int) {
        val id = desk.removeStock(SKU, qty, AdjustmentReason.REMOVED, name)
        lines += Line(id, "Removed $qty", now(), false)
    }

    fun count(qty: Int) {
        val id = desk.count(SKU, qty, name)
        lines += Line(id, "Counted $qty", now(), false)
    }

    fun reserve(qty: Int) {
        val id = desk.reserve(SKU, qty, name)
        lines += Line(id, "Hold $qty for a customer", now(), true)
    }

    suspend fun sync() {
        val report = desk.sync(link)
        if (report.error == null && report.sent > 0) {
            val level = world.server.stockLevel(SKU)
            known = if (reserveMode) level.available else level.onHand
        }
    }

    private fun shown(): Int {
        var shelf = known
        for (op in desk.pendingOps()) {
            when (op) {
                is StockOp.Adjust -> shelf += op.adjustment.delta
                is StockOp.Count -> shelf = op.count.observedQty
                is StockOp.Reserve -> Unit
            }
        }
        return shelf
    }

    fun view(clockNote: String?): PhoneView =
        PhoneView(
            name = name,
            online = online,
            clock = clockLabel(now()),
            clockNote = clockNote,
            shelf = shown(),
            shelfLabel = if (reserveMode) "available" else "on shelf",
            lines = lines.map { line(it) },
        )

    private fun line(l: Line): PhoneLine {
        val time = clockLabel(l.doneAt)
        return when (val a = desk.answer(l.opId)) {
            null ->
                if (l.reserve) PhoneLine(l.text, time, LineState.NOT_CONFIRMED_YET, "Not confirmed yet")
                else PhoneLine(l.text, time, LineState.WAITING, "Waiting to send")
            is StockOpResult.Accepted ->
                if (a.suspect) PhoneLine(l.text, time, LineState.NEEDS_REVIEW, "Needs review", plainReason(a.suspectReason.orEmpty()))
                else PhoneLine(l.text, time, LineState.ACCEPTED, "Accepted")
            is StockOpResult.Confirmed -> PhoneLine(l.text, time, LineState.CONFIRMED, "Confirmed")
            is StockOpResult.Rejected ->
                PhoneLine(l.text, time, LineState.NOT_CONFIRMED, "${a.reason.replaceFirstChar { it.uppercase() }}, not confirmed")
            is StockOpResult.Duplicate -> PhoneLine(l.text, time, LineState.ACCEPTED, "Accepted")
        }
    }
}

private class World private constructor(
    val kind: ScenarioKind,
    val clock: MutableClock,
    val server: FakeStoreServer,
) {
    val asha = Phone("Asha", 0, this, kind == ScenarioKind.RESERVE)
    val ravi = Phone("Ravi", if (kind == ScenarioKind.WRONG_CLOCK) 3 * 60 * MINUTE else 0, this, kind == ScenarioKind.RESERVE)

    suspend fun frame(
        kind: ScenarioKind,
        script: Script,
        applied: Int,
    ): ScenarioFrame {
        val step = script.steps.getOrNull(applied - 1)
        val level = server.stockLevel(SKU)
        val review =
            server.stockReviewQueue().filter { it.sku == SKU }.map {
                val what = if (it.kind == StockRecordKind.COUNT) "count of ${it.value}" else "change of ${it.value}"
                "${it.actor}'s $what (the phone said ${clockLabel(it.doneAt)}) needs review"
            }
        val open = server.reconciliationTasks().firstOrNull { it.sku == SKU && it.status == ReconciliationStatus.OPEN }
        val recount = open?.let { RecountView("Recount butter 500 g, system shows ${it.onHandWhenRaised}", SKU, it.onHandWhenRaised) }
        return ScenarioFrame(
            kind = kind,
            step = applied,
            stepCount = script.steps.size,
            time = clockLabel(clock.now),
            heading = step?.heading ?: "Start",
            explanation = step?.explanation ?: script.intro,
            phones = listOf(asha.view(null), ravi.view(if (kind == ScenarioKind.WRONG_CLOCK) "3 h ahead" else null)),
            shelf = ShelfView(PRODUCT, level.onHand, level.reserved, review),
            arrow = step?.arrowPhone?.let { ArrowView(it, step.arrowLabel) },
            recount = recount,
            addRecountToToday = step?.recountToday == true && recount != null,
        )
    }

    companion object {
        suspend fun create(kind: ScenarioKind): World {
            val clock = MutableClock(BASE)
            val server = FakeStoreServer(clock)
            server.seedStock(SKU, SHELF_AT_START)
            return World(kind, clock, server)
        }
    }
}

/** Runs the step's own time forward before its action, so every fact is stamped at that minute. */
private suspend fun Step.runAt(world: World) {
    world.clock.now = BASE + minute * MINUTE
    action(world)
}

/** "10:40" for a moment, read as time of day. */
internal fun clockLabel(millis: Long): String {
    val minutes = ((millis - BASE) / MINUTE + 10 * 60).mod(24 * 60)
    return (minutes / 60).toString().padStart(2, '0') + ":" + (minutes % 60).toString().padStart(2, '0')
}

/** The ledger's reason in plain words: "the device clock is 180 min ahead of the server". */
internal fun plainReason(reason: String): String {
    val phone = reason.replace("device clock", "phone clock").replace("done-time", "time")
    val hours =
        Regex("(\\d+) min").replace(phone) {
            val m = it.groupValues[1].toInt()
            if (m >= 60 && m % 60 == 0) "${m / 60} h" else it.value
        }
    return hours.replaceFirstChar { it.uppercase() }
}
