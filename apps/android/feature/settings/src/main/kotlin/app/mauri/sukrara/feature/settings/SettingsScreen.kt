// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.data.settings.UpdateSettings
import app.mauri.sukrara.core.data.support.ReportFiles
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.core.model.UpdateState
import app.mauri.sukrara.core.model.support.ReportKind
import app.mauri.sukrara.designsystem.rows.SettingsChrome
import app.mauri.sukrara.designsystem.support.reportProblem
import app.mauri.sukrara.designsystem.support.suggestIdea
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.advanced.AdvancedScreen
import app.mauri.sukrara.feature.settings.advanced.ImportExportScreen
import app.mauri.sukrara.feature.settings.advanced.LogScreen
import app.mauri.sukrara.feature.settings.car.CarActions
import app.mauri.sukrara.feature.settings.car.CarContent
import app.mauri.sukrara.feature.settings.car.CarViewModel
import app.mauri.sukrara.feature.settings.car.getAndroidAuto
import app.mauri.sukrara.feature.settings.car.rememberAccessWalk
import app.mauri.sukrara.feature.settings.follower.SettingsFromActions
import app.mauri.sukrara.feature.settings.follower.SettingsFromContent
import app.mauri.sukrara.feature.settings.follower.SettingsFromNote
import app.mauri.sukrara.feature.settings.follower.SettingsFromViewModel
import app.mauri.sukrara.feature.settings.follower.readOnly
import app.mauri.sukrara.feature.settings.graph.GraphActions
import app.mauri.sukrara.feature.settings.graph.GraphContent
import app.mauri.sukrara.feature.settings.graph.GraphMarksContent
import app.mauri.sukrara.feature.settings.graph.GraphViewModel
import app.mauri.sukrara.feature.settings.graph.InsulinShapeContent
import app.mauri.sukrara.feature.settings.graph.LastTreatmentContent
import app.mauri.sukrara.feature.settings.graph.MetricContent
import app.mauri.sukrara.feature.settings.graph.MetricSlot
import app.mauri.sukrara.feature.settings.graph.MetricsContent
import app.mauri.sukrara.feature.settings.graph.MetricsOrderContent
import app.mauri.sukrara.feature.settings.graph.MetricsShownContent
import app.mauri.sukrara.feature.settings.graph.PartContent
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.feature.settings.graph.PumpStatusContent
import app.mauri.sukrara.feature.settings.graph.ScaleContent
import app.mauri.sukrara.feature.settings.graph.ShapeData
import app.mauri.sukrara.feature.settings.graph.TimeShownContent
import app.mauri.sukrara.feature.settings.graph.TirRingsContent
import app.mauri.sukrara.feature.settings.guide.GuideContent
import app.mauri.sukrara.feature.settings.guide.GuidesContent
import app.mauri.sukrara.feature.settings.help.DraftRow
import app.mauri.sukrara.feature.settings.help.HelpActions
import app.mauri.sukrara.feature.settings.help.HelpContent
import app.mauri.sukrara.feature.settings.lock.LockScreenContent
import app.mauri.sukrara.feature.settings.lock.LockScreenViewModel
import app.mauri.sukrara.feature.settings.pens.DosesReadPage
import app.mauri.sukrara.feature.settings.pens.PenDetectionContent
import app.mauri.sukrara.feature.settings.pens.PenLookPage
import app.mauri.sukrara.feature.settings.pens.PenPage
import app.mauri.sukrara.feature.settings.pens.PenViewModel
import app.mauri.sukrara.feature.settings.pens.PensContent
import app.mauri.sukrara.feature.settings.pens.PensViewModel
import app.mauri.sukrara.feature.settings.pens.pensGreyed
import app.mauri.sukrara.feature.settings.pump.InsulinPumpActions
import app.mauri.sukrara.feature.settings.pump.InsulinPumpContent
import app.mauri.sukrara.feature.settings.pump.InsulinPumpViewModel
import app.mauri.sukrara.feature.settings.pump.ModeNamesContent
import app.mauri.sukrara.feature.settings.root.RootActions
import app.mauri.sukrara.feature.settings.root.RootContent
import app.mauri.sukrara.feature.settings.root.RootViewModel
import app.mauri.sukrara.feature.settings.root.rootNeeds
import app.mauri.sukrara.feature.settings.search.RecentSearch
import app.mauri.sukrara.feature.settings.search.RecentSearches
import app.mauri.sukrara.feature.settings.sensorend.SensorEndActions
import app.mauri.sukrara.feature.settings.sensorend.SensorEndContent
import app.mauri.sukrara.feature.settings.sensorend.SensorEndViewModel
import app.mauri.sukrara.feature.settings.sets.InfusionSetPages
import app.mauri.sukrara.feature.settings.statusbar.BarScene
import app.mauri.sukrara.feature.settings.statusbar.NotificationPageActions
import app.mauri.sukrara.feature.settings.statusbar.PlacementContent
import app.mauri.sukrara.feature.settings.statusbar.StatusBarContent
import app.mauri.sukrara.feature.settings.statusbar.StatusBarViewModel
import app.mauri.sukrara.feature.settings.statusbar.androidNotification
import app.mauri.sukrara.feature.settings.statusbar.openGlucoseChannelSettings
import app.mauri.sukrara.feature.settings.statusbar.openLiveUpdateSettings
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.NotificationPicture
import app.mauri.sukrara.graph.PartShow
import app.mauri.sukrara.graph.PumpCard
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

/** The settings pages (the app's Nav3 entries map one key to each). */
sealed interface SettingsRoute {
    data object Overview : SettingsRoute

    data object Alerts : SettingsRoute

    data class AlertKindPage(val kind: AlertKind) : SettingsRoute

    /** Settings › Alerts › Night alerts (#38). */
    data object NightAlerts : SettingsRoute

    /** Settings › Alerts › Alert sources (contracts/alerts/SPEC.md §2): where a pump user's alarms ring. */
    data object AlertSources : SettingsRoute

    /** Settings › Alerts › Night alerts › one alert's night rule. */
    data class NightKindPage(val kind: AlertKind) : SettingsRoute

    /** Settings › Alerts › one quiet rule (its switch, its length, what it does). */
    data class QuietRulePage(val which: QuietKind) : SettingsRoute

    /** Settings › Alerts › Fine-tuning: the rarely touched rows (docs/35: no global advanced mode). */
    data object AlertsFineTuning : SettingsRoute

    /** Settings › Readings: the unit, the ranges, the trend arrow (docs/35; once "Ranges"). */
    data object Readings : SettingsRoute

    /** Settings › Readings › Trend arrow (#204). */
    data object TrendArrow : SettingsRoute

    /** Settings › Graph: the chart only. */
    data object Graph : SettingsRoute

    /** Settings › Metrics: what sits beside the value (docs/39; once "Rings"). */
    data object Metrics : SettingsRoute

    /** Settings › Metrics › a metric's page (the main, second, third, or the one shown without a recent treatment). */
    data class MetricPage(val slot: MetricSlot) : SettingsRoute

    /** Settings › Metrics › Last treatment. */
    data object LastTreatment : SettingsRoute

    /** Settings › Metrics › Metrics shown: how many, when they don't fit, each place's own. */
    data object MetricsShown : SettingsRoute

    /** Settings › Metrics › Metrics order: the main metric's side, the temporary ones' place. */
    data object MetricsOrder : SettingsRoute

    /** Settings › Metrics › Pump status: which of the pump's statuses show beside the glucose. */
    data object PumpStatus : SettingsRoute

    /** Settings › Metrics › a metric › Time in range ring: its number, rewards and colour order, the same for all. */
    data object TirRings : SettingsRoute

    /** Settings › Import and export: Export data, Import history, the settings file (docs/35 §7). */
    data object ImportExport : SettingsRoute

    /** Settings › Graph › Treatments: what each kind shows under the graph. */
    data object GraphMarks : SettingsRoute

    /** Settings › Graph › Time shown: the app's and its places' (docs/38). */
    data object TimeShown : SettingsRoute

    /** Settings › Graph › a part with its own switch: under the graph, or its time left beside it (Sensor end links the sensor's). */
    data class PartPage(val part: GraphPart) : SettingsRoute

    /** Active insulin shape (from a metric that shows it, and from Insulin pump), and its Scale. */
    data object InsulinShape : SettingsRoute

    data object ShapeScale : SettingsRoute

    data object LockScreen : SettingsRoute

    /** Settings › Android Auto (#366): the glucose on the cover of what plays in the car. */
    data object AndroidAuto : SettingsRoute

    /** Settings › Insulin pens (the wearer's phone with NFC). */
    data object Pens : SettingsRoute

    /** Settings › Insulin pens › Automatic detection (the dose rules). */
    data object PenDetection : SettingsRoute

    /** Settings › Insulin pens › one pen. */
    data class Pen(val serial: String) : SettingsRoute

    /** Settings › Insulin pens › one pen › Model and colour. */
    data class PenModel(val serial: String) : SettingsRoute

    /** Settings › Insulin pump (#315): the pump she wears, its parts, its clock, her names for its modes. */
    data object Pump : SettingsRoute

    /** Settings › Insulin pump › Mode names. */
    data object ModeNames : SettingsRoute

    /** Settings › Status bar › Placement. */
    data object Placement : SettingsRoute

    /** Settings › Infusion set (#315): the one she wears, its changes and its reminders. */
    data object InfusionSet : SettingsRoute

    /** Settings › Infusion set › My infusion sets. */
    data object MySets : SettingsRoute

    /** My infusion sets › Add infusion set. */
    data object AddSet : SettingsRoute

    /** Add infusion set › Other brands, or one of them. */
    data class SetBrand(val brand: String? = null) : SettingsRoute

    /** My infusion sets › one set ([id]: the catalogue's, or a custom one's). */
    data class OneSet(val id: String) : SettingsRoute

    /** Add infusion set › Custom set. */
    data object CustomSet : SettingsRoute

    /** Settings › Insulin pens › one pen › Doses read; [review]: only its last big read, with *Undo this read*. */
    data class PenDoses(val serial: String, val review: Boolean = false) : SettingsRoute

    data object Reliability : SettingsRoute

    data object StatusBar : SettingsRoute

    data object SensorEnd : SettingsRoute

    data object About : SettingsRoute

    /** Settings › Help and feedback (#312): report a problem, suggest an idea, alert reliability, what the symbols mean. */
    data object Help : SettingsRoute

    /** Settings › Guides: what teaches Sukrara, one card per guide. */
    data object Guides : SettingsRoute

    /** Settings › Guides › Graph and metrics (#303): what every mark on the card and the graph means; also Help's row and home's tip. */
    data object Guide : SettingsRoute

    /** The threshold review (also the setup's "Review alert thresholds" step). */
    data object ThresholdReview : SettingsRoute

    /** Settings › Advanced: settings file, relays, log, identity. */
    data object Advanced : SettingsRoute

    /** Settings › Advanced › Root: *Use root*, what this phone has, and everything that needs it. */
    data object Root : SettingsRoute

    /** Settings › Advanced › Log. */
    data object Log : SettingsRoute

    /** Settings › Settings from (a follower). */
    data object SettingsFrom : SettingsRoute
}

/**
 * Renders [route] with its ViewModel from [deps]. [navigate] opens another settings page, [onBack] leaves this one;
 * Sensor and Sharing are other features' screens. [onReviewFinish] gets the review's result (setup continues on it;
 * from settings it just goes back).
 */
@Composable
fun SettingsScreen(
    deps: SettingsDeps,
    route: SettingsRoute,
    navigate: (SettingsRoute) -> Unit,
    onBack: () -> Unit,
    openSensor: () -> Unit,
    openSharing: () -> Unit,
    openApps: () -> Unit = {},
    openClinicUpload: () -> Unit = {},
    openClinicTidepool: () -> Unit = {},
    openProfile: () -> Unit = {},
    openBackup: () -> Unit = {},
    openExport: () -> Unit = {},
    openImport: () -> Unit = {},
    /** Settings' *Finish setup*: setup's optional steps still open. */
    openFinishSetup: () -> Unit = {},
    onReviewFinish: (ThresholdReviewResult) -> Unit = { onBack() },
    /** The live card the Readings, Graph and Metrics pages show on top (the app's own panel; nothing in tests). */
    preview: @Composable () -> Unit = {},
    /** The same card without its sides, for the pages that put it on a preview's ground ([OwnPreview.yours]). */
    ownPreview: @Composable (all: Boolean) -> Unit = {},
    /** The person's glucose notification now (*Your data* on the Status bar page), on its range's colour or not. */
    ownNotification: @Composable (coloured: Boolean) -> NotificationPicture? = { null },
    /** The person's own card now, for a picture that draws it its own way (*Your data* on Android Auto's cover). */
    ownCard: @Composable () -> CardModel? = { null },
    /** *Example* or *Your data* on every page, kept by the app while Settings is open. */
    previewChoice: PreviewChoice? = null,
    /** Import and export's data rows (Import history, Export data: `:integrations`' rows, drawn by the app). */
    dataRows: @Composable () -> Unit = {},
    /** Settings › Source (the app's page: it holds another Sukrara's follow too). */
    openSource: () -> Unit = {},
    /** Settings › Source › the service's own page (a search result's row is there). */
    openSourceService: () -> Unit = openSource,
    /** Settings › Source › *Choose pump*. */
    openChoosePump: () -> Unit = {},
) {
    // the pages are drawn in SPA's SettingsTheme; the glucose card keeps the app's theme (the one renderer, its colours)
    val cardPreview: @Composable () -> Unit = { SukraraTheme { preview() } }
    val cardOwn: @Composable (Boolean) -> Unit = { all -> SukraraTheme { ownPreview(all) } }
    // the example's treatments quiet the alerts as long as the person's do: never when nothing of theirs does
    val quiet by
        remember(deps) { deps.alertState.map { it.treatmentQuiet }.distinctUntilChanged() }
            .collectAsStateWithLifecycle(TreatmentQuiet())
    // every page and its dialogs in SPA's SettingsTheme (the pages' scaffold sets it too, for pages placed by the app)
    SettingsChrome {
        CompositionLocalProvider(LocalExampleQuiet provides quiet) {
            SettingsPages(
                deps,
                route,
                navigate,
                onBack,
                openSensor,
                openSharing,
                openApps,
                openClinicUpload,
                openClinicTidepool,
                openProfile,
                openBackup,
                openExport,
                openImport,
                openFinishSetup,
                onReviewFinish,
                cardPreview,
                cardOwn,
                ownNotification,
                ownCard,
                previewChoice,
                dataRows,
                openSource,
                openSourceService,
                openChoosePump,
            )
        }
    }
}

@Composable
private fun SettingsPages(
    deps: SettingsDeps,
    route: SettingsRoute,
    navigate: (SettingsRoute) -> Unit,
    onBack: () -> Unit,
    openSensor: () -> Unit,
    openSharing: () -> Unit,
    openApps: () -> Unit,
    openClinicUpload: () -> Unit,
    openClinicTidepool: () -> Unit,
    openProfile: () -> Unit,
    openBackup: () -> Unit,
    openExport: () -> Unit,
    openImport: () -> Unit,
    openFinishSetup: () -> Unit,
    onReviewFinish: (ThresholdReviewResult) -> Unit,
    cardPreview: @Composable () -> Unit,
    cardOwn: @Composable (Boolean) -> Unit,
    ownNotification: @Composable (Boolean) -> NotificationPicture?,
    ownCard: @Composable () -> CardModel?,
    previewChoice: PreviewChoice?,
    dataRows: @Composable () -> Unit,
    openSource: () -> Unit,
    openSourceService: () -> Unit,
    openChoosePump: () -> Unit,
) {
    val clock = deps.clock
    when (route) {
        SettingsRoute.Overview -> {
            val vm = alertsViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            val readiness by deps.readiness.readiness.collectAsStateWithLifecycle()
            val apps by deps.appsShared.collectAsStateWithLifecycle(emptySet())
            val clinic by deps.clinicBanner.collectAsStateWithLifecycle(false)
            val updatesBanner by deps.updatesBanner.collectAsStateWithLifecycle(false)
            val closedTips by deps.closedTips.collectAsStateWithLifecycle(0)
            val extras by deps.setupExtras.collectAsStateWithLifecycle(null)
            val sharing by deps.overviewSharing.collectAsStateWithLifecycle(OverviewSharing())
            val blocked by deps.featureChecks.blocked.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            val update by (deps.updates?.state ?: remember { MutableStateFlow(null) }).collectAsStateWithLifecycle()
            val recent = recentSearches(deps)
            val source by deps.source.collectAsStateWithLifecycle(null)
            val sourceName by deps.sourceName.collectAsStateWithLifecycle(null)
            // Settings › Insulin pump's and Infusion set's rows say what their pages' tops say
            val pumpVm = viewModel { insulinPumpViewModel(deps) }
            val pumpNow by pumpVm.ui.collectAsStateWithLifecycle()
            val setPump by remember(deps) { deps.infusionSet?.hasPump ?: flowOf(false) }.collectAsStateWithLifecycle(false)
            val car by deps.car.state.collectAsStateWithLifecycle()
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                deps.readiness.refresh()
                deps.featureChecks.refresh()
                deps.car.refresh()
            }
            SettingsOverviewContent(
                ui?.settings?.on ?: true,
                ui?.alerts ?: AlertUiState(),
                readiness,
                clock,
                OverviewActions(
                    open = navigate,
                    openSource = openSource,
                    openSourceService = openSourceService,
                    openChoosePump = openChoosePump,
                    openSensor = openSensor,
                    openSharing = openSharing,
                    openApps = openApps,
                    unmuteAll = vm::unmuteAll,
                    openClinicUpload = openClinicUpload,
                    openClinicTidepool = openClinicTidepool,
                    dismissClinicBanner = deps::dismissClinicBanner,
                    restoreClinicBanner = deps::restoreClinicBanner,
                    turnOnUpdates = deps::turnOnUpdates,
                    dismissUpdatesBanner = deps::dismissUpdatesBanner,
                    restoreUpdatesBanner = deps::restoreUpdatesBanner,
                    restoreClosedTips = deps::restoreClosedTips,
                    pens = deps.pensAvailable(),
                    infusionSet = deps.infusionSet != null,
                    infusionSetPump = setPump,
                    pumpOffered = deps.pumpOffered,
                    androidAuto = car.installed,
                    updater = deps.updates != null,
                    openProfile = openProfile,
                    openBackup = openBackup,
                    openExport = openExport,
                    openImport = openImport,
                    openFinishSetup = openFinishSetup,
                ),
                apps,
                clinic,
                closedTips,
                sharing,
                from,
                recent,
                moreSearch = deps.moreSearch,
                updatesBanner = updatesBanner,
                setupExtras = extras,
                blocked = blocked,
                about = OverviewAbout(deps.appVersion, (update as? UpdateState.Available)?.release?.version),
                source = source,
                sourceName = sourceName,
                sourceNow = pumpNow?.from,
                pump = pumpNow,
                // until the source is known, the shorter summary: it is true of every sensor
                ownSensor = pumpNow?.from?.libreView == true,
                onBack = onBack,
            )
        }

        SettingsRoute.Alerts -> {
            val vm = alertsViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            // one flow per page, not one per recomposition (a new flow restarted the collection each time)
            val confirmedAt by remember(deps.settings) { SchemaPrefs.thresholdsConfirmedAt(deps.settings) }
                .collectAsStateWithLifecycle(null)
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            ui?.let {
                AlertsSettingsContent(
                    it,
                    confirmedAt,
                    clock,
                    AlertsActions(
                        vm::edit,
                        vm::muteAll,
                        vm::unmuteAll,
                        { k -> navigate(SettingsRoute.AlertKindPage(k)) },
                        { navigate(SettingsRoute.ThresholdReview) },
                        deps.alertPlayback,
                        vm::quietExit,
                        vm::muteSide,
                        { navigate(SettingsRoute.NightAlerts) },
                        openFineTuning = { navigate(SettingsRoute.AlertsFineTuning) },
                        openReliability = { navigate(SettingsRoute.Reliability) },
                        openReadings = { navigate(SettingsRoute.Readings) },
                        openQuiet = { q -> navigate(SettingsRoute.QuietRulePage(q)) },
                        setSeparate = vm::setSeparate,
                        openSources = { navigate(SettingsRoute.AlertSources) },
                        openChoosePump = openChoosePump,
                    ),
                    header = { SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) },
                    onBack = onBack,
                )
            }
        }

        is SettingsRoute.AlertKindPage -> {
            val vm = alertsViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            ui?.let {
                AlertKindContent(
                    route.kind,
                    it,
                    clock,
                    AlertKindActions(vm::edit, vm::unmute, vm::remindAsUsual, deps.alertPlayback, allowFullScreen(deps)) { k ->
                        navigate(SettingsRoute.NightKindPage(k))
                    },
                    header = { if (it.mirrors(route.kind)) SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) },
                    trend =
                        if (route.kind in
                            RateKinds
                        ) {
                            ({ RateTrendRow(deps, from.readOnly) { navigate(SettingsRoute.TrendArrow) } })
                        } else {
                            null
                        },
                    onBack = onBack,
                )
            }
        }

        is SettingsRoute.QuietRulePage -> {
            val vm = alertsViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            ui?.let {
                QuietRuleContent(
                    route.which,
                    it,
                    vm::edit,
                    header = { if (it.mirrored) SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) },
                    onBack = onBack,
                )
            }
        }

        SettingsRoute.AlertsFineTuning -> {
            val vm = alertsViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            ui?.let {
                FineTuningContent(
                    it,
                    vm::edit,
                    header = { SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) },
                    onBack = onBack,
                )
            }
        }

        SettingsRoute.NightAlerts -> {
            val vm = alertsViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            ui?.let {
                NightAlertsContent(
                    it,
                    vm::edit,
                    { k -> navigate(SettingsRoute.NightKindPage(k)) },
                    header = { SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) },
                    // THE night keeps the wearer's sensor reminders quiet too (Sensor end edits the same hours)
                    openSensorEnd = if (it.follower) null else ({ navigate(SettingsRoute.SensorEnd) }),
                    onBack = onBack,
                )
            }
        }

        SettingsRoute.AlertSources -> {
            val vm = alertsViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            ui?.let { AlertSourcesContent(it, vm::edit, onBack, openChoosePump = openChoosePump) }
        }

        is SettingsRoute.NightKindPage -> {
            val vm = alertsViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            ui?.let { NightKindContent(route.kind, it, vm::edit, allowFullScreen(deps), onBack) }
        }

        SettingsRoute.Readings -> {
            val vm = viewModel { GraphPrefsViewModel(deps.settings, deps.pumpArrows) }
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            prefs?.let {
                ReadingsContent(
                    it,
                    vm::set,
                    onBack,
                    vm::reset,
                    readOnly = from.readOnly,
                    onUnit = vm::setUnit,
                    onTrend = { navigate(SettingsRoute.TrendArrow) },
                    onAlerts = { navigate(SettingsRoute.Alerts) },
                ) {
                    SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }, preview = cardPreview)
                }
            }
        }

        SettingsRoute.TrendArrow -> {
            val vm = trendViewModel(deps)
            val ui by vm.ui.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            val own =
                OwnPreview(
                    note = { SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) },
                    yours = cardOwn,
                    choice = previewChoice,
                )
            ui?.let {
                TrendArrowContent(
                    it,
                    TrendArrowActions(vm::same, vm::choose, vm::arrows),
                    onBack,
                    readOnly = from.readOnly,
                    preview = own,
                )
            }
        }

        SettingsRoute.Graph,
        SettingsRoute.GraphMarks,
        SettingsRoute.Metrics,
        is SettingsRoute.MetricPage,
        SettingsRoute.LastTreatment,
        SettingsRoute.TirRings,
        SettingsRoute.MetricsShown,
        SettingsRoute.MetricsOrder,
        SettingsRoute.PumpStatus,
        SettingsRoute.TimeShown,
        is SettingsRoute.PartPage,
        SettingsRoute.InsulinShape,
        SettingsRoute.ShapeScale,
        -> {
            val vm = viewModel { GraphViewModel(deps.settings) }
            val config by vm.config.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            // the pump: what the metrics not chosen start with, and what the metrics' pages say and grey
            val pump by remember(deps) {
                combine(
                    deps.pump,
                    app.mauri.sukrara.graph.GraphSettings
                        .usesPump(deps.settings),
                    deps.sourceNow,
                    vm.config.filterNotNull(),
                ) { p, user, now, c ->
                    val at = deps.clock.now()
                    PumpHere(user, p.source, now, at, ShapeData.of(PumpCard.of(p, at.epochSecond, c.pumpParams())))
                }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(PumpHere())
            val own =
                OwnPreview(
                    note = { SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) },
                    yours = cardOwn,
                    choice = previewChoice,
                )
            val actions =
                GraphActions(
                    number = vm::set,
                    bool = vm::set,
                    lines = vm::lines,
                    slots = vm::slots,
                    lastOn = vm::lastOn,
                    ringRange = vm::ringRange,
                    ringOrder = vm::ringOrder,
                    marks = vm::marks,
                    placeHours = vm::placeHours,
                    part = vm::part,
                    partPlace = vm::partPlace,
                    openPart = { navigate(SettingsRoute.PartPage(it)) },
                    openTime = { navigate(SettingsRoute.TimeShown) },
                    lineKind = vm::lineKind,
                    shade = vm::shade,
                    format = vm::format,
                    shape = vm::shape,
                    scaleAuto = vm::scaleAuto,
                    openScale = { navigate(SettingsRoute.ShapeScale) },
                    reset = { vm.reset(it, pump.any) },
                    openMarks = { navigate(SettingsRoute.GraphMarks) },
                    openReadings = { navigate(SettingsRoute.Readings) },
                    openMetric = { navigate(SettingsRoute.MetricPage(it)) },
                    openLast = { navigate(SettingsRoute.LastTreatment) },
                    openRings = { navigate(SettingsRoute.TirRings) },
                    metricsShown = vm::metricsShown,
                    metricsSmaller = vm::metricsSmaller,
                    metricsPlace = vm::metricsPlace,
                    mainLeft = vm::mainLeft,
                    temporaryBefore = vm::temporaryBefore,
                    pumpStatus = vm::pumpStatus,
                    openShown = { navigate(SettingsRoute.MetricsShown) },
                    openOrder = { navigate(SettingsRoute.MetricsOrder) },
                    openPumpStatus = { navigate(SettingsRoute.PumpStatus) },
                    openChoosePump = openChoosePump,
                    openSource = openSource,
                    openPump = { navigate(SettingsRoute.Pump) },
                    openSet = { navigate(SettingsRoute.InfusionSet) },
                    openSensorEnd = { navigate(SettingsRoute.SensorEnd) },
                    openMetrics = { navigate(SettingsRoute.Metrics) },
                    openGraph = { navigate(SettingsRoute.Graph) },
                    openShape = { navigate(SettingsRoute.InsulinShape) },
                    openAndroidAuto = { navigate(SettingsRoute.AndroidAuto) },
                )
            config?.let {
                when (route) {
                    SettingsRoute.Graph -> {
                        GraphContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.Metrics -> {
                        MetricsContent(
                            it,
                            actions,
                            onBack,
                            readOnly = from.readOnly,
                            coverage = rememberCoverage(deps, it),
                            pump = pump,
                            preview = own,
                        )
                    }

                    is SettingsRoute.MetricPage -> {
                        MetricContent(route.slot, it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.LastTreatment -> {
                        LastTreatmentContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.TirRings -> {
                        TirRingsContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.MetricsShown -> {
                        MetricsShownContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.MetricsOrder -> {
                        MetricsOrderContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.PumpStatus -> {
                        PumpStatusContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.TimeShown -> {
                        TimeShownContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    is SettingsRoute.PartPage -> {
                        PartContent(route.part, it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.InsulinShape -> {
                        InsulinShapeContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    SettingsRoute.ShapeScale -> {
                        ScaleContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }

                    else -> {
                        GraphMarksContent(it, actions, onBack, readOnly = from.readOnly, pump = pump, preview = own)
                    }
                }
            }
        }

        SettingsRoute.Pump,
        SettingsRoute.ModeNames,
        -> {
            val vm = viewModel { insulinPumpViewModel(deps) }
            val ui by vm.ui.collectAsStateWithLifecycle()
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            val actions =
                InsulinPumpActions(
                    clockPrompt = vm::clockPrompt,
                    clockApart = vm::clockApart,
                    modeName = vm::modeName,
                    openSource = openSource,
                    choosePump = openChoosePump,
                    openSet = { navigate(SettingsRoute.InfusionSet) },
                    openReservoir = { navigate(SettingsRoute.PartPage(GraphPart.RESERVOIR)) },
                    openBattery = { navigate(SettingsRoute.PartPage(GraphPart.BATTERY)) },
                    openModes = { navigate(SettingsRoute.ModeNames) },
                    openMetrics = { navigate(SettingsRoute.Metrics) },
                    openGraph = { navigate(SettingsRoute.Graph) },
                    openStatusBar = { navigate(SettingsRoute.StatusBar) },
                    openAlerts = { navigate(SettingsRoute.Alerts) },
                )
            ui?.let {
                if (route == SettingsRoute.ModeNames) {
                    ModeNamesContent(it, actions, onBack)
                } else {
                    InsulinPumpContent(it, actions, onBack) { SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) }
                }
            }
        }

        SettingsRoute.InfusionSet,
        SettingsRoute.MySets,
        SettingsRoute.AddSet,
        is SettingsRoute.SetBrand,
        is SettingsRoute.OneSet,
        SettingsRoute.CustomSet,
        -> {
            val settings = deps.settings
            val scope = rememberCoroutineScope()
            val time by remember(settings) {
                app.mauri.sukrara.graph.GraphSettings
                    .config(settings)
                    .map { it.part(GraphPart.SET) }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(PartShow())
            deps.infusionSet?.let {
                InfusionSetPages(
                    it,
                    route,
                    navigate,
                    onBack,
                    openSensorEnd = { navigate(SettingsRoute.SensorEnd) },
                    openChoosePump = openChoosePump,
                    time = time,
                    setTime = { on ->
                        scope.launch {
                            settings.set(
                                app.mauri.sukrara.graph.GraphSettings.Parts
                                    .getValue(GraphPart.SET),
                                on,
                            )
                        }
                    },
                )
            }
        }

        SettingsRoute.Help -> {
            val context = LocalContext.current
            val files = remember { ReportFiles(context) }
            // the drafts are another process's files (the report's pages): read again each time this page is back
            var drafts by remember { mutableStateOf(emptyMap<ReportKind, DraftRow>()) }
            LifecycleResumeEffect(files) {
                val reading =
                    lifecycleScope.launch {
                        drafts =
                            withContext(Dispatchers.IO) {
                                ReportKind.entries
                                    .mapNotNull { k ->
                                        files.draft(k)?.let { k to DraftRow(Instant.ofEpochSecond(it.at), it.handed) }
                                    }.toMap()
                            }
                    }
                onPauseOrDispose { reading.cancel() }
            }
            HelpContent(
                drafts[ReportKind.Problem],
                drafts[ReportKind.Idea],
                HelpActions(
                    report = { context.reportProblem() },
                    idea = context::suggestIdea,
                    reliability = { navigate(SettingsRoute.Reliability) },
                    guides = { navigate(SettingsRoute.Guides) },
                ),
                clock.now(),
                onBack = onBack,
            )
        }

        SettingsRoute.Guides,
        SettingsRoute.Guide,
        -> {
            val pumpUser by remember(deps.settings) {
                app.mauri.sukrara.graph.GraphSettings
                    .usesPump(deps.settings)
            }.collectAsStateWithLifecycle(false)
            val pumpLinked by remember(deps.pump) { deps.pump.map { it.source != null } }.collectAsStateWithLifecycle(false)
            val config by remember(deps.settings) {
                app.mauri.sukrara.graph.GraphSettings
                    .config(deps.settings)
            }.collectAsStateWithLifecycle(
                app.mauri.sukrara.graph
                    .GraphConfig(),
            )
            val pump = deps.pumpOffered && (pumpUser || pumpLinked)
            if (route == SettingsRoute.Guides) {
                GuidesContent({ navigate(SettingsRoute.Guide) }, onBack)
            } else {
                GuideContent(pump, config, onBack)
            }
        }

        SettingsRoute.Pens -> {
            val vm = viewModel { PensViewModel(deps.settings, deps.pens) }
            val ui by vm.ui.collectAsStateWithLifecycle()
            val source by deps.source.collectAsStateWithLifecycle(null)
            ui?.let {
                PensContent(it, vm, onBack, { navigate(SettingsRoute.PenDetection) }, pensGreyed(deps.pensAvailable(), source)) { s ->
                    navigate(SettingsRoute.Pen(s))
                }
            }
        }

        SettingsRoute.PenDetection -> {
            val vm = viewModel { PensViewModel(deps.settings, deps.pens) }
            val ui by vm.ui.collectAsStateWithLifecycle()
            val source by deps.source.collectAsStateWithLifecycle(null)
            ui?.let { PenDetectionContent(it, vm, onBack, pensGreyed(deps.pensAvailable(), source)) }
        }

        is SettingsRoute.Pen -> {
            val port = deps.pens
            if (port == null) {
                val back by rememberUpdatedState(onBack)
                LaunchedEffect(Unit) { back() }
            } else {
                val vm = viewModel(key = "pen-${route.serial}") { PenViewModel(port, route.serial, deps.settings) }
                PenPage(
                    vm,
                    onBack,
                    openDoses = { navigate(SettingsRoute.PenDoses(route.serial)) },
                    openLook = { navigate(SettingsRoute.PenModel(route.serial)) },
                    openReview = { navigate(SettingsRoute.PenDoses(route.serial, review = true)) },
                )
            }
        }

        is SettingsRoute.PenModel -> {
            val port = deps.pens
            if (port == null) {
                val back by rememberUpdatedState(onBack)
                LaunchedEffect(Unit) { back() }
            } else {
                PenLookPage(viewModel(key = "pen-${route.serial}") { PenViewModel(port, route.serial, deps.settings) }, onBack)
            }
        }

        is SettingsRoute.PenDoses -> {
            val port = deps.pens
            if (port == null) {
                val back by rememberUpdatedState(onBack)
                LaunchedEffect(Unit) { back() }
            } else {
                val vm = viewModel(key = "pen-${route.serial}") { PenViewModel(port, route.serial, deps.settings) }
                DosesReadPage(vm, onBack, review = route.review)
            }
        }

        SettingsRoute.LockScreen -> {
            val vm = viewModel { LockScreenViewModel(deps.settings, deps.systemAccess) }
            val seconds by vm.seconds.collectAsStateWithLifecycle()
            val widget by vm.widget.collectAsStateWithLifecycle()
            // the person may come back from LSPosed (module enabled, System UI added): ask it again on resume
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
            // the whole page at once: the widget's rows are there from the first frame
            val time = seconds
            val ui = widget
            val example = exampleOf(deps)
            if (time != null && ui != null && example != null) {
                LockScreenContent(
                    time,
                    vm::set,
                    onBack,
                    ui,
                    vm.actions,
                    example.first,
                    example.second,
                    openRoot = { navigate(SettingsRoute.Root) },
                )
            }
        }

        SettingsRoute.AndroidAuto -> {
            val vm = viewModel { CarViewModel(deps.settings, deps.car, deps.pumpArrows, deps.accessReader) }
            val ui by vm.ui.collectAsStateWithLifecycle()
            // the person may come back from Android's notification access page
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
            val pump by deps.pump.collectAsStateWithLifecycle(null)
            val context = LocalContext.current
            ui?.let {
                val access = rememberAccessWalk(it.car, vm::openAccess, vm::openAppInfo)
                val editions = androidEditions()
                CarContent(
                    it,
                    CarActions(
                        setScreen = vm::setScreen,
                        setFullArea = vm::setFullArea,
                        setLarge = vm::setLarge,
                        setOn = vm::setOn,
                        setLook = vm::setLook,
                        setSize = vm::setSize,
                        setLabels = vm::setLabels,
                        setMetrics = vm::setMetrics,
                        setOwnCard = vm::setOwnCard,
                        openAccess = access.go,
                        getAndroidAuto = context::getAndroidAuto,
                        launcherHelp =
                            if (deps.distribution == Distribution.GitHub) {
                                { context.openUrl(ProjectLinks.CAR_SETUP) }
                            } else {
                                null
                            },
                        openMetrics = { navigate(SettingsRoute.Metrics) },
                        openGraph = { navigate(SettingsRoute.Graph) },
                    ),
                    onBack,
                    access = access.step,
                    launcher = editions.available("launcher", deps.distribution),
                    supportsFullArea = editions.available("fullArea", deps.distribution),
                    pump = pump?.source?.caps?.sendsIob == true,
                    // each phone has its own car: never a follower's note
                    preview = OwnPreview(choice = previewChoice),
                    ownCard = ownCard,
                )
            }
        }

        SettingsRoute.Reliability -> {
            val readiness by deps.readiness.readiness.collectAsStateWithLifecycle()
            val alerts by deps.alertSettings.settings.collectAsStateWithLifecycle(null)
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { deps.readiness.refresh() }
            ReliabilityContent(
                readiness,
                deps.readiness::fix,
                deps.readiness::answerUnlockedSound,
                deps.readiness::testUnlockedSound,
                deps.readiness::letThroughDnd,
                onShowQuietWarning = { deps.readiness.hideQuietWarning(false) },
                alerts = alerts,
                playback = deps.alertPlayback,
                openAlerts = { navigate(SettingsRoute.Alerts) },
                onBack = onBack,
            )
        }

        SettingsRoute.StatusBar, SettingsRoute.Placement -> {
            val vm =
                viewModel {
                    StatusBarViewModel(
                        deps.settings,
                        deps.systemAccess,
                        deps.recent,
                        deps.clock,
                        deps.pumpArrows,
                        deps.pump,
                        deps.sensor,
                        deps.source,
                        deps.hiddenCountdowns,
                        deps.alertsOnPebble,
                    )
                }
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            val access by vm.access.collectAsStateWithLifecycle()
            val busy by vm.busy.collectAsStateWithLifecycle()
            val problem by vm.problem.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val pump by remember(deps) {
                combine(
                    deps.pump,
                    app.mauri.sukrara.graph.GraphSettings
                        .usesPump(deps.settings),
                ) { p, user -> PumpHere(user, p.source) }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(PumpHere())
            // the person may come back from Android's notification settings, KernelSU or LSPosed: read them again on resume
            var android by remember { mutableStateOf(context.androidNotification()) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                android = context.androidNotification()
                vm.refresh()
            }
            val shown = prefs
            if (route == SettingsRoute.Placement && shown != null) {
                val scene = BarScene.example(shown.config, pump.sendsIob)
                val shows = if (pump.sendsIob) shown.shows else BarText.GLUCOSE
                PlacementContent(
                    shown.position,
                    access.module.active,
                    scene,
                    shows,
                    shown.rootColor,
                    vm::setPosition,
                    onBack,
                    needsRoot = rootNeeds(shown.useRoot, access) { navigate(SettingsRoute.Root) },
                )
                return
            }
            shown?.let {
                StatusBarContent(
                    it,
                    android,
                    access,
                    busy,
                    problem,
                    NotificationPageActions(
                        setStyle = vm::setStyle,
                        setIcon = vm::setIcon,
                        setColorize = vm::setColorize,
                        setLockScreen = vm::setLockScreen,
                        setAlertsInside = vm::setAlertsInside,
                        openPlacement = { navigate(SettingsRoute.Placement) },
                        setRootColor = vm::setRootColor,
                        setShows = vm::setShows,
                        openChoosePump = openChoosePump,
                        openRoot = { navigate(SettingsRoute.Root) },
                        allowLiveUpdates = context::openLiveUpdateSettings,
                        openGlucoseChannel = context::openGlucoseChannelSettings,
                        checkRoot = vm::checkRoot,
                        requestScope = vm::requestScope,
                        restart = vm::restart,
                    ),
                    pump,
                    // this phone's own settings: never a follower's note
                    OwnPreview(choice = previewChoice),
                    ownNotification,
                    onBack,
                )
            }
        }

        SettingsRoute.SensorEnd -> {
            val vm = viewModel { SensorEndViewModel(deps.settings, deps.sensor, deps.alertSettings) }
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            val calendar by deps.sensorCalendar.state.collectAsStateWithLifecycle(null)
            val from by deps.settingsFrom.state.collectAsStateWithLifecycle(null)
            val look by deps.sensorLook.collectAsStateWithLifecycle(SensorLook.Other)
            val example = exampleOf(deps)
            prefs?.takeIf { example != null }?.let {
                SensorEndContent(
                    it,
                    clock.now(),
                    SensorEndActions(
                        vm::change,
                        vm::setCountdownHours,
                        vm::setNight,
                        vm::setSensorTime,
                        openSensorPlaces = { navigate(SettingsRoute.PartPage(GraphPart.SENSOR)) },
                        openSensor = openSensor,
                        openNight = { navigate(SettingsRoute.NightAlerts) },
                    ),
                    onBack,
                    look = look,
                    calendar = calendar?.let { c -> c to deps.sensorCalendar },
                    countdownReadOnly = from.readOnly,
                    countdownNote = { SettingsFromNote(from, { navigate(SettingsRoute.SettingsFrom) }) },
                    config = example!!.first,
                    pump = example.second,
                    preview = OwnPreview(yours = cardOwn, choice = previewChoice),
                )
            }
        }

        SettingsRoute.About -> {
            // the Google Play build has no updater (deps.updates null): Play brings the updates
            val updates = deps.updates
            LaunchedEffect(updates) { updates?.check() }
            val state by (updates?.state ?: remember { MutableStateFlow(null) }).collectAsStateWithLifecycle()
            val checks by deps.settings
                .flow(
                    UpdateSettings.AutomaticChecks,
                ).collectAsStateWithLifecycle(UpdateSettings.AutomaticChecks.default)
            val install by deps.settings
                .flow(
                    UpdateSettings.AutomaticInstall,
                ).collectAsStateWithLifecycle(UpdateSettings.AutomaticInstall.default)
            val scope = rememberCoroutineScope()
            AboutContent(
                deps.appVersion,
                deps.distribution,
                deps.appBuild,
                state,
                updates?.let {
                    AboutUpdates(
                        check = it::check,
                        update = it::update,
                        cancel = it::cancel,
                        confirm = it::confirm,
                        automaticChecks = checks,
                        automaticInstall = install,
                        setAutomaticChecks = { on -> scope.launch { deps.settings.set(UpdateSettings.AutomaticChecks, on) } },
                        setAutomaticInstall = { on -> scope.launch { deps.settings.set(UpdateSettings.AutomaticInstall, on) } },
                    )
                },
                onBack,
            )
        }

        SettingsRoute.Advanced -> {
            AdvancedScreen(
                deps.advanced,
                openLog = { navigate(SettingsRoute.Log) },
                onBack = onBack,
                openRoot = { navigate(SettingsRoute.Root) },
                openHelp = { navigate(SettingsRoute.Help) },
            )
        }

        SettingsRoute.Root -> {
            val vm = viewModel { RootViewModel(deps.settings, deps.systemAccess) }
            val ui by vm.ui.collectAsStateWithLifecycle()
            // the person may come back from their root manager or LSPosed
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
            ui?.let {
                RootContent(
                    it,
                    RootActions(
                        setOn = vm::setOn,
                        checkRoot = vm::checkRoot,
                        requestScope = vm::requestScope,
                        restart = vm::restart,
                        openLock = { navigate(SettingsRoute.LockScreen) },
                        openStatusBar = { navigate(SettingsRoute.StatusBar) },
                        openPlacement = { navigate(SettingsRoute.Placement) },
                    ),
                    onBack,
                )
            }
        }

        SettingsRoute.ImportExport -> {
            val sharing by deps.overviewSharing.collectAsStateWithLifecycle(OverviewSharing())
            ImportExportScreen(
                deps.advanced,
                { LocalDate.now(clock.zone) },
                { navigate(SettingsRoute.ThresholdReview) },
                onBack,
                dataRows,
            ) {
                DataLinks(DataPage.Files, sharing.wearer) { page ->
                    when (page) {
                        DataPage.Sharing -> openSharing()
                        DataPage.Apps -> openApps()
                        DataPage.Backup -> openBackup()
                        DataPage.Files -> Unit
                    }
                }
            }
        }

        SettingsRoute.Log -> {
            LogScreen(deps.advanced, onBack)
        }

        SettingsRoute.SettingsFrom -> {
            val vm = viewModel { SettingsFromViewModel(deps.settingsFrom) }
            val state by vm.state.collectAsStateWithLifecycle()
            state?.let { SettingsFromContent(it, clock, SettingsFromActions(vm::choose, vm::copyWearer, vm::resetToDefault), onBack) }
        }

        SettingsRoute.ThresholdReview -> {
            val vm = viewModel { ThresholdReviewViewModel(deps.alertSettings, deps.settings, deps.clock) }
            val draft by vm.draft.collectAsStateWithLifecycle()
            // the review ends once: a double tap on Confirm (or Cancel during the save) leaves once
            val finish by rememberUpdatedState(onReviewFinish)
            LaunchedEffect(vm) { finish(vm.result.filterNotNull().first()) }
            draft?.let { d: AlertSettings ->
                AlertThresholdReviewContent(d, vm::setThreshold, vm::confirm, vm::cancel)
            }
        }
    }
}

/**
 * How much of each metric's window the stored readings cover (window seconds → 0–1), for Settings › Metrics' *Needs
 * more readings* ([app.mauri.sukrara.feature.settings.graph.MetricNeed]); read again when the windows change.
 */
@Composable
private fun rememberCoverage(
    deps: SettingsDeps,
    c: app.mauri.sukrara.graph.GraphConfig,
): Map<Long, Double> {
    val windows = (c.metrics(false) + c.metrics(true)).map { it.windowS }.filter { it > 0 }.toSortedSet()
    val flow =
        remember(deps, windows) {
            if (windows.isEmpty()) {
                kotlinx.coroutines.flow.flowOf(emptyMap())
            } else {
                kotlinx.coroutines.flow.combine(windows.map { w -> deps.coverage(w).map { w to it } }) { pairs ->
                    pairs.mapNotNull { (w, v) -> v?.let { w to it } }.toMap()
                }
            }
        }
    return flow.collectAsStateWithLifecycle(emptyMap()).value
}

/** The alerts that use the trend arrow (falling fast, rising fast). */
private val RateKinds = setOf(AlertKind.FALLING_FAST, AlertKind.RISING_FAST)

/** Readings › Trend arrow's, also behind the fast alerts' row. */
@Composable
private fun trendViewModel(deps: SettingsDeps): TrendArrowViewModel =
    viewModel { TrendArrowViewModel(deps.settings, deps.recent, deps.clock, deps.pumpArrows, deps.pump) }

/**
 * The fast alerts' *How the trend is calculated* row (docs/35 §7): the same setting as Readings › Trend arrow
 * (`glucose.trend`, one store), read-only while a follower mirrors the wearer's; [openTrend] opens that page.
 */
@Composable
private fun RateTrendRow(
    deps: SettingsDeps,
    readOnly: Boolean,
    openTrend: () -> Unit,
) {
    val vm = trendViewModel(deps)
    val ui by vm.ui.collectAsStateWithLifecycle()
    ui?.let { TrendChoiceRow(it, vm::choose, openTrend, readOnly) }
}

/**
 * The search's recent queries (`settings.searchRecent`), remembered and cleared on this phone only. A query is
 * remembered as its result opens another page: the write starts at once and finishes even though the start page leaves.
 */
@Composable
private fun recentSearches(deps: SettingsDeps): RecentSearch {
    val scope = rememberCoroutineScope()
    val text by remember(deps) { deps.settings.flow(SchemaPrefs.SearchRecent) }.collectAsStateWithLifecycle("")

    fun write(change: (String) -> String) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { deps.settings.update(SchemaPrefs.SearchRecent, change) }
        }
    }
    return remember(text, deps) {
        RecentSearch(
            RecentSearches.decode(text),
            remember = { q -> write { RecentSearches.encode(RecentSearches.add(RecentSearches.decode(it), q)) } },
            clear = { write { "" } },
        )
    }
}

@Composable
private fun alertsViewModel(
    deps: SettingsDeps,
): AlertsViewModel = viewModel(factory = viewModelFactory { initializer { AlertsViewModel(deps) } })

/** Settings › Insulin pump's state, which its row and the infusion set's on the first page say too. */
private fun insulinPumpViewModel(deps: SettingsDeps) =
    InsulinPumpViewModel(
        deps.settings,
        deps.pump,
        deps.clock,
        deps.infusionSet,
        deps.source,
        deps.sourceName,
        deps.settingsFrom.state.map { it.readOnly },
        deps.sourceNow,
    )

/**
 * What the example on a page outside the graph's is drawn with: the graph's settings, and whether a pump sends its active
 * insulin; null until they are read.
 */
@Composable
private fun exampleOf(deps: SettingsDeps): Pair<app.mauri.sukrara.graph.GraphConfig, Boolean>? {
    val config by viewModel { GraphViewModel(deps.settings) }.config.collectAsStateWithLifecycle()
    val pump by deps.pump.collectAsStateWithLifecycle(null)
    return config?.let { it to (pump?.source?.caps?.sendsIob == true) }
}

/** Android's page that lets alarms open over the lock screen, while it doesn't ([AlertRequirement.FullScreenIntent]). */
@Composable
private fun allowFullScreen(deps: SettingsDeps): (() -> Unit)? {
    val readiness by deps.readiness.readiness.collectAsStateWithLifecycle()
    // it is given in Android's settings: read again on the way back
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { deps.readiness.refresh() }
    val blocked = AlertRequirement.FullScreenIntent in readiness.missing
    return if (blocked) ({ deps.readiness.fix(AlertRequirement.FullScreenIntent) }) else null
}
