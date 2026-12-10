# offline-outbox: consumer notes

`:offline-outbox` is two durable queues on Room 3: `SubmitOutbox` (a keyed latest-write-wins draft store) and
`OpOutbox` (a FIFO operation log). `:offline-sync` builds the sync engine on the second. This page is the
part the KDoc cannot say: how an app wires the Room types, and how to test against them.

## Putting the outbox in your own database

An app that wants an entity write and an outbox row in one transaction lists `OpOutboxEntity` in its own
`@Database`. For the DAO, **declare your own subinterface; do not list `OpOutboxDao` itself.**

```kotlin
@Dao
interface AppOutboxDao : OpOutboxDao

@Database(entities = [TaskRow::class, OpOutboxEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun outbox(): AppOutboxDao
}
```

`OpOutboxDao` carries the `@Query` and `@Insert` methods but is not annotated `@Dao`. Room reads the inherited
methods and generates `AppOutboxDao_Impl` in your package. It also emits an unused `OpOutboxDao_Impl` for the
base interface into your module (seen in `:offline-sync`'s test build); that is harmless now, because the
library's artifact no longer contains a class of that name for it to collide with.

### Why

Room generates one `<Name>_Impl` per `@Dao` interface per database that lists it, in the interface's own
package. When `OpOutboxDao` was itself the `@Dao`, listing it in an app database generated a second
`com.siddharth.kmp.offlineoutbox.OpOutboxDao_Impl` in the app, next to the one already in this library's
artifact. The JVM tolerates two classes of one name on a classpath. The Android dex merge does not: it fails
with "defined multiple times". One consumer worked around it by subclassing the DAO and excluding the stray
generated file from the JVM-bytecode compilations; the subinterface needs neither.

The same applies to `SubmitDraftDao` (`@Dao interface AppDraftDao : SubmitDraftDao`). `OutboxDatabase`, the
library's own standalone database, uses `StandaloneOpOutboxDao` and `StandaloneSubmitDraftDao`; if you use
`buildOutboxDatabase()` you need none of this.

### Migrating from a listed `OpOutboxDao`

Add the subinterface, list it in `@Database` in place of `OpOutboxDao`, and change the abstract function's
return type. Anything that takes an `OpOutboxDao` (`RoomOpOutbox(dao)`, `OutboxLog(dao, policy)`) accepts the
subinterface unchanged. The table and its schema are untouched, so no Room migration is needed.

## Removing ops: `discard` and `clear`

- `OpOutbox.discard(id)` deletes one op, pending or dead-lettered. Use it to cancel a queued op or to give up
  on a dead letter. An unknown id is a no-op.
- `OpOutbox.clear()` deletes every op, pending and dead, for sign-out or a reset. The outbox accepts new ops
  straight after.

A `replay` already running skips an op that was discarded or cleared after the replay took its snapshot. An op
already in flight is still delivered: its `send` has started, and only the server can say whether it landed.

## Testing: `:offline-outbox-testing`

```kotlin
commonTest.dependencies { implementation("com.siddharth.kmp:offline-outbox-testing:<version>") }
```

`InMemoryOpOutboxDao` and `InMemorySubmitDraftDao` implement the real DAO interfaces in memory, on every target
including wasmJs and watchOS, so `RoomOpOutbox(InMemoryOpOutboxDao())` runs a replay test with no database. The
fakes are held to the real Room 3 DAOs by a contract suite (`OpOutboxDaoContract`, `SubmitDraftDaoContract`):
each case runs against the fake on every target and against a real SQLite database on the JVM, so a query
whose behaviour the fake does not match fails a build in this repo first.

The fakes replace a hand-written `OpOutboxDao` in an app's tests. They do not replace a test of your own
`@Dao` subinterface or of a migration; those need real Room.
