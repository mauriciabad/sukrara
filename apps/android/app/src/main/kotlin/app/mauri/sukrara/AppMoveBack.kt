// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.pm.PackageManager
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LibreAppHere
import app.mauri.sukrara.core.model.MoveBackRules
import app.mauri.sukrara.core.model.MoveProgress
import app.mauri.sukrara.core.model.OtherReader
import app.mauri.sukrara.core.model.SensorConflict
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.feature.sensor.move.KeepHerePort
import app.mauri.sukrara.feature.sensor.move.KeepHereUi
import app.mauri.sukrara.feature.sensor.move.MoveBackPort
import app.mauri.sukrara.feature.sensor.move.MoveBackUi
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.source.ReaderApps
import app.mauri.sukrara.sensor.source.SensorStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.Instant

/** [MoveProgress] as stored (`move-back.json`). */
@Serializable
data class MoveRecord(
    val at: Long = 0,
    val serial: String = "",
    val address: String = "",
    val viaLlu: Boolean = false,
    val signIn: Boolean = false,
    val email: String = "",
    val newSensor: Boolean = false,
    val scannedAt: Long = 0,
    val lluAt: Long = 0,
    val done: Boolean = false,
) {
    fun model() = MoveProgress(at, serial, address, viaLlu, signIn, email, newSensor, scannedAt, lluAt, done)

    companion object {
        fun of(
            p: MoveProgress,
        ) = MoveRecord(p.at, p.serial, p.address, p.viaLlu, p.signIn, p.email, p.newSensor, p.scannedAt, p.lluAt, p.done)
    }
}

/** The sensor this phone reads, as the way back needs it (its serial and Bluetooth address). */
data class MovedSensor(val serial: String, val address: String)

/**
 * *Move to the Libre app* (#272), the app's side: the let-go, the ticks and when the way back ends. Logs `Sukrara.move`.
 *
 * - The tap ([move]): the record first (the page shows the let-go at once), then LibreView's hand-back (glucose stops;
 *   whether the Libre app signs in again), then the let-go: LibreLinkUp becomes the source when its account is saved,
 *   else the pairing goes (no no-data alarm, as for *no sensor*). Either stops Sukrara's Bluetooth at once.
 * - The ticks ([MoveBackRules.advance]): the sensor's link, watched every 10 s while the scan row waits (held 2 min =
 *   the Libre app took it), and LibreLinkUp's newest reading.
 * - The end: Sukrara reads a sensor again (*Take it back*: its reading) or the source becomes another one. *See your
 *   glucose here too* (LibreLinkUp chosen later) adds the LibreLinkUp row instead.
 */
class AppMoveBack(
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val store: StateStore<MoveRecord>,
    private val spec: Flow<SourceSpec?>,
    private val glucose: StateFlow<GlucoseState>,
    private val sensorNow: suspend () -> MovedSensor?,
    private val toLibreLinkUp: suspend () -> Unit,
    private val forget: () -> Unit,
    private val lluConfigured: Flow<Boolean>,
    private val lluNewest: Flow<Instant?>,
    private val handBack: suspend () -> Boolean,
    private val holdsLibreAppUpload: Flow<Boolean>,
    private val email: Flow<String>,
    private val linkState: (String) -> Flow<Boolean?>,
    private val packages: PackageManager,
    /** The sensor source in detail (two apps on one sensor). */
    private val detail: StateFlow<SensorStatus>,
    /** *Keep it in Sukrara*: the source connects again now. */
    private val keepHereNow: () -> Unit,
    private val log: (String) -> Unit = { android.util.Log.i("Sukrara.move", it) },
) : MoveBackPort {
    /** The way back as home and Settings › Sensor show it (null = none). */
    val progress: Flow<MoveProgress?> = store.data.map { r -> r.model().takeIf { it.moved } }.distinctUntilChanged()

    override val state: Flow<MoveBackUi> =
        combine(store.data, lluConfigured, holdsLibreAppUpload, email, glucose) { r, llu, holds, mail, g ->
            val (app, pkg) = libreApp()
            MoveBackUi(
                progress = r.model(),
                llu = llu,
                signIn = holds,
                email = mail,
                waitFirst = MoveBackRules.waitFirst(g.latest?.mgdl, LOW_MGDL, g.alerts.firingKinds.isNotEmpty()),
                app = app,
                appPackage = pkg,
                newSensor = g.sensor.over(),
            )
        }

    fun start() {
        // the scan row: the sensor's link while it waits (Sukrara is off it: any link is the Libre app's)
        scope.keep("move back") {
            store.data
                .map { r -> r.address.takeIf { r.at > 0 && r.scannedAt == 0L && it.isNotEmpty() } }
                .distinctUntilChanged()
                .collectLatest { address ->
                    if (address == null) return@collectLatest
                    var heldSince: Long? = null
                    linkState(address).collect { up ->
                        val now = clock.now().toEpochMilli()
                        heldSince = if (up == true) heldSince ?: now else null
                        log("move: the sensor's link ${up.words()}" + (heldSince?.let { " for ${(now - it) / 1000} s" } ?: ""))
                        advance(heldSince, null)
                    }
                }
        }
        // LibreLinkUp's newest reading: the Libre app scanned (another phone), signed in, uploads again
        scope.keep("move back") { lluNewest.collect { newest -> advance(null, newest?.epochSecond) } }
        // the way back ends when Sukrara reads a sensor again; LibreLinkUp chosen later adds its row
        scope.keep("move back") {
            combine(spec, glucose.map { it.latest }.distinctUntilChanged()) { s, latest -> s to latest }.collect { (s, latest) ->
                val r = store.data.first()
                if (r.at == 0L) return@collect
                // a reading well after the let-go (one in flight while it happened is no taking back)
                val readsAgain = latest != null && latest.t.epochSecond > r.at + 90 && s?.readsSensor == true && s.owner
                when {
                    readsAgain -> {
                        log("move: Sukrara reads a sensor again: the way back ends")
                        store.update { MoveRecord() }
                    }

                    s?.kind == SourceKind.LibreLinkUp && s.owner && !r.viaLlu -> {
                        store.update { it.copy(viaLlu = true) }
                    }

                    s != null && !(s.owner && (s.kind == SourceKind.LibreLinkUp || s.readsSensor)) -> {
                        store.update { MoveRecord() }
                    }
                }
            }
        }
    }

    private suspend fun advance(
        heldSinceMs: Long?,
        lluNewestS: Long?,
    ) {
        val r = store.data.first()
        if (r.at == 0L) return
        val newest = lluNewestS ?: lluNewest.first()?.epochSecond
        val next = MoveBackRules.advance(r.model(), heldSinceMs, newest, clock.now().toEpochMilli())
        if (next != r.model()) {
            log(
                "move: ticked " +
                    listOfNotNull("scan".takeIf { next.scannedAt != r.scannedAt }, "LibreLinkUp".takeIf { next.lluAt != r.lluAt }),
            )
            store.update { MoveRecord.of(next) }
        }
    }

    override fun move() {
        scope.launch {
            val sensor = sensorNow()
            val llu = lluConfigured.first()
            val ended = glucose.value.sensor.over()
            val now = clock.now().epochSecond
            val mail = email.first()
            store.update {
                MoveRecord(now, sensor?.serial.orEmpty(), sensor?.address.orEmpty(), viaLlu = llu, email = mail, newSensor = ended)
            }
            val signIn = handBack()
            store.update { it.copy(signIn = signIn) }
            if (llu) toLibreLinkUp() else forget()
            log(
                "move: Sukrara let go of the sensor (" + (if (llu) "LibreLinkUp is the source" else "pairing forgotten") +
                    ", sign-in row $signIn)",
            )
        }
    }

    override fun done() {
        scope.launch { store.update { it.copy(done = true) } }
    }

    /** The Libre app on this phone: the Libre 3 app first (it takes a running sensor back), then the new Libre app. */
    fun libreApp(): Pair<LibreAppHere, String?> {
        ReaderApps.LIBRE_3.firstOrNull(::installed)?.let { return LibreAppHere.Libre3 to it }
        ReaderApps.LIBRE.firstOrNull(::installed)?.let { return LibreAppHere.LibreNew to it }
        return LibreAppHere.None to null
    }

    /**
     * *Your sensor is in two apps* for [detail], with the other app named only when one known reader is installed
     * (Android doesn't tell apps which app holds a link).
     */
    fun conflict(detail: SensorStatus): SensorConflict? {
        val d = detail as? SensorStatus.OwnedByAnotherApp ?: return null
        val official = ReaderApps.OFFICIAL.firstOrNull(::installed)
        val juggluco = ReaderApps.JUGGLUCO.takeIf(::installed)
        val xdrip = ReaderApps.XDRIP.takeIf(::installed)
        val known = listOfNotNull(official, juggluco, xdrip)
        val refused = d.cause == SensorStatus.OwnedByAnotherApp.Cause.Refused
        return when {
            known.size != 1 -> SensorConflict(OtherReader.Unknown, refused, null)
            official != null -> SensorConflict(OtherReader.LibreApp, refused, official)
            juggluco != null -> SensorConflict(OtherReader.Juggluco, refused, juggluco)
            else -> SensorConflict(OtherReader.Unknown, refused, xdrip)
        }
    }

    /** *Keep it in Sukrara*'s page, from the moment it opens (its readings count from then). */
    fun keepHerePort(): KeepHerePort =
        object : KeepHerePort {
            private val openedAt = clock.now()
            private val first = conflict(detail.value) ?: SensorConflict(OtherReader.Unknown, refused = false)

            override val state: Flow<KeepHereUi> =
                combine(detail, glucose) { d, g ->
                    val c = conflict(d) ?: first
                    val link = (d as? SensorStatus.Direct)?.link
                    KeepHereUi(
                        other = c.other,
                        connected = link == LinkStatus.Authorized || link == LinkStatus.Live,
                        readingsBack = d !is SensorStatus.OwnedByAnotherApp && g.latest?.t?.isAfter(openedAt) == true,
                    )
                }

            override fun keepHere() {
                log("move: Keep it in Sukrara")
                keepHereNow()
            }
        }

    private fun installed(pkg: String): Boolean = runCatching { packages.getApplicationInfo(pkg, 0) }.isSuccess

    private fun Boolean?.words() =
        when (this) {
            true -> "up"
            false -> "down"
            null -> "unknown"
        }

    private companion object {
        /** Below this, moving (minutes without readings) waits: the standard low. */
        const val LOW_MGDL = 70
    }
}

/** Its end is behind it, whether it still sends or not: the Libre app starts a new one. */
private fun SensorState.over(): Boolean = this == SensorState.Ended || this is SensorState.PastEnd
