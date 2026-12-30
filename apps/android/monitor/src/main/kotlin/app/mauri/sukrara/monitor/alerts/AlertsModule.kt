// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.content.Context
import android.os.PowerManager
import android.util.Log
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.PumpSetNow
import app.mauri.sukrara.alerts.SoundSettings
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.data.settings.SetReminderSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.AlarmsNow
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.AlertHold
import app.mauri.sukrara.core.model.AlertReadinessSource
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.QuietWarning
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Struggling
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.UnlockedSound
import app.mauri.sukrara.core.model.WristRings
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.lockedboot.LockedBootStore
import app.mauri.sukrara.monitor.notify.AboutToSound
import app.mauri.sukrara.monitor.notify.SoundGap
import app.mauri.sukrara.monitor.notify.WarmupCarrier
import app.mauri.sukrara.monitor.pumpcare.AndroidSetCarePresenter
import app.mauri.sukrara.monitor.pumpcare.SetCareActions
import app.mauri.sukrara.monitor.pumpcare.SetCareInputs
import app.mauri.sukrara.monitor.pumpcare.SetCareMemory
import app.mauri.sukrara.monitor.pumpcare.SetCareNotifier
import app.mauri.sukrara.monitor.pumpcare.SetCareSettings
import app.mauri.sukrara.monitor.readiness.AndroidAlertReadiness
import app.mauri.sukrara.monitor.readiness.NotificationCooldown
import app.mauri.sukrara.monitor.sensorend.AndroidSensorEndPresenter
import app.mauri.sukrara.monitor.sensorend.SensorEndMemory
import app.mauri.sukrara.monitor.sensorend.SensorEndNotifier
import app.mauri.sukrara.monitor.sensorend.SensorEndSettings
import app.mauri.sukrara.monitor.service.AndroidAlarms
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The alert runtime's wiring (the `AppGraph` composes it; the Application implements [AlertsHost]).
 * Inputs from other chunks come in as ports with safe defaults until they land: the alert settings store and the
 * runtime's typed stores (09), the hub (10), treatments (09/19), the wearer's mirrored settings and `alert` events
 * (25), the publisher to the followers (13) and the service starter (10).
 */
class AlertsModule(
    context: Context,
    private val hub: GlucoseHub,
    alertSettings: SettingsRepository,
    alertRecord: StateStore<AlertRecord>,
    sensorEndRecord: StateStore<SensorEndMemory>,
    treatments: Flow<List<Treatment>>,
    val restarter: MonitorRestarter,
    private val clock: Clock,
    /** The process scope: the readiness checklist shares its state there while a screen collects it. */
    private val scope: CoroutineScope,
    dispatchers: DispatcherProvider,
    /** Whether the source talks to the sensor over Bluetooth (the checklist's Bluetooth item). */
    needsBluetooth: Flow<Boolean>,
    events: AlertEventSink = AlertEventSink { },
    private val wearerSettings: Flow<AlertSettings?> = flowOf(null),
    private val remoteEvents: Flow<AlertEvent> = emptyFlow(),
    /** A follower's: the wearer's pump alarms from the newest pump event (SPEC §8); null = none heard in this run. */
    private val pumpAlarms: Flow<PumpAlarmsNow?> = emptyFlow(),
    /** The diagnostic log (`DiagLog`, a report's *Recent activity*): what failed and its exception class, never values. */
    diagLog: (String) -> Unit = {},
    /** The diagnostic log too: what rang, by whom and how loud the phone was ([Rang]), and what the person answered. */
    private val logEvent: (String) -> Unit = {},
    /** Sukrara's own app on a Pebble, which says a ring where it is open (docs/68 "One ring, one way"). */
    wrist: WristRings = WristRings.None,
    /** The alerts go to a Pebble: they have to be notifications of their own, for when its own app isn't open. */
    onPebble: Flow<Boolean> = flowOf(false),
    /** Whether this phone can add entries now (the quick treatment dialog opens): an alert offers *Treatment*. */
    canLogTreatments: () -> Boolean = { false },
    /**
     * The glucose notification (`LiveNotification`), which IS the alert while one is up (docs/36); null = every alert
     * as a notification of its own (as with *Separate alert notifications*).
     */
    glucose: GlucoseAlertSink? = null,
    /** The glucose notification again: it shows a new sensor's warm-up countdown too (#344). */
    warmup: WarmupCarrier = WarmupCarrier { false },
    /** The set's reminders and the reservoir prompt (docs/50 "The infusion set"): their memory, inputs and writes. */
    setCareRecord: StateStore<SetCareMemory>? = null,
    private val setCareInputs: Flow<SetCareInputs> = emptyFlow(),
    setCareActions: SetCareActions = NoSetActions,
    /** The wearer's pump set for the unexplained-high checklist (SPEC §9): null = not a pump wearer. */
    private val pumpSet: Flow<PumpSetNow?> = emptyFlow(),
    /** The pump in use now (a `source.pump` id, "" = none): an answer to *Where should your alerts ring?* is stored with it. */
    ringsPump: suspend () -> String = { "" },
    /** Whether that answer still holds, given for that pump, at that time (epoch s): while it doesn't, Sukrara rings as set. */
    ringsHold: (answeredFor: String, now: Long) -> Boolean = { _, _ -> true },
) {
    /** Every line to logcat too ([alertsLog]). */
    private val log: (String) -> Unit = alertsLog(diagLog)

    private val ctx = context.applicationContext
    private val alarms = AndroidAlarms(ctx)
    val store = AlertStateStore(alertSettings, alertRecord, ringsPump)
    val soundPicker = AlertSoundPicker()

    /**
     * The sound settings as last read (null until the store first answered): what `AlertSoundProvider` reads on System
     * UI's binder thread, so opening a sound never waits for the store (#44).
     */
    val sounds: StateFlow<SoundSettings?> =
        store.settings
            .map { it.sounds }
            .distinctUntilChanged()
            .keptReading("sound settings")
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** What the person heard from the unlocked test (the checklist asks; #129, #183). */
    private val unlockedAnswer: Flow<UnlockedSound> =
        alertSettings
            .flow(UNLOCKED_SOUND)
            .map(UnlockedSound::of)
            .distinctUntilChanged()
            .keptReading("unlocked sound") { UnlockedSound.Unchecked }

    /** Read at each ringing alert; null until the store answered (the first alert of a process then reads it). */
    private val unlockedNow = unlockedAnswer.stateIn(scope, SharingStarted.Eagerly, null)

    /** The glucose unit the alert texts write numbers in (`general.unit`); mg/dL until the store answered. */
    private val unitNow =
        alertSettings
            .flow(GraphSettings.GlucoseUnitSetting)
            .map(GlucoseUnit::of)
            .keptReading("alert unit") { GlucoseUnit.MGDL }
            .stateIn(scope, SharingStarted.Eagerly, GlucoseUnit.MGDL)

    /** *Glucose on the lock screen* (#94); null until the store answered: no value there meanwhile. */
    private val lockScreenNow =
        alertSettings
            .flow(SurfaceSettings.LockScreen)
            .keptReading("alerts on the lock screen") { false }
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** Whether each ring sounded; `AlertSoundProvider` tells it when Android plays one. */
    val rings: RingProof =
        RingProof(
            AndroidRingPhone(
                ctx,
                onlyVibratesUnlocked = {
                    // a ringing alert in a process that just started may come before the store answered: read it then
                    val answer = unlockedNow.value ?: runBlocking { unlockedAnswer.first() }
                    NotificationCooldown.appPlays(NotificationCooldown.vibrateOnlyWhenUnlocked(ctx), answer)
                },
                noSound = { kind -> sounds.value?.soundOf(kind) == AlertSoundPicker.NONE },
            ),
            clock = android.os.SystemClock::elapsedRealtime,
            questions = TimedCalls(QUESTION_MS),
            others = TimedCalls(QUESTION_MS),
            files = TimedCalls(QUESTION_MS),
            later = { ring, how -> scope.launch { runtime.heardLate(ring, how) } },
        )

    val notifier =
        AlertNotifier(
            ctx,
            rings,
            unit = { unitNow.value },
            canLog = canLogTreatments,
            // LibreView's maintenance, from the source: no data says why (docs/45; the timing is the engine's, unchanged)
            maintenance = { hub.state.value.source.maintenance },
            // a follower reading another version than the wearer's: no data says which app updates (docs/48)
            followUpdate = {
                hub.state.value.link
                    ?.update
            },
            // two apps on one sensor: no data says it, so the person knows what to do (docs/44 "The way back")
            twoApps = { hub.state.value.sensor == SensorState.ActionNeeded(SensorAction.TakeOver) },
            // a follower: their phone or its source is the quiet side (#265)
            followLink = { hub.state.value.link },
            // a value's look is the card's: old once the source's next reading is overdue (#216)
            staleS = {
                hub.state.value.latest
                    ?.toPoint()
                    ?.staleS
            },
            onLockScreen = { lockScreenNow.value == true },
            wrist = wrist,
            ahead = AboutToSound.shared,
        )

    /** Settings' sound preview and *Send a test alert*. */
    val tryOut =
        AlertTryOut(ctx, notifier) { test ->
            scope.launch { notifier.prove(listOf(test)).forEach { logEvent("test alert, ${test.kind.wire}: ${it.words}") } }
        }

    /**
     * *Separate alert notifications* now (off until the store answered: the glucose notification carries the alert), or a Pebble
     * gets the alerts ([onPebble]): no watch gets the glucose notification.
     */
    private val separateNow =
        combine(alertSettings.flow(SurfaceSettings.SeparateAlerts).keptReading("separate alerts") { false }, onPebble) { a, b -> a || b }
            .stateIn(scope, SharingStarted.Eagerly, false)

    /**
     * How alerts show (docs/36): through the glucose notification, or with *Separate alert notifications* each as a notification
     * of its own; the plain stand-in and the problem notice are separate either way.
     */
    val presenter =
        GlucoseAlertPresenter(
            notifier,
            glucose ?: NoGlucose,
            // the glucose notification's channel turned off: it can't carry them either
            watch = { glucose == null || separateNow.value || !glucose.canCarry() },
            // the screen going off just now: the ring lights it again with its full-screen intent
            onPage = { AlarmPageFront.inFront() && ctx.getSystemService(PowerManager::class.java).isInteractive },
        )

    /** The set's reminders, the reservoir prompt and the unexplained-high checklist: one channel, `pump.care`. */
    private val pumpCare = AndroidSetCarePresenter(ctx)

    /** THE alert runtime of this process; also every surface's [AlertControls]. */
    val runtime =
        AlertRuntime(
            store,
            treatments,
            presenter,
            alarms.alertCheck(AndroidAlarms.ALERT_CHECK, clock),
            events,
            hub::setAlerts,
            clock,
            log = log,
            logEvent = logEvent,
            calls = TimedCalls(POST_MS),
            alarmCalls = TimedCalls(ALARM_MS),
            lockedBoot = LockedBootStore.of(ctx)::write,
            elapsed = { android.os.SystemClock.elapsedRealtime() / 1000 },
            locked = { runCatching { PhoneLock.now(ctx) }.getOrDefault(true) },
            highCheckPresenter = pumpCare,
            ringsHold = ringsHold,
        )

    /** What is up on this phone now in its notifications' words, for an alarm's page over the lock screen (#368). */
    val alarmsUp: Flow<AlarmsNow> = runtime.up.map { it.told(notifier, clock.now().epochSecond) }.distinctUntilChanged()

    /** Whether the person keeps [kind], which is up, silent on this phone now: Sukrara on a Pebble shows it then, and doesn't vibrate. */
    fun quiet(kind: AlertKind): Boolean =
        runtime.up.value
            .alarm(kind)
            ?.let { notifier.quiet(kind, it) } ?: false

    /** The checklist's *Turn off* (SPEC §9): its switch off; Settings › Alerts and the Pump page turn it on again. */
    suspend fun highCheckOff() = store.updateSettings { it.copy(highCheck = false) }

    val controls: AlertControls get() = runtime

    /** The rules this phone's alerts run with (null until the store answered). */
    private val rulesNow: StateFlow<AlertSettings?> =
        AlertMirror
            .inUse(store.settings, wearerSettings)
            .keptReading("alert rules")
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** The highest limit a low or very low alert rings at now (mg/dL; the night's own in the night), null = none is on. */
    fun lowLimit(): Int? {
        val rules = rulesNow.value?.takeIf { it.on }?.at(clock.now().epochSecond, clock.zone) ?: return null
        return listOf(AlertKind.LOW, AlertKind.VERY_LOW)
            .map(rules::rule)
            .filter { it.on }
            .maxOfOrNull { it.threshold.toInt() }
    }

    /**
     * THE alert checklist (home's reliability row, the settings Reliability page, the setup permission step): one
     * instance so every surface agrees.
     */
    val readiness: AlertReadinessSource =
        AndroidAlertReadiness(
            ctx,
            scope,
            dispatchers,
            // the rules in use: on a follower, the mirrored rows *Settings from* chooses (as the runtime runs them)
            AlertMirror.inUse(store.settings, wearerSettings),
            needsBluetooth,
            // the runtime publishes its failed steps to the hub; the checklist is the one place that answers for them
            // and the work readings, alerts or followers depend on that keeps failing though it starts over (#315)
            combine(hub.state.map { it.alerts.failedSteps }, Struggling.now) { steps, work -> steps + work.map { "Work $it" } }
                .distinctUntilChanged(),
            unlockedAnswer,
            { alertSettings.set(UNLOCKED_SOUND, it.wire) },
            // the unlocked test: Android's behaviour alone, without Sukrara's own unlocked sound (#183)
            { kind, settings -> notifier.showTest(kind, settings, ownSound = false) },
            // the quiet-alerts warning hidden on purpose (schema `alerts.quietHidden`)
            alertSettings
                .flow(QUIET_HIDDEN)
                .map(QuietWarning::decode)
                .distinctUntilChanged()
                .keptReading("quiet warning") { emptySet() },
            { alertSettings.set(QUIET_HIDDEN, QuietWarning.encode(it)) },
        )

    private val sensorEndSettings: Flow<SensorEndSettings> =
        combine(
            SurfaceSettings.sensorEnd(alertSettings),
            // THE night (docs/35 §7): the sensor reminders keep quiet in the night alerts' window
            store.settings.map { it.night.fromMin to it.night.toMin }.distinctUntilChanged(),
            alertSettings.flow(SurfaceSettings.CountdownHours),
            NotificationStyleSettings.flow(alertSettings).map { it == NotificationStyle.Chip },
        ) { config, night, hours, chip -> SensorEndSettings(config.withNight(night.first, night.second), hours.toInt(), chip) }
            .distinctUntilChanged()
            // a settings store that fails must never take the service down: the defaults hold
            .keptReading("sensor-end settings") {
                SensorEndSettings(SensorEndConfig(), SettingsSpec.COUNTDOWN_HOURS.default.toInt(), chip = true)
            }

    val sensorEnd =
        SensorEndNotifier(
            sensorEndRecord,
            AndroidSensorEndPresenter(ctx, warmup),
            alarms.sensorEnd(clock),
            clock,
            alertUp = { runtime.alertUp() || SoundGap.shared.alertRangWithin(LiveNotification.RING_WINDOW_MS) },
        ) { sensorEndSettings.first() }

    init {
        // the sensor's notices follow the hub in this one place, one change after the other, each as it was heard: a second place
        // took a new sensor's countdown for the last one's, or lost it (#300). A countdown never outlives its sensor (#344): *Forget
        // this sensor*, another source, monitoring turned off. Not in [attach]: the service may not run, or ends because of it
        // before it hears of it
        var noticesOf: SourceSpec? = null
        scope.keep("sensor notices") {
            combine(hub.state.map { SensorHeard(it) }.distinctUntilChanged(), sensorEndSettings, ::Pair).collect { (now, settings) ->
                val changed = noticesOf != null && now.spec != noticesOf
                if (changed || now.over) step("sensor gone") { sensorEnd.gone() }
                // a process that just started knows no source yet: that says nothing about the sensor
                if (now.spec != null) noticesOf = now.spec
                // sensor reminders are your glucose's, read here (docs/44 keying)
                if (now.sensor != null) sensorEnd.update(now.spec?.owner == true, now.sensor, now.latestS, settings)
            }
        }
    }

    private val setCareSettings: Flow<SetCareSettings> =
        combine(
            SetReminderSettings.flow(alertSettings),
            store.settings.map { it.night.fromMin to it.night.toMin }.distinctUntilChanged(),
            alertSettings.flow(GraphSettings.Pump.ClockPrompt),
            alertSettings.flow(GraphSettings.Pump.ClockApart),
            MySetsSetting.flow(alertSettings),
        ) { r, night, clockPrompt, apartMin, sets ->
            SetCareSettings(r, night.first, night.second, clockPrompt, (apartMin * 60).toLong(), sets.sets)
        }.distinctUntilChanged()
            .keptReading("set-care settings") { SetCareSettings() }

    /** The set's reminders and the reservoir prompt (null in tests that don't wire them). */
    val setCare: SetCareNotifier? =
        setCareRecord?.let {
            SetCareNotifier(
                it,
                pumpCare,
                alarms.alertCheck(AndroidAlarms.SET_CARE_CHECK, clock),
                clock,
                setCareActions,
            ) { setCareSettings.first() }
        }

    /**
     * Evaluates alerts and the sensor end now, from the saved state (the alert alarm, boot, app update, clock change):
     * also with the monitoring service dead. Each part runs on its own, so a broken sensor-end store never costs the
     * no-data alarm; a failure is logged.
     */
    suspend fun check() {
        step("alert check") { runtime.tick() }
        step("sensor end check") { sensorEnd.check() }
        step("set care check") { setCare?.let { it.check(withTimeoutOrNull(SET_READ_MS) { setCareInputs.firstOrNull() }) } }
    }

    /** Plans the sensor's notices again, after the caller is gone (the monitoring service as it ends). */
    fun checkSensorEnd() {
        scope.launch { step("sensor end check") { sensorEnd.check() } }
    }

    /** Android's switch of a notification or its channel changed: an alert up and the warm-up countdown go where they can show. */
    suspend fun recheckShown() {
        presenter.recheck()
        step("sensor end check") { sensorEnd.check() }
    }

    private suspend fun step(name: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            // the check's time was over in this one, and its alarm is used up: a whole check again in a minute, also asleep
            log("$name cut off")
            runCatching { alarms.alertCheck(AndroidAlarms.SENSOR_END_CHECK, clock).set(clock.now().epochSecond + AGAIN_S) }
            throw e
        } catch (e: Exception) {
            log("$name failed: ${e.javaClass.simpleName}")
        }
    }

    /** What an app update must wait for now ([AlertHolds]): the alerts showing, a very low that is on. */
    suspend fun hold(): AlertHold = AlertHolds.of(store.load().machine, hub.state.value.alerts.firingKinds)

    /** "Start fresh" / another person's glucose: alerts and their saved state go, the sensor-end notices too. */
    suspend fun reset() {
        runtime.reset()
        sensorEnd.update(wearer = false, SensorState.None, null, sensorEndSettings.first())
    }

    companion object {
        /** The alerts' logcat tag (`adb logcat -s Sukrara.alerts`). */
        const val TAG = "Sukrara.alerts"

        /** How long a check waits for the set as it is now (before the first unlock it can't be read) before the saved one. */
        private const val SET_READ_MS = 3_000L

        /**
         * How long Android may take to show an alert and to set the alarm (ms). A post draws the graph and takes some 0.1 s, a second on
         * a busy phone. With the questions and the wait for Sukrara's own sound ([RingProof.COMES_OUT_MS]) all of them end within a
         * check's broadcast (9 s), but for a sound chosen in Android's settings that Android withholds on a slow phone. The sound itself
         * may take longer and goes on by itself.
         */
        private const val POST_MS = 3_000L
        private const val ALARM_MS = 1_000L

        /** How long why Android was silent may take to answer (ms): Android waits up to 20 s for an Android Auto that is stuck. */
        private const val QUESTION_MS = 500L

        /** After a check that was cut off, the next one (s). */
        private const val AGAIN_S = 60L
    }

    /** Called by the monitoring service once it runs (cancelled with its [scope]). */
    fun attach(scope: CoroutineScope) {
        AlertChannels.ensure(ctx)
        // the wrist (#248): an unlock takes what is up off the watches
        runtime.observe(scope, hub.state, wearerSettings, remoteEvents, PhoneLock(ctx).locked, pumpAlarms, pumpSet)
        scope.keep("alerts", vital = true) {
            // *Separate alert notifications* switched: what is up shows again, silently, on the other side
            separateNow.drop(1).distinctUntilChanged().collect {
                hub.state.value.alerts.firingKinds
                    .forEach { kind -> runCatching { runtime.reshow(kind) } }
            }
        }
        setCare?.let { care ->
            scope.keep("alerts") {
                combine(setCareInputs.distinctUntilChanged(), setCareSettings) { i, s -> i to s }
                    .collect { (i, s) ->
                        runCatching { care.update(i, s) }.onFailure { log("set care failed: ${it.javaClass.simpleName}") }
                    }
            }
        }
    }
}

/** No treatments log wired: the set's answers change nothing. */
private object NoSetActions : SetCareActions {
    override suspend fun changed(at: Long?) = false

    override suspend fun turnOff() = Unit

    override suspend fun clockOff() = Unit
}

/** No glucose notification to carry the alerts: the presenter shows each as a notification of its own. */
private object NoGlucose : GlucoseAlertSink {
    override fun alert(
        alert: app.mauri.sukrara.monitor.notify.GlucoseAlert?,
        how: GlucoseAlertSink.Post,
    ) = Unit

    override fun showing() = false
}

/** What the sensor's notices go by. The source's stop is part of it: it stops at every restart, and its sensor is planned for again. */
private data class SensorHeard(
    val spec: SourceSpec?,
    /** Not read any more. A source that runs may be not monitoring *yet*: its start is saved a moment later. */
    val over: Boolean,
    /** The sensor to plan for; null = the source doesn't run, or it is still the last source's. */
    val sensor: SensorState?,
    /** The newest reading only matters as "since the start". */
    val latestS: Long?,
) {
    constructor(s: GlucoseState) : this(
        s.spec,
        over = s.spec != null && s.source == SourceStatus.NotStarted && s.notMonitoring != null,
        sensor = s.sensor.takeIf { s.spec != null && s.source != SourceStatus.NotStarted && s.sensorOf == s.spec },
        latestS = s.latest?.t?.epochSecond,
    )
}

/**
 * The alerts' log: each line (what failed and its exception class, never a value) to logcat under [AlertsModule.TAG]
 * as a warning (release builds strip only verbose and debug lines) and to [diag], the diagnostic log.
 */
internal fun alertsLog(diag: (String) -> Unit): (String) -> Unit =
    { line ->
        Log.w(AlertsModule.TAG, line)
        diag(line)
    }

/** Schema `alerts.quietHidden`: free text, the hidden parts comma-separated ([QuietWarning]). */
private val QUIET_HIDDEN = SchemaSettings.text("alerts.quietHidden", "")

/** Schema `alerts.unlockedSound`. */
private val UNLOCKED_SOUND =
    SchemaSettings.text(
        "alerts.unlockedSound",
        UnlockedSound.Unchecked.wire,
        UnlockedSound.entries
            .map {
                it.wire
            }.toSet(),
    )
