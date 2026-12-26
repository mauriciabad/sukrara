// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.source

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.wake.SleepPoll
import app.mauri.sukrara.core.model.wake.WakeTimer
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.sensor.SensorInfo
import app.mauri.sukrara.sensor.SensorLife
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.SensorStart
import app.mauri.sukrara.sensor.aidex.AidexXDriver
import app.mauri.sukrara.sensor.ble.BleScanner
import app.mauri.sukrara.sensor.ble.GattConnector
import app.mauri.sukrara.sensor.ble.GattLink
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.ble.ScanOutcome
import app.mauri.sukrara.sensor.ble.SensorDriver
import app.mauri.sukrara.sensor.ble.SensorEvents
import app.mauri.sukrara.sensor.ble.SensorGlucose
import app.mauri.sukrara.sensor.ble.SensorGlucoseBatch
import app.mauri.sukrara.sensor.ble.SensorScanner
import app.mauri.sukrara.sensor.brand.BrandDriver
import app.mauri.sukrara.sensor.cgms.SmartGuideDriver
import app.mauri.sukrara.sensor.dexcom.G6Driver
import app.mauri.sukrara.sensor.dexcom.G7Driver
import app.mauri.sukrara.sensor.juggluco.JugglucoEntry
import app.mauri.sukrara.sensor.juggluco.JugglucoHistory
import app.mauri.sukrara.sensor.juggluco.JugglucoPair
import app.mauri.sukrara.sensor.juggluco.JugglucoSink
import app.mauri.sukrara.sensor.juggluco.JugglucoSource
import app.mauri.sukrara.sensor.juggluco.JugglucoStatus
import app.mauri.sukrara.sensor.juggluco.JugglucoTurns
import app.mauri.sukrara.sensor.libre3.Libre3Driver
import app.mauri.sukrara.sensor.libre3.Libre3Security
import app.mauri.sukrara.sensor.pairing.Pairing
import app.mauri.sukrara.sensor.pairing.PairingLoad
import app.mauri.sukrara.sensor.pairing.PairingStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/**
 * The wearer's [ReadingSource]: the saved sensor read directly (a Libre 3, or one of the untested scanned families:
 * Dexcom G7 / G6, Accu-Chek SmartGuide, Aidex X), or Juggluco, per the setting ([kind]). Everything runs on
 * ONE serial [dispatcher] (`limitedParallelism(1)`): a source switch, a restart ([retry], a new pairing, Bluetooth on)
 * fully cancels and closes the old source before the new one starts (no restart race).
 *
 * Safety: readings come only from the sensor / Juggluco, never invented; every problem becomes a [SensorStatus] with
 * an action; a no-data watchdog restarts a sensor link that has gone quiet without saying why; a live value is never
 * delivered twice as live (a restarted driver repeating its last value gives history).
 */
class SourceManager internal constructor(
    private val kind: Flow<SensorSourceKind>,
    private val pairings: PairingStore,
    /** Null when this build has no Libre 3 native core. */
    private val security: Libre3Security?,
    private val connector: GattConnector,
    private val scanner: BleScanner,
    private val juggluco: () -> JugglucoSource,
    private val clock: Clock,
    private val dispatcher: CoroutineDispatcher,
    /** Blocking I/O (Juggluco's HTTP). */
    private val io: CoroutineDispatcher,
    private val log: (String) -> Unit = {},
    /** The sensor's link as Android sees it, whatever app holds it (two apps on one sensor: [TwoAppsWatch]). */
    private val probe: LinkProbe = LinkProbe.None,
    /** A reader app installed and not force-stopped (checked when monitoring starts), null = none. */
    private val readerApp: () -> String? = { null },
    /** Everything Juggluco holds, brought back once by itself while Juggluco is the source (null: never; tests). */
    val jugglucoHistory: JugglucoHistory? = null,
    /** Keeps whose readings counted while Juggluco read two sensors, for the next start (#374). */
    private val rememberTurns: suspend (JugglucoTurns) -> Unit = {},
    /** Wakes a sleeping phone for what brings a sensor gone quiet back: its reconnection, the [watchdog]. */
    private val wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
    /** The clock that runs on through the phone's sleep and never jumps (ms, `SystemClock.elapsedRealtime`). */
    private val elapsed: () -> Long = { clock.now().toEpochMilli() },
) : ReadingSource {
    companion object {
        /** No reading for this long on a running (not warming, not ended) sensor → restart the link. */
        const val WATCHDOG_MS = 10 * 60_000L
        private const val WATCHDOG_TICK_MS = 60_000L

        /** A source that failed unexpectedly, or a secure store that was busy, is started again after this long. */
        const val RECOVERY_MS = 30_000L
    }

    /**
     * Where the sensor's work runs. A task of it that fails (a store that refuses, an answer nothing expected) starts the
     * source over after [RECOVERY_MS]: a reading, a new scan or a saved pairing may hang on it, and nothing else would go
     * on (#315).
     */
    private val scope =
        CoroutineScope(
            SupervisorJob() + dispatcher +
                CoroutineExceptionHandler { _, e ->
                    log("sensor task failed: ${e.javaClass.simpleName}")
                    Survived.report("sensor", e)
                    recover()
                },
        )
    private var recovering: Job? = null

    private fun recover() {
        if (recovering?.isActive == true) return
        recovering =
            scope.launch {
                interrupted()
                delay(RECOVERY_MS)
                retry()
            }
    }

    private val readingsOut = Channel<List<Reading>>(Channel.UNLIMITED)
    private val restarts = MutableStateFlow(0)
    private val _detail = MutableStateFlow<SensorStatus>(SensorStatus.NotRunning)
    private val _sensor = MutableStateFlow<SensorState>(SensorState.None)
    private val _status = MutableStateFlow<SourceStatus>(SourceStatus.NotStarted)

    // the newest batch waits for a late collector (Juggluco's first history comes once, while the app is still starting)
    private val _sensorGlucose = MutableSharedFlow<SensorGlucoseBatch>(replay = 1, extraBufferCapacity = 64)
    private val infoState = MutableStateFlow<SensorInfo?>(null)
    private var info: SensorInfo?
        get() = infoState.value
        set(value) {
            infoState.value = value
        }
    private var latestReading: Instant? = null

    /** The newest reading of the pairing being read ([readsNow]), kept when its link starts over: it isn't warming up again. */
    private var newestReading: Instant? = null

    /** Whose [newestReading] is: [SensorStatus.Direct.keyOf], or Juggluco's. */
    private var newestOf: String? = null

    /** When the pairing being read was made (epoch s; 0 = not known: a Libre's scan starts it or takes it over). */
    private var pairedS = 0L

    /** When the sensor itself said it ended (epoch s); null = it hasn't. A newer reading takes it back. */
    private var endedAt: Long? = null
    private var link: GattLink? = null

    /** [clock] minus [elapsed] (ms) when the times kept here were noted ([followClock]). */
    private var clockOffset = clock.now().toEpochMilli() - elapsed()

    /** The [watchdog]'s restarts since the last reading. */
    private var restartsInARow = 0
    private var started: Job? = null

    /** The newest live life count per sensor serial: a restarted driver never reports it again as a new reading. */
    private var lastLifeCount: Pair<String, Int>? = null

    /** The newest live reading's time per pairing ([SensorStatus.Direct.key]): an older or equal one is history. */
    private var lastLive: Pair<String, Instant>? = null

    /** Old devices the scan found and skipped for this pairing since its last reading ([SensorStatus.Direct.skipped]). */
    private var skippedNow: Pair<String, Int>? = null

    override val readings: Flow<List<Reading>> = readingsOut.receiveAsFlow()
    override val sensor: StateFlow<SensorState> = _sensor.asStateFlow()
    override val status: StateFlow<SourceStatus> = _status.asStateFlow()

    /** The detailed state for the sensor screen / new-sensor flow. */
    val detail: StateFlow<SensorStatus> = _detail.asStateFlow()

    /** The current sensor's serial, start and end (Libre 3 pairing or Juggluco's sensor), null when none is known. */
    val sensorInfo: StateFlow<SensorInfo?> = infoState.asStateFlow()

    /**
     * Readings by life count, tagged with their sensor's serial, for the LibreView upload: a Libre 3's, and what Juggluco
     * names by sensor ([SensorGlucoseBatch.everyMinute], any family it reads).
     */
    val sensorGlucose: Flow<SensorGlucoseBatch> = _sensorGlucose.asSharedFlow()

    private val _jugglucoPair = MutableStateFlow<JugglucoPair?>(null)

    /** Which sensor's readings come from Juggluco, and the other one it reads now (#374); null = not read, or not said. */
    val jugglucoPair: StateFlow<JugglucoPair?> = _jugglucoPair.asStateFlow()

    /** [useOther] on the Juggluco being read. */
    @Volatile private var useOtherNow: ((String) -> Unit)? = null

    /** Two apps on one sensor, per pairing ([twoAppsKey]): kept across restarts of the link, reset by a new pairing. */
    private var twoApps: Pair<String, TwoAppsWatch>? = null

    /** Monitoring just started: the first direct run probes the link first when a reader app may hold it. */
    private var probeAtStart = false

    /** The link is being probed (Sukrara off it): the watchdog waits. */
    private var probing = false

    /** When Sukrara last went back on the link after a probe or stepping back (the watchdog counts from it). */
    private var backOnLink: Instant? = null

    /** When the link being read started (the watchdog counts from it). */
    private var linkStartedAt: Instant = clock.now()

    /** Starts following the setting; idempotent. */
    fun start() {
        if (started != null) return
        probeAtStart = true
        started =
            scope.keep("sensor source", vital = true) {
                combine(kind.distinctUntilChanged(), restarts) { k, _ -> k }.collectLatest { k ->
                    resetState()
                    try {
                        when (k) {
                            SensorSourceKind.Direct -> runDirect()
                            SensorSourceKind.Juggluco -> runJuggluco()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Survived.report("sensor source", e)
                        // never leave the person without a source because of an unexpected failure: say so, start again
                        log("source failed: ${e.javaClass.simpleName}")
                        interrupted()
                        delay(RECOVERY_MS)
                        retry()
                    }
                }
            }
    }

    /**
     * Stops reading (monitoring stopped, or the phone stops being the wearer): the link is closed; [start] begins
     * again. The detail says [SensorStatus.NotRunning], never "no sensor": a pairing may well exist.
     */
    fun stop() {
        started?.cancel()
        started = null
        // said at once, not once the link has closed: Juggluco is read by this same manager, and the hub would take the old
        // sensor for the one Juggluco reads (#300)
        _status.value = SourceStatus.NotStarted
        scope.launch {
            resetState()
            publish(SensorStatus.NotRunning)
        }
    }

    /** Start the source over ("Try again", Bluetooth back on): a new driver and connection. */
    fun retry() {
        restarts.value++
    }

    /** A new pairing was saved (an NFC scan): a sensor taken back starts with no two-apps state, connected at once. */
    fun paired() {
        scope.launch {
            twoApps = null
            retry()
        }
    }

    /**
     * *Keep it in Sukrara* while another app on this phone holds the sensor ([SensorStatus.OwnedByAnotherApp]):
     * Sukrara connects again now (the person stops the other app). If both still connect, it steps back again.
     */
    fun keepHere() {
        scope.launch {
            log("two apps: Keep it in Sukrara: connecting again")
            twoApps?.second?.free()
            retry()
        }
    }

    /** *Use the other one* while Juggluco reads two sensors: [serial]'s readings count from now on, while it gives them. */
    fun useOther(serial: String) {
        useOtherNow?.invoke(serial)
    }

    /** The running sensor's events (null while no sensor is read directly): the person's answers go through it. */
    @Volatile private var running: DirectEvents? = null

    /**
     * The person's *Use it* on [LinkStatus.ConfirmSensor] (#133): the found sensor is the one they wear. Its session start
     * becomes the pairing's, and the link starts over (the driver then adopts it).
     */
    fun useFoundSensor(startEpoch: Long) {
        val events = running ?: return
        scope.launch { events.adopt(startEpoch) }
    }

    /**
     * The person's *Look for another sensor* (#133): the found device isn't theirs (an old sensor still bonded, or one
     * the Dexcom app never authenticates because it moved to the new one). Skipped for this pairing; the scan goes on.
     */
    fun lookForAnother() {
        running?.onWrongDevice()
    }

    override fun onBluetoothOn() = retry()

    override fun onBluetoothOff() {
        scope.launch { link?.bluetoothOff() }
    }

    // MARK: the sensor, read directly

    private suspend fun runDirect() {
        val pairing =
            when (val load = pairings.load()) {
                PairingLoad.None -> {
                    return publish(SensorStatus.NoSensor)
                }

                is PairingLoad.Corrupt -> {
                    publish(SensorStatus.PairingUnreadable(load.reason))
                    if (load.transient) {
                        delay(RECOVERY_MS) // the Keystore was busy: try again by itself
                        retry()
                    }
                    return
                }

                is PairingLoad.Ok -> {
                    load.pairing
                }
            }
        readsNow(SensorStatus.Direct.keyOf(pairing))
        info = pairing.info
        pairedS = if (pairing.profile.needsScan) pairing.pairedAt / 1000 else 0
        val core = security
        if (pairing.profile == SensorProfile.Libre3) {
            if (core == null) return publish(SensorStatus.CoreMissing)
            if (pairing.securityVersion != 0) return publish(SensorStatus.Unsupported("security version ${pairing.securityVersion}"))
        }
        if (pairing.ended) return publish(SensorStatus.Ended)
        // a failure only the person can fix is kept: never retried in the background after a restart (no PIN dialog
        // out of nowhere); the new-sensor flow's new pairing clears it
        pairing.failed?.let { why ->
            return publish(SensorStatus.Direct(pairing.profile, pairing.label, SensorStatus.Direct.keyOf(pairing), LinkStatus.Failed(why)))
        }
        val events = DirectEvents(pairing)
        running = events
        events.onStatus(LinkStatus.Connecting)
        _status.value = SourceStatus.Connecting
        coroutineScope {
            val driver = driverFor(pairing, events, core)
            var address = pairing.address
            if (driver is BrandDriver && address.isEmpty()) {
                // a scanned family's first run: find it, keep its address (later runs connect straight to it)
                // after a stranger's device (Pairing.strangers) one more scan; nothing else nearby: the pairing fails
                val limit = if (pairing.strangers.isEmpty()) Int.MAX_VALUE else SensorScanner.RESCAN_WINDOWS
                val found =
                    when (val outcome = SensorScanner(scanner, log).find(driver, events, limit)) {
                        is ScanOutcome.Found -> {
                            outcome.advert
                        }

                        ScanOutcome.Stopped -> {
                            awaitCancellation()
                        }

                        ScanOutcome.NotFound -> {
                            events.onStatus(LinkStatus.Failed(driver.strangerFailure))
                            awaitCancellation()
                        }
                    }
                pairings.setFound(pairing, found.address, found.name.orEmpty())
                address = found.address
                found.name?.let { name -> events.found(name) }
            }
            events.address = address
            followClock()
            linkStartedAt = clock.now()
            launch { watchdog() }
            if (!pairing.profile.holdsSession) {
                return@coroutineScope runLink(
                    GattLink(connector, address, driver, events, this, log = log, wakes = wakes),
                )
            }
            val watch = twoAppsOf(pairing)
            events.watch = watch
            var probeNow = probeAtStart && readerApp()?.also { log("two apps: monitoring starts while $it may run: probing first") } != null
            probeAtStart = false
            var next = driver
            while (true) {
                if (watch.yielding || (probeNow && probeHeld(address, watch))) yieldUntilFree(address, watch)
                val trigger = CompletableDeferred<Unit>()
                events.onTrigger = { trigger.complete(Unit) }
                val l = GattLink(connector, address, next, events, this, log = log, wakes = wakes)
                link = l
                try {
                    l.start()
                    trigger.await()
                } finally {
                    l.close()
                    link = null
                }
                // a new driver for the next connection: this one was closed with its link
                // from the start as it is now: the pairing read above may be from before the phone's clock was changed
                next = driverFor(pairing.copy(startEpoch = info?.startEpoch ?: pairing.startEpoch), events, core)
                probeNow = true
            }
        }
    }

    private suspend fun runLink(l: GattLink) {
        link = l
        try {
            l.start()
            awaitCancellation()
        } finally {
            l.close()
            link = null
        }
    }

    private fun twoAppsKey(p: Pairing) = "${SensorStatus.Direct.keyOf(p)}:${p.address}"

    private fun twoAppsOf(p: Pairing): TwoAppsWatch {
        val key = twoAppsKey(p)
        twoApps?.takeIf { it.first == key }?.let { return it.second }
        return TwoAppsWatch().also { twoApps = key to it }
    }

    /**
     * Sukrara's connection is closed: is the sensor's link up anyway (another app on this phone holds it)? Polls Android
     * every [TwoAppsWatch.POLL_MS] for [TwoAppsWatch.PROBE_MS] and listens for new links. Every answer is logged: the
     * probe's Android behaviour is verified on the owner's phone from these lines.
     */
    private suspend fun probeHeld(
        address: String,
        watch: TwoAppsWatch,
    ): Boolean =
        coroutineScope {
            log(
                "two apps: ${watch.failedInRow} sessions without a reading or a start probe: off the link for up to ${TwoAppsWatch.PROBE_MS / 1000} s",
            )
            probing = true
            val seen = LinkSeen(elapsed())
            val ups =
                launch {
                    probe.linkUps(address).collect {
                        log("two apps: probe: ACL link up while Sukrara is off it")
                        seen.up(elapsed())
                    }
                }
            try {
                var waited = 0L
                while (waited < TwoAppsWatch.PROBE_MS && !seen.any) {
                    delay(TwoAppsWatch.POLL_MS)
                    waited += TwoAppsWatch.POLL_MS
                    val up = probe.connected(address)
                    log("two apps: probe ${waited / 1000} s: connection state ${up.words()}")
                    if (up == true) seen.up(elapsed())
                }
            } finally {
                ups.cancel()
                probing = false
                followClock()
                backOnLink = clock.now()
            }
            if (seen.any) {
                log("two apps: another app on this phone holds the sensor's link: stepping back")
                watch.probedHeld()
            } else {
                log("two apps: no link without Sukrara: reconnecting (radio trouble, or another phone)")
                watch.probedQuiet(elapsed())
            }
            seen.any
        }

    /**
     * Another app on this phone holds the sensor: Sukrara stays off it and says so ([SensorStatus.OwnedByAnotherApp]),
     * until the link stays down [TwoAppsWatch.FREE_AFTER_MS] (the other app stopped). *Keep it in Sukrara* and a new
     * pairing restart the source instead, so this ends at once.
     */
    private suspend fun yieldUntilFree(
        address: String,
        watch: TwoAppsWatch,
    ) = coroutineScope {
        publish(SensorStatus.OwnedByAnotherApp(SensorStatus.OwnedByAnotherApp.Cause.Connected))
        interrupted()
        val seen = LinkSeen(elapsed())
        seen.up(elapsed())
        val ups = launch { probe.linkUps(address).collect { seen.up(elapsed()) } }
        try {
            var polls = 0
            while (!seen.free(elapsed())) {
                delay(TwoAppsWatch.POLL_MS)
                val up = probe.connected(address)
                // every minute is enough for the log
                if (polls++ % 6 == 0) log("two apps: stepped back, connection state ${up.words()}")
                if (up == true) seen.up(elapsed())
            }
        } finally {
            ups.cancel()
        }
        log("two apps: the link stayed down ${TwoAppsWatch.FREE_AFTER_MS / 60_000} min: the other app let go, reconnecting")
        // the next connection says Connecting (GattLink), which replaces the state
        watch.free()
        followClock()
        backOnLink = clock.now()
    }

    private fun Boolean?.words() =
        when (this) {
            true -> "connected"
            false -> "disconnected"
            null -> "unknown"
        }

    private fun driverFor(
        pairing: Pairing,
        events: DirectEvents,
        core: Libre3Security?,
    ): SensorDriver {
        val now = { clock.now().toEpochMilli() }
        return when (pairing.profile) {
            SensorProfile.DexcomG7, SensorProfile.DexcomG7Long -> {
                G7Driver(pairing, events, now, elapsed, log)
            }

            SensorProfile.DexcomG6 -> {
                G6Driver(pairing, events, clockMs = now, elapsedMs = elapsed, log = log)
            }

            SensorProfile.SmartGuide -> {
                SmartGuideDriver(pairing, events, now, elapsed, log)
            }

            SensorProfile.AidexX -> {
                AidexXDriver(pairing, events, now, elapsed, log)
            }

            SensorProfile.Libre3, SensorProfile.Juggluco -> {
                val known = lastLifeCount?.takeIf { it.first == pairing.serial }?.second ?: -1
                Libre3Driver(pairing, events, checkNotNull(core), clockMs = now, log = log, lastLifeCount = known, elapsedMs = elapsed)
            }
        }
    }

    /** Restarts the link when a running sensor has sent nothing for [WATCHDOG_MS] (a stuck stack, a silent link). */
    private suspend fun watchdog() {
        val timer = wakes.timer()
        timer.running { watch(timer) }
    }

    /**
     * A look every minute awake. A sleeping phone is woken for one only when a reading is [WATCHDOG_MS] overdue, which every
     * reading puts off: none while the sensor sends, and no more often than the health check once restarts don't help.
     */
    private suspend fun watch(timer: WakeTimer) {
        while (true) {
            followClock()
            val quiet = Duration.between(quietSince(), clock.now()).toMillis()
            val left = (WATCHDOG_MS - quiet) / 1000 + 1
            // past it and still here: a warm-up, Bluetooth off, another app on the sensor
            val asleep = if (left > 0 && restartsInARow < 2) maxOf(left, WATCHDOG_TICK_MS / 1000) else SleepPoll.RARE_S
            timer.await(WATCHDOG_TICK_MS / 1000, asleep)
            refreshSensor()
            // off the link on purpose (another app holds it, or the probe is looking): nothing to restart now
            if (probing || twoApps?.second?.yielding == true) continue
            val d = _detail.value as? SensorStatus.Direct ?: return // ended, lost, no permission: nothing to restart
            if (d.link == LinkStatus.WaitingForBluetooth) continue
            if (d.link is LinkStatus.Failed) return
            val now = clock.now()
            val i = info
            if (i != null && SensorLife.warming(i, latestReading?.epochSecond, now.epochSecond)) continue
            if (Duration.between(quietSince(), now).toMillis() >= WATCHDOG_MS) {
                log("watchdog: no reading for ${WATCHDOG_MS / 60_000} min, restarting the link")
                restartsInARow++
                return retry()
            }
        }
    }

    private fun quietSince(): Instant = listOfNotNull(latestReading, linkStartedAt, backOnLink).max()

    /**
     * The phone's clock was changed (more than a correction): the times kept here move with it. Else a new reading would
     * count as older than the last one, and a silent link as fresh, until the clock got back there (#357).
     */
    private fun followClock() {
        val offset = clock.now().toEpochMilli() - elapsed()
        val by = Duration.ofMillis(offset - clockOffset)
        if (by.abs().seconds <= SensorStart.JITTER_S) return
        clockOffset = offset
        latestReading = latestReading?.plus(by)
        newestReading = newestReading?.plus(by)
        lastLive = lastLive?.let { (key, at) -> key to at + by }
        linkStartedAt += by
        backOnLink = backOnLink?.plus(by)
        endedAt = endedAt?.plus(by.seconds)
        // Juggluco says its sensor's start itself
        if (running != null) {
            info =
                info?.let {
                    it.copy(
                        startEpoch = it.startEpoch + by.seconds,
                        endEpoch = it.endEpoch + by.seconds,
                        warmupEndEpoch = it.warmupEndEpoch + by.seconds,
                        scannedEpoch = if (it.scannedEpoch > 0) it.scannedEpoch + by.seconds else 0,
                    )
                }
            if (pairedS > 0) pairedS += by.seconds
        }
        log("the phone's clock changed by ${by.seconds} s")
    }

    private inner class DirectEvents(private val pairing: Pairing) : SensorEvents {
        private val key = SensorStatus.Direct.keyOf(pairing)
        private var label = pairing.label

        /** The device this run connects to (found by the scan or saved). */
        var address = pairing.address

        /** Two apps on one sensor: this run's sessions (null for a family read along, the G7). */
        var watch: TwoAppsWatch? = null

        /** Ends the current link for a probe ([TwoAppsWatch.ended] said so). */
        var onTrigger: () -> Unit = {}

        private fun session(status: LinkStatus) {
            val w = watch ?: return
            when (status) {
                LinkStatus.DiscoveringServices -> {
                    w.connected()
                }

                LinkStatus.WaitingForSensor -> {
                    if (w.ended(elapsed())) onTrigger()
                }

                is LinkStatus.WarmingUp, is LinkStatus.NoValue, LinkStatus.SensorEnded, is LinkStatus.ConfirmSensor,
                LinkStatus.WaitingForVendorApp, LinkStatus.NoSession, LinkStatus.EnterPin, is LinkStatus.Failed,
                -> {
                    w.explained()
                }

                else -> {
                    Unit
                }
            }
        }

        /** A scan found the sensor: the screens call it by its advertised name from now on (a family without an id). */
        fun found(name: String) {
            if (pairing.serial.isEmpty()) label = name
            info = info?.copy(serial = label)
            (_detail.value as? SensorStatus.Direct)?.let { publish(it.copy(label = label)) }
        }

        override fun onStatus(status: LinkStatus) {
            when (status) {
                LinkStatus.PermissionMissing -> {
                    publish(SensorStatus.BluetoothPermissionMissing)
                }

                LinkStatus.SensorEnded -> {
                    publish(SensorStatus.Ended)
                }

                else -> {
                    publish(
                        SensorStatus.Direct(pairing.profile, label, key, status, skippedNow?.takeIf { it.first == key }?.second ?: 0),
                    )
                }
            }
            if (status is LinkStatus.Reconnecting || status == LinkStatus.WaitingForSensor || status is LinkStatus.NoValue) interrupted()
            session(status)
            // kept until a new pairing (which scans again: the scan may have picked the wrong device)
            if (status is LinkStatus.Failed && pairing.profile.needsScan) scope.launch { pairings.markFailed(pairing, status.why) }
        }

        override fun onWrongDevice() {
            val wrong = address
            skippedNow = key to ((skippedNow?.takeIf { it.first == key }?.second ?: 0) + 1)
            scope.launch {
                if (wrong.isNotEmpty()) pairings.skipDevice(pairing, wrong)
                retry() // scan again, without it
            }
        }

        /** The person said the found sensor is theirs: its start is the pairing's, and the link starts over. */
        suspend fun adopt(startEpoch: Long) {
            pairings.setStart(pairing, startEpoch)
            retry()
        }

        override fun onStranger() {
            val stranger = address
            scope.launch {
                if (stranger.isNotEmpty()) pairings.skipStranger(pairing, stranger)
                retry() // scan once more, without it
            }
        }

        override fun onReading(reading: Reading) {
            watch?.reading()
            followClock()
            val last = lastLive?.takeIf { it.first == key }?.second
            if (last != null && !reading.t.isAfter(last)) return deliver(listOf(reading), live = false)
            lastLive = key to reading.t
            skippedNow = null
            deliver(listOf(reading), live = true)
        }

        override fun onHistory(readings: List<Reading>) = deliver(readings, live = false)

        override fun onSensorGlucose(current: SensorGlucose?, history: List<SensorGlucose>) {
            current?.let { lastLifeCount = pairing.serial to it.lifeCount }
            // LibreView takes only a Libre 3's readings (its record numbers come from the Libre serial)
            if (pairing.profile == SensorProfile.Libre3) _sensorGlucose.tryEmit(SensorGlucoseBatch(pairing.serial, current, history))
        }

        override fun onSensorEnded(serial: String) {
            followClock()
            val now = clock.now().epochSecond
            endedAt = now
            info = info?.let { if (it.endEpoch > now) it.copy(endEpoch = now) else it }
            refreshSensor()
        }

        override fun onEndedForGood(serial: String) {
            scope.launch { pairings.markEnded(pairing) }
        }

        override fun onSessionStart(startEpoch: Long) {
            if (info?.startEpoch != startEpoch) endedAt = null // another session: what the last one said is over
            info = pairing.infoFrom(startEpoch).copy(serial = label)
            refreshSensor()
            scope.launch { pairings.setStart(pairing, startEpoch) }
        }

        override fun onPairingState(state: ByteArray) {
            scope.launch { pairings.setAuthorization(pairing, state) }
        }

        override fun onOwnershipLost(serial: String) {
            onTrigger = {} // the driver closed the link for good: nothing to probe
            publish(SensorStatus.OwnedByAnotherApp(SensorStatus.OwnedByAnotherApp.Cause.Refused))
        }
    }

    // MARK: Juggluco

    private suspend fun runJuggluco() {
        readsNow(SensorProfile.Juggluco.id)
        publish(SensorStatus.Juggluco(JugglucoStatus.FetchingHistory))
        _status.value = SourceStatus.Connecting
        val source = juggluco()
        val sink =
            object : JugglucoSink {
                override fun onReadings(readings: List<Reading>, live: Boolean) {
                    scope.launch { deliver(readings, live) }
                }

                // what Juggluco names by sensor and life count, of the newest reading's sensor only (a history reaching
                // into the sensor before must not replace the current one); the LibreView upload decides which family goes.
                // Only what counts comes here: never the other sensor's while two are on (#374)
                override fun onSensorReadings(entries: List<JugglucoEntry>, live: Boolean) {
                    val serial = entries.maxByOrNull { it.reading.t }?.serial ?: return
                    val g =
                        entries
                            .filter { it.serial == serial }
                            .sortedBy { it.reading.t }
                            .map { SensorGlucose(it.lifeCount, it.reading.mgdl, it.reading.t.epochSecond, it.reading.sensorRate) }
                    _sensorGlucose.tryEmit(SensorGlucoseBatch(serial, g.lastOrNull()?.takeIf { live }, g, everyMinute = true))
                }

                override fun onStatus(status: JugglucoStatus) {
                    // the read-back of everything waits for Juggluco to answer, and stops with it
                    if (status == JugglucoStatus.Live) jugglucoHistory?.connected(true)
                    if (status is JugglucoStatus.Unreachable || status == JugglucoStatus.Refused) jugglucoHistory?.connected(false)
                    scope.launch {
                        publish(SensorStatus.Juggluco(status))
                        if (status is JugglucoStatus.Unreachable || status == JugglucoStatus.Refused) interrupted()
                    }
                }

                override fun onSensor(info: SensorInfo) {
                    scope.launch {
                        this@SourceManager.info = info
                        refreshSensor()
                    }
                }

                override fun onPair(pair: JugglucoPair?) {
                    scope.launch { _jugglucoPair.value = pair }
                }

                override fun onTurns(turns: JugglucoTurns) {
                    scope.launch {
                        // not kept (a full disk): the next start decides again
                        try {
                            rememberTurns(turns)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            log("juggluco: whose readings count wasn't saved: ${e.javaClass.simpleName}")
                        }
                    }
                }
            }
        // The blocking SSE read only ends when its call is cancelled: run it in its own job and cancel the call as soon
        // as this source is cancelled (a switch, a restart, stop), so the next source never waits for it.
        coroutineScope {
            val reader = launch(io) { source.run(sink) }
            useOtherNow = { serial ->
                launch(io) {
                    // the change by hand can be made again: Juggluco didn't answer, or wants its API secret
                    try {
                        source.use(serial, sink)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log("juggluco: the other sensor: ${e.javaClass.simpleName}")
                    }
                }
            }
            val back = jugglucoHistory?.let { h -> launch(io) { h.run(source) { r -> scope.launch { deliver(r, live = false) } } } }
            try {
                reader.join()
            } finally {
                useOtherNow = null
                source.cancelCall()
                reader.cancel()
                back?.cancel()
            }
        }
    }

    // MARK: state

    /** [sensor] is read from now on: another one's newest reading never counts for it (#343). */
    private fun readsNow(sensor: String) {
        if (newestOf == sensor) return
        newestOf = sensor
        newestReading = null
    }

    private fun resetState() {
        info = null
        pairedS = 0
        running = null
        _jugglucoPair.value = null
        latestReading = null
        endedAt = null
        _status.value = SourceStatus.NotStarted
    }

    /** [live] = the sensor's current value (marks the source live); otherwise history / backfill. */
    private fun deliver(readings: List<Reading>, live: Boolean) {
        if (readings.isEmpty()) return
        followClock()
        readingsOut.trySend(readings)
        val newest = readings.maxOf { it.t }
        if (latestReading == null || newest > latestReading) {
            latestReading = newest
            restartsInARow = 0
        }
        if (newestReading.let { it == null || newest > it }) newestReading = newest
        if (live) _status.value = SourceStatus.Live(newest)
        refreshSensor()
    }

    private fun interrupted() {
        val s = _status.value
        if (s is SourceStatus.Live) _status.value = SourceStatus.Interrupted(clock.now())
    }

    private fun publish(detail: SensorStatus) {
        _detail.value = detail
        refreshSensor()
    }

    private fun refreshSensor() {
        followClock()
        _sensor.value =
            when (val d = _detail.value) {
                SensorStatus.NoSensor, SensorStatus.NotRunning -> {
                    SensorState.None
                }

                SensorStatus.CoreMissing -> {
                    SensorState.CoreMissing
                }

                SensorStatus.Ended -> {
                    SensorState.Ended
                }

                is SensorStatus.Direct -> {
                    when (d.link) {
                        LinkStatus.WaitingForBluetooth -> SensorState.BluetoothOff
                        is LinkStatus.Failed -> SensorState.ActionNeeded(SensorAction.PairAgain)
                        else -> lifeState()
                    }
                }

                is SensorStatus.Juggluco -> {
                    lifeState()
                }

                else -> {
                    SensorState.ActionNeeded(d.action ?: SensorAction.ScanSensor)
                }
            }
    }

    private fun lifeState(): SensorState =
        info?.let {
            val state = SensorLife.state(it, (latestReading ?: newestReading)?.epochSecond, clock.now().epochSecond, endedAt)
            // up to its start, and up to its pairing when it was put on while the last one still sent, the stored readings are
            // the last one's
            if (state is SensorState.WarmingUp) state.copy(from = Instant.ofEpochSecond(maxOf(it.startEpoch, pairedS))) else state
        } ?: SensorState.Active(null)
}
