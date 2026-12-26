// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.libreview.LibreViewLogin
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.sensor.ble.AndroidGatt
import app.mauri.sukrara.sensor.ble.AndroidLinkProbe
import app.mauri.sukrara.sensor.ble.AndroidScanner
import app.mauri.sukrara.sensor.ble.activeReaderApp
import app.mauri.sukrara.sensor.juggluco.JugglucoHistory
import app.mauri.sukrara.sensor.juggluco.JugglucoSecret
import app.mauri.sukrara.sensor.juggluco.JugglucoSource
import app.mauri.sukrara.sensor.juggluco.JugglucoTurns
import app.mauri.sukrara.sensor.libre3.Libre3Crypto
import app.mauri.sukrara.sensor.libreview.LibreViewAccount
import app.mauri.sukrara.sensor.pairing.NfcPairing
import app.mauri.sukrara.sensor.pairing.PairingStore
import app.mauri.sukrara.sensor.pairing.ReceiverIdState
import app.mauri.sukrara.sensor.source.SensorSourceKind
import app.mauri.sukrara.sensor.source.SourceManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import okhttp3.OkHttpClient

/**
 * The sensor's object graph (DI: AppGraph composes this; nothing here edits it). [sourceKind] is the `source.kind`
 * setting; [receiverIds] is a typed DataStore (`receiver-ids.json`); [secure] holds the pairing (`sensor`).
 * The wearer role starts [source] (`SourceManager.start`); the hub reads it as its one [app.mauri.sukrara.core.model.ReadingSource].
 */
class SensorModule(
    context: Context,
    secure: SecureStore,
    receiverIds: StateStore<ReceiverIdState>,
    /** THE LibreView account (one per app; the LibreView upload and Import history use it too). */
    libreViewLogin: LibreViewLogin,
    sourceKind: Flow<SensorSourceKind>,
    http: OkHttpClient,
    clock: Clock,
    dispatchers: DispatcherProvider,
    /** The sensor's start where it is known before a takeover (LibreLinkUp's, epoch s), null = nowhere. */
    knownStart: suspend () -> Long? = { null },
    /** A debug build's fake LibreLinkUp for the LibreView sign-in (scheme to host:port), null = Abbott's (release). */
    libreViewServer: Pair<String, String>? = null,
    /** How long a sensor read through Juggluco lasts (the person's `source.jugglucoWear`, minutes; 0 = the default). */
    jugglucoWearMin: () -> Int = { 0 },
    /** The read-back of Juggluco's history's memory (typed state file `juggluco-history`, [JugglucoHistory]). */
    jugglucoHistory: StateStore<FillMemory>,
    /** Whose readings counted when Juggluco read two sensors at once (typed state file `juggluco-sensors`, #374). */
    jugglucoSensors: StateStore<JugglucoTurns>,
    /** THE wake-ups: a sensor gone quiet in the phone's sleep is reconnected. */
    wakes: Wakes,
    /**
     * A scan paired a sensor: *No data* counts from now ([app.mauri.sukrara.core.model.GlucoseState.startedAnew]). Before the source
     * starts over with it: a sensor that already runs would else have it ring for the silence before the scan.
     */
    val scanned: suspend () -> Unit = {},
    /** The diagnostic log: the link's events and states, never a value or the sensor's id. */
    private val diag: (String) -> Unit = {},
) {
    companion object {
        private const val TAG = "Sukrara.sensor"
    }

    private val app = context.applicationContext
    private val log: (String) -> Unit = {
        Log.i(TAG, it)
        diag(it)
    }

    val pairings = PairingStore(secure)

    /** Juggluco's web-server API secret (optional; the Keystore). */
    val jugglucoSecret = JugglucoSecret(secure)

    private val probe = AndroidLinkProbe(app)

    /** Whether this build can read a Libre 3 directly (release builds always can; verifyNativeCore). */
    val hasLibre3Core: Boolean get() = Libre3Crypto.isAvailable

    @OptIn(ExperimentalCoroutinesApi::class)
    val source =
        SourceManager(
            kind = sourceKind,
            pairings = pairings,
            security = Libre3Crypto.takeIf { it.isAvailable },
            connector = AndroidGatt(app),
            scanner = AndroidScanner(app),
            juggluco = {
                JugglucoSource(
                    http,
                    secret = jugglucoSecret::read,
                    now = { clock.now().epochSecond },
                    wearMin = jugglucoWearMin,
                    remembered = { jugglucoSensors.data.first() },
                    elapsed = { SystemClock.elapsedRealtime() / 1000 },
                    zone = { clock.zone },
                )
            },
            clock = clock,
            dispatcher = dispatchers.default.limitedParallelism(1),
            io = dispatchers.io,
            log = log,
            probe = probe,
            readerApp = { activeReaderApp(app.packageManager) },
            jugglucoHistory = JugglucoHistory(jugglucoHistory, clock, log = log),
            rememberTurns = { turns -> jugglucoSensors.update { turns } },
            wakes = wakes,
            elapsed = SystemClock::elapsedRealtime,
        )

    val libreView =
        libreViewServer?.let { (scheme, host) -> LibreViewAccount(receiverIds, libreViewLogin, http, dispatchers.io, host, scheme) }
            ?: LibreViewAccount(receiverIds, libreViewLogin, http, dispatchers.io)

    /**
     * Whether the sensor at [address] has a Bluetooth link to this phone now, whatever app holds it (null = Android
     * doesn't say): every 10 s and at each new link, while collected. The way back watches the Libre app take it.
     */
    fun linkState(address: String): Flow<Boolean?> =
        merge(
            flow<Boolean?> {
                while (true) {
                    emit(probe.connected(address))
                    delay(10_000)
                }
            },
            probe.linkUps(address).map<Unit, Boolean?> { true },
        )

    /** A reader app installed and not force-stopped ([ReaderApps]), null = none. */
    fun activeReader(): String? = activeReaderApp(app.packageManager)

    /** *Open Sukrara when you scan a sensor* (the tap activity's enabled state). */
    val tapLaunch = SensorTapLaunch(app)

    val nfc =
        NfcPairing(
            pairings,
            receiverIds,
            onPaired = {
                scanned()
                source.paired()
            },
            io = dispatchers.io,
            log = log,
            account = { libreView.receiverId.first() },
            knownStart = knownStart,
        )
}
