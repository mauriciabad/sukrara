// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.AlertReadinessSource
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.AppBuild
import app.mauri.sukrara.core.model.AppUpdates
import app.mauri.sukrara.core.model.CarPort
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.FeatureChecksSource
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SystemAccessPort
import app.mauri.sukrara.core.model.minimed.AccessReader
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.feature.settings.advanced.AdvancedPort
import app.mauri.sukrara.feature.settings.car.NoCar
import app.mauri.sukrara.feature.settings.follower.SettingsFromPort
import app.mauri.sukrara.feature.settings.graph.MetricNeed
import app.mauri.sukrara.feature.settings.search.SearchEntry
import app.mauri.sukrara.feature.settings.sensorend.SensorCalendarPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * The settings feature's wiring: `AppGraph` builds it with one line and implements [SettingsDeps] by
 * returning [deps]. Construction does no I/O.
 */
class SettingsModule(
    settings: SettingsRepository,
    alertSettings: AlertSettingsStore,
    alertControls: AlertControls,
    alertState: Flow<AlertUiState>,
    readiness: AlertReadinessSource,
    appVersion: String,
    /** What build it is (About): a release or a development build (`AppBuildInfo.build`). */
    appBuild: AppBuild,
    clock: Clock,
    sensor: Flow<SensorState>,
    appsShared: Flow<Set<AppOutput>>,
    /** The hub's recent readings (the Trend arrow page's preview). */
    recent: Flow<List<Reading>>,
    /** Root and the System UI module. */
    systemAccess: SystemAccessPort,
    /** Which version this is: Google Play or GitHub (About). */
    distribution: Distribution,
    /** The GitHub version's updater (About); returns null in the Google Play build. */
    carSetup: String?,
    updates: () -> AppUpdates?,
    alertPlayback: AlertPlayback,
    pensAvailable: () -> Boolean = { false },
    pens: () -> app.mauri.sukrara.core.model.PensPort? = { null },
    clinicBanner: Flow<Boolean> = flowOf(false),
    dismissClinicBanner: () -> Unit = {},
    restoreClinicBanner: () -> Unit = {},
    updatesBanner: Flow<Boolean> = flowOf(false),
    turnOnUpdates: () -> Unit = {},
    dismissUpdatesBanner: () -> Unit = {},
    restoreUpdatesBanner: () -> Unit = {},
    closedTips: Flow<Int> = flowOf(0),
    setupExtras: Flow<String?> = flowOf(null),
    restoreClosedTips: () -> Unit = {},
    advanced: () -> AdvancedPort = { AdvancedPort.None },
    overviewSharing: Flow<OverviewSharing> = flowOf(OverviewSharing()),
    settingsFrom: SettingsFromPort = SettingsFromPort.None,
    sensorCalendar: () -> SensorCalendarPort = { SensorCalendarPort.None },
    /** The worn sensor's drawing ([SettingsDeps.sensorLook]). */
    sensorLook: Flow<SensorLook> = flowOf(SensorLook.Other),
    /** The features Android blocks ([SettingsDeps.featureChecks]); a function: it reads the role's modules. */
    featureChecks: () -> FeatureChecksSource = { FeatureChecksSource.None },
    /** Other features' rows the settings search finds ([SettingsDeps.moreSearch]). */
    moreSearch: List<SearchEntry> = emptyList(),
    /** What the phone runs on and the name a stream follows ([SettingsDeps.source], [SettingsDeps.sourceName]). */
    source: Flow<app.mauri.sukrara.core.model.SourceSpec?> = flowOf(null),
    sourceName: Flow<String?> = flowOf(null),
    /** The readings come from a pump that sends its own arrow ([SettingsDeps.pumpArrows], #289). */
    pumpArrows: Flow<Boolean> = flowOf(false),
    /** Whose notifications are read ([SettingsDeps.accessReader]). */
    accessReader: Flow<AccessReader?> = flowOf(null),
    /** The stored readings from a time on, updated live (Settings › Metrics' coverage, [SettingsDeps.coverage]). */
    stored: (java.time.Instant) -> Flow<List<Reading>> = { flowOf(emptyList()) },
    /** Settings › Insulin pump exists in this build ([SettingsDeps.pumpOffered]). */
    pumpOffered: Boolean = false,
    /** This phone's alerts go to a Pebble ([SettingsDeps.alertsOnPebble]). */
    alertsOnPebble: Flow<Boolean> = flowOf(false),
    /** Settings › Infusion set ([SettingsDeps.infusionSet]). */
    infusionSet: app.mauri.sukrara.feature.settings.sets.InfusionSetPort? = null,
    /** THE pump hub's state ([SettingsDeps.pump]). */
    pump: Flow<app.mauri.sukrara.core.model.pump.PumpState> =
        flowOf(
            app.mauri.sukrara.core.model.pump
                .PumpState(),
        ),
    /** The sensor and the pump now ([SettingsDeps.sourceNow]). */
    sourceNow: Flow<app.mauri.sukrara.feature.settings.source.SourceNow?> = flowOf(null),
    /** The sensor countdowns swiped away ([SettingsDeps.hiddenCountdowns]). */
    hiddenCountdowns: Flow<app.mauri.sukrara.core.model.HiddenCountdowns> =
        flowOf(
            app.mauri.sukrara.core.model
                .HiddenCountdowns(),
        ),
    /** Android Auto and the car ([SettingsDeps.car]); a function: the module starts once storage is ready. */
    car: () -> CarPort = { NoCar },
) {
    val deps: SettingsDeps =
        object : SettingsDeps {
            override val settings = settings
            override val alertSettings = alertSettings
            override val alertControls = alertControls
            override val alertState = alertState
            override val readiness = readiness
            override val appVersion = appVersion
            override val appBuild = appBuild
            override val distribution = distribution
            override val carSetup = carSetup
            override val updates: AppUpdates? by lazy { updates() }
            override val clock = clock
            override val sensor = sensor
            override val recent = recent

            override fun coverage(windowS: Long): Flow<Double?> =
                flow {
                    val now = clock.now()
                    emitAll(stored(now.minusSeconds(windowS)).map { rs -> MetricNeed.coverage(rs, now, windowS) })
                }

            override val appsShared = appsShared
            override val featureChecks: FeatureChecksSource by lazy { featureChecks() }
            override val systemAccess = systemAccess
            override val alertPlayback = alertPlayback

            override val clinicBanner = clinicBanner

            override fun pensAvailable() = pensAvailable()

            override val pens get() = pens()

            override fun dismissClinicBanner() = dismissClinicBanner()

            override fun restoreClinicBanner() = restoreClinicBanner()

            override val updatesBanner = updatesBanner

            override fun turnOnUpdates() = turnOnUpdates()

            override fun dismissUpdatesBanner() = dismissUpdatesBanner()

            override fun restoreUpdatesBanner() = restoreUpdatesBanner()

            override val closedTips = closedTips

            override val setupExtras = setupExtras

            override fun restoreClosedTips() = restoreClosedTips()

            override val advanced by lazy { advanced() }

            override val overviewSharing = overviewSharing
            override val settingsFrom = settingsFrom
            override val moreSearch = moreSearch
            override val sensorCalendar by lazy { sensorCalendar() }
            override val sensorLook = sensorLook
            override val source = source
            override val sourceName = sourceName
            override val pumpOffered = pumpOffered
            override val alertsOnPebble = alertsOnPebble
            override val infusionSet = infusionSet
            override val pump = pump
            override val sourceNow = sourceNow
            override val hiddenCountdowns = hiddenCountdowns
            override val pumpArrows = pumpArrows
            override val accessReader = accessReader
            override val car by lazy { car() }
        }

    /** When the alert thresholds were confirmed (null = never): home's Finish-setup card asks until they are. */
    val thresholdsConfirmedAt: Flow<Instant?> = SchemaPrefs.thresholdsConfirmedAt(settings)
}
