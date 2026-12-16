package dev.outboxdemo.alive

import android.app.Application
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import dev.outboxdemo.DemoViewModel
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.OutboxStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/** The one call-site entry. The view model starts it; the Today item and the demo tools row read [current]. */
object Alive {
    @Volatile
    var current: AliveDirector? = null
        private set

    private var receiver: AliveActionReceiver? = null

    fun start(
        app: Application,
        scope: CoroutineScope,
        server: FakeStoreServer,
        online: StateFlow<Boolean>,
        vm: DemoViewModel,
        syncNow: () -> Unit,
    ) {
        current?.stop()
        AliveNotifier.createChannels(app)
        receiver?.let { runCatching { app.unregisterReceiver(it) } }
        receiver =
            AliveActionReceiver(app).also {
                val f = IntentFilter().apply { addAction(AliveNotifier.ACTION_START); addAction(AliveNotifier.ACTION_SNOOZE); addAction(AliveNotifier.ACTION_RETRY) }
                ContextCompat.registerReceiver(app, it, f, ContextCompat.RECEIVER_NOT_EXPORTED)
            }
        current =
            AliveDirector(
                server, online, syncNow,
                touchedByUser = { vm.outbox.value.map { it.op.entityId }.toSet() + setOfNotNull(vm.lastOpenedTaskId.value) },
                notify = { AliveNotifier.postHq(app, it) },
                startTask = { id -> vm.tasks.value.firstOrNull { it.id == id }?.let { vm.advance(it); true } ?: false },
                scheduleReminder = { t: StoreTask, delay -> AliveReminders.schedule(app, t, delay) },
                cancelReminder = { AliveReminders.cancel(app, it) },
                pendingOpTimes = { vm.outbox.value.filter { it.status == OutboxStatus.PENDING }.map { it.op.createdAt } },
                notifyStuck = { n, age -> AliveNotifier.postStuck(app, n, age) },
            ).also { it.start(scope, vm.tasks) }
    }
}
