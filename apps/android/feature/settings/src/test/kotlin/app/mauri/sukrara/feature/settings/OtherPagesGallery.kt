// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.AppBuild
import app.mauri.sukrara.core.model.LockAppearance
import app.mauri.sukrara.core.model.LockBackground
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.PenCheck
import app.mauri.sukrara.core.model.PenInfo
import app.mauri.sukrara.core.model.RootAccess
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.UpdateState
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.designsystem.alerts.PumpApp
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.graph.WatchSettingsContent
import app.mauri.sukrara.feature.settings.guide.GuideContent
import app.mauri.sukrara.feature.settings.guide.GuidesContent
import app.mauri.sukrara.feature.settings.lock.LockScreenContent
import app.mauri.sukrara.feature.settings.lock.LockWidgetUi
import app.mauri.sukrara.feature.settings.pens.PenDetectionContent
import app.mauri.sukrara.feature.settings.pens.PensContent
import app.mauri.sukrara.feature.settings.pens.PensUi
import app.mauri.sukrara.feature.settings.pens.PensViewModel
import app.mauri.sukrara.feature.settings.pens.pensGreyed
import app.mauri.sukrara.feature.settings.root.RootActions
import app.mauri.sukrara.feature.settings.root.RootContent
import app.mauri.sukrara.feature.settings.root.RootUi
import app.mauri.sukrara.feature.settings.sensorend.SensorEndActions
import app.mauri.sukrara.feature.settings.sensorend.SensorEndContent
import app.mauri.sukrara.feature.settings.sensorend.SensorEndPrefs
import app.mauri.sukrara.feature.settings.sets.AddSetContent
import app.mauri.sukrara.feature.settings.sets.CustomSetContent
import app.mauri.sukrara.feature.settings.sets.InfusionSetActions
import app.mauri.sukrara.feature.settings.sets.InfusionSetContent
import app.mauri.sukrara.feature.settings.sets.InfusionSetUi
import app.mauri.sukrara.feature.settings.sets.MySetsActions
import app.mauri.sukrara.feature.settings.sets.MySetsContent
import app.mauri.sukrara.feature.settings.sets.SetBrandContent
import app.mauri.sukrara.feature.settings.sets.SetContent
import app.mauri.sukrara.feature.settings.source.RoundIcons
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.graph.WatchDisplay
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset

/**
 * The settings pages no other gallery draws, whole and with made-up data, for a person to look at: the infusion set's and
 * its list's, the pens', the guides' and the alerts' second pages, in English light and Spanish dark, the longest also in
 * the largest text. Nothing is committed (build/outputs/roborazzi/pages).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h2600dp-xhdpi", shadows = [RoundIcons::class])
class OtherPagesGallery {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-16T19:00:00Z")
    private val mine =
        listOf(MySet("minimed-extended", 7), MySet("minimed-mio-advance", 3), MySet("own-1a2b3c4d", 4, "The blue one", "grip"))

    @Before fun ready() {
        ClockText.hour24Source = { true }
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After fun clockBack() {
        ClockText.hour24Source = null
    }

    private fun set(
        daysAgo: Long?,
        sets: List<MySet> = mine,
    ): InfusionSetUi {
        val entry =
            daysAgo?.let {
                val at = now.minusSeconds(it * 86_400)
                Treatment(
                    "s1",
                    TreatmentKind.SiteChange,
                    0.0,
                    at,
                    modifiedAt = at,
                    origin = TreatmentOrigin.Phone,
                    site = SiteSet(sets[0].id, 7),
                )
            }
        return InfusionSetUi(
            now = now,
            pump = PumpState(status = PumpStatus(now.epochSecond, model = "minimed_780g")),
            treatments = listOfNotNull(entry),
            params = PumpParams(zone = ZoneOffset.UTC, sets = SetConfig(sets)),
            choice = SetChoice(sets, sets.firstOrNull()?.id),
            editable = entry,
            sensorEnd = now.plusSeconds(9 * 86_400),
        )
    }

    @Composable
    private fun Set(ui: InfusionSetUi) = InfusionSetContent(ui, null, InfusionSetActions(), {}, zone = ZoneOffset.UTC)

    private val pens = PensViewModel(InMemorySettingsRepository(), null)
    private val rules = listOf(2.0, 5.0, 10.0, 15.0, 6.0, 30.0, 1.0, 20.0)
    private val pen =
        PenInfo(
            serial = "SYNTH1",
            name = "NovoPen 6",
            model = "NovoPen 6",
            kind = "rapid",
            since = now.epochSecond - 30 * 86_400,
            first = now.epochSecond - 30 * 86_400,
            lastScan = now.epochSecond - 7_200,
            older = 0,
            returningSince = null,
            untested = false,
            check = PenCheck.Ok,
            opened = true,
            held = null,
        )
    private val alerts = AlertsUi(AlertSettings(), AlertUiState(), pumpRows = true, sources = true, highCheck = true)
    private val noPump = alerts.copy(sources = false, highCheck = false)
    private val night = alerts.copy(settings = AlertSettings().turnNight(true).withNightRule(AlertKind.LOW) { it.copy(threshold = 80.0) })

    /** A day of one's own and no night yet (#405): the page shows what it would start with. */
    private val nightNever =
        AlertSettings().let { s ->
            alerts.copy(
                settings =
                    s
                        .withRule(AlertKind.LOW, s.rule(AlertKind.LOW).copy(threshold = 80.0, repeatMin = 15, alarm = true))
                        .withRule(AlertKind.HIGH, s.rule(AlertKind.HIGH).copy(on = false)),
            )
        }
    private val nightFirst = nightNever.copy(settings = nightNever.settings.turnNight(true))

    /** An alert's page by day while night alerts are on: a night of one's own, and a follower's who never set one here. */
    @Composable
    private fun ByDay(kind: AlertKind, alarm: Boolean, theirNight: Boolean) {
        val own =
            AlertSettings()
                .let {
                    if (theirNight) {
                        it
                    } else {
                        it.turnNight(
                            true,
                        )
                    }
                }.let { it.withRule(kind, it.rule(kind).copy(alarm = alarm)) }
        AlertKindContent(
            kind,
            alerts.copy(
                settings = own.copy(night = own.nightOrDay.copy(on = true)),
                mirrored = theirNight,
                follower = theirNight,
                nightSetHere = own.night.isSet,
            ),
            FakeClock(now),
            AlertKindActions(),
        ) {}
    }

    private val pages: Map<String, @Composable () -> Unit> =
        mapOf(
            "set" to { Set(set(2)) },
            "set-late" to { Set(set(9)) },
            "set-none" to { Set(set(null, emptyList())) },
            "set-no-pump" to { Set(set(2).copy(hasPump = false)) },
            "set-follower" to { Set(set(2).copy(wearer = false, canLog = false, editable = null)) },
            "my-sets" to { MySetsContent(set(2), null, MySetsActions(), {}) },
            "my-sets-none" to { MySetsContent(set(null, emptyList()), null, MySetsActions(), {}) },
            "add-set" to { AddSetContent(set(2), null, MySetsActions(), {}) },
            "add-set-brands" to { SetBrandContent(null, set(2), null, MySetsActions(), {}) },
            "add-set-brand" to { SetBrandContent("Tandem", set(2), null, MySetsActions(), {}) },
            "custom-set" to { CustomSetContent(mine[2], set(2), MySetsActions(), {}, zone = ZoneOffset.UTC) },
            "custom-set-new" to { CustomSetContent(null, set(2), MySetsActions(), {}, zone = ZoneOffset.UTC) },
            "set-detail" to
                { SetContent(mine[0], PumpSets.set("minimed-extended")!!, set(2), MySetsActions(), {}, zone = ZoneOffset.UTC) },
            "pens" to { PensContent(PensUi("on", false, rules, listOf(pen)), pens, {}) },
            "pens-none" to { PensContent(PensUi("ask", false, rules), pens, {}) },
            "pens-follower" to { PensContent(PensUi("ask", false, rules), pens, {}, why = pensGreyed(false, SourceSpec.TheirSukrara)) },
            "pens-no-nfc" to { PensContent(PensUi("ask", false, rules), pens, {}, why = pensGreyed(false, SourceSpec.YourSensor)) },
            "pen-detection" to { PenDetectionContent(PensUi("on", false, rules), pens, {}) },
            "alerts-pump" to { AlertsSettingsContent(alerts, null, FakeClock(now, ZoneOffset.UTC), AlertsActions()) {} },
            "alerts-pen" to { AlertsSettingsContent(noPump, null, FakeClock(now, ZoneOffset.UTC), AlertsActions()) {} },
            "alert-sources-pen" to { AlertSourcesContent(noPump, {}, {}, app = null) },
            "alert-sources" to
                { AlertSourcesContent(alerts, {}, {}, app = PumpApp("com.medtronic.diabetes.minimedmobile.eu", "MiniMed Mobile")) },
            "night" to { NightAlertsContent(night, {}, {}, openSensorEnd = {}) {} },
            "night-never" to { NightAlertsContent(nightNever, {}, {}, openSensorEnd = {}) {} },
            "night-first" to { NightAlertsContent(nightFirst, {}, {}, openSensorEnd = {}) {} },
            "night-kind" to { NightKindContent(AlertKind.LOW, night, {}) {} },
            "alert-own-night" to { ByDay(AlertKind.LOW, alarm = true, theirNight = false) },
            "alert-their-night" to { ByDay(AlertKind.VERY_LOW, alarm = false, theirNight = true) },
            // the lock screen's looks, each drawn by the widget's own code, and the same page without root
            "lock" to { Lock(LockLook(), ModuleState.Active) },
            "lock-light-card" to { Lock(LockLook(LockBackground.CARD, LockAppearance.LIGHT), ModuleState.Active, pump = true) },
            "lock-no-root" to { Lock(LockLook(), ModuleState.Missing) },
            "root-none" to { RootContent(RootUi(false, SystemAccessState(module = ModuleState.Missing)), RootActions(), {}) },
            "root-off" to
                { RootContent(RootUi(false, SystemAccessState(rootSeen = true, module = ModuleState.Missing)), RootActions(), {}) },
            "root-asked-none" to {
                RootContent(RootUi(true, SystemAccessState(RootAccess.Missing, module = ModuleState.Missing)), RootActions(), {})
            },
            "root-on" to
                { RootContent(RootUi(true, SystemAccessState(RootAccess.Granted, module = ModuleState.Active)), RootActions(), {}) },
            // the example in a sensor's last hours: the ring of the last 8 h, and none yet with the last hour's
            "sensor-end" to { SensorEnd(8) },
            "sensor-end-1h" to { SensorEnd(1) },
            "watch" to { WatchSettingsContent("Venu 3", GraphConfig(), WatchDisplay(), {}, {}, {}) },
            "about" to { AboutContent("0.12.0", Distribution.GitHub, AppBuild.Release, UpdateState.Offline, null) {} },
            "quiet-insulin" to { QuietRuleContent(QuietKind.AfterInsulin, alerts, {}) {} },
            "quiet-falling" to { QuietRuleContent(QuietKind.FallingHigh, alerts, {}) {} },
        )

    @Composable
    private fun Lock(
        look: LockLook,
        module: ModuleState,
        pump: Boolean = false,
    ) = LockScreenContent(20.0, {}, {}, LockWidgetUi(true, look, SystemAccessState(module = module)), pump = pump)

    @Composable
    private fun SensorEnd(hours: Int) =
        SensorEndContent(
            SensorEndPrefs(SensorEndConfig(), hours, SensorState.Active(now.plusSeconds(86_400 + 3600))),
            now,
            SensorEndActions(),
            onBack = {},
        )

    private val symbols: Map<String, @Composable () -> Unit> =
        mapOf(
            "guides" to { GuidesContent({}, {}) },
            "symbols" to { GuideContent(true, GraphConfig(), {}) },
            "symbols-pen" to { GuideContent(false, GraphConfig(), {}) },
        )

    private fun all(
        tag: String,
        dark: Boolean,
        font: Float = 1f,
        only: Set<String> = pages.keys,
        from: Map<String, @Composable () -> Unit> = pages,
    ) {
        var page by mutableStateOf(only.first())
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, font),
                // the pumps' and apps' icons load at once
                LocalInspectionMode provides true,
            ) {
                SukraraTheme(dark = dark, dynamic = false) { key(page) { from.getValue(page)() } }
            }
        }
        for (p in only) {
            page = p
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/pages/$p-$tag-${if (dark) "dark" else "light"}.png")
        }
    }

    @Test fun english() = all("en", dark = false)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h2600dp-xhdpi")
    fun spanish() = all("es", dark = true)

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h6000dp-hdpi")
    fun symbolsEnglish() = all("en", dark = false, only = symbols.keys, from = symbols)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h6000dp-hdpi")
    fun symbolsSpanish() = all("es", dark = true, only = symbols.keys, from = symbols)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h3800dp-xhdpi")
    fun largestText() =
        all(
            "es-font2x",
            dark = false,
            2f,
            setOf("root-off", "set", "add-set", "alerts-pump", "night", "guides", "lock", "sensor-end"),
            pages + symbols,
        )
}
