// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.BlockedFeature
import app.mauri.sukrara.core.model.ClockBehind
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.HeldLow
import app.mauri.sukrara.core.model.LinkPath
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.MaintenanceWindow
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.StopReason
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.Undated
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.home.Samples.NOW
import app.mauri.sukrara.feature.home.Samples.from
import app.mauri.sukrara.feature.home.banners.BannerKind
import app.mauri.sukrara.feature.home.banners.CrashNews
import app.mauri.sukrara.feature.home.banners.GarminUpdateTip
import app.mauri.sukrara.feature.home.banners.HistoryPlace
import app.mauri.sukrara.feature.home.banners.PumpTip
import app.mauri.sukrara.feature.home.banners.SharingUpdateTip
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.protocol.event.Avatar
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The home screen's states for the UX review (synthetic data only): light + dark × default + largest font, one phone
 * size, plus Spanish in range. Renders the registered card surface [CardSurface.APP_PANEL] through the real renderer.
 * Images go to build/outputs/roborazzi (copied to the review folder by hand; no goldens are committed).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class HomeGallery {
    @get:Rule val compose = createComposeRule()

    private val surface = CardSurface.APP_PANEL

    private val juggluco = SourceSpec(Person.Yours, SourceKind.PhoneApp)
    private val libreLinkUp = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)

    private fun ui(
        glucose: GlucoseState,
        banner: BannerKind? = null,
        withTreatments: Boolean = false,
        problems: Int = 0,
        phoneApp: PhoneAppProblem? = null,
        moveOffered: Boolean = false,
        dexcom: DexcomHome? = null,
    ): HomeUiState {
        val look = homeLook(glucose, NOW, GlucoseUnit.MGDL)
        val treatments =
            if (withTreatments) {
                listOf(Samples.treatment("a", TreatmentKind.Carbs, 30.0, 25), Samples.treatment("b", TreatmentKind.RapidInsulin, 4.5, 30))
            } else {
                emptyList()
            }
        return HomeUiState(
            glucose = glucose,
            now = NOW,
            look = look,
            reason = NoDataReason.of(glucose, look, NOW, phoneApp, moveOffered, dexcom = dexcom),
            banner = banner,
            firstProblem = AlertReadiness(setOf(AlertRequirement.ExactAlarm)).firstProblem,
            nextSetupStep = "Alert thresholds",
            dataProblems =
                List(
                    problems,
                ) { DataProblem(DamagedStore.Settings, "settings", "SerializationException", "settings.corrupt.json", NOW) },
            treatments = treatments,
            undo = null,
        )
    }

    private val since40 = UndatedNumber(NOW.minusSeconds(2400), 39)

    private fun dexcomG7(
        health: DexcomHealth,
        since: Instant? = null,
    ) = DexcomHome(health, "Dexcom G7", "Quick Glance", since, shows = null)

    private fun pastEndSameNumber(s: GlucoseState): GlucoseState {
        val word = NOW.plusSeconds(600)
        return s.copy(
            spec = SourceSpec(Person.Yours, SourceKind.DexcomApp),
            sensor = SensorState.PastEnd(NOW.minusSeconds(3_600), shownUntil = word),
            undated = Undated(readingAt = s.latest!!.t, sameUntil = word),
            alerts = AlertUiState(shownUntil = word),
        )
    }

    private fun possibleLow(
        low: HeldLow,
        ageMin: Long = 5,
    ) = Samples
        .wearer(ageMin = ageMin)
        .copy(spec = SourceSpec(Person.Yours, SourceKind.DexcomApp), alerts = AlertUiState(heldLow = low))

    private val quietAlerts =
        AlertUiState(
            quiet =
                listOf(
                    AlertQuietSide("low", true, AlertQuietReason.Muted, NOW.plus(Duration.ofMinutes(25)), 0, true),
                    AlertQuietSide("falling_fast", true, null, null, 30, true),
                ),
        )

    private val states: List<Pair<String, HomeUiState>> by lazy {
        val follower = Samples.wearer().copy(spec = SourceSpec.TheirSukrara, link = LinkState("Ana", NOW.minusSeconds(40)))
        listOf(
            "in-range" to ui(Samples.wearer(), withTreatments = true),
            "low" to ui(Samples.wearer(last = 62)),
            "high" to ui(Samples.wearer(last = 256)),
            "stale-6min" to ui(Samples.wearer(ageMin = 6)),
            "stale-25min" to ui(Samples.wearer(ageMin = 25)),
            "no-sensor-yet" to ui(Samples.noSensorYet()),
            "setup-incomplete" to ui(GlucoseState.Initial),
            "warming-up" to ui(Samples.wearer(ageMin = 25, sensor = SensorState.WarmingUp(NOW.plus(Duration.ofMinutes(42))))),
            // a new sensor's first 12 h: the note under the card
            "sensor-early" to ui(Samples.wearer(sensor = SensorState.Active(NOW.plus(Duration.ofDays(15)).minus(Duration.ofHours(3))))),
            "sensor-ended" to ui(Samples.wearer(ageMin = 25, sensor = SensorState.Ended)),
            // past its end and still sending (#343): the value with Replace sensor, how long under the card
            "sensor-past-end" to ui(Samples.wearer(sensor = SensorState.PastEnd(NOW.minus(Duration.ofMinutes(9))))),
            // it has just said that it ended: its last value with the Ended · Replace sensor pill
            "sensor-ended-sending" to ui(Samples.wearer(sensor = SensorState.Ended)),
            "bluetooth-off" to ui(Samples.wearer(ageMin = 25, sensor = SensorState.BluetoothOff)),
            // Juggluco as the source: its own reasons, never the sensor's
            "juggluco-missing" to ui(Samples.wearer(ageMin = 25).from(juggluco), phoneApp = PhoneAppProblem.Missing),
            "juggluco-silent" to ui(Samples.wearer(ageMin = 25).from(juggluco)),
            // LibreLinkUp's sensor ended: replaced in the Libre app
            "sensor-ended-librelinkup" to ui(Samples.wearer(ageMin = 25, sensor = SensorState.Ended).copy(spec = libreLinkUp)),
            "core-missing" to ui(Samples.wearer(sensor = SensorState.CoreMissing)),
            "clock-behind" to
                ui(Samples.wearer(ageMin = 8).copy(clockBehind = ClockBehind(NOW.plus(Duration.ofMinutes(12)), Duration.ofMinutes(12)))),
            "sensor-taken-over" to ui(Samples.wearer(ageMin = 25, sensor = SensorState.ActionNeeded(SensorAction.TakeOver))),
            "scan-needed" to ui(Samples.wearer(ageMin = 25, sensor = SensorState.ActionNeeded(SensorAction.ScanSensor))),
            "monitoring-stopped" to
                ui(
                    Samples.wearer(ageMin = 25).copy(service = ServiceState.Stopped(StopReason.StartDenied)),
                    banner = BannerKind.MonitoringStopped,
                ),
            "wearer-silent" to
                ui(
                    Samples
                        .wearer(
                            ageMin = 30,
                        ).copy(spec = SourceSpec.TheirSukrara, link = LinkState("Ana", NOW.minus(Duration.ofMinutes(30)))),
                ),
            "link-revoked" to ui(follower.copy(link = LinkState("Ana", NOW.minus(Duration.ofMinutes(5)), revoked = true))),
            "follower" to ui(follower),
            // THE VERSION RULE: the wearer's readings are of another version (this app older / the wearer's older)
            "follower-update" to ui(follower.copy(link = LinkState("Ana", NOW.minusSeconds(40), update = LinkUpdate.ThisApp))),
            "follower-update-wearer" to ui(follower.copy(link = LinkState("Ana", NOW.minusSeconds(40), update = LinkUpdate.Wearer))),
            "muted" to ui(Samples.wearer().copy(alerts = AlertUiState(mutedUntil = NOW.plus(Duration.ofMinutes(72))))),
            // a muted low side and slowed falling-fast reminders: one chip each under the card
            "quiet-chips" to ui(Samples.wearer().copy(alerts = quietAlerts)),
            "alerts-unreliable" to ui(Samples.wearer(), banner = BannerKind.AlertsUnreliable),
            "finish-setup" to ui(Samples.wearer(), banner = BannerKind.FinishSetup),
            // docs/40: Bluetooth sharing on, someone follows, Nearby devices doesn't cover it: Allow / Turn off
            "feature-blocked" to
                ui(Samples.wearer(), banner = BannerKind.FeatureBlocked).copy(blockedFeature = BlockedFeature.BluetoothSharing),
            // a follower's Bluetooth (no switch): Allow, and the close
            "feature-blocked-follower" to
                ui(Samples.wearer(), banner = BannerKind.FeatureBlocked).copy(blockedFeature = BlockedFeature.BluetoothFollowing),
            "not-saving" to ui(Samples.wearer(), banner = BannerKind.NotSaving).copy(unsaved = StorageTrouble.Full),
            "data-problem" to ui(Samples.wearer(), banner = BannerKind.DataProblem, problems = 1),
            "profile-not-backed-up" to
                ui(Samples.wearer(), banner = BannerKind.NotBackedUp)
                    .copy(profile = HomeProfile("Núria", Avatar.v1(0, "drop", 45, 3), followers = 2)),
            "profile-no-name" to ui(Samples.wearer()).copy(profile = HomeProfile("", null, followers = 0)),
            // one of the two followers' devices connected over Bluetooth now
            "profile-nearby" to
                ui(Samples.wearer(), withTreatments = true)
                    .copy(profile = HomeProfile("Núria", Avatar.v1(0, "drop", 45, 3), followers = 2, nearby = 1)),
            // how the wearer's readings come to this follower's phone now
            "follower-nearby" to ui(follower).copy(followPath = LinkPath.Nearby),
            "follower-internet" to ui(follower).copy(followPath = LinkPath.Internet),
            "follower-offline" to ui(follower).copy(followPath = LinkPath.Offline),
            // docs/56: a low nobody can date, before any other warning; an old one the app still shows; its alert muted
            "possible-low" to
                ui(
                    possibleLow(HeldLow("very_low", UndatedNumber(NOW, 39), 30)),
                    banner = BannerKind.AlertsUnreliable,
                    dexcom = dexcomG7(DexcomHealth.Waiting),
                ),
            "possible-low-lasts" to
                ui(possibleLow(HeldLow("very_low", since40, 30, still = true), ageMin = 40), dexcom = dexcomG7(DexcomHealth.Unchanged)),
            "possible-low-muted" to
                ui(
                    possibleLow(HeldLow("very_low", since40, 30, still = true, quiet = true), ageMin = 40),
                    dexcom = dexcomG7(DexcomHealth.Unchanged),
                ),
            // past an end typed in by hand, the Dexcom app still shows the number (SPEC §10): no word of *Sensor ended* yet
            "past-end-same-number" to
                Samples.wearer(ageMin = 25).let {
                    ui(pastEndSameNumber(it), dexcom = dexcomG7(DexcomHealth.Unchanged, it.latest!!.t))
                },
            "clinic-banner" to ui(Samples.wearer(), banner = BannerKind.ShareWithClinic),
            // it crashed and works again (#312)
            "crash-banner" to
                ui(Samples.wearer(), banner = BannerKind.StoppedOnce)
                    .copy(crash = CrashNews(NOW.minusSeconds(480), NOW.minusSeconds(420), "a1")),
            // an update that lost the pump: which one, and what is missing meanwhile
            "choose-pump-banner" to
                ui(Samples.wearer(), banner = BannerKind.ChoosePump).copy(choosePump = PumpTip(PumpSystem.Omnipod5)),
            "guide-banner" to ui(Samples.wearer(), banner = BannerKind.LearnTheCard),
            "updates-banner" to ui(Samples.wearer(), banner = BannerKind.TurnOnUpdates),
            // a watch app of another payload version: the update notice (the Garmin page's own); "Sukrara" is the watch app
            "garmin-update-banner" to
                ui(Samples.wearer(), banner = BannerKind.GarminUpdate)
                    .copy(garminUpdate = GarminUpdateTip("Descent Mk3i 43mm", "app", DsR.string.ds_source_short_sukrara, newer = false)),
            "garmin-update-banner-newer" to
                ui(Samples.wearer(), banner = BannerKind.GarminUpdate)
                    .copy(garminUpdate = GarminUpdateTip("Descent Mk3i 43mm", "app", DsR.string.ds_source_short_sukrara, newer = true)),
            // docs/48: a follower's Sukrara is newer than this wearer's (its version notice), or someone joining's
            "sharing-update-banner" to
                ui(Samples.wearer(), banner = BannerKind.SharingUpdate).copy(sharingUpdate = SharingUpdateTip(listOf("Mom"), false)),
            "sharing-update-banner-invitee" to
                ui(Samples.wearer(), banner = BannerKind.SharingUpdate).copy(sharingUpdate = SharingUpdateTip(emptyList(), true)),
            "widget-banner" to ui(Samples.wearer(), banner = BannerKind.AddWidget),
            // the launcher can't place it from the app: the hand-made way, no button (Close is the exit)
            "widget-banner-manual" to ui(Samples.wearer(), banner = BannerKind.AddWidget).copy(widgetPinnable = false),
            "libreview-marks" to
                ui(Samples.wearer(), withTreatments = true).copy(marks = mapOf("a" to UploadMark.Uploaded, "b" to UploadMark.Pending)),
            "libreview-behind" to
                ui(Samples.wearer(), banner = BannerKind.ClinicUploadBehind).copy(clinicBehind = NOW.minus(Duration.ofHours(3))),
            "libreview-stopped" to ui(Samples.wearer(), withTreatments = true).copy(marks = mapOf("a" to UploadMark.Stopped)),
            // #213: LibreLinkUp is the source and the Libre app uploads: the entry waits, nothing is wrong
            "libreview-waits-libre-app" to
                ui(Samples.wearer(), withTreatments = true).copy(marks = mapOf("a" to UploadMark.WaitsForLibreApp)),
            // docs/45: LibreView's maintenance, an expected wait: its end, the quiet ways out (the sensor only where
            // MoveRules allow it), and a window ahead under the card
            "maintenance" to
                ui(
                    Samples.wearer(ageMin = 25).from(libreLinkUp).copy(
                        source =
                            SourceStatus.Interrupted(
                                NOW.minus(Duration.ofMinutes(25)),
                                SourceProblem.Maintenance,
                                NOW.plus(Duration.ofMinutes(35)),
                            ),
                    ),
                    moveOffered = true,
                ),
            "maintenance-open" to
                ui(
                    Samples.wearer(ageMin = 25).from(libreLinkUp).copy(
                        source = SourceStatus.Interrupted(NOW.minus(Duration.ofMinutes(25)), SourceProblem.Maintenance),
                    ),
                ),
            "maintenance-ahead" to
                ui(Samples.wearer().copy(spec = libreLinkUp))
                    .copy(maintenanceAhead = MaintenanceWindow(NOW.plus(Duration.ofHours(10)), NOW.plus(Duration.ofHours(11)))),
            // #268: LibreLinkUp from the Libre 3 app for days: home's move tip, and the sensor's end offering Sukrara
            "move-tip" to ui(Samples.wearer().copy(spec = libreLinkUp), banner = BannerKind.MoveToSukrara),
            // the main metric lacks readings (a new MiniMed source): CareLink keeps the last 90 days
            "history-tip" to
                ui(Samples.wearer().copy(spec = SourceSpec(Person.Yours, SourceKind.MiniMed)), banner = BannerKind.BringBackHistory)
                    .copy(historyPlace = HistoryPlace.CareLink),
            "move-sensor-ended" to ui(Samples.wearer(sensor = SensorState.Ended).copy(spec = libreLinkUp), moveOffered = true),
            // docs/45: the Libre app stopped uploading right after Sukrara's LibreView sign-in beside it
            "libreview-libre-app-stopped" to
                ui(Samples.wearer(), banner = BannerKind.LibreAppStopped).copy(libreAppStopped = NOW.minus(Duration.ofMinutes(12))),
        )
    }

    private fun gallery(
        dark: Boolean,
        fontScale: Float,
        only: List<String>? = null,
        prefix: String = "",
    ) {
        // the card's rounded face, as the app loads it at start (App.onCreate)
        RoundedFont.init(ApplicationProvider.getApplicationContext())
        var current by mutableStateOf(states.first().second)
        compose.mainClock.autoAdvance = true
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalInspectionMode provides true,
            ) {
                SukraraTheme(dark = dark, dynamic = false) { HomeContent(current, HomeCallbacks()) }
            }
        }
        val theme = if (dark) "dark" else "light"
        val font = if (fontScale > 1f) "font2x" else "font1x"
        states.filter { only == null || it.first in only }.forEach { (name, state) ->
            current = state
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-$prefix$name-$theme-$font.png")
        }
    }

    @Test fun lightDefault() = gallery(dark = false, fontScale = 1f)

    @Test fun darkDefault() = gallery(dark = true, fontScale = 1f)

    @Test fun lightLargest() = gallery(dark = false, fontScale = 2f)

    @Test fun darkLargest() = gallery(dark = true, fontScale = 2f)

    @Test
    @Config(qualifiers = "es")
    fun spanishInRange() = gallery(dark = true, fontScale = 1f, only = listOf("in-range", "no-sensor-yet"), prefix = "es-")

    /** docs/56: what the Dexcom app's source says beside the card, in Spanish at both sizes. */
    @Test
    @Config(qualifiers = "es")
    fun spanishDexcomApp() =
        gallery(
            dark = false,
            fontScale = 1f,
            only = listOf("possible-low", "possible-low-lasts", "possible-low-muted", "past-end-same-number"),
            prefix = "es-",
        )

    @Test
    @Config(qualifiers = "es")
    fun spanishSharing() =
        gallery(
            dark = false,
            fontScale = 1f,
            only = listOf("profile-nearby", "follower-nearby", "follower-offline", "follower-update", "follower-update-wearer"),
            prefix = "es-",
        )

    /** A small phone at the largest font: a safety banner must be on screen without scrolling (ux-batch1 F2). */
    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun smallPhoneSafetyBanner() =
        gallery(dark = false, fontScale = 2f, only = listOf("alerts-unreliable", "monitoring-stopped"), prefix = "360x640-")

    /**
     * A chip opens its side's ways out: the line, *Unmute*, *Change to* lengths; a length changes the mute and the
     * card's TalkBack actions carry the same exits (and *Mute alerts*).
     */
    @Test fun quietSheetFromAChip() {
        val asked = mutableListOf<HomeAlertAction>()
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                HomeContent(ui(Samples.wearer().copy(alerts = quietAlerts)), HomeCallbacks(onAlert = { asked += it }))
            }
        }
        compose.onNodeWithText("Lows muted · 25 min left").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("quiet-sheet").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-quiet-sheet-light-font1x.png")
        compose.onNode(hasText("1h") or hasText("1 h")).performClick()
        compose.onNodeWithText("Unmute").performClick()
        check(asked == listOf(HomeAlertAction.MuteSide("low", 60), HomeAlertAction.EndQuiet("low"))) { "$asked" }
    }

    /** The home *Mute alerts* control opens the lengths; choosing one mutes for it. */
    @Test fun muteAlertsFromHome() {
        val asked = mutableListOf<HomeAlertAction>()
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                HomeContent(ui(Samples.wearer()), HomeCallbacks(onAlert = { asked += it }))
            }
        }
        compose.onNodeWithTag("mute-alerts").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-mute-dialog-light-font1x.png")
        compose.onNodeWithText("Until you turn it off").performClick()
        check(asked == listOf(HomeAlertAction.MuteAll(null))) { "$asked" }
    }

    /** A failed alert step (the runtime's `failedSteps`, through the checklist) is a safety banner whose action opens the report. */
    @Test fun aFailedAlertStepShowsTheBannerWithReportProblem() {
        val asked = mutableListOf<HomeAction>()
        val readiness = AlertReadiness(setOf(AlertRequirement.AlertDelivery), failedSteps = setOf("Notify:level"))
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                HomeContent(
                    ui(
                        Samples.wearer(),
                        banner = BannerKind.AlertsUnreliable,
                    ).copy(firstProblem = readiness.firstProblem, readiness = readiness),
                    HomeCallbacks(onFix = { error("a failed step has no Android screen: $it") }, onAction = { asked += it }),
                )
            }
        }
        compose.onNodeWithText("Android refused an alert step. Sukrara tries again with every reading.").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-alert-step-failed-light-font1x.png")
        compose.onNodeWithText("Report problem").performClick()
        compose.waitForIdle()
        assertEquals(listOf<HomeAction>(HomeAction.ReportProblem), asked)
    }

    /**
     * A silenced alert category (schema `alerts.quietHidden`): the safety banner offers *Hide warning* beside *Fix*;
     * hiding confirms with a snackbar whose *Undo* shows it again.
     */
    @Test fun aSilencedAlertCategoryCanBeHiddenWithUndo() {
        val readiness = AlertReadiness(setOf(AlertRequirement.AlertChannel))
        val hides = mutableListOf<Boolean>()
        var dark by mutableStateOf(false)
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                HomeContent(
                    ui(Samples.wearer(), banner = BannerKind.AlertsUnreliable)
                        .copy(firstProblem = readiness.firstProblem, readiness = readiness),
                    HomeCallbacks(onHideQuietWarning = { hides += it }),
                )
            }
        }
        compose.onNodeWithText("An alert category is silenced in Android's settings.").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-alert-channel-light-font1x.png")
        dark = true
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-alert-channel-dark-font1x.png")
        compose.onNodeWithText("Hide warning").performClick()
        compose.waitForIdle()
        check(hides == listOf(true)) { hides }
        compose.onNodeWithText("Warning hidden. Settings › Alert reliability shows it again.").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-alert-channel-hidden-dark-font1x.png")
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        check(hides == listOf(true, false)) { hides }
    }

    /** An alert whose own notification couldn't be shown (it went out plain) is the banner's first line, with Copy report. */
    @Test fun anAlertThatCouldntBeShownShowsTheBannerWithReportProblem() {
        val asked = mutableListOf<HomeAction>()
        val readiness = AlertReadiness(setOf(AlertRequirement.AlertShown), failedSteps = setOf("Show:level NotFoundException"))
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                HomeContent(
                    ui(
                        Samples.wearer(),
                        banner = BannerKind.AlertsUnreliable,
                    ).copy(firstProblem = readiness.firstProblem, readiness = readiness),
                    HomeCallbacks(onFix = { error("an alert that wasn't shown has no Android screen: $it") }, onAction = { asked += it }),
                )
            }
        }
        compose.onNodeWithText("An alert couldn't be shown, so Sukrara showed it plain. It tries the full alert again.").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-alert-not-shown-light-font1x.png")
        compose.onNodeWithText("Report problem").performClick()
        compose.waitForIdle()
        assertEquals(listOf<HomeAction>(HomeAction.ReportProblem), asked)
    }

    @Test fun dataProblemScreen() {
        compose.setContent {
            SukraraTheme(dark = true, dynamic = false) {
                DataProblemScreen(
                    listOf(
                        DataProblem(DamagedStore.Settings, "alerts", "SerializationException", "settings.corrupt-1767.json", NOW),
                        DataProblem(DamagedStore.History, "sukrara.db", "sqlite corruption", null, NOW),
                    ),
                    onCopyReport = {},
                    onAcknowledge = {},
                    onBack = {},
                    onOpenAlertSettings = {},
                )
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-data-problem-screen-dark-font1x.png")
        check(surface == CardSurface.APP_PANEL)
    }
}
