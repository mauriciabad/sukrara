// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.app.Notification
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.util.Log
import android.view.WindowManager
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.monitor.notify.CardFrame
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.notify.NotificationPrefs
import app.mauri.sukrara.monitor.notify.ShadeColor
import app.mauri.sukrara.monitor.service.bluetoothPower
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * The one monitoring foreground service, for both roles (`connectedDevice`: the sensor / the nearby wearer over
 * Bluetooth, relays over the network; not `dataSync`, capped at 6 h a day). It hosts the role's reading source as the
 * hub's input, and its notification IS the glucose notification. START_STICKY: Android recreates it after killing it;
 * the health check covers the cases it doesn't.
 *
 * `onCreate` does no I/O: it goes to the foreground at once with what the hub has in memory, then waits for the app's
 * storage in its own scope, off the main thread (#78): picking the source (the pairing, the settings), the alert runtime
 * and the sensor-end planner never hold up the app's UI or its broadcasts. Only the receivers register on the main
 * thread, where [onDestroy] unregisters them.
 *
 * Direct-boot aware: before the first unlock after a restart it runs on the wearer's phone reading its own sensor,
 * from device-protected storage only (docs/30-direct-boot.md, #160), and goes on running through the unlock.
 */
class MonitoringService : Service() {
    private val monitor: MonitorModule get() = monitorHost.monitor
    private val scope by lazy { CoroutineScope(SupervisorJob() + monitor.dispatchers.default) }
    private var alertsRun = false
    private var posting: Job? = null
    private var bluetoothReceiver: BroadcastReceiver? = null
    private var screenReceiver: BroadcastReceiver? = null

    /** Blur turned on or off: the glucose notification's ground follows ([ShadeColor]). */
    private var blurListener: java.util.function.Consumer<Boolean>? = null

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        monitor.notification.forgetStanding()
        if (!goForeground()) return
        isRunning = true
        scope.keep("monitoring", vital = true) { run() }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // every startForegroundService must be answered with startForeground, also for a running service; a service
        // refused in onCreate is already stopping (and has said so once)
        // Android shows a foreground start's notification on its own time, so it can land after a newer post (or, on a
        // slow phone, the first start's text after the first real one): posted again once that has settled
        if (isRunning && goForeground()) {
            scope.launch {
                delay(START_SETTLE_MS)
                monitor.repost()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        bluetoothReceiver?.let { runCatching { unregisterReceiver(it) } }
        bluetoothReceiver = null
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        blurListener?.let { l -> runCatching { getSystemService(WindowManager::class.java)?.removeCrossWindowBlurEnabledListener(l) } }
        blurListener = null
        scope.cancel()
        // a post still waiting in the gate must not bring back a notification nothing updates any more
        monitor.notification.ended()
        // the warm-up countdown it carried goes on as a notification of its own (#344)
        if (monitor.notification.warmup.value != null) alertsModuleNow?.checkSensorEnd()
        monitor.hubImpl.setService(ServiceState.NotRunning)
        super.onDestroy()
    }

    /** Foreground with the glucose notification; on failure the person sees "Monitoring stopped" and it stops. */
    private fun goForeground(): Boolean {
        val m = monitor
        return try {
            // only the channels this needs: alert channels get their sounds once, from MonitorModule.ready
            Channels.createCore(this)
            // a running service asked to start again keeps what it shows
            val notification = m.notification.standing().takeIf { isRunning } ?: firstNotification(m)
            startForeground(NotificationIds.GLUCOSE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            true
        } catch (e: IllegalStateException) {
            refused(e)
        } catch (e: SecurityException) {
            refused(e)
        }
    }

    /** Text only: the settings and the card's inputs aren't read yet (the first real post follows at once). */
    private fun firstNotification(m: MonitorModule): Notification =
        try {
            val now = m.clock.now()
            val first = m.notification.content(m.hubImpl.state.value, now)
            m.notification.build(first.copy(layout = LiveNotificationContent.Layout.TEXT, chip = null), now)
        } catch (e: RuntimeException) {
            // monitoring starts whatever the words of its first notification do: the next post says more
            Survived.report("first notification", e)
            plain()
        }

    /** The least Android takes for a foreground service: the app's icon and name. */
    private fun plain(): Notification =
        Notification
            .Builder(this, Channels.GLUCOSE)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle(applicationInfo.loadLabel(packageManager))
            .build()

    private fun refused(e: Exception): Boolean {
        Log.w(TAG, "foreground refused: ${e.javaClass.simpleName}")
        monitor.starter.denied()
        stopSelf()
        return false
    }

    private suspend fun run() {
        monitorHost.awaitMonitor()
        val m = monitor
        m.hubImpl.setService(ServiceState.Running)
        m.healthCheck.schedule()
        // *Monitoring stopped*'s *Resume* starts the service itself: that notice is gone, its group's summary goes too
        NotificationGroups.tidy(this, NotificationGroups.Group.INFO)
        // the alert runtime follows the hub while the service runs (its exact alarm covers the time it doesn't); once: what
        // fails after it starts over, the alerts go on ([keep])
        if (!alertsRun) {
            awaitAlertsModule()?.let {
                it.attach(scope)
                alertsRun = true
            }
        }
        // on the main thread like onDestroy: a service that ends meanwhile never leaves a receiver behind (cancelled
        // first, this doesn't run)
        withContext(m.dispatchers.main) {
            if (bluetoothReceiver == null) watchBluetooth(m)
            if (screenReceiver == null) watchScreen(m)
        }
        if (posting == null) posting = scope.keep("glucose notification", vital = true) { post(m) }
        follow(m)
    }

    /** Keeps the glucose notification what the hub and its settings say. */
    private suspend fun post(m: MonitorModule) {
        // a freshness step redraws; a repost (screen on: the card wasn't drawn while off; swiped away) forces a post
        val reposts = m.repostTicks.map { true }
        val steps = m.freshnessTicks.onStart { emit(Unit) }.map { false }
        var last: Pair<GlucoseState, NotificationInputs>? = null
        merge(
            combine(m.hubImpl.state, m.notificationInputs, m.pumpHub.state, steps, m.notification.warmup) { state, inputs, pump, _, _ ->
                Triple(state, inputs.copy(pump = pump), false)
            },
            reposts.map { Triple(null, null, true) },
        ).collect { (s, i, force) ->
            if (s != null && i != null) last = s to i
            val (state, inputs) = last ?: return@collect
            try {
                postGlucose(m, state, inputs, force)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // the alerts are on this notification: the value alone, whatever its card couldn't draw (#315)
                Survived.report("glucose notification", e)
                postGlucose(m, state, inputs.valueOnly(), force)
            }
        }
    }

    /** Runs the source for as long as there is one to read. */
    private suspend fun follow(m: MonitorModule) {
        // the source, picked again when it changes (Settings › Source, setup) or may have (the sensor forgotten): nothing
        // left to read stops the service
        combine(
            m.hubImpl.state
                .map { it.spec }
                .distinctUntilChanged(),
            m.sourceChanges.onStart { emit(Unit) },
        ) { role, _ -> role }
            .collectLatest { role ->
                val source = role?.let { m.source(it) }
                if (source == null) {
                    // nothing to monitor (setup not done, no sensor, not following): no service; the app shows why
                    m.starter.nothingToRead()
                    stopSelf()
                } else {
                    m.read(source)
                }
            }
    }

    private fun postGlucose(
        m: MonitorModule,
        state: GlucoseState,
        inputs: NotificationInputs,
        force: Boolean,
    ) {
        val now = m.clock.now()
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val frame = CardFrame(state, inputs.treatments, inputs.config, dark, inputs.stored, inputs.older, inputs.pump)
        val prefs =
            NotificationPrefs(
                chip = inputs.chip,
                rootValue = inputs.rootValue,
                colorize = inputs.colorize,
                icon = if (inputs.off) NotificationIcon.App else inputs.icon,
                cardKey =
                    listOf(
                        now.epochSecond / 60,
                        inputs.treatments,
                        inputs.config,
                        dark,
                        ClockText.signature(),
                        state.alerts.treatmentQuiet,
                    ),
                sharing = inputs.sharing,
                bands = inputs.config.bands,
                unit = inputs.config.unit,
                arrows = inputs.config.arrows,
                lockScreen = inputs.lockScreen,
                lockHide = inputs.lockHide,
                shows = inputs.shows,
                // read now, also for a repost: after a swipe the countdown must not come back
                warmup = m.notification.warmup.value,
            )
        val content = m.notification.content(state, now, prefs, frame)
        // the one step alarm: the reading's and the sensor's steps, and the pump data's own (old, lost, a state's end, a
        // state's count-up reaching an hour: the Live Update's timer turns into Android's chronometer)
        val pumpStep =
            listOfNotNull(PumpCard.nextChangeAt(frame.pumpCard(now), now.epochSecond), content.pump?.state?.longAt(now.epochSecond))
                .minOrNull()
                ?.let(Instant::ofEpochSecond)
        m.freshnessTicker.plan(state.latest?.t, now, state.sensor, state.latest?.toPoint()?.staleS, pumpStep)
        m.notification.post(content, now, frame, force)
    }

    /**
     * Unlock, screen on and off can't be declared in the manifest: registered while the service runs. An unlock may bring
     * a sensor-end reminder forward; screen on asks the sources already due and redraws the glucose notification's card (not drawn while it's off); both,
     * and blur turning on or off, post it again on the ground System UI gives notifications there ([ShadeColor]: the
     * lock screen's and the unlocked shade's differ). With *Glucose on the lock screen* off the screen off takes its value
     * away, and both bring it back ([LiveNotification.unlocked]).
     */
    private fun watchScreen(m: MonitorModule) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    when (intent.action) {
                        Intent.ACTION_SCREEN_OFF -> {
                            m.notification.screenOff()
                        }

                        Intent.ACTION_USER_PRESENT -> {
                            m.repost()
                            settled(m)
                            scope.launch { awaitAlertsModule()?.sensorEnd?.unlocked() }
                        }

                        Intent.ACTION_SCREEN_ON -> {
                            m.repost()
                            settled(m)
                            // what a sleeping phone left for later comes now: the glucose the person is about to look at
                            scope.launch { m.wakes.rang() }
                        }
                    }
                }
            }
        val filter =
            IntentFilter(Intent.ACTION_USER_PRESENT).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
        // exported, or the unlock never comes: System UI sends it (PhoneLock). Android lets no other app send any of the three
        registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        screenReceiver = receiver
        val blur = java.util.function.Consumer<Boolean> { m.repost() }
        runCatching { getSystemService(WindowManager::class.java)?.addCrossWindowBlurEnabledListener(mainExecutor, blur) }
            .onSuccess { blurListener = blur }
    }

    /** The unlock's broadcast can come while Android still says that the phone is locked: looked at once more. */
    private fun settled(m: MonitorModule) {
        scope.launch {
            delay(UNLOCK_SETTLE_MS)
            m.notification.unlocked()
        }
    }

    private fun watchBluetooth(m: MonitorModule) {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        m.hubImpl.onBluetoothChanged(adapter?.isEnabled ?: true)
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    bluetoothPower(intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR))
                        ?.let(m.hubImpl::onBluetoothChanged)
                }
            }
        registerReceiver(receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), RECEIVER_NOT_EXPORTED)
        bluetoothReceiver = receiver
    }

    companion object {
        private const val TAG = "Sukrara.monitor"

        /** After a foreground start, the glucose notification is posted once more. */
        private const val START_SETTLE_MS = 2_000L

        /** An unlock is over by then. */
        private const val UNLOCK_SETTLE_MS = 1_500L

        /** Whether the service runs in this process (false after the process died). */
        @Volatile
        var isRunning = false
            private set
    }
}
