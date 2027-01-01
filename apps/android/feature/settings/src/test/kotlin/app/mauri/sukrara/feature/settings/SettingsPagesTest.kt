// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.AppBuild
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Which schema settings these pages reach, and the alert / range edits they make. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsPagesTest {
    /** Android settings the pages show (Alerts, an alert's page, Ranges, Graph, the review). */
    private val shown =
        setOf(
            // Settings › Ranges: the glucose unit, then the six ranges
            "general.unit",
            // Readings › Trend arrow
            "glucose.trendSame",
            "glucose.trend",
            "graph.arrowStyle",
            "graph.band.veryLow",
            "graph.band.low",
            "graph.band.tight",
            "graph.band.high",
            "graph.band.veryHigh",
            "graph.band.extremelyHigh",
            "graph.hours",
            "graph.ringMarks",
            "graph.side",
            "graph.columnCrown",
            "graph.gridHours",
            "graph.hours.place",
            "graph.slots",
            "graph.ringRange",
            "graph.ringOrder",
            "graph.marks",
            "graph.lines",
            "graph.last",
            "graph.lastRapidHours",
            "graph.lastCarbsHours",
            "graph.metricsCount",
            "graph.metricsCount.place",
            "graph.metricsFit",
            "graph.metricsSide",
            "graph.temporaryPlace",
            "pump.statusMetrics",
            "graph.sensorTime",
            "graph.sensorTime.place",
            "graph.setTime",
            "graph.setTime.place",
            "graph.reservoir",
            "graph.reservoir.place",
            "graph.battery",
            "graph.battery.place",
            "graph.iob.place",
            "pump.line.place",
            // Settings › Lock screen
            "lock.treatmentTime",
            // Settings › Android Auto (#366)
            "car.screen",
            "car.fullArea",
            "car.useHeaderSpace",
            "car.large",
            "car.on",
            "car.look",
            "car.size",
            "car.axisLabels",
            "car.metrics",
            "car.ownCard",
            // Settings › Advanced › Root
            "root.use",
            "alerts.on",
            "alerts.kind.on",
            "alerts.threshold.very_low",
            "alerts.threshold.low",
            "alerts.threshold.high",
            "alerts.threshold.very_high",
            "alerts.threshold.extremely_high",
            "alerts.threshold.falling_fast",
            "alerts.threshold.rising_fast",
            "alerts.threshold.no_data",
            "alerts.kind.repeat",
            "alerts.kind.alarm",
            "alerts.kind.sound",
            "alerts.muteAfterInsulin.on",
            "alerts.muteAfterInsulin.min",
            "alerts.muteFallingHigh.on",
            "alerts.muteFallingHigh.min",
            "alerts.muteRisingLow.on",
            "alerts.muteRisingLow.min",
            "alerts.muteAfterCarbs.on",
            "alerts.muteAfterCarbs.min",
            // Settings › Alerts › If a very low gets no answer (#39: the wearer's two rows, a follower's switch)
            "alerts.escalation.on",
            "alerts.escalation.min",
            "alerts.escalation.follow",
            // Settings › Alerts › Their pump (a follower's, SPEC §8)
            "alerts.pump",
            // Settings › Alerts › Night alerts and each alert's night page (#38)
            "alerts.night.on",
            "alerts.night.set",
            "alerts.night.from",
            "alerts.night.to",
            "alerts.night.kind.on",
            "alerts.night.kind.repeat",
            "alerts.night.kind.alarm",
            "alerts.night.threshold.very_low",
            "alerts.night.threshold.low",
            "alerts.night.threshold.high",
            "alerts.night.threshold.very_high",
            "alerts.night.threshold.extremely_high",
            "alerts.night.threshold.falling_fast",
            "alerts.night.threshold.rising_fast",
            "alerts.night.threshold.no_data",
            // Settings › Alerts › Near a threshold (#37)
            "alerts.persistence.lowMin",
            "alerts.persistence.highMin",
            "alerts.persistence.marginMgdl",
            "alerts.actions.muteMin",
            "alerts.actions.relaxMin",
            "alerts.actions.backMgdl",
            "alerts.actions.backMin",
            "alerts.sounds.pack",
            "alerts.sounds.shuffle",
            "alerts.separate",
            "alerts.rings",
            "alerts.highCheck",
            // Settings › Alerts, under No data, where another device reads the sensor (SPEC §10)
            "alerts.sensorEnded",
            "alerts.thresholdsConfirmedAt",
            "alerts.ringsPump",
            // Settings › Source (the app joins it: whose glucose and where from, setup's two steps in place)
            "source.person",
            "source.kind",
            "source.pump",
            "source.pumpWhose",
            // Settings › Source › Juggluco's web server (the SecureStore, through the sensor module)
            "source.jugglucoSecret",
            // Settings › Source › Nightscout (`:integrations`' rows, joined by the app; the token through setup's Connect)
            "source.nightscoutUrl",
            "source.nightscoutTreatments",
            "source.nightscoutSecret",
            // Settings › Source › LibreLinkUp (`:integrations`' rows; the account through setup's Connect)
            "source.libreLinkUpPatient",
            "source.libreLinkUpSecret",
            // Settings › Source › Dexcom Share (`:integrations`' rows; the account through setup's Connect)
            "source.dexcomShareAccount",
            "source.dexcomShareSecret",
            // Settings › Source › MiniMed › CareLink (`:integrations`' CareLinkPage; the tokens through its sign-in)
            "source.careLinkCountry",
            "source.careLinkPatient",
            "source.careLinkSecret",
            "source.careLinkTreatments",
            // Settings › Insulin pump › Medtrum EasyView (`:integrations`' EasyViewPage; the account through its sign-in)
            "pump.easyViewSecret",
            // Settings › Source › MiniMed Mobile (`:integrations`' MiniMedNotificationSwitch; the picker's two rows)
            "source.careLinkOnly",
            // Settings › Status bar and Settings › Sensor end
            "statusbar.show",
            "statusbar.colorize",
            "statusbar.notifIcon",
            "statusbar.lockScreen",
            "statusbar.hookPosition",
            "statusbar.hookColor",
            "sensor.reminders",
            "sensor.countdownHours",
            // Settings › Sensor end › Calendar
            "sensorCalendar.on",
            "sensorCalendar.calendarId",
            // Settings › Alert reliability (and setup): the answer about Vibrate only when unlocked
            "alerts.unlockedSound",
            // Settings › Alert reliability's Alert sound row: the quiet-alerts warning hidden (Show warning)
            "alerts.quietHidden",
            // Settings › Settings from (a follower)
            "follower.settingsFrom",
            // Settings › Insulin pump and its States on the line, Bands (docs/50 "Settings")
            "pump.shape",
            "pump.rateCorrections",
            "pump.rateWindow",
            "pump.modeNames",
            "pump.bands",
            "pump.iobBeside",
            "pump.clockPrompt",
            "pump.clockApartMin",
            // the start page's search: its recent queries
            "settings.searchRecent",
            // Settings › About (the GitHub version's updater, #188)
            "update.automaticChecks",
            "update.automaticInstall",
        )

    /** Shown by another chunk's screen (sensor 18, sharing / setup 24, home 16, pens 19, integrations 26, widgets 20). */
    private val elsewhere =
        setOf(
            // in the treatment form's microphone, where they are used (docs/FEATURES.md "Say a treatment")
            "voice.language",
            "voice.hears",
            "sharing.nostr",
            "sharing.nostrInterval",
            "sharing.bleFollowers",
            "widget.overrides",
            // Settings › Sensor (the app joins the source file to it): a source's sensor length and your start
            "source.libreLinkUpWear",
            "source.dexcomWear",
            "source.nightscoutWear",
            "source.jugglucoWear",
            "source.sensorLook",
            "sensor.manualStart",
            // Settings › Infusion set (#315; MySetsPagesTest, SetChangeSheetTest)
            "pump.sets",
            "pump.autoSet",
            "pump.setReminders",
            // Settings › Insulin pump › Omnipod 5 (:integrations' page, docs/54 I4)
        ) + SettingsSpec.SETTINGS.map { it.id }.filter { it.startsWith("pens.") || it.startsWith("apps.") } +
            setOf("healthConnect.on")

    /** Not on a settings page, or internal format / state with no row. */
    private val pending =
        setOf(
            // derived from follower.settingsFrom (no row of its own)
            "alerts.source",
            "alerts.v",
            // the MiniMed source's sensor length: Settings › Sensor's row for MiniMed isn't built yet
            "source.miniMedWear",
            // the LSPosed lock-screen widget, not ported from the PoC yet (#66)
            "lock.widget",
            "lock.hideNotification",
            "lock.background",
            "lock.appearance",
            // mirrored since sharing format 5, their pages come with #315 step 4
            "graph.iob",
            "pump.line",
            "pump.lineKinds",
            "pump.reservoirFormat",
            "pump.batteryFormat",
            "pump.scaleAuto",
            "pump.colourTimes",
            "pump.colourDays",
            "pump.colourExtra",
            "pump.tipTimes",
            "pump.tipDays",
            "pump.tipExtra",
        )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `every Android schema setting is shown here, by another screen, or listed as pending`() {
        val android =
            SettingsSpec.SETTINGS
                .filter { it.android.isNotEmpty() }
                .map { it.id }
                .toSet()
        assertEquals(emptySet<String>(), android - shown - elsewhere - pending)
        assertEquals(emptySet<String>(), (shown + pending) - android)
        assertEquals(emptySet<String>(), shown intersect pending)
    }

    @Test
    fun `the alert kinds are the schema's, in its order`() {
        assertEquals(SettingsSpec.OPTIONS.getValue("alertKind"), AlertKind.entries.map { it.wire })
    }

    @Test
    fun `every number the pages show has its schema format`() {
        for (kind in AlertKind.entries) assertNotNull(SchemaPrefs.thresholdSpec(kind))
        for (which in QuietKind.entries) assertNotNull(SchemaPrefs.spec(AlertEdits.quietSpecId(which)))
        for (which in WaitKind.entries) assertNotNull(SchemaPrefs.spec(which.specId))
        for (band in SchemaPrefs.Bands) assertEquals(band.default, SchemaPrefs.bandSpec(band).default, 0.0)
        listOf(
            "alerts.actions.muteMin",
            "alerts.actions.relaxMin",
            "alerts.actions.backMgdl",
            "alerts.actions.backMin",
            "alerts.kind.repeat",
        ).forEach { assertNotNull(SchemaPrefs.spec(it)) }
    }

    @Test
    fun `a band must stay between its neighbours`() {
        val bands = listOf(55.0, 70.0, 140.0, 180.0, 250.0, 300.0)
        assertNull(BandOrder.conflict(bands, 1, 65.0))
        assertEquals(55.0 to 140.0, BandOrder.conflict(bands, 1, 55.0))
        assertEquals(250.0 to null, BandOrder.conflict(bands, 5, 240.0))
        assertNull(BandOrder.conflict(bands, 0, 30.0))
    }

    @Test
    fun `a level threshold can't cross its neighbours`() {
        val s =
            app.mauri.sukrara.alerts
                .AlertSettings()
        assertNull(AlertEdits.thresholdConflict(s, AlertKind.LOW, 65.0))
        assertEquals(null to 70.0, AlertEdits.thresholdConflict(s, AlertKind.VERY_LOW, 80.0))
        assertEquals(180.0 to 300.0, AlertEdits.thresholdConflict(s, AlertKind.VERY_HIGH, 160.0))
        assertNull(AlertEdits.thresholdConflict(s, AlertKind.NO_DATA, 5.0))
    }

    @Test
    fun `alert edits change only their field and keep values in format`() {
        val s0 =
            app.mauri.sukrara.alerts
                .AlertSettings()
        val s1 = AlertEdits.repeat(AlertKind.HIGH, 0.0)(s0)
        assertEquals(0, s1.rule(AlertKind.HIGH).repeatMin)
        assertEquals(s0.rule(AlertKind.LOW), s1.rule(AlertKind.LOW))
        val s2 = AlertEdits.sound(AlertKind.LOW, "soft")(s1)
        assertEquals("soft", s2.sounds.soundOf(AlertKind.LOW))
        assertEquals(s0.sounds.pack, AlertEdits.sound(AlertKind.LOW, null)(s2).sounds.soundOf(AlertKind.LOW))
        val s3 = AlertEdits.quiet(QuietKind.AfterCarbs) { it.copy(on = false) }(s0)
        assertFalse(s3.afterCarbs.on)
        assertTrue(s3.afterInsulin.on)
    }

    @Test
    fun `mute all until turned off and unmute go to the alert runtime`() {
        val controls = RecordingControls()
        val deps =
            object : SettingsDeps {
                override val settings = InMemorySettingsRepository()
                override val alertSettings = FakeAlertSettingsStore()
                override val alertControls = controls
                override val alertState = flowOf(AlertUiState())
                override val readiness = FakeReadiness()
                override val appVersion = "0.12.0"
                override val distribution = Distribution.GitHub
                override val appBuild = AppBuild.Release
                override val updates = null
                override val clock = FakeClock()
                override val sensor = flowOf(app.mauri.sukrara.core.model.SensorState.None)
                override val appsShared = flowOf(emptySet<AppOutput>())
                override val systemAccess = NoSystemAccess
            }
        val vm = AlertsViewModel(deps)
        vm.muteAll(0.0)
        vm.muteAll(120.0)
        vm.unmuteAll()
        vm.unmute(AlertKind.VERY_LOW)
        vm.remindAsUsual(AlertKind.HIGH)
        assertEquals(listOf("muteAll null", "muteAll 120", "unmuteAll", "unmute very_low", "remindAsUsual high"), controls.calls)
    }
}

/** A phone without root or LSPosed. */
object NoSystemAccess : app.mauri.sukrara.core.model.SystemAccessPort {
    override val state =
        kotlinx.coroutines.flow.MutableStateFlow(
            app.mauri.sukrara.core.model
                .SystemAccessState(
                    root = app.mauri.sukrara.core.model.RootAccess.Missing,
                    module = app.mauri.sukrara.core.model.ModuleState.Missing,
                ),
        )

    override suspend fun checkRoot() = Unit

    override fun refresh() = Unit

    override suspend fun restartSystemUi(): String? = null

    override suspend fun requestScope(): String? = null
}
