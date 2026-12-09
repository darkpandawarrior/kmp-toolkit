package com.siddharth.kmp.offlinesync

/** The server-owned entity in these tests: a document with a title, an assignee and a version. */
data class Doc(
    val id: String,
    val title: String,
    val assignee: String,
    val version: Long,
)

/** An append-only record that belongs to a [Doc]. Its id is the op id that created it. */
data class Note(
    val id: String,
    val docId: String,
    val text: String,
    val observedAt: Long,
    val deviceId: String,
)

const val RENAME = "rename"
const val NOTE = "note"

/** `rename` is the server's to order (version-checked); `note` is only ever added. */
val testPolicy =
    ConflictPolicy(
        mapOf(RENAME to ConflictRule.SERVER_OWNED_VERSION_CHECK, NOTE to ConflictRule.APPEND_ONLY),
    )

/** 2026-12-07 10:00 IST. Tests move time by hand. */
class TestClock(
    var now: Long = 1_796_617_800_000L,
) : Clock {
    override fun nowMillis(): Long = now

    fun advance(millis: Long) {
        now += millis
    }
}

/**
 * An in-memory server that behaves like the real one where it matters: it applies an opId once, checks the
 * base version of a `rename`, and publishes every change on a cursor-paged feed.
 */
class FakeServer(
    private val clock: TestClock,
    docCount: Int = 8,
) : RemoteApi<Doc, Note> {
    private sealed interface Change {
        data class Upsert(
            val doc: Doc,
        ) : Change

        data class Tombstone(
            val id: String,
        ) : Change

        data class Attach(
            val note: Note,
        ) : Change
    }

    private val docs = LinkedHashMap<String, Doc>()
    private val notes = ArrayList<Note>()
    private val feed = ArrayList<Change>()
    private val applied = HashMap<String, Long>()
    private var lastBatch: List<Op> = emptyList()
    private var failures = 0
    private var failureMessage = "server unavailable"
    private var online = true

    init {
        for (i in 1..docCount) publish(Doc("doc-$i", "Doc $i", "unassigned", 1))
    }

    private fun publish(doc: Doc) {
        docs[doc.id] = doc
        feed += Change.Upsert(doc)
    }

    fun setOnline(value: Boolean) {
        online = value
    }

    fun failNextPush(
        times: Int,
        message: String = "server unavailable",
    ) {
        failures = times
        failureMessage = message
    }

    fun doc(id: String): Doc? = docs[id]

    fun allDocs(): List<Doc> = docs.values.toList()

    fun allNotes(): List<Note> = notes.toList()

    fun appliedOpCount(): Int = applied.size

    fun currentCursor(): String = feed.size.toString()

    /** Someone else renames the doc and takes it, so any phone still on the old version is stale. */
    fun simulateManagerEdit(id: String): Boolean {
        val d = docs[id] ?: return false
        publish(d.copy(title = "${d.title} (edited)", assignee = "Ravi M.", version = d.version + 1))
        return true
    }

    fun remove(id: String) {
        if (docs.remove(id) != null) feed += Change.Tombstone(id)
    }

    /** What a flaky network does: the same batch arrives again. */
    suspend fun replayLastBatch(): List<OpResult<Doc>> = push(lastBatch)

    override suspend fun push(batch: List<Op>): List<OpResult<Doc>> {
        if (!online) throw RemoteUnavailable("server offline")
        if (failures > 0) {
            failures--
            throw RemoteUnavailable(failureMessage)
        }
        lastBatch = batch
        return batch.map { apply(it) }
    }

    private fun apply(op: Op): OpResult<Doc> {
        applied[op.opId]?.let { return OpResult.Duplicate(it) }
        val doc = docs[op.entityId] ?: return OpResult.Rejected("no such doc ${op.entityId}", permanent = true)
        return when (op.kind) {
            RENAME -> rename(op, doc)
            NOTE -> {
                val note = Note(op.opId, doc.id, op.payload, clock.now, "server")
                notes += note
                feed += Change.Attach(note)
                applied[op.opId] = doc.version
                OpResult.Applied(doc.version)
            }
            else -> OpResult.Rejected("unknown kind ${op.kind}", permanent = true)
        }
    }

    private fun rename(
        op: Op,
        doc: Doc,
    ): OpResult<Doc> =
        when {
            op.payload.isBlank() -> OpResult.Rejected("title required", permanent = true)
            op.baseVersion != doc.version -> OpResult.Conflict(doc)
            else -> {
                publish(doc.copy(title = op.payload, version = doc.version + 1))
                applied[op.opId] = doc.version + 1
                OpResult.Applied(doc.version + 1)
            }
        }

    override suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage<Doc, Note> {
        if (!online) throw RemoteUnavailable("server offline")
        val from = cursor?.toInt() ?: 0
        val page = feed.drop(from).take(limit)
        return ChangePage(
            upserts = page.filterIsInstance<Change.Upsert>().map { it.doc },
            tombstones = page.filterIsInstance<Change.Tombstone>().map { it.id },
            attachments = page.filterIsInstance<Change.Attach>().map { it.note },
            nextCursor = (from + page.size).toString(),
            hasMore = from + page.size < feed.size,
        )
    }
}

fun newStore() =
    InMemorySyncStore<Doc, Note>(
        policy = testPolicy,
        idOf = { it.id },
        versionOf = { it.version },
        withVersion = { d, v -> d.copy(version = v) },
        attachmentIdOf = { it.id },
        attachmentOwnerOf = { it.docId },
    )

/** Wraps an api and records every batch that reaches it. */
class RecordingApi(
    private val inner: RemoteApi<Doc, Note>,
) : RemoteApi<Doc, Note> by inner {
    val batches = mutableListOf<List<Op>>()
    var pushCalls = 0

    override suspend fun push(batch: List<Op>): List<OpResult<Doc>> {
        pushCalls++
        batches += batch
        return inner.push(batch)
    }
}

/** One phone: its own store and engine, talking to a shared server. */
class Device(
    val name: String,
    val server: FakeServer,
    val clock: TestClock,
    config: SyncConfig = SyncConfig(),
) {
    val store = newStore()
    val api = RecordingApi(server)
    private var ids = 0
    val engine = SyncEngine(store, api, clock, testPolicy, random = { 0.5 }, config = config)

    private fun newId() = "$name-op-${++ids}"

    /** Optimistic local rename: the title changes now, the version stays until the server answers. */
    fun rename(
        docId: String,
        title: String,
    ) {
        val doc = store.entity(docId)!!
        store.applyLocalChange(doc.copy(title = title), Op(newId(), docId, RENAME, doc.version, title, clock.now))
    }

    fun addNote(
        docId: String,
        text: String,
    ) {
        val doc = store.entity(docId)!!
        val id = newId()
        store.applyLocalChange(doc, Op(id, docId, NOTE, doc.version, text, clock.now), Note(id, docId, text, clock.now, name))
    }
}
