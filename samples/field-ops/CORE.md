# CORE: the data, domain and sync layer

A field-store offline app: tasks, evidence, and a durable queue that syncs when the network allows.
This file describes what is built under the UI, what each test proves, and what is only simulated.

## Module map

```
:core   pure Kotlin JVM library. Coroutines only. No Android, no Room, no java.time.
        Moves into a KMP commonMain unchanged. Package dev.storeops.core.*
  domain/  Domain.kt            StoreTask, TaskKind, Priority, TaskStatus, Evidence, EvidenceItem
           Stock.kt             StockAdjustment, StockCount, ReserveStock, StockRecord, StockLevel, ReconciliationTask
           TaskStateMachine.kt  the status rules as one pure function
  sync/    Sync.kt              Op, OpResult, ChangePage, RemoteApi, LocalStore, Clock
           SyncEngine.kt        drainOnce, pullOnce, syncNow, backoff, SyncHealth, SyncEvent
           ConflictPolicy.kt    the conflict rules as code
           Payloads.kt          op payload codec (key=value, no JSON library)
           StoreRepository.kt   what the UI calls
           StockSync.kt         StockOp, StockOpResult, StockApi, ClockPolicy (stock sync, separate from Op)
           StockDesk.kt         the phone's side of stock: queue, "not confirmed yet", sync
  fake/    FakeStoreServer.kt   in-memory server with demo hooks
           InMemoryLocalStore.kt  LocalStore for tests
           StockLedger.kt       the server's stock book, used by FakeStoreServer under its lock
:app    Android. Depends on :core.
           StoreDatabase.kt     Room: task, evidence, sync_cursor, op_outbox in ONE database
           RoomLocalStore.kt    LocalStore on Room; db.withTransaction around every multi-table write
           FakeRemoteApi.kt     RemoteApi over FakeStoreServer with artificial latency (400 ms)
           SyncScheduler.kt     coroutine-driven triggers
           DemoViewModel.kt, MainActivity.kt   the old demo screen, kept compiling
           outbox/*             the toolkit outbox, kept; entityId and baseVersion columns added
           FakeServer.kt        the first idempotency-only fake, kept (superseded, still tested)
```

Reused from the owner's own code: `outbox/*` is copied from kmp-toolkit offline-outbox (header comments
say so). The engine's drain shape (FIFO, stop on a transient error, dead-letter) follows
`RoomOpOutbox.replay` and Doori's `MilesSubmitSyncer.drain`. The opId idea and the idempotent fake
server grow from this repo's first `FakeServer`.

## The rules that matter

1. Every local write is one transaction: the task row, the evidence row and the outbox op commit together.
2. Every op has a UUID `opId`. The server dedupes on it, so a retry is safe.
3. The phone never invents a version. It sends the version it based the change on (`baseVersion`).
4. Status is decided by the server. The phone asks, the server answers.
5. Pull saves the changes and the cursor in one transaction.

## Sync contract

```
Op(opId, entityId, kind, baseVersion, payload, createdAt, attempts)
OpKind = TRANSITION | ADD_PHOTO | ADD_BARCODE_SCAN | ADD_SHELF_COUNT | ADD_NOTE

push(batch: List<Op>): List<OpResult>        same order, one result per op. Throws on network or server trouble.
  Applied(newVersion)        done
  Duplicate(appliedVersion)  the server already has this opId. Nothing changed. Carries the version the
                             first application made, so the phone can rebase later ops (see below).
  Conflict(serverTask)       baseVersion was stale. The server's task comes back.
  Rejected(reason, permanent)  permanent = true: dead-letter. permanent = false: treated like a transient error.

pull(cursor, limit): ChangePage(upserts, tombstones, evidence, nextCursor, hasMore)
  cursor is opaque text. null means from the start. Pages repeat until hasMore is false.
```

Differences from SPEC.md, on purpose:
- `Duplicate` carries `appliedVersion`. Without it, a lost answer plus a replay would leave the next queued
  op with an old base version, and it would conflict with the phone's own earlier change.
- `ChangePage` also carries `evidence`, so observations made on another device reach this one.
- A batch holds at most one status change per task. Once a status change is in a batch, later ops for that
  task wait for the next batch, after the phone has learned the new version. Ops for other tasks go on.
  (Same-batch chaining would conflict on the server, which checks versions against the start of the batch.)

Drain: FIFO per entity. On a transient error it stops, charges one attempt to the op at the head of the
queue, and waits: `min(60 s, 2 s x 2^(failures-1))`, equal jitter (half fixed, half random). Clock and
random are injected. `force = true` skips the wait (manual sync, reconnect). When attempts go above 5 the
op is dead-lettered. A permanent rejection is dead-lettered at once and the drain carries on. After a
dead-letter of a status change the cursor is reset, so the next pull puts the server's version back.

## Conflict policy (as code in `ConflictPolicy`)

| Data | Rule | What happens |
|---|---|---|
| Task status | server-owned, version check | Stale `baseVersion` gives Conflict. The server's task replaces the local one. The user's later status changes for that task are dropped. A `SyncEvent.ConflictResolved` explains it in plain words. Evidence ops for that task are kept and rebased. |
| Shelf count | keep every observation | Each count is an observation with `observedAt`. The server keeps all of them. The current value per SKU is the latest by `observedAt` (tie: larger evidenceId, same on every device). Nobody's observation is overwritten. |
| Photo, barcode scan, note | append only | Only ever added. Insert-or-ignore by evidenceId. |
| Reference data | server wins | Phone never writes it. (No reference tables in this build; the rule is in code, not exercised.) |

## State machine

```
ASSIGNED -> IN_PROGRESS -> SUBMITTED -> APPROVED
                                     -> REJECTED -> IN_PROGRESS
any open state (ASSIGNED, IN_PROGRESS, SUBMITTED, REJECTED) -> ESCALATED
```
Phone may make: ASSIGNED to IN_PROGRESS, IN_PROGRESS to SUBMITTED, REJECTED to IN_PROGRESS.
Server only: APPROVED, REJECTED, ESCALATED. APPROVED and ESCALATED are end states in this build.
`TaskStateMachine.transition(from, to, actor)` returns `Allowed` or `Illegal(reason)`; it never throws.
Evidence can be added on the phone only while the task is IN_PROGRESS.

## Tests (`./gradlew :core:test`, JVM, about 8 s, 23 tests)

StateMachineTest (5)
- legalMovesAreAllowed: every legal move for the right actor.
- illegalMovesReturnATypedResultWithAReason: skips, going back, same-status give `Illegal` with a reason and message.
- theDeviceCannotApproveRejectOrEscalate: server-only moves from the phone are refused.
- everyOpenStateCanBeEscalatedByTheServerAndEndStatesCannot
- deviceMovesDriveTheButtons: what the UI may offer per status.

SyncEngineTest (18)
- theServerSeedsEightTasksAcrossAllKinds: 8 tasks, all 5 kinds, at least one overdue.
- payloadCodecRoundTripsAwkwardText: `=`, `&`, `%`, newline survive.
- replayingTheSameBatchReturnsDuplicateAndChangesNothing: tasks, evidence, change cursor and applied-op count unchanged.
- aLostAnswerIsHarmlessTheOpIsDuplicateAndLaterOpsDoNotConflict: the Duplicate rebase.
- opsLeaveInFifoOrderPerEntityAcrossBatches: send order equals queue order, one status change per task per batch.
- aTransientFailureStopsTheDrainAndBacksOffWithJitter: stops, one attempt charged, exact wait (1500 ms, then 3000 ms), no call inside the window, recovers after it.
- aForcedDrainIgnoresTheBackoffWindow
- aPermanentRejectionIsDeadLetteredAndTheDrainContinues: bad op set aside, next op applied, local guess reverts after the pull.
- anOpThatKeepsFailingIsDeadLetteredOnceAttemptsPassTheLimit
- aStaleBaseVersionConflictsTakesTheServerTaskAndTellsTheUser: server task applied, event text names the task and who has it now, later status change dropped, note kept.
- pullAppliesUpsertsAndTombstonesAndAdvancesTheCursorTogether: paged (limit 3), tombstone removes, cursor ends at the server cursor.
- aPullThatFailsLeavesTheCursorAlone
- theManagerApprovesAndThePullBringsBackApproved: also a rejection, then the phone restarts the work.
- twoShelfCountObservationsFromTwoDevicesBothSurvive: both on the server, both on both phones, latest by observedAt is the current value.
- latestShelfCountTiesAreBrokenTheSameWayEverywhere
- theRepositoryRefusesAnIllegalMoveAndWritesNothing
- theLocalWriteTouchesTaskEvidenceAndOutboxTogether
- syncHealthNumbersAreCorrect: depth, oldest age, last success, dead letters, last error.

Not tested on the JVM: the Room store. Its SQL is checked by Room at compile time and the app was
launched on an emulator: first pull seeded 8 tasks, two taps produced APPLIED v2 and APPLIED v3 and a
pull. There is no Room unit test (it would need Robolectric or an instrumented run). The in-memory store
proves the engine's logic; it does not prove Room's transaction behaviour.

## Scarce stock and clocks

Two people are offline. The shelf has two tubs of butter left. Both take stock, both come back online.
Who wins? The answer depends on what kind of thing each of them did.

### Facts and intents

A fact already happened: "I removed 2", "I counted 5", "1 was damaged". The server never refuses a fact.
It cannot undo what a person did with their hands.

- A removal or adjustment is a delta (`StockAdjustment`: sku, delta, reason, doneAt, actor). Every delta is kept.
- A count is an observation (`StockCount`: number seen, and when). Every count is kept.
- Stock is the latest trusted count plus the deltas done after it. It may go negative. A negative number
  is not an error. It opens a `ReconciliationTask` (kind RECOUNT) for a person to go and count.
- A delta done before the latest count is kept but not applied again, because the count already saw its effect.

An intent promises the future: "hold 2 for a customer". The server is the authority.

- `ReserveStock` is decided in server-arrival order, one request at a time.
- The answer is `Confirmed` or `Rejected("only 1 left")`.
- Until the answer comes, the phone shows `NotConfirmedYet`. It never shows a reservation as done on a guess.
- An answer is stored per opId. A retry gets the same answer back, even if the stock has changed since.

### The device clock never decides

Done-time is for audit and reports. It is stored as the device sent it and never edited.

1. Every sync request carries the device clock (`StockSyncRequest.deviceClockAt`).
2. The server computes `offset = device clock - server clock` and keeps it per device.
3. To compare a count with a delta, the server uses `effectiveAt = doneAt - offset`, which is the act on the
   SERVER's timeline. If two land on the same millisecond, server arrival order breaks the tie.
4. Reservations never look at done-time at all. Only arrival order counts.

### What gets flagged as suspect

A done-time is flagged when any one of these holds (first match is the reason text):

- The device clock is more than 15 min from the server (`ClockPolicy.maxOffsetMillis`).
- The device offset moved by more than 2 min since its last sync (`toleranceMillis`). Someone changed the clock.
- The done-time is after the moment the device sent the request, plus 2 min. It is in the future.
- The done-time, corrected by the offset, is before the task existed (when the op names a task).

A suspect fact is kept and put on the review queue. A suspect COUNT is not used as the latest count.
A suspect DELTA still changes stock (it happened), and is placed at its arrival time, because the act cannot be
later than that.

### The cases, and what happens

| Case | Result |
|---|---|
| Both offline, both remove the last units | Both accepted. Stock goes negative. One recount task opens. |
| One person acted first but was offline longer | Same stock either order. Their done-time stays as recorded. |
| Two people reserve the last units | Whoever reaches the server first gets it. The other sees "only N left". |
| The answer to a push is lost, the phone retries | Same opId, applied once. A reservation keeps its first answer. |
| A count comes after some removals | The count is the new baseline. Earlier deltas are not applied again. |
| A phone clock is hours off and its count looks newest | Flagged, kept, not used as the latest count. |
| A count and a removal in the same minute, one clock 5 min fast | Ordered by corrected time, not raw time. |
| A removal done before a count arrives after it, and contradicts it | Kept, not applied again, and a recount opens. |
| A trusted count taken after the recount task was raised | The task is marked resolved. |
| The server cannot be reached | Everything stays queued. Nothing is guessed. |

### Tests (`StockTest`)

- bothOfflineRemovalsOfTheLastUnitsAreAcceptedAndOpenARecount
- theLongerOfflinePersonActedFirstButOrderDoesNotChangeTheFacts: both arrival orders, same stock, done-times kept.
- reservationsAreDecidedInServerArrivalOrder: the earlier asker loses if they arrive later.
- aRetriedRemovalIsAppliedOnce: the answer is lost on the way back, the phone resends.
- aRetriedReservationKeepsItsFirstAnswer: a fresh decision would have said "only 0 left".
- aCountAfterRemovalsResetsTheBaseline
- aSuspectDeviceClockDoesNotWinTheLatestCount: a clock 3 h ahead.
- aCountAndARemovalInTheSameMinuteUseServerOffsetOrdering: a clock 5 min ahead.
- aDoneTimeBeforeTheTaskExistedIsFlagged, aFutureDoneTimeIsFlaggedButTheFactStillCounts,
  aClockThatJumpsBetweenSyncsFlagsTheBatch
- aLateRemovalThatContradictsTheLatestCountOpensARecount
- aSyncThatCannotReachTheServerKeepsEverythingQueued

### Limits of this model

- The offset is measured at sync time, not at the moment of the act. If the clock was changed between the act
  and the sync, the correction is off. The jump rule catches a big change, not a small one. The offset also
  includes network delay, which the 2 min tolerance has to absorb.
- Stock is not one number per SKU on the server. It is a count plus deltas, so it can be explained. It is
  recomputed on read here. A real server would keep a running figure and rebuild it on a late arrival.
- A late delta that does not contradict the count is simply absorbed. The system cannot tell whether the count
  really saw that removal, only that the numbers agree.
- Reservations are held, not released. There is no expiry and no "fulfilled" step, so a reservation and the
  removal that fulfils it would both count. I'd release the hold when the matching removal lands.
- `Rejected` for a fact exists only for nonsense input (a blank sku, a count below zero).
- A rejected reservation says what is left, not who took it.
- `StockDesk` is in memory. The real one would write the op in the same transaction as the local change, like
  the task outbox, so an app kill loses nothing.
- Stock ops use their own `StockApi`. They are not yet `OpKind`s in the shared outbox, so there is no Room table
  and no backoff or dead-letter for them yet.
- I'd add escrow for things that must be promised offline: the server hands each device a small quota per SKU
  ahead of time, and the device may confirm reservations from its own quota while offline. Not built.
- Counts for a SKU are not tied to the task kind (SHELF_COUNT); the existing `Evidence.ShelfCount` path is
  unchanged and separate.

## Background sync with WorkManager

What is scheduled (`SyncScheduler`, `SyncWorker`):

- After every local write: unique work `sync-now`, needs a network, expedited. `APPEND_OR_REPLACE` queues one more run
  behind a run in progress, so a change saved mid-sync is not missed.
- Back online, or the manual "Sync now": same name with `REPLACE` and `force`, so a run waiting out its backoff
  does not delay it. The flip to Online enqueues only after the fake server is reachable again.
- Every 15 minutes: unique periodic work `sync-periodic` with `KEEP`, needs a network.
- Backoff is exponential from 30 s. The worker calls `SyncEngine.syncNow` and never throws: a paused push, a
  failed pull, an exception or the Offline switch means `Result.retry()`; a drained outbox means `Result.success()`.
  Dead-lettered ops are permanent, so they are not retried.

Why expedited: the person just saved a change and expects it to leave the phone now, not at the next system window.
If the app is out of expedited quota the work still runs, as ordinary work (`RUN_AS_NON_EXPEDITED_WORK_REQUEST`).
Below Android 12 expedited work runs as a short foreground service, hence `getForegroundInfo` and the manifest entries.

Why the periodic backstop: a push can be lost (process killed between the write and the enqueue, a work chain
cancelled). Fifteen minutes is WorkManager's minimum period. It drains whatever is still pending.

Caveat: a force-stopped app runs no work until the user opens it again. That is Android behaviour, not a bug.

The Activity screen shows one line from `getWorkInfosForUniqueWorkFlow`, for example "Background sync: scheduled · next run when online".

Tested: the worker's decision (`runSyncOnce`) and the status line, on the JVM. Not tested: `TestListenableWorkerBuilder`,
which needs Robolectric; the running worker was not exercised on a device in this change.

## What is simulated

- The server: `FakeStoreServer` is in memory. No network, no auth, no real store data.
- Latency: a 400 ms pause in `FakeRemoteApi`.
- Offline: a flag on the fake server plus a connectivity flag in the app. The real app would listen to the system's network callback.
- Photos: no camera and no bytes. A photo is a hash and a size. Upload state moves PENDING, UPLOADING, UPLOADED on a timer.
- Barcode scan: a code typed in by the caller. No scanner.
- Scheduling: real WorkManager (see Background sync with WorkManager), but the engine and the fake server live in the ViewModel, so a worker started in a cold process finds no engine and retries.
- Manager side: `approve`, `reject`, `escalate`, `simulateManagerEdit`, `cancelTask` are hooks on the fake server.
- Manager edit changes the version and the assignee only.

## Left out

- Task step completion as its own op (steps are a read-only checklist).
- A Room unit test for the store.
- Reference data (stores, SKUs): the rule exists, no tables.
- Real auth, device provisioning, resumable photo upload.
- UI for evidence entry, conflict notice and sync health. The view model exposes them; the screen does not show them yet.
