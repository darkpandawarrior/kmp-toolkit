package dev.storeops.core.sync

import dev.storeops.core.domain.Actor
import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskStateMachine
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.TransitionResult
import dev.storeops.core.domain.UploadState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

sealed interface ActionResult {
    data object Done : ActionResult

    data object TaskNotFound : ActionResult

    /** The move or the evidence is not allowed. [message] is plain language. */
    data class NotAllowed(val message: String) : ActionResult
}

/**
 * What the UI talks to. Every write is one local transaction (task row, evidence, outbox op) and then pokes
 * [onLocalWrite], which the app wires to its scheduler. Reads are Flows from the local database only.
 */
class StoreRepository(
    private val store: LocalStore,
    private val engine: SyncEngine,
    private val clock: Clock,
    private val deviceId: String,
    @OptIn(ExperimentalUuidApi::class)
    private val newId: () -> String = { Uuid.random().toString() },
    private val onLocalWrite: () -> Unit = {},
) {
    val tasks: Flow<List<StoreTask>> get() = store.observeTasks()
    val outbox: Flow<List<OutboxEntry>> get() = store.observeOutbox()
    val health: Flow<SyncHealth> get() = engine.health
    val events: SharedFlow<SyncEvent> get() = engine.events

    fun task(id: String): Flow<StoreTask?> = store.observeTask(id)

    fun evidence(taskId: String): Flow<List<EvidenceItem>> = store.observeEvidence(taskId)

    /** The phone asks for a status change. Illegal moves are refused here and never reach the outbox. */
    suspend fun changeStatus(
        taskId: String,
        to: TaskStatus,
    ): ActionResult {
        val task = store.getTask(taskId) ?: return ActionResult.TaskNotFound
        val check = TaskStateMachine.transition(task.status, to, Actor.DEVICE)
        if (check is TransitionResult.Illegal) return ActionResult.NotAllowed(check.message)
        val op = Op(newId(), taskId, OpKind.TRANSITION, task.version, OpPayloads.transition(to), clock.nowMillis())
        store.applyLocalChange(task.copy(status = to), op)
        onLocalWrite()
        return ActionResult.Done
    }

    suspend fun addPhoto(
        taskId: String,
        sha256: String,
        sizeBytes: Long,
    ): ActionResult = addEvidence(taskId) { Evidence.Photo(localId = newId(), sha256 = sha256, sizeBytes = sizeBytes, uploadState = UploadState.PENDING) }

    suspend fun addBarcodeScan(
        taskId: String,
        code: String,
        symbology: String,
    ): ActionResult = addEvidence(taskId) { Evidence.BarcodeScan(code, symbology) }

    /** Record what is on the shelf right now. An observation, not a delta. */
    suspend fun addShelfCount(
        taskId: String,
        sku: String,
        observedQty: Int,
    ): ActionResult = addEvidence(taskId) { Evidence.ShelfCount(sku, observedQty, clock.nowMillis()) }

    suspend fun addNote(
        taskId: String,
        text: String,
    ): ActionResult = addEvidence(taskId) { Evidence.Note(text) }

    private suspend fun addEvidence(
        taskId: String,
        make: () -> Evidence,
    ): ActionResult {
        val task = store.getTask(taskId) ?: return ActionResult.TaskNotFound
        if (task.status != TaskStatus.IN_PROGRESS) return ActionResult.NotAllowed("Start the task before adding evidence.")
        val item = EvidenceItem(newId(), taskId, deviceId, clock.nowMillis(), make())
        val op = Op(newId(), taskId, OpPayloads.kindFor(item.evidence), task.version, OpPayloads.encodeEvidence(item), item.createdAt)
        store.applyLocalChange(task, op, item)
        onLocalWrite()
        return ActionResult.Done
    }

    /** Push then pull. [force] skips the backoff wait (use it for a manual "sync now" and for reconnect). */
    suspend fun syncNow(force: Boolean = false): SyncResult = engine.syncNow(force)

    /** Manual retry of a dead-lettered op. */
    suspend fun retryDeadLetter(opId: String) {
        store.requeueDeadLetter(opId)
        onLocalWrite()
    }

    /** Photo bytes are not uploaded in this build. This moves PENDING photos through UPLOADING to UPLOADED. */
    suspend fun runSimulatedPhotoUploads(stepDelay: suspend () -> Unit = {}) {
        for (item in store.evidenceWithUploadState(UploadState.PENDING)) {
            store.updatePhotoUploadState(item.evidenceId, UploadState.UPLOADING)
            stepDelay()
            store.updatePhotoUploadState(item.evidenceId, UploadState.UPLOADED)
        }
    }
}
