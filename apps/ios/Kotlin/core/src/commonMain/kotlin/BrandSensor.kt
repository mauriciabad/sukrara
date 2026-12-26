// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.sensor.brand

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.sensor.SensorInfo
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.SensorSetup
import app.mauri.sukrara.sensor.ble.BleLink
import app.mauri.sukrara.sensor.ble.FailReason
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.ble.NoValueReason
import app.mauri.sukrara.sensor.ble.SensorEvents
import app.mauri.sukrara.sensor.dexcom.Dexcom
import app.mauri.sukrara.sensor.dexcom.G7Driver
import app.mauri.sukrara.sensor.pairing.Pairing
import app.mauri.sukrara.sensor.pairing.PairingLoad
import app.mauri.sukrara.sensor.pairing.PairingStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.UUID

/** Core Bluetooth for one sensor of another brand, in Swift. What it hears comes to [BrandSensor], in order. */
interface BrandRadio {
    /**
     * Tells of every device that advertises one of [services], or is connected to this iPhone with one of them, until [stopSearch].
     * [held]: of the connected ones above all, for only another app's link says that a sensor is this person's.
     */
    fun search(services: List<String>, held: Boolean)

    fun stopSearch()

    /**
     * Connects to the one iOS knows as [id] whenever it is near, however long that takes, but not before [after] seconds; then its
     * characteristics of [services] are told. false: iOS doesn't know it any more.
     */
    fun connect(id: String, services: List<String>, after: Int): Boolean

    /** Ends the connection, or the wish for one; nothing more is told of it. */
    fun drop()

    fun listen(characteristic: String)

    fun write(characteristic: String, value: ByteArray, answered: Boolean)

    fun read(characteristic: String)
}

enum class BrandRadioState { Unknown, On, Off, Refused }

/** This iPhone's clock (ms since 1970), and one that runs on through its sleep and never jumps. */
interface BrandClock {
    fun ms(): Long

    fun elapsed(): Long
}

enum class BrandState {
    /** No sensor of another brand. */
    None,

    /** What was kept of it can't be read; [Locked] = not before the iPhone is unlocked. */
    Unreadable,
    Locked,
    Unknown,
    BluetoothOff,
    BluetoothRefused,
    Searching,

    /** Still searching, and it should have shown up by now. */
    NotFound,

    /** Found, and connected or waiting for its next call. */
    Waiting,

    /** iOS asks for the PIN, or will. */
    EnterPin,

    /** Connected, and the maker's app has no session with it. */
    WaitingForApp,

    /** It runs, and nobody has started its session. */
    NoSession,

    /** It started at [BrandStatus.start], long before it was chosen here: is it the one the person wears? */
    IsItYours,
    WarmingUp,
    Calibration,
    Temporary,
    SensorError,
    NoNumber,
    Live,
    Ended,
    WrongId,
    Refused,
    WrongPin,
}

class BrandStatus(val state: BrandState, val start: Long = 0)

/** [mgdl]: 39 = lower than it measures, 401 = higher (as everywhere). [rate]: its own, mg/dL a minute. */
class BrandReading(val at: Long, val mgdl: Int, val rate: Double?)

/** [name]: what the person sees of it. Times in epoch seconds, 0 = not known yet; [ended]: when it said so. */
class BrandFacts(
    val profile: String,
    val name: String,
    val start: Long,
    val end: Long,
    val warmupEnd: Long,
    val ended: Long,
    val pairedAt: Long,
)

/** What comes of it, on the thread of [BrandSensor]. */
interface BrandNews {
    fun status(status: BrandStatus)

    fun readings(readings: List<BrandReading>)

    /** null = there is none any more. */
    fun sensor(facts: BrandFacts?)

    fun log(line: String)
}

/**
 * One sensor of another brand on an iPhone: Android's own drivers ([BrandDriver]) and its saved pairing ([PairingStore]) over Core
 * Bluetooth. What `SourceManager`, `SensorScanner` and `GattLink` do around them on Android is here as iOS wants it: a connect is
 * always pending, for only that wakes a sleeping app, and the device's address is iOS's own id of it.
 *
 * A Dexcom G7 is only taken when **another app of this iPhone is connected to it**: iOS shows no bonds, and this is what stands in
 * for them (`Advert.bonded`), so a stranger's sensor is never connected to. Everything runs in [scope], one after the other.
 */
class BrandSensor(
    secrets: SecureStore,
    private val radio: BrandRadio,
    private val clock: BrandClock,
    private val news: BrandNews,
    private val scope: CoroutineScope,
) {
    private val pairings = PairingStore(secrets)
    private val todo = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var bluetooth = BrandRadioState.Unknown
    private var run: Run? = null
    private var isWanted = false

    /** What is kept of the sensor couldn't be read this time ([BrandState.Locked]). */
    private var isLocked = false

    init {
        scope.launch {
            for (what in todo) {
                try {
                    what()
                } catch (e: Throwable) {
                    currentCoroutineContext().ensureActive()
                    Survived.report("sensor", e)
                    news.log("sensor: survived ${e::class.simpleName}")
                }
            }
        }
    }

    private fun next(what: suspend () -> Unit) {
        todo.trySend(what)
    }

    // MARK: what Swift asks

    /** Reads the saved sensor, if there is one, until [stop]. */
    fun start() =
        next {
            isWanted = true
            begin()
        }

    fun stop() =
        next {
            isWanted = false
            end()
        }

    /** A new one: [profile] (`SensorProfile.id`), and [id] for a family that has one. [done]: whether it is kept. */
    fun pair(profile: String, id: String, done: (Boolean) -> Unit) =
        next {
            val family = SensorProfile.pairable.firstOrNull { it.id == profile && it.needsScan }
            val setup = family?.setup
            val typed = if (setup is SensorSetup.TypedId) setup.normalize(id) else ""
            if (family == null || !canRead(family) || (setup is SensorSetup.TypedId && !setup.valid(typed))) return@next done(false)
            end()
            val isKept =
                try {
                    pairings.saveScanned(Pairing.scanned(family, typed, clock.ms()))
                    true
                } catch (e: IllegalStateException) {
                    news.log("sensor: not kept: ${e.message}")
                    false
                }
            done(isKept)
            if (isWanted) begin()
        }

    fun forget(done: () -> Unit) =
        next {
            end()
            pairings.forget()
            news.sensor(null)
            news.status(BrandStatus(BrandState.None))
            done()
        }

    /** The person said that the found one ([BrandState.IsItYours]) is theirs, or that it isn't. */
    fun isYours(start: Long, yes: Boolean) =
        next {
            val run = run ?: return@next
            if (yes) pairings.setStart(run.pairing, start) else pairings.skipDevice(run.pairing, run.address)
            begin()
        }

    /** Sukrara came to the front or was woken: what was locked is read again, a link that says nothing for long is made anew. */
    fun look() =
        next {
            if (isLocked && isWanted) return@next begin()
            val run = run ?: return@next
            if (run.isConnected && clock.elapsed() - run.heardAt > SILENT_MS) {
                news.log("sensor: connected and silent, connecting anew")
                run.again()
            }
        }

    // MARK: what the radio hears

    fun radio(state: BrandRadioState) =
        next {
            if (state == bluetooth) return@next
            bluetooth = state
            if (isWanted) begin()
        }

    /** [held]: another app of this iPhone is connected to it. [record]: what it advertises */
    fun seen(id: String, name: String?, services: List<String>, held: Boolean) = next { run?.seen(id, name, services, held) }

    fun connected(characteristics: List<String>) = next { run?.connected(characteristics) }

    fun received(characteristic: String, value: ByteArray, wasRead: Boolean) = next { run?.received(uuid(characteristic), value, wasRead) }

    /** What was asked of it failed. [notLetIn]: for want of a bond, or because the PIN was wrong or never typed. */
    fun failed(characteristic: String, why: String, notLetIn: Boolean) = next { run?.failed("$characteristic: $why", notLetIn) }

    fun lost(why: String) = next { run?.lost(why) }

    // MARK: one run of a saved sensor

    private fun end() {
        run?.leave()
        run = null
    }

    private suspend fun begin() {
        end()
        isLocked = false
        val pairing =
            when (val load = pairings.load()) {
                PairingLoad.None -> return news.status(BrandStatus(BrandState.None))
                is PairingLoad.Corrupt -> {
                    news.log("sensor: ${load.reason}")
                    isLocked = load.transient
                    return news.status(BrandStatus(if (load.transient) BrandState.Locked else BrandState.Unreadable))
                }
                is PairingLoad.Ok -> load.pairing
            }
        tell(pairing, pairing.info)
        when {
            pairing.ended -> return news.status(BrandStatus(BrandState.Ended, pairing.info?.endEpoch ?: 0))
            // kept: no PIN question out of nowhere after a restart
            pairing.failed != null -> return news.status(BrandStatus(failure(pairing.failed!!)))
        }
        when (bluetooth) {
            BrandRadioState.Unknown -> return news.status(BrandStatus(BrandState.Unknown))
            BrandRadioState.Off -> return news.status(BrandStatus(BrandState.BluetoothOff))
            BrandRadioState.Refused -> return news.status(BrandStatus(BrandState.BluetoothRefused))
            BrandRadioState.On -> Unit
        }
        run = Run(pairing).also { it.begin() }
    }

    private fun tell(pairing: Pairing, info: SensorInfo?, ended: Long = 0) =
        news.sensor(
            BrandFacts(
                pairing.profile.id,
                pairing.label,
                info?.startEpoch ?: 0,
                info?.endEpoch ?: 0,
                info?.warmupEndEpoch ?: 0,
                if (pairing.ended && ended == 0L) info?.endEpoch ?: 0 else ended,
                pairing.pairedAt / 1000,
            ),
        )

    private inner class Run(var pairing: Pairing) : SensorEvents, BleLink {
        var address = pairing.address
        private val driver = driverFor(pairing, this)
        private val jobs = HashMap<Runnable, Job>()
        private var waits: Job? = null
        private var info = pairing.info
        private var state = BrandState.Unknown

        /** Given up by the driver, or over. */
        private var isClosed = false
        var isConnected = false
            private set
        var heardAt = clock.elapsed()
            private set

        /** Links in a row in which it said nothing. */
        private var silent = 0
        private var hasSpoken = false
        private var asksPin = false

        fun begin() {
            if (address.isEmpty()) search() else connect(0)
        }

        fun leave() {
            isClosed = true
            waits?.cancel()
            jobs.values.forEach { it.cancel() }
            radio.stopSearch()
            radio.drop()
            driver.onClosed()
        }

        // finding it

        private fun search() {
            say(BrandState.Searching)
            radio.search(driver.scan.mapNotNull { it.service?.toString() } + services(), held = isReadAlong)
            // after a stranger's one more look; nobody else nearby: the pairing fails
            val once = pairing.strangers.isNotEmpty()
            waits =
                scope.launch {
                    delay(if (once) WINDOW_MS else NOT_FOUND_MS)
                    next {
                        if (isClosed || address.isNotEmpty()) return@next
                        if (once) onStatus(LinkStatus.Failed(driver.strangerFailure)) else say(BrandState.NotFound)
                    }
                }
        }

        suspend fun seen(id: String, name: String?, services: List<String>, held: Boolean) {
            if (isClosed || address.isNotEmpty()) return
            val advert = Advert(id, name, services.map(::uuid), bonded = held)
            if (!driver.accepts(advert)) return
            news.log("sensor: found" + if (held) ", connected to this iPhone" else "")
            waits?.cancel()
            radio.stopSearch()
            address = id
            pairings.setFound(pairing, id, name.orEmpty())
            pairing = pairing.copy(address = id.uppercase(), deviceName = name.orEmpty())
            tell(pairing, info)
            connect(0)
        }

        // the link

        private fun connect(after: Int) {
            isConnected = false
            // what it said last holds until it says something else: most of them hang up after each value
            if (state in LOOKING) say(BrandState.Waiting)
            if (radio.connect(address, services(), after)) return
            news.log("sensor: iOS doesn't know it any more, looking for it")
            address = ""
            search()
        }

        /** Lets go of the link and asks for the next one, later the more often it said nothing. */
        fun again() {
            if (isClosed) return
            radio.drop()
            ended()
        }

        private fun ended() {
            val wasConnected = isConnected
            isConnected = false
            jobs.values.forEach { it.cancel() }
            jobs.clear()
            if (wasConnected) driver.onDisconnected()
            if (isClosed) return
            silent = if (hasSpoken) 0 else silent + 1
            hasSpoken = false
            connect(if (silent > MISSES_TO_SLOW) SLOW_S else REST_S)
        }

        fun connected(characteristics: List<String>) {
            if (isClosed) return
            isConnected = true
            heardAt = clock.elapsed()
            driver.onConnected(this, characteristics.map(::uuid).toSet(), 0)
        }

        fun received(characteristic: UUID, value: ByteArray, wasRead: Boolean) {
            if (isClosed || !isConnected) return
            heardAt = clock.elapsed()
            if (asksPin) {
                // it answers what it answers nobody without its PIN
                asksPin = false
                driver.onBondChanged(true)
                return
            }
            if (wasRead) driver.onRead(characteristic, value) else driver.onNotification(characteristic, value)
        }

        fun failed(why: String, notLetIn: Boolean) {
            if (isClosed || !isConnected) return
            news.log("sensor: $why")
            if (asksPin || (notLetIn && pairing.profile.setup is SensorSetup.BlePasskey)) {
                asksPin = false
                if (notLetIn) driver.onBondChanged(false) else driver.onLinkFailed(why)
            } else {
                driver.onLinkFailed(why)
            }
        }

        fun lost(why: String) {
            if (isClosed) return
            // the sensor hangs up after each value: only a link in which that app was missed is worth a word
            if (isWaitingForApp) say(BrandState.WaitingForApp)
            news.log("sensor: the link ended: $why")
            asksPin = false
            ended()
        }

        // BleLink: iOS keeps the order of what is asked

        override val isBonded: Boolean get() = pairing.profile.setup !is SensorSetup.BlePasskey || pairing.startEpoch > 0

        override fun subscribe(characteristic: UUID) = radio.listen(characteristic.toString())

        override fun indicate(characteristic: UUID) = radio.listen(characteristic.toString())

        override fun write(characteristic: UUID, value: ByteArray) = radio.write(characteristic.toString(), value, true)

        override fun writeNoResponse(characteristic: UUID, value: ByteArray) = radio.write(characteristic.toString(), value, false)

        override fun read(characteristic: UUID) = radio.read(characteristic.toString())

        /** No app can start or see iOS's PIN question: it comes when something is read that the sensor tells nobody without it. */
        override fun bond() {
            asksPin = true
            protectedValue()?.let { radio.read(it.toString()) }
        }

        override fun disconnect() = next { again() }

        override fun close() {
            isClosed = true
            jobs.values.forEach { it.cancel() }
            radio.drop()
        }

        override fun schedule(delayMs: Long, action: Runnable) {
            jobs[action]?.cancel()
            jobs[action] =
                scope.launch {
                    delay(delayMs)
                    next { if (!isClosed && isConnected) action.run() }
                }
        }

        override fun cancel(action: Runnable) {
            jobs.remove(action)?.cancel()
        }

        // SensorEvents

        /** The G7 driver watches for the maker's app: normal for a moment at each call. */
        private var isWaitingForApp = false

        private fun say(now: BrandState, start: Long = 0) {
            state = now
            news.status(BrandStatus(now, start))
        }

        override fun onStatus(status: LinkStatus) {
            isWaitingForApp = status == LinkStatus.WaitingForVendorApp
            when (status) {
                LinkStatus.Live -> say(BrandState.Live)
                LinkStatus.EnterPin -> say(BrandState.EnterPin)
                LinkStatus.NoSession -> say(BrandState.NoSession)
                is LinkStatus.ConfirmSensor -> say(BrandState.IsItYours, status.startEpoch)
                is LinkStatus.WarmingUp -> say(BrandState.WarmingUp)
                is LinkStatus.NoValue ->
                    say(
                        when (status.why) {
                            NoValueReason.Calibration -> BrandState.Calibration
                            NoValueReason.Temporary -> BrandState.Temporary
                            NoValueReason.SensorError -> BrandState.SensorError
                            NoValueReason.Missing -> BrandState.NoNumber
                        },
                    )
                LinkStatus.SensorEnded -> say(BrandState.Ended, info?.endEpoch ?: 0)
                is LinkStatus.Failed -> {
                    say(failure(status.why))
                    next { pairings.markFailed(pairing, status.why) }
                }
                is LinkStatus.Reconnecting -> news.log("sensor: ${status.why}")
                // on the way to a value at each call: no news
                LinkStatus.WaitingForBluetooth, LinkStatus.PermissionMissing, LinkStatus.Scanning, LinkStatus.SensorNotFound,
                LinkStatus.Connecting, LinkStatus.DiscoveringServices, LinkStatus.WaitingForSensor, LinkStatus.Pairing,
                LinkStatus.Authorizing, LinkStatus.Authorized, LinkStatus.WaitingForVendorApp,
                -> Unit
            }
            if (status !is LinkStatus.WaitingForVendorApp && status !is LinkStatus.EnterPin) hasSpoken = true
        }

        override fun onReading(reading: Reading) = news.readings(listOf(told(reading)))

        override fun onHistory(readings: List<Reading>) = news.readings(readings.map(::told))

        private fun told(r: Reading) = BrandReading(r.t.epochSecond, r.mgdl, r.sensorRate)

        override fun onSessionStart(startEpoch: Long) {
            info = pairing.infoFrom(startEpoch)
            pairing = pairing.copy(startEpoch = startEpoch)
            tell(pairing, info)
            next { pairings.setStart(pairing, startEpoch) }
        }

        override fun onSensorEnded(serial: String) {
            val now = clock.ms() / 1000
            info = info?.let { if (it.endEpoch > now) it.copy(endEpoch = now) else it }
            tell(pairing, info, ended = now)
        }

        override fun onEndedForGood(serial: String) = next { pairings.markEnded(pairing) }

        override fun onWrongDevice() =
            next {
                pairings.skipDevice(pairing, address)
                begin(this)
            }

        override fun onStranger() =
            next {
                pairings.skipStranger(pairing, address)
                begin(this)
            }

        // what is this family's

        /** Sukrara only listens beside the maker's app, whose link says whose sensor it is. */
        private val isReadAlong get() = pairing.profile.setup == SensorSetup.VendorApp

        private fun services(): List<String> =
            when (pairing.profile) {
                SensorProfile.DexcomG7, SensorProfile.DexcomG7Long -> listOf(Dexcom.SERVICE.toString())
                else -> driver.scan.mapNotNull { it.service?.toString() }
            }

        private fun protectedValue(): UUID? = null
    }

    /** Anew, unless something else was started meanwhile. */
    private suspend fun begin(from: Run) {
        if (run === from && isWanted) begin()
    }

    private fun driverFor(pairing: Pairing, events: SensorEvents): BrandDriver =
        when (pairing.profile) {
            SensorProfile.DexcomG7, SensorProfile.DexcomG7Long ->
                G7Driver(pairing, events, clock::ms, clock::elapsed, news::log, glucoseAtOnce = true)
            else -> error("no driver for ${pairing.profile.id}")
        }

    companion object {
        /** The families an iPhone reads, by `SensorProfile.id`. */
        val profiles: List<String> get() = SensorProfile.pairable.filter(::canRead).map { it.id }

        private fun canRead(profile: SensorProfile) = profile == SensorProfile.DexcomG7 || profile == SensorProfile.DexcomG7Long

        /** Android's five windows of 30 s and the pauses between them (`SensorScanner`). */
        const val NOT_FOUND_MS = 5 * 90_000L

        /** One window, after a stranger's sensor. */
        const val WINDOW_MS = 30_000L

        /** Between two links (s): a sensor that just hung up still answers for a moment, with nothing new (G7SensorKit waits as long). */
        const val REST_S = 2
        const val SLOW_S = 30
        const val MISSES_TO_SLOW = 5

        /** A link that says nothing for so long is stuck. */
        const val SILENT_MS = 15 * 60_000L

        private fun failure(why: FailReason) =
            when (why) {
                FailReason.WrongId -> BrandState.WrongId
                FailReason.Refused -> BrandState.Refused
                FailReason.BondFailed -> BrandState.WrongPin
            }

        private val LOOKING = setOf(BrandState.Unknown, BrandState.Searching, BrandState.NotFound)

        /** iOS shortens the ones of the standard to four digits. */
        internal fun uuid(s: String): UUID = UUID.fromString(if (s.length == 4) "0000$s-0000-1000-8000-00805f9b34fb" else s)
    }
}
