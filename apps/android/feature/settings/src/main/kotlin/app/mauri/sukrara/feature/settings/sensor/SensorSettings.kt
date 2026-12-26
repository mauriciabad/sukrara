// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.model.MoveProgress
import app.mauri.sukrara.core.model.SensorCatalog
import app.mauri.sukrara.core.model.SensorConflict
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import java.time.Instant

/** Where the wearer's glucose comes from (schema `source.kind`). */
enum class SourceChoice {
    /** Sukrara reads the Libre 3 / 3 Plus itself (NFC + Bluetooth). */
    Libre3Direct,

    /** Juggluco on this phone owns the sensor; Sukrara reads its local web server. */
    Juggluco,
}

/**
 * The sensor's life of a source that doesn't say all of it (docs/44 decision 10, contracts/sources/sensor-life.json):
 * the start ([start], null = not known; [manual] = the person set it), whether the person may set it ([canSetStart]:
 * your glucose, a source that may not say it), the wear length ([wearMin], minutes) and its setting ([wearSetting],
 * the schema id) and the end ([end]).
 */
data class LifeRows(
    val start: Instant?,
    val end: Instant?,
    val manual: Boolean,
    val canSetStart: Boolean,
    val wearMin: Int,
    val wearSetting: String,
)

/**
 * The hub's state of an online source's sensor, completed with the life the page knows: while the source isn't read (signed
 * out) the hub still says an end it doesn't know, and a start just set by hand looked lost.
 */
fun SensorState.knowing(
    life: LifeRows?,
    now: Instant,
): SensorState {
    val end = life?.end
    return when {
        end == null || (this as? SensorState.Active)?.endsAt != null -> this
        this !is SensorState.Active && this != SensorState.None -> this
        now.isBefore(end) -> SensorState.Active(end)
        else -> SensorState.Ended
    }
}

/** The current sensor as the page shows it. */
data class SensorSummary(val serial: String, val startedAt: Instant, val endsAt: Instant)

/**
 * The app's LibreView account (the one the LibreView sign-in screen keeps; that screen shows it with *Sign out*) and its
 * receiver ID. [signInAgain]: LibreView no longer accepts the saved password ([email] may be "" when it can't be read).
 */
data class LibreViewSummary(val email: String, val receiverId: Long?, val signInAgain: Boolean = false)

/**
 * Whether glucose is actually arriving: the hub's [SensorState] says Active while the link is still connecting or
 * Juggluco doesn't answer, and the page must never say "Working" then.
 */
enum class SourceLink {
    /** Readings arrive (or the [SensorState] alone tells the story: warming up, ended, needs the person). */
    Receiving,

    /** Connecting / reconnecting to the sensor, or Juggluco is sending its history. Leaves by itself. */
    Connecting,

    /** Juggluco's web server doesn't answer: no readings until Juggluco runs with it on. */
    JugglucoUnreachable,

    /** Juggluco refuses Sukrara: its web server's API secret and Sukrara's don't match (or one is missing). */
    JugglucoRefused,

    /** Looking for the sensor (a scanned family): short scans until it shows up. Leaves by itself. */
    Searching,

    /** Connected, but the sensor asks for a calibration (Dexcom): done in the vendor's app or receiver. */
    NoValueCalibration,

    /** Connected, a temporary sensor issue: values come back by themselves. */
    NoValueTemporary,

    /** Connected, the sensor reports an error: if it lasts, the sensor needs replacing. */
    NoValueSensorError,

    /** Connected, the last message carried no value: waiting for the next one. */
    NoValueMissing,
}

/**
 * The paired sensor's family as the page names it ([label]: the brand name, not translated), whether Sukrara's support
 * for it was confirmed on a real sensor ([untested] = never) and how many older sensors of the family the scan found
 * nearby and skipped since the last reading ([skippedOld]: an ended one still bonded and advertising).
 */
data class SensorFamily(val label: String, val untested: Boolean, val skippedOld: Int = 0)

/**
 * Which sensor the page is about: its drawing and its name (null = the source doesn't say and neither did the person:
 * the plain drawing and *Your sensor*, never a guess). [canChoose]: the person may say it (*Choose sensor*); [picked]:
 * what they said (a [SensorCatalog] id).
 */
data class WornSensor(
    val look: SensorLook = SensorLook.Other,
    val name: String? = null,
    val canChoose: Boolean = false,
    val picked: String? = null,
) {
    companion object {
        /** A sensor this phone reads itself, or whose family the source names: the `SensorProfile`'s id and label. */
        fun read(
            profile: String,
            label: String,
        ) = WornSensor(SensorCatalog.lookOf(profile), label)

        /** A source that doesn't say which: what the person said. */
        fun picked(
            id: String?,
            canChoose: Boolean,
        ): WornSensor {
            val s = SensorCatalog.of(id)
            return WornSensor(s?.look ?: SensorLook.Other, s?.name, canChoose, s?.id)
        }
    }
}

/**
 * Everything Settings › Sensor shows. [sensor] is null until a sensor is known; [account] null = not signed in.
 */
data class SensorSettingsState(
    val source: SourceChoice,
    val state: SensorState,
    val sensor: SensorSummary?,
    val account: LibreViewSummary?,
    val link: SourceLink = SourceLink.Receiving,
    val family: SensorFamily? = null,
    /** A sensor pairing is saved on this phone (*Forget this sensor* shows). */
    val paired: Boolean = false,
    /** *Open Sukrara when you scan a sensor*: null = the phone has no NFC (the row doesn't show). */
    val openOnScan: OpenOnScan? = null,
    /**
     * Monitoring is stopped while something is set up to read (a pairing, or Juggluco): the source isn't read, so
     * [state] says nothing about the sensor. The page says *Monitoring stopped* with *Resume*, never "no sensor".
     */
    val stopped: Boolean = false,
    /** Juggluco's API secret is saved (never shown; null = not read yet). */
    val jugglucoSecret: Boolean? = null,
    /** THE source (whose glucose, where from): an online source's sensor is shown from it, not from a sensor read here. */
    val spec: SourceSpec? = null,
    /** The sensor's life where the source doesn't say all of it; null = the source says it (the sensor read here). */
    val life: LifeRows? = null,
    /** A Libre 3 is read here (your glucose): *Move to the Libre app* shows. */
    val libre3: Boolean = false,
    /** The sensor at the top of the page. */
    val worn: WornSensor = WornSensor(),
    /** Another app on this phone has the sensor too (*Your sensor is in two apps*). */
    val conflict: SensorConflict? = null,
    /** The way back to the Libre app (*Continue moving* / *Take it back*), null = none. */
    val moveBack: MoveProgress? = null,
    /** Juggluco reads two sensors now: whose readings Sukrara takes, and the other (#374). */
    val two: TwoSensorsNow? = null,
) {
    /**
     * The glucose comes from an online source (a Nightscout site, LibreLinkUp) or a MiniMed pump ([pump]): no sensor is
     * read on this phone.
     */
    val online: Boolean get() = spec?.online == true || pump

    /** A MiniMed pump reads the sensor (docs/51): it is started on the pump, never paired here. */
    val pump: Boolean get() = spec?.kind == SourceKind.MiniMed
}

/** Two sensors on at once, by their serial: [counts]'s readings are Sukrara's until they stop, then [other]'s. */
data class TwoSensorsNow(
    val counts: String,
    val other: String,
)

/** The tap switch: [on], and [blocked] = Android stops Sukrara's tag intents (Settings › Apps › Sukrara). */
data class OpenOnScan(val on: Boolean, val blocked: Boolean = false)

/**
 * What Settings › Sensor needs from the sensor feature (features never depend on each other: the app implements it
 * over `SensorModule` and the source setting). Pairing and signing in are the sensor feature's screens.
 */
interface SensorSettingsPort {
    val state: Flow<SensorSettingsState>

    /**
     * Changes the glucose source (the source manager follows the setting) and makes sure monitoring runs. Runs to the
     * end in the app's scope even if the page closes right after.
     */
    fun setSource(source: SourceChoice)

    /** *Open Sukrara when you scan a sensor* on or off. */
    fun setOpenOnScan(on: Boolean) = Unit

    /** The page is shown again: read what can change outside the app (Android blocking Sukrara's NFC taps). */
    fun recheck() = Unit

    /** Android's screen that allows Sukrara's NFC taps (the blocked card's *Allow*, the warning row). */
    fun allowTaps() = Unit

    /**
     * *Forget this sensor*: the saved pairing goes and the link stops; no "no data" alarm follows (monitoring counts
     * again from the next sensor's first reading). Runs to the end in the app's scope.
     */
    fun forget() = Unit

    /** *Resume* while monitoring is stopped ([SensorSettingsState.stopped]): starts it again. */
    fun resume() = Unit

    /**
     * Saves Juggluco's web-server API secret (blank removes it) and reconnects to Juggluco with it. Runs to the end in
     * the app's scope.
     */
    fun setJugglucoSecret(secret: String) = Unit

    /** The source's wear length (minutes; its schema setting, [LifeRows.wearSetting]). */
    fun setWear(minutes: Int) = Unit

    /** Which sensor you wear, for a source that doesn't say ([SensorCatalog] id, null = not said); its days become the wear length. */
    fun setSensor(id: String?) = Unit

    /** When your sensor started (a manual start, [LifeRows.canSetStart]); null removes it. */
    fun setStart(start: Instant?) = Unit

    /** The other of two sensors ([SensorSettingsState.two]), by its serial: its readings count from now on. */
    fun useOther(serial: String) = Unit
}

class SensorSettingsViewModel(private val port: SensorSettingsPort) : ViewModel() {
    val state: StateFlow<SensorSettingsState?> = port.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSource(source: SourceChoice) {
        if (state.value?.source == source) return
        port.setSource(source)
    }

    fun setOpenOnScan(on: Boolean) = port.setOpenOnScan(on)

    fun recheck() = port.recheck()

    fun allowTaps() = port.allowTaps()

    fun forget() = port.forget()

    fun resume() = port.resume()

    fun setJugglucoSecret(secret: String) = port.setJugglucoSecret(secret)

    fun setWear(minutes: Int) = port.setWear(minutes)

    fun setSensor(id: String?) = port.setSensor(id)

    fun setStart(start: Instant?) = port.setStart(start)

    fun useOther(serial: String) = port.useOther(serial)

    companion object {
        fun factory(
            port: SensorSettingsPort,
        ): ViewModelProvider.Factory = viewModelFactory { initializer { SensorSettingsViewModel(port) } }
    }
}
