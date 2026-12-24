// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.data.libreview.LibreViewAccountState
import app.mauri.sukrara.core.data.libreview.email
import app.mauri.sukrara.core.model.MoveProgress
import app.mauri.sukrara.core.model.SensorConflict
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.endsAt
import app.mauri.sukrara.feature.settings.sensor.LibreViewSummary
import app.mauri.sukrara.feature.settings.sensor.LifeRows
import app.mauri.sukrara.feature.settings.sensor.OpenOnScan
import app.mauri.sukrara.feature.settings.sensor.SensorFamily
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsPort
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsState
import app.mauri.sukrara.feature.settings.sensor.SensorSummary
import app.mauri.sukrara.feature.settings.sensor.SourceChoice
import app.mauri.sukrara.feature.settings.sensor.SourceLink
import app.mauri.sukrara.feature.settings.sensor.TwoSensorsNow
import app.mauri.sukrara.feature.settings.sensor.WornSensor
import app.mauri.sukrara.feature.settings.sensor.knowing
import app.mauri.sukrara.sensor.SensorInfo
import app.mauri.sukrara.sensor.SensorModule
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.ble.NoValueReason
import app.mauri.sukrara.sensor.juggluco.JugglucoPair
import app.mauri.sukrara.sensor.juggluco.JugglucoStatus
import app.mauri.sukrara.sensor.pairing.PairingLoad
import app.mauri.sukrara.sensor.source.SensorStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/**
 * What Settings › Sensor reads and does on the sensor module (a seam: tests give a fake, `:app` gives
 * [SensorModulePort]).
 */
interface SensorSettingsSensors {
    val sensor: Flow<SensorState>
    val detail: Flow<SensorStatus>
    val sensorInfo: Flow<SensorInfo?>
    val account: Flow<LibreViewAccountState>
    val receiverId: Flow<Long?>

    /** *Open Sukrara when you scan a sensor*: whether the phone has NFC, the switch, and Android blocking the taps. */
    val tapAvailable: Boolean
    val tapOn: Flow<Boolean>

    fun tapBlocked(): Boolean

    fun setTap(on: Boolean)

    fun openTapAllow()

    /** Whether a pairing is saved (a damaged one counts: the source then says "scan the sensor again"). */
    suspend fun paired(): Boolean

    /** The saved sensor's family; null = none saved, or it can't be read. */
    suspend fun pairedProfile(): SensorProfile?

    suspend fun forgetPairing()

    /** The source starts over (a new driver and connection). */
    fun retry()

    /** Juggluco's API secret is saved (null until read: [refreshJugglucoSecret]). */
    val jugglucoSecretSet: Flow<Boolean?>

    suspend fun refreshJugglucoSecret()

    /** Saves Juggluco's API secret; blank removes it. */
    suspend fun saveJugglucoSecret(secret: String)

    /** Whose readings come from Juggluco, and the other sensor it reads now (#374). */
    val jugglucoPair: Flow<JugglucoPair?>

    fun useOther(serial: String)
}

/** [SensorSettingsSensors] on the real [SensorModule]. */
class SensorModulePort(private val m: SensorModule) : SensorSettingsSensors {
    override val sensor: Flow<SensorState> = m.source.sensor
    override val detail: Flow<SensorStatus> = m.source.detail
    override val sensorInfo: Flow<SensorInfo?> = m.source.sensorInfo
    override val account: Flow<LibreViewAccountState> = m.libreView.account
    override val receiverId: Flow<Long?> = m.libreView.receiverId
    override val tapAvailable: Boolean get() = m.tapLaunch.available
    override val tapOn: Flow<Boolean> = m.tapLaunch.on

    override fun tapBlocked() = m.tapLaunch.blocked()

    override fun setTap(on: Boolean) = m.tapLaunch.set(on)

    override fun openTapAllow() {
        m.tapLaunch.openAllow()
    }

    override suspend fun paired() = m.pairings.load() != PairingLoad.None

    override suspend fun pairedProfile() = (m.pairings.load() as? PairingLoad.Ok)?.pairing?.profile

    override suspend fun forgetPairing() = m.pairings.forget()

    override fun retry() = m.source.retry()

    override val jugglucoSecretSet: Flow<Boolean?> = m.jugglucoSecret.isSet

    override suspend fun refreshJugglucoSecret() = m.jugglucoSecret.refresh()

    override suspend fun saveJugglucoSecret(secret: String) = m.jugglucoSecret.save(secret)

    override val jugglucoPair: Flow<JugglucoPair?> = m.source.jugglucoPair

    override fun useOther(serial: String) = m.source.useOther(serial)
}

/**
 * Settings › Sensor (and the Juggluco rows of Settings › Source) over the sensor module and the source (`source.kind`):
 * the settings feature can't see the sensor feature, so the app joins them here.
 *
 * A source change (or *Forget this sensor*) makes the monitoring service pick its source again ([sourceChanged]):
 * with a pairing (or Juggluco) monitoring starts and the page shows it connecting; with nothing to read the service
 * stops and monitoring is reset like after *Forget this sensor* (no "no data" alarm for a source that has nothing to
 * read; home shows *No sensor yet* with *Pair sensor*). While monitoring is stopped ([service]) with something set up,
 * the page says *Monitoring stopped* with *Resume*, never "no sensor".
 */
class SensorSettingsBridge(
    private val sensors: SensorSettingsSensors,
    /** The source the phone runs on (`AppGraph.spec`). */
    private val spec: Flow<SourceSpec?>,
    /** Stores another source for the same person (Settings › Sensor's *Use Juggluco*). */
    private val setKind: suspend (SourceKind) -> Unit,
    /** The app's scope: a source change finishes even if the page is left right after confirming. */
    private val scope: CoroutineScope,
    /** The monitoring service's state (the hub's). */
    private val service: Flow<ServiceState>,
    private val startMonitoring: suspend () -> Unit,
    /** Disarms the no-data alarm ("monitoring since" goes; alerts showing now stay as they are). */
    private val resetMonitoring: suspend () -> Unit,
    /** The reading source may have changed: the monitoring service picks it again (nothing to read stops it). */
    private val sourceChanged: () -> Unit,
    /** THE sensor state (the hub's): an online source's sensor, which the sensor module doesn't read. */
    private val hubSensor: Flow<SensorState> = flowOf(SensorState.None),
    /** The sensor's life where the source doesn't say all of it (docs/44 decision 10); null = it says it. */
    private val life: Flow<LifeRows?> = flowOf(null),
    /** Stores THE source's wear length (minutes). */
    private val saveWear: suspend (Int) -> Unit = {},
    /** Stores your sensor's start set by hand (null = none). */
    private val saveStart: suspend (Instant?) -> Unit = {},
    /** Which sensor the person said they wear through THE source ([SensorCatalog] id, null = not said), and stores it. */
    private val picked: Flow<String?> = flowOf(null),
    private val saveSensor: suspend (String?) -> Unit = {},
    /** LibreLinkUp says its sensor is a Libre 3 / 3 Plus. */
    private val lluLibre3: Flow<Boolean> = flowOf(false),
    /** Two apps on one sensor, the way back to the Libre app and whether a Libre 3 is read here (its *Move* row). */
    private val moveExtras: Flow<Triple<SensorConflict?, MoveProgress?, Boolean>> = flowOf(Triple(null, null, false)),
) : SensorSettingsPort {
    /** Bumped when the page comes back (Android's app page may have allowed or blocked tag intents meanwhile). */
    private val recheck = MutableStateFlow(0)

    /** Whether a pairing is saved: read (Keystore) only when the source's status changes kind (it restarts on every pairing change). */
    private val paired: Flow<Paired> =
        sensors.detail
            .map { it::class }
            .distinctUntilChanged()
            .map { Paired(sensors.paired(), sensors.pairedProfile()) }

    private data class Paired(
        val any: Boolean,
        val profile: SensorProfile?,
    )

    override val state: Flow<SensorSettingsState> =
        combine(
            combine(spec.map { it?.kind == SourceKind.PhoneApp }, sensors.sensor, sensors.detail, ::Triple),
            combine(sensors.sensorInfo, sensors.tapOn, recheck, paired) { info, tapOn, _, paired ->
                Triple(info, OpenOnScan(tapOn, tapOn && sensors.tapBlocked()).takeIf { sensors.tapAvailable }, paired)
            },
            combine(sensors.account, sensors.receiverId, sensors.jugglucoSecretSet.onStart { sensors.refreshJugglucoSecret() }, ::Triple),
            combine(service, spec, hubSensor, life, ::Quad),
        ) { (juggluco, sensor, detail), (info, openOnScan, paired), (account, receiverId, secretSet), (service, running, hub, life) ->
            SensorSettingsState(
                source = if (juggluco) SourceChoice.Juggluco else SourceChoice.Libre3Direct,
                // an online source's sensor is the hub's: the sensor module reads nothing then
                state = if (running?.online == true) hub.knowing(life, Instant.now()) else sensor.asShown(hub),
                sensor = info?.let { SensorSummary(it.serial, Instant.ofEpochSecond(it.startEpoch), Instant.ofEpochSecond(it.endEpoch)) },
                account = account.email?.let { LibreViewSummary(it, receiverId, account is LibreViewAccountState.SignInAgain) },
                link = linkOf(detail),
                family = (detail as? SensorStatus.Direct)?.let { SensorFamily(it.profile.label, !it.profile.verified, it.skipped) },
                paired = paired.any,
                openOnScan = openOnScan,
                stopped = stopped(detail, service, somethingToRead = paired.any || juggluco),
                jugglucoSecret = secretSet,
                spec = running,
                life = life,
                worn = worn((detail as? SensorStatus.Direct)?.profile ?: paired.profile),
            )
        }.combine(combine(picked, lluLibre3, ::Pair)) { s, (id, libre3) ->
            if (s.spec?.readsSensor == false) s.copy(worn = wornElsewhere(s.spec, id, libre3)) else s
        }.combine(moveExtras) { s, (conflict, move, libre3) -> s.copy(conflict = conflict, moveBack = move, libre3 = libre3) }
            .combine(sensors.jugglucoPair) { s, pair ->
                s.copy(two = pair?.other?.takeIf { s.source == SourceChoice.Juggluco }?.let { TwoSensorsNow(pair.counts, it) })
            }

    /**
     * A sensor read here whose end is known, as the hub says it: the hub moves it past its end and to its end by itself
     * (#343), while its source says something only when it hears from the sensor.
     */
    private fun SensorState.asShown(hub: SensorState): SensorState =
        if (endsAt != null && (hub.endsAt != null || hub == SensorState.Ended)) hub else this

    private fun worn(profile: SensorProfile?) = profile?.let { WornSensor.read(it.id, it.label) } ?: WornSensor()

    /** Which sensor a source other than this phone's own reading brings: what it says, else what the person said. */
    private fun wornElsewhere(
        spec: SourceSpec?,
        picked: String?,
        libre3: Boolean,
    ): WornSensor =
        if (spec?.kind == SourceKind.LibreLinkUp && libre3) {
            worn(SensorProfile.Libre3)
        } else {
            WornSensor.picked(picked, canChoose = spec?.kind?.wear != null)
        }

    /** Whether readings really arrive: [SensorState] calls a connecting link or a silent Juggluco Active. */
    private fun linkOf(detail: SensorStatus): SourceLink =
        when (detail) {
            is SensorStatus.Juggluco -> {
                when (detail.status) {
                    JugglucoStatus.Live -> SourceLink.Receiving
                    JugglucoStatus.FetchingHistory -> SourceLink.Connecting
                    is JugglucoStatus.Unreachable -> SourceLink.JugglucoUnreachable
                    JugglucoStatus.Refused -> SourceLink.JugglucoRefused
                }
            }

            is SensorStatus.Direct -> {
                when (val link = detail.link) {
                    LinkStatus.Live, is LinkStatus.WarmingUp, LinkStatus.SensorEnded, LinkStatus.WaitingForBluetooth,
                    LinkStatus.PermissionMissing,
                    -> {
                        SourceLink.Receiving
                    }

                    LinkStatus.Scanning, LinkStatus.SensorNotFound -> {
                        SourceLink.Searching
                    }

                    is LinkStatus.NoValue -> {
                        when (link.why) {
                            NoValueReason.Calibration -> SourceLink.NoValueCalibration
                            NoValueReason.Temporary -> SourceLink.NoValueTemporary
                            NoValueReason.SensorError -> SourceLink.NoValueSensorError
                            NoValueReason.Missing -> SourceLink.NoValueMissing
                        }
                    }

                    else -> {
                        SourceLink.Connecting
                    }
                }
            }

            else -> {
                SourceLink.Receiving
            }
        }

    override fun setSource(source: SourceChoice) {
        val juggluco = source == SourceChoice.Juggluco
        // a Libre tap would open the new-sensor flow of a source that isn't read: the row is hidden then, so off
        if (juggluco) sensors.setTap(false)
        scope.launch {
            setKind(if (juggluco) SourceKind.PhoneApp else SourceKind.Sensor)
            sourceChanged()
            // Juggluco is a source to monitor even with no sensor paired here; the sensor read directly needs a pairing
            if (juggluco || sensors.paired()) {
                startMonitoring()
            } else {
                // nothing to read: the service stops (above), and no "no data" alarm for it (home: *No sensor yet*)
                resetMonitoring()
            }
        }
    }

    companion object {
        private const val STOP_WAIT_MS = 5_000L

        /**
         * Monitoring isn't running while something is set up to read: Android stopped the service, or the source
         * isn't running ([SensorStatus.NotRunning]). Then the sensor's own state says nothing (never "no sensor").
         */
        fun stopped(
            detail: SensorStatus,
            service: ServiceState,
            somethingToRead: Boolean,
        ): Boolean = somethingToRead && (service is ServiceState.Stopped || detail == SensorStatus.NotRunning)
    }

    override fun setOpenOnScan(on: Boolean) = sensors.setTap(on)

    override fun setWear(minutes: Int) {
        scope.launch { saveWear(minutes) }
    }

    override fun setSensor(id: String?) {
        scope.launch { saveSensor(id) }
    }

    override fun setStart(start: Instant?) {
        scope.launch { saveStart(start) }
    }

    override fun useOther(serial: String) = sensors.useOther(serial)

    override fun recheck() {
        recheck.update { it + 1 }
    }

    override fun allowTaps() = sensors.openTapAllow()

    override fun resume() {
        scope.launch { startMonitoring() }
    }

    override fun setJugglucoSecret(secret: String) {
        scope.launch {
            sensors.saveJugglucoSecret(secret)
            // reconnect now with it (a refused source would otherwise wait out its backoff)
            if (spec.first()?.kind == SourceKind.PhoneApp) sensors.retry()
        }
    }

    override fun forget() {
        scope.launch {
            sensors.forgetPairing()
            sensors.retry()
            // removed on purpose: no "no data" alarm for a sensor that isn't read any more. Once the source has
            // stopped (no reading can arrive after the reset and arm it again)
            withTimeoutOrNull(STOP_WAIT_MS) { sensors.detail.first { it == SensorStatus.NoSensor || it == SensorStatus.NotRunning } }
            resetMonitoring()
            // nothing left to read: the service stops
            sourceChanged()
        }
    }
}

/** Four values at once (Kotlin has no Quadruple). */
private data class Quad<A, B, C, D>(
    val a: A,
    val b: B,
    val c: C,
    val d: D,
)
