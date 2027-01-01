// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.AlertReadinessSource
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.AppBuild
import app.mauri.sukrara.core.model.AppUpdates
import app.mauri.sukrara.core.model.CarPort
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.FeatureChecksSource
import app.mauri.sukrara.core.model.PensPort
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SystemAccessPort
import app.mauri.sukrara.core.model.minimed.AccessReader
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.feature.settings.advanced.AdvancedPort
import app.mauri.sukrara.feature.settings.car.NoCar
import app.mauri.sukrara.feature.settings.follower.SettingsFromPort
import app.mauri.sukrara.feature.settings.search.SearchEntry
import app.mauri.sukrara.feature.settings.search.SettingsIndex
import app.mauri.sukrara.feature.settings.sensorend.SensorCalendarPort
import app.mauri.sukrara.protocol.event.Avatar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * What the settings pages need from the rest of the app (features never depend on `:app` or on each other). The app
 * implements it by delegating to [SettingsModule].
 */
interface SettingsDeps {
    /** THE schema's settings (Preferences DataStore, `:core:data`). */
    val settings: SettingsRepository

    /** The alert settings (SPEC §3 JSON, store `alerts` key `alerts`), owned by the alert runtime. */
    val alertSettings: AlertSettingsStore

    /** Mute / Unmute / Mute all: the same actions the alert notification offers. */
    val alertControls: AlertControls

    /** What is muted or quiet now (the hub's `GlucoseState.alerts`). */
    val alertState: Flow<AlertUiState>

    /** The alert-readiness checklist (notifications, full-screen, exact alarm, battery, channel, Bluetooth). */
    val readiness: AlertReadinessSource

    /** The installed version (`BuildConfig.VERSION_NAME`). */
    val appVersion: String

    /** What build it is: a release, or a development build of a later commit (About's version). */
    val appBuild: AppBuild

    /** Which version this is (About: *Google Play version* / *GitHub version*). */
    val distribution: Distribution

    /** File-install help is owned by the GitHub edition. */
    val carSetup: String? get() = null

    /**
     * The GitHub version's updater (About's check, *Update*, the switches; #188); null in the Google Play build (updates
     * come from Play).
     */
    val updates: AppUpdates?

    val clock: Clock

    /**
     * Settings › Insulin pump exists in this build (debug builds until a pump source ships, docs/54 I1): its start page
     * row shows while she uses a pump or one is linked, its search rows always.
     */
    val pumpOffered: Boolean get() = false

    /** This phone's alerts go to a Pebble (Share with apps › Pebble): they are notifications of their own whatever `alerts.separate`. */
    val alertsOnPebble: Flow<Boolean> get() = flowOf(false)

    /** Settings › Infusion set: the set's changes, her sets and the reminders; null in a build (or a test) without it. */
    val infusionSet: app.mauri.sukrara.feature.settings.sets.InfusionSetPort? get() = null

    /** THE pump hub's state (`PumpHub.state`): the source linked, her usual, the pump's maximum, her shape now. */
    val pump: Flow<app.mauri.sukrara.core.model.pump.PumpState> get() =
        flowOf(
            app.mauri.sukrara.core.model.pump
                .PumpState(),
        )

    /** The sensor and the pump as Settings › Source says them: Settings › Insulin pump's first row is the pump's. */
    val sourceNow: Flow<app.mauri.sukrara.feature.settings.source.SourceNow?> get() = flowOf(null)

    /** Whether this phone reads insulin pens (the wearer's phone with NFC): Settings shows *Insulin pens* only then. */
    fun pensAvailable(): Boolean = false

    /** The pens, their pages and Android's tap state (null on a phone that doesn't read pens). */
    val pens: PensPort? get() = null

    /** Root for Sukrara and the System UI module (Settings › Status bar, "With root"; Settings › Lock screen). */
    val systemAccess: SystemAccessPort

    /** Android Auto on this phone and the car connected now (Settings › Android Auto, #366). */
    val car: CarPort get() = NoCar

    /** The wearer's sensor as the hub knows it (Settings › Sensor end shows its end). */
    val sensor: Flow<SensorState>

    /** Its drawing, as Settings › Sensor's (Settings › Sensor end shows it); the plain one when nobody says which it is. */
    val sensorLook: Flow<SensorLook> get() = flowOf(SensorLook.Other)

    /** The hub's recent readings, oldest first (the Trend arrow page previews each choice on them). */
    val recent: Flow<List<Reading>> get() = flowOf(emptyList())

    /**
     * How much of the last [windowS] seconds the stored readings cover (0–1, the renderer's measure: a metric whose
     * window is under `GlucoseMetrics.SLOT_MIN_COVERAGE` isn't drawn); Settings › Metrics says so. Null = not known.
     */
    fun coverage(windowS: Long): Flow<Double?> = flowOf(null)

    /**
     * The readings come from a pump that sends its own arrow (#289, `PumpArrows`): what *Same as your pump* and *By
     * your pump* on the Trend arrow page are about.
     */
    val pumpArrows: Flow<Boolean> get() = flowOf(false)

    /** Whose notifications Sukrara reads through the access that Settings › Android Auto needs too; null = nobody's. */
    val accessReader: Flow<AccessReader?> get() = flowOf(null)

    /** What the phone runs on (Settings › Source's row on the start page; docs/44 Person × Source). */
    val source: Flow<app.mauri.sukrara.core.model.SourceSpec?> get() = flowOf(null)

    /** The sensor countdowns swiped away: the status bar's preview has no chip for them. */
    val hiddenCountdowns: Flow<app.mauri.sukrara.core.model.HiddenCountdowns>
        get() =
            flowOf(
                app.mauri.sukrara.core.model
                    .HiddenCountdowns(),
            )

    /** The name of the person a Sukrara stream follows (the Source row's summary). */
    val sourceName: Flow<String?> get() = flowOf(null)

    /** Which outputs Share with apps has on (the start page row's summary). */
    val appsShared: Flow<Set<AppOutput>>

    /** The features Android blocks (docs/40): the start page marks the row of the page that has the fix. */
    val featureChecks: FeatureChecksSource get() = FeatureChecksSource.None

    /** The wearer's data doesn't go to their clinic yet and the banner wasn't dismissed (the same memory as home's). */
    val clinicBanner: Flow<Boolean> get() = flowOf(false)

    /** *Share your data with your clinic*: Dismiss (on home too). */
    fun dismissClinicBanner() {}

    /** Undo on the "Tip closed" snackbar after [dismissClinicBanner]. */
    fun restoreClinicBanner() {}

    /**
     * The GitHub version's daily update check is off and its suggestion wasn't answered (the same memory as home's
     * banner); always false in the Google Play build.
     */
    val updatesBanner: Flow<Boolean> get() = flowOf(false)

    /** *Turn on* on the updates suggestion: the daily check goes on. */
    fun turnOnUpdates() {}

    /** *Not now* on the updates suggestion (on home too). */
    fun dismissUpdatesBanner() {}

    /** Undo on the "Tip closed" snackbar after [dismissUpdatesBanner]. */
    fun restoreUpdatesBanner() {}

    /**
     * *Finish setup* (#181): the optional setup steps still open, by title ("Your followers · Insulin pens"); null =
     * none (no row).
     */
    val setupExtras: Flow<String?> get() = flowOf(null)

    /** How many tips (home's and this one) are closed: *Show closed tips* shows while any is. */
    val closedTips: Flow<Int> get() = flowOf(0)

    /** *Show closed tips*: every closed tip can show again. */
    fun restoreClosedTips() {}

    /** An alert's sound preview and *Send a test alert* (the alert runtime's notifier); nothing in screenshots. */
    val alertPlayback: AlertPlayback get() = AlertPlayback.None

    /** Settings › Sensor end › Calendar (the wearer's phone); nothing in screenshots. */
    val sensorCalendar: SensorCalendarPort get() = SensorCalendarPort.None

    /** Settings › Advanced: relays, *Reconnect now*, the log, the identity and the settings file. */
    val advanced: AdvancedPort get() = AdvancedPort.None

    /** The start page's Profile and Backup rows (the wearer's sharing). */
    val overviewSharing: Flow<OverviewSharing> get() = flowOf(OverviewSharing())

    /** A follower's *Settings from* (Settings › Settings from); nothing on the wearer's phone. */
    val settingsFrom: SettingsFromPort get() = SettingsFromPort.None

    /**
     * The rows of other features' settings pages the search finds besides [SettingsIndex]'s (Share with apps': the app
     * lists them, with those modules' strings, and checks them against the pages).
     */
    val moreSearch: List<SearchEntry> get() = emptyList()
}

/**
 * The start page's sharing rows: [wearer] (a follower has no profile or backup here), the profile [name] (null = not
 * set) and picture ([avatar]) and the identity's [backup].
 */
data class OverviewSharing(
    val wearer: Boolean = true,
    val name: String? = null,
    val avatar: Avatar? = null,
    val backup: BackupState = BackupState.NoIdentity,
)

/** What the start page's Backup row says about the sharing identity. */
enum class BackupState {
    /** Somewhere besides this phone (password manager, a recovery code kept, or where it was restored from). */
    Saved,

    /** Only on this phone. */
    NotSaved,

    /** No identity yet: nothing to back up until the person shares. */
    NoIdentity,

    /** The stored identity can't be read: Backup leads to restoring it from the recovery code. */
    Unreadable,

    /** Another app shares as this identity: backups wait until that is solved (Backup explains). */
    Paused,
}

/**
 * Hearing an alert from its settings page, only on the person's tap: [play] its sound for a pack (with its vibration
 * when [vibrate]) on the volume it rings on, [stop] it, [sendTest] the real notification on its channel labelled as
 * a test (no alert state changes), and the kind's notification channel ([channelId]) for Android's settings.
 */
interface AlertPlayback {
    fun play(
        kind: AlertKind,
        pack: String,
        alarm: Boolean,
        vibrate: Boolean,
    )

    fun stop()

    /** Android's settings silence this alert (its channel's sound off or importance too low). */
    fun silenced(
        kind: AlertKind,
        alarm: Boolean,
    ): Boolean

    /** The person chose this alert's sound in Android's settings: it plays that one, whatever the pack (every ▶ too). */
    fun soundChosenInAndroid(
        kind: AlertKind,
        alarm: Boolean,
    ): Boolean = false

    fun sendTest(
        kind: AlertKind,
        settings: AlertSettings,
    )

    fun channelId(
        kind: AlertKind,
        alarm: Boolean,
    ): String?

    object None : AlertPlayback {
        override fun play(
            kind: AlertKind,
            pack: String,
            alarm: Boolean,
            vibrate: Boolean,
        ) = Unit

        override fun stop() = Unit

        override fun silenced(
            kind: AlertKind,
            alarm: Boolean,
        ) = false

        override fun sendTest(
            kind: AlertKind,
            settings: AlertSettings,
        ) = Unit

        override fun channelId(
            kind: AlertKind,
            alarm: Boolean,
        ): String? = null
    }
}

/** An output to other apps that is switched on (Settings › Share with apps). */
enum class AppOutput { LibreView, Tidepool, NightscoutUpload, XdripServer, NightscoutApi, Broadcasts, HealthConnect }

/** Reads and changes the alert settings; [update] applies a change to the stored value (never to a stale copy). */
interface AlertSettingsStore {
    val settings: Flow<AlertSettings>

    suspend fun update(transform: (AlertSettings) -> AlertSettings)
}
