// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.motion.ScreenMotion
import app.mauri.sukrara.feature.settings.QuietKind
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.feature.settings.graph.MetricSlot
import app.mauri.sukrara.feature.sharing.setup.SetupStep
import app.mauri.sukrara.graph.GraphPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every screen of the app (docs/FEATURES.md "Screen motion", #341), found through the sealed types, so a new one that
 * isn't here fails: its motion (only the setup walk fades through), the pages it is under, and where Back goes.
 */
class ScreenMotionTest {
    /** One or more of each class of [AppRoute] but [SettingsKey]. */
    private val screens: List<AppRoute> =
        listOf(
            HomeRoute,
            SetupRoute,
            SharingRoute,
            ShareRoute,
            InviteHereRoute("https://sukrara.mauri.app/join#x"),
            ProfileRoute,
            NearbyRoute,
            BackupRoute,
            ReplaceIdentityRoute,
            DataProblemsRoute,
            AppsRoute,
            NightscoutUploadRoute,
            ExportRoute,
            ExportAllRoute,
            ImportRoute,
            ImportLibreViewRoute,
            TreatmentsRoute,
            PumpRoute,
            LibreViewRoute,
            TidepoolRoute,
            MedtrumRoute,
            Omnipod5Route,
            NightscoutApiRoute,
            BroadcastsRoute,
            GarminRoute,
            GarminWatchRoute(1, "Watch"),
            GarminWatchRoute(1, "Watch", page = "x"),
            XdripRoute,
            HealthConnectRoute,
            NewSensorKey,
            LibreViewSignInKey,
            SensorSettingsKey,
            ChooseSensorKey,
            MoveBackKey,
            KeepHereKey,
            SourceKey,
            SourceServiceKey,
            ConnectPumpKey(PumpSystem.Aaps.id),
            CareLinkKey,
        ) + SetupStep.entries.map { SetupStepRoute(it) }

    /** One or more of each class of [SettingsRoute]. */
    private val settings: List<SettingsRoute> =
        listOf(
            SettingsRoute.AlertKindPage(AlertKind.LOW),
            SettingsRoute.NightKindPage(AlertKind.VERY_LOW),
            SettingsRoute.QuietRulePage(QuietKind.AfterCarbs),
            SettingsRoute.PartPage(GraphPart.SENSOR),
            SettingsRoute.MetricPage(MetricSlot.Main),
            SettingsRoute.MetricPage(MetricSlot.Third),
            SettingsRoute.Pen("ABC123"),
            SettingsRoute.PenModel("ABC123"),
            SettingsRoute.PenDoses("ABC123", review = true),
            SettingsRoute.SetBrand("x"),
            SettingsRoute.OneSet("x"),
        ).let { made -> made + SettingsRoute::class.java.permittedSubclasses.mapNotNull { it.instance() as SettingsRoute? } }

    private val all = screens + settings.map(SettingsKey::of)

    /** A `data object`'s one instance; null for a class. */
    private fun Class<*>.instance(): Any? = fields.firstOrNull { it.name == "INSTANCE" }?.get(null)

    @Test fun `every screen there is is checked here`() {
        val missing = AppRoute::class.java.permittedSubclasses.toSet() - all.map { it.javaClass }.toSet()
        assertEquals("add it to `screens`", emptySet<Class<*>>(), missing)
        val pages = SettingsRoute::class.java.permittedSubclasses.toSet() - settings.map { it.javaClass }.toSet()
        assertEquals("add it to `settings`", emptySet<Class<*>>(), pages)
    }

    @Test fun `only the setup walk fades through, every other screen is a page with the back gesture`() {
        for (r in all) assertEquals("$r", if (r == SetupRoute) ScreenMotion.FadeThrough else ScreenMotion.Page, screenMotion(r))
    }

    @Test fun `a settings page is the same one after the process was restored`() {
        for (r in settings) assertEquals(r, SettingsKey.of(r).route())
    }

    @Test fun `every screen is under others, up to home`() {
        for (r in all - HomeRoute) {
            val path = generateSequence(r) { parentOf(it) }.take(10).toList()
            assertEquals("$path", HomeRoute, path.last())
            assertEquals("$path goes round", path.size, path.toSet().size)
            if (r is SettingsKey) assertTrue("$path", r == path[path.size - 2] || SettingsKey.of(SettingsRoute.Overview) in path)
        }
    }

    private fun stack(vararg routes: AppRoute) = AppBackStack(NavBackStack<NavKey>(*routes))

    private val overview = SettingsKey.of(SettingsRoute.Overview)

    @Test fun `Back returns to the page a page was opened from`() {
        val s = stack(HomeRoute, overview, SourceKey, SensorSettingsKey)
        // Sensor's link to Source, with Source also under it: its own Back closes it, not the one below
        s.push(SourceKey)
        s.pop(SourceKey)
        assertEquals(listOf(HomeRoute, overview, SourceKey, SensorSettingsKey), s.routes)
        s.push(SourceKey)
        s.push(SourceKey)
        s.pop(s.last())
        assertEquals(listOf(HomeRoute, overview, SourceKey, SensorSettingsKey), s.routes)
        repeat(9) { s.pop(s.last()) }
        assertEquals(listOf<AppRoute>(HomeRoute), s.routes)
        s.pop(HomeRoute)
        assertEquals(listOf<AppRoute>(HomeRoute), s.routes)
    }

    @Test fun `a page asked for from outside has its own pages under it, wherever Sukrara was`() {
        val pen = SettingsKey.of(SettingsRoute.PenDoses("A", review = true))
        val path = listOf(HomeRoute, overview) + listOf(SettingsRoute.Pens, SettingsRoute.Pen("A")).map(SettingsKey::of) + pen
        for (open in listOf(stack(HomeRoute), stack(HomeRoute, PumpRoute), stack(HomeRoute, overview, SourceKey))) {
            open.openFromOutside(pen)
            assertEquals(path, open.routes)
        }
        val garmin = stack(HomeRoute)
        garmin.openFromOutside(GarminRoute)
        assertEquals(listOf(HomeRoute, overview, AppsRoute, GarminRoute), garmin.routes)
    }

    @Test fun `over something half-way it opens on top, and Back returns there`() {
        val s = stack(HomeRoute, SetupRoute, NewSensorKey)
        s.openFromOutside(PumpRoute)
        assertEquals(listOf(HomeRoute, SetupRoute, NewSensorKey, PumpRoute), s.routes)
        s.pop(PumpRoute)
        assertEquals(NewSensorKey, s.last())
        // alert levels changed and not confirmed yet, a set's own page before its Save
        for (draft in listOf(SettingsRoute.ThresholdReview, SettingsRoute.OneSet("x")).map(SettingsKey::of)) {
            val open = stack(HomeRoute, overview, draft)
            open.openFromOutside(PumpRoute)
            assertEquals(listOf(HomeRoute, overview, draft, PumpRoute), open.routes)
        }
    }

    /** *Open Sukrara* on an alarm's page (#368). */
    @Test fun `the glucose closes the pages over home, never something half-way`() {
        val s = stack(HomeRoute, overview, SourceKey)
        s.showHome()
        assertEquals(listOf(HomeRoute), s.routes)
        s.showHome()
        assertEquals(listOf(HomeRoute), s.routes)
        val setup = stack(HomeRoute, SetupRoute, NewSensorKey)
        setup.showHome()
        assertEquals(listOf(HomeRoute, SetupRoute, NewSensorKey), setup.routes)
    }
}
