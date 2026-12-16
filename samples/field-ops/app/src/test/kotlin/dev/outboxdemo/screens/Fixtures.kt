package dev.outboxdemo.screens

import dev.outboxdemo.OpLogEntry
import dev.outboxdemo.OutboxToken
import dev.outboxdemo.OutboxUi
import dev.outboxdemo.Person
import dev.outboxdemo.RecentScan
import dev.outboxdemo.ResultKind
import dev.outboxdemo.RowSync
import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.UploadState
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OutboxEntry
import dev.storeops.core.sync.OutboxStatus
import java.time.ZoneId
import java.time.ZonedDateTime

// One frozen morning for every baseline. The screens read WallClock.now(), which the test pins to [NOW], so every
// "due in 40 min" and "30 min overdue" label comes out the same on every run.
internal const val ZONE = "Asia/Kolkata"
private const val HOUR = 3_600_000L
private const val MIN = 60_000L

internal val DAY_START: Long = ZonedDateTime.of(2026, 12, 9, 0, 0, 0, 0, ZoneId.of(ZONE)).toInstant().toEpochMilli()

/** 09:00 in the store. */
internal val NOW: Long = DAY_START + 9 * HOUR

private fun task(
    n: Int,
    kind: TaskKind,
    title: String,
    location: String,
    priority: Priority,
    due: Long,
    status: TaskStatus,
    steps: List<String>,
    version: Long = 1,
) = StoreTask("task-$n", "store-0142", kind, title, location, priority, due, ZONE, status, version, "Asha K.", steps)

/** The eight seed tasks of the fake server, with a spread of statuses so every row style shows. */
internal val TASKS: List<StoreTask> =
    listOf(
        task(1, TaskKind.PRICE_CHANGE, "Change cereal shelf prices (12 items)", "Aisle 7, bay B", Priority.HIGH, DAY_START - 24 * HOUR + 17 * HOUR, TaskStatus.ASSIGNED, listOf("Print the new labels", "Replace labels on bay B", "Scan each new label", "Photo of the finished bay")),
        task(2, TaskKind.OUT_OF_STOCK_CHECK, "Check butter 500 g, out of stock", "Aisle 12, chilled wall", Priority.HIGH, DAY_START + 8 * HOUR + 30 * MIN, TaskStatus.IN_PROGRESS, listOf("Look on the shelf and in the chiller", "Scan the barcode of what is left", "Note if the backroom has stock")),
        task(3, TaskKind.PROMO_SETUP, "Set up biscuit offer, 2 for 99", "Front end-cap 3", Priority.HIGH, DAY_START + 10 * HOUR + 30 * MIN, TaskStatus.SUBMITTED, listOf("Build the display", "Fix the offer sign", "Scan the display barcode", "Photo of the display")),
        task(4, TaskKind.SHELF_COUNT, "Count cooking oil", "Aisle 5, bay A", Priority.MEDIUM, DAY_START + 11 * HOUR + 30 * MIN, TaskStatus.ASSIGNED, listOf("Count each oil SKU", "Enter what you see", "Note any damaged bottles")),
        task(5, TaskKind.PLANOGRAM_RESET, "Reset snacks bay to plan v14", "Aisle 9, bays C to E", Priority.MEDIUM, DAY_START + 14 * HOUR, TaskStatus.ASSIGNED, listOf("Clear the bay", "Place items as per the plan", "Scan the end label", "Photo of the finished bay")),
        task(6, TaskKind.PRICE_CHANGE, "Remove old dairy dessert labels", "Aisle 12, bay F", Priority.LOW, DAY_START + 17 * HOUR, TaskStatus.APPROVED, listOf("Remove old labels", "Check the new labels are in place")),
        task(7, TaskKind.SHELF_COUNT, "Count laundry detergent", "Aisle 3, bay D", Priority.MEDIUM, DAY_START + 9 * HOUR, TaskStatus.IN_PROGRESS, listOf("Count each SKU", "Enter what you see")),
        task(8, TaskKind.OUT_OF_STOCK_CHECK, "Check baby diapers, out of stock", "Aisle 14, bay A", Priority.LOW, DAY_START + 24 * HOUR + 9 * HOUR, TaskStatus.REJECTED, listOf("Check the shelf", "Check the backroom", "Add a note")),
    )

internal val ROW_SYNC: Map<String, RowSync> =
    mapOf(
        "task-2" to RowSync.SAVED_ON_PHONE,
        "task-3" to RowSync.SYNCING,
        "task-7" to RowSync.NEEDS_ATTENTION,
    )

private fun item(
    n: Int,
    taskId: String,
    minutesAgo: Long,
    evidence: Evidence,
) = EvidenceItem("ev-$n", taskId, "this-phone", NOW - minutesAgo * MIN, evidence)

/** Every kind of evidence on the butter check. */
internal val EVIDENCE: List<EvidenceItem> =
    listOf(
        item(1, "task-2", 25, Evidence.Photo("photo-1", "9f2c41a7d3b85e0c6a14", 412_330, UploadState.UPLOADED)),
        item(2, "task-2", 18, Evidence.BarcodeScan("5000169002551", "EAN-13")),
        item(3, "task-2", 12, Evidence.ShelfCount("butter-500g", 4, NOW - 12 * MIN)),
        item(4, "task-2", 6, Evidence.Note("Backroom has two cases, not yet counted.")),
        item(5, "task-2", 3, Evidence.Photo("photo-2", "1be07d55c9a2f4883d10", 389_004, UploadState.PENDING)),
    )

internal val OUTBOX_TOKENS: List<OutboxToken> =
    listOf(
        OutboxToken("op-1", OpKind.ADD_PHOTO, Person.ASHA, null),
        OutboxToken("op-2", OpKind.ADD_SHELF_COUNT, Person.ASHA, null),
        OutboxToken("op-3", OpKind.TRANSITION, Person.RAVI, null),
    )

internal val OUTBOX_SYNCING = OutboxUi(tokens = OUTBOX_TOKENS, syncing = true, waiting = 3)
internal val OUTBOX_WAITING = OutboxUi(tokens = OUTBOX_TOKENS, syncing = false, waiting = 3)
internal val OUTBOX_RESULTS =
    OutboxUi(
        tokens =
            listOf(
                OutboxToken("op-1", OpKind.ADD_PHOTO, Person.ASHA, ResultKind.APPLIED),
                OutboxToken("op-2", OpKind.ADD_SHELF_COUNT, Person.ASHA, ResultKind.ALREADY),
                OutboxToken("op-3", OpKind.TRANSITION, Person.RAVI, ResultKind.NEEDS_YOU),
            ),
        sent = 3,
        repeats = 1,
        doubled = 1,
        waiting = 0,
    )

private fun op(
    n: Int,
    taskId: String,
    kind: OpKind,
    minutesAgo: Long,
    attempts: Int = 0,
) = Op("op-$n", taskId, kind, 1, "", NOW - minutesAgo * MIN, attempts)

internal val OUTBOX_ENTRIES: List<OutboxEntry> =
    listOf(
        OutboxEntry(op(1, "task-2", OpKind.ADD_PHOTO, 22), OutboxStatus.PENDING, null),
        OutboxEntry(op(2, "task-2", OpKind.ADD_SHELF_COUNT, 9, attempts = 2), OutboxStatus.PENDING, "Server unreachable"),
        OutboxEntry(op(3, "task-7", OpKind.ADD_NOTE, 40, attempts = 5), OutboxStatus.DEAD, "Rejected: task was reassigned"),
    )

internal val OP_LOG: List<OpLogEntry> =
    listOf(
        OpLogEntry("op-9", "task-3", OpKind.TRANSITION, "Accepted", 1, author = Person.ASHA),
        OpLogEntry("op-8", "task-3", OpKind.ADD_PHOTO, "Accepted", 1, author = Person.ASHA),
        OpLogEntry("op-7", "task-6", OpKind.TRANSITION, "Already applied", 2, replay = true, author = Person.RAVI),
        OpLogEntry("op-6", "task-1", OpKind.ADD_SHELF_COUNT, "A manager changed this task first", 1, author = Person.ASHA),
    )

internal val RECENT_SCANS: List<RecentScan> =
    listOf(
        RecentScan("5000169002551", "EAN-13", "Butter 500 g", NOW - 12 * MIN),
        RecentScan("8901058852479", "EAN-13", "Instant noodles, masala", NOW - 3 * HOUR),
    )
