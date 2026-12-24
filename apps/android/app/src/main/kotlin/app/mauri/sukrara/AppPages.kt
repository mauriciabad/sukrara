// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import app.mauri.sukrara.designsystem.motion.ScreenHost
import app.mauri.sukrara.designsystem.motion.ScreenMotion
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.feature.settings.search.OtherPage
import app.mauri.sukrara.feature.settings.search.SettingsIndex
import app.mauri.sukrara.feature.sharing.setup.SetupStep

/**
 * One of the app's screens. Sealed, so a new one says here what it is under ([parentOf]) before it compiles; [AppScreens]
 * gives it its motion, the back gesture and the back arrow (docs/FEATURES.md "Screen motion").
 */
sealed interface AppRoute : NavKey

/**
 * The page [route] is under in the menus (null: home, under nothing): where Back goes when it was opened from outside
 * ([AppBackStack.openFromOutside]). Opened from another page, Back returns to that one instead. No `else`.
 */
fun parentOf(route: AppRoute): AppRoute? =
    when (route) {
        HomeRoute -> {
            null
        }

        SetupRoute, NewSensorKey, DataProblemsRoute, TreatmentsRoute, PumpRoute, is InviteHereRoute, MoveBackKey, KeepHereKey,
        GlucoseRoute,
        -> {
            HomeRoute
        }

        SharingRoute, AppsRoute, SensorSettingsKey, SourceKey, ProfileRoute, BackupRoute -> {
            SettingsKey.of(SettingsRoute.Overview)
        }

        ShareRoute, NearbyRoute -> {
            SharingRoute
        }

        ReplaceIdentityRoute -> {
            BackupRoute
        }

        ExportRoute, ExportAllRoute, ImportRoute, ImportLibreViewRoute -> {
            SettingsKey.of(SettingsRoute.ImportExport)
        }

        HealthConnectImportRoute -> {
            ImportRoute
        }

        NightscoutUploadRoute, LibreViewRoute, TidepoolRoute, NightscoutApiRoute, BroadcastsRoute, GarminRoute, XdripRoute,
        HealthConnectRoute,
        -> {
            AppsRoute
        }

        is GarminWatchRoute -> {
            if (route.page == null) GarminRoute else route.copy(page = null)
        }

        LibreViewSignInKey -> {
            LibreViewRoute
        }

        ChooseSensorKey -> {
            SensorSettingsKey
        }

        SourceServiceKey, MedtrumRoute, Omnipod5Route, is ConnectPumpKey -> {
            SourceKey
        }

        CareLinkKey -> {
            SourceServiceKey
        }

        is SetupStepRoute -> {
            when (route.step) {
                SetupStep.Person, SetupStep.Source, SetupStep.Pump, SetupStep.Sensor -> SourceKey
                SetupStep.Identity -> SharingRoute
                else -> HomeRoute
            }
        }

        is SettingsKey -> {
            settingsParent(route.route())
        }
    }

private fun settingsParent(page: SettingsRoute): AppRoute =
    when {
        page == SettingsRoute.Overview -> HomeRoute
        SettingsIndex.inside(page) == OtherPage.Sensor -> SensorSettingsKey
        else -> SettingsKey.of(SettingsIndex.parent(page) ?: SettingsRoute.Overview)
    }

/** Home and the pages [route] is under, then [route]. */
fun pathTo(route: AppRoute): List<AppRoute> = generateSequence(route, ::parentOf).toList().reversed()

/**
 * How each screen comes and goes (docs/FEATURES.md "Screen motion"). The setup walk is a flow of its own over the app,
 * with no parent/child relation to what's under it: it fades through, as the PoC's onboarding did. Every other screen,
 * one setup step opened on its own too, is a page with another one under it: the Settings app's page motion.
 */
fun screenMotion(route: AppRoute): ScreenMotion = if (route == SetupRoute) ScreenMotion.FadeThrough else ScreenMotion.Page

/**
 * Something the person is half-way through (a flow, a sign-in, a form that waits for its *Save*), or that runs while its
 * page is open: a page asked for from outside opens over it, and Back returns to it. The other pages save each change at
 * once. No `else` for the screens: a new one says it.
 */
internal fun AppRoute.keepsWork(): Boolean =
    when (this) {
        SetupRoute, is SetupStepRoute, NewSensorKey, LibreViewSignInKey, ReplaceIdentityRoute, MoveBackKey, KeepHereKey,
        ImportRoute, ImportLibreViewRoute, ExportRoute, ExportAllRoute, CareLinkKey, MedtrumRoute, Omnipod5Route, ShareRoute,
        TidepoolRoute, NightscoutUploadRoute, ProfileRoute, BackupRoute, is ConnectPumpKey, HealthConnectImportRoute,
        -> {
            true
        }

        HomeRoute, GlucoseRoute, SharingRoute, is InviteHereRoute, NearbyRoute, DataProblemsRoute, AppsRoute, TreatmentsRoute,
        PumpRoute,
        LibreViewRoute, NightscoutApiRoute, BroadcastsRoute, GarminRoute, is GarminWatchRoute, XdripRoute, HealthConnectRoute,
        SensorSettingsKey, ChooseSensorKey, SourceKey, SourceServiceKey,
        -> {
            false
        }

        is SettingsKey -> {
            when (route()) {
                SettingsRoute.ThresholdReview, SettingsRoute.CustomSet, is SettingsRoute.OneSet -> true
                else -> false
            }
        }
    }

/**
 * The screens open, home first: the one way pages open and close (check `back`). Back goes to the page a page was opened
 * from ([push]); a page asked for from outside the app gets the pages it is under first ([openFromOutside]).
 */
class AppBackStack(
    private val keys: NavBackStack<NavKey>,
) {
    /** Bottom to top. */
    val routes: List<AppRoute> get() = keys.map { it as AppRoute }

    fun last(): AppRoute = keys.last() as AppRoute

    operator fun contains(route: AppRoute): Boolean = route in keys

    /** Opens [route] on top, unless it's already there (a double tap opens one page, not two). */
    fun push(route: AppRoute) {
        if (keys.last() != route) keys.add(route)
    }

    /** Closes the top-most [route] (equal ones can be lower in the stack; never one of those). Home stays. */
    fun pop(route: AppRoute) {
        val i = keys.lastIndexOf(route)
        if (i > 0) keys.removeAt(i)
    }

    /**
     * Opens [route] for a notification, a link or another app: over home and the pages it is under, so Back walks up them
     * wherever Sukrara was. While something half-way is open ([keepsWork]) it opens on top of it, and Back returns there.
     */
    fun openFromOutside(route: AppRoute) {
        if (keys.last() == route) return
        if (routes.any { it.keepsWork() }) return push(route)
        val path = pathTo(route)
        val same = keys.zip(path).takeWhile { (a, b) -> a == b }.size
        while (keys.size > same) keys.removeAt(keys.lastIndex)
        keys.addAll(path.drop(same))
    }

    /**
     * The glucose, for an alarm, whatever page the app was left on: the pages over home close. Something half-way
     * ([keepsWork]) stays as it is, with the glucose on top of it ([GlucoseRoute]): Back returns there.
     */
    fun showHome() {
        val work = routes.indexOfLast { it.keepsWork() }
        if (work >= 0 && last() == GlucoseRoute) return
        while (keys.size > work + 1 && keys.size > 1) keys.removeAt(keys.lastIndex)
        if (work < 0) return
        // one at a time: an earlier alarm's, under what was opened since
        keys.remove(GlucoseRoute)
        keys.add(GlucoseRoute)
    }

    /** Only home with [route] over it: the source was cleared, everything open spoke of it. */
    fun restartAt(route: AppRoute) {
        while (keys.size > 1) keys.removeAt(keys.lastIndex)
        push(route)
    }

    /** *Choose pump* and the pump's page are over: what is under them (Settings › Source) shows. */
    fun leavePumpLists() {
        keys.removeAll { it is ConnectPumpKey || it == MedtrumRoute || it == SetupStepRoute(SetupStep.Pump) }
    }
}

@Composable
fun rememberAppBackStack(): AppBackStack {
    val keys = rememberNavBackStack(HomeRoute)
    return remember(keys) { AppBackStack(keys) }
}

/**
 * The open screens, each with its saved state and view models, moving the way [screenMotion] says. Back is [ScreenHost]'s:
 * the gesture, the system back and the pages' arrow close the top one.
 */
@Composable
fun AppScreens(
    backStack: AppBackStack,
    entryProvider: (NavKey) -> NavEntry<NavKey>,
) {
    val routes = backStack.routes
    val decorators =
        listOf<NavEntryDecorator<NavKey>>(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        )
    val entries = rememberDecoratedNavEntries(routes, decorators, entryProvider)
    ScreenHost(
        stack = routes.zip(entries),
        key = { (_, entry) -> entry.contentKey },
        motion = { (route, _) -> screenMotion(route) },
        onBack = { (route, _) -> backStack.pop(route) },
    ) { (_, entry) -> entry.Content() }
}
