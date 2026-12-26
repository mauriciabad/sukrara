// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.data.nfc.TagIntents
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.findActivity
import app.mauri.sukrara.designsystem.openWeb
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsHighlight
import app.mauri.sukrara.designsystem.rows.groupsBackground
import app.mauri.sukrara.designsystem.source.sourceSummary
import app.mauri.sukrara.designsystem.support.reportProblem
import app.mauri.sukrara.feature.home.DataProblemScreen
import app.mauri.sukrara.feature.home.HomeAction
import app.mauri.sukrara.feature.home.HomeScreen
import app.mauri.sukrara.feature.home.HomeViewModel
import app.mauri.sukrara.feature.home.PanelPreview
import app.mauri.sukrara.feature.home.TreatmentHistoryScreen
import app.mauri.sukrara.feature.home.banners.HistoryPlace
import app.mauri.sukrara.feature.home.panelCard
import app.mauri.sukrara.feature.home.panelNotification
import app.mauri.sukrara.feature.home.pump.PumpPage
import app.mauri.sukrara.feature.home.pump.PumpViewModel
import app.mauri.sukrara.feature.sensor.libreview.LibreViewSignInRoute
import app.mauri.sukrara.feature.sensor.move.KeepHereRoute
import app.mauri.sukrara.feature.sensor.move.KeepHereViewModel
import app.mauri.sukrara.feature.sensor.move.MoveBackRoute
import app.mauri.sukrara.feature.sensor.move.MoveBackViewModel
import app.mauri.sukrara.feature.sensor.newsensor.NewSensorRoute
import app.mauri.sukrara.feature.sensor.newsensor.PumpSensorGate
import app.mauri.sukrara.feature.settings.AlertThresholdRows
import app.mauri.sukrara.feature.settings.DataLinks
import app.mauri.sukrara.feature.settings.DataPage
import app.mauri.sukrara.feature.settings.PreviewChoice
import app.mauri.sukrara.feature.settings.QuietKind
import app.mauri.sukrara.feature.settings.SettingsDeps
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.feature.settings.SettingsScreen
import app.mauri.sukrara.feature.settings.TestAlert
import app.mauri.sukrara.feature.settings.graph.MetricSlot
import app.mauri.sukrara.feature.settings.graph.WatchPage
import app.mauri.sukrara.feature.settings.graph.WatchSettingsContent
import app.mauri.sukrara.feature.settings.graph.WatchValueContent
import app.mauri.sukrara.feature.settings.sensor.ChooseSensorScreen
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsScreen
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsViewModel
import app.mauri.sukrara.feature.sharing.backup.BackupViewModel
import app.mauri.sukrara.feature.sharing.backup.ReplaceIdentityPage
import app.mauri.sukrara.feature.sharing.backup.ReplaceIdentityViewModel
import app.mauri.sukrara.feature.sharing.follower.FollowingPage
import app.mauri.sukrara.feature.sharing.follower.FollowingViewModel
import app.mauri.sukrara.feature.sharing.following
import app.mauri.sukrara.feature.sharing.setup.SetupScreen
import app.mauri.sukrara.feature.sharing.setup.SetupStep
import app.mauri.sukrara.feature.sharing.setup.SetupViewModel
import app.mauri.sukrara.feature.sharing.share.ApproveHost
import app.mauri.sukrara.feature.sharing.share.BackupPage
import app.mauri.sukrara.feature.sharing.share.InviteHereScreen
import app.mauri.sukrara.feature.sharing.share.NearbyScreen
import app.mauri.sukrara.feature.sharing.share.ProfilePage
import app.mauri.sukrara.feature.sharing.share.ShareScreen
import app.mauri.sukrara.feature.sharing.share.SharingScreen
import app.mauri.sukrara.feature.sharing.share.SharingViewModel
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.WatchDisplay
import app.mauri.sukrara.integrations.AppsPage
import app.mauri.sukrara.integrations.DataFileRows
import app.mauri.sukrara.integrations.broadcasts.BroadcastsPage
import app.mauri.sukrara.integrations.export.ExportPage
import app.mauri.sukrara.integrations.export.ExportPeriod
import app.mauri.sukrara.integrations.garmin.GarminApp
import app.mauri.sukrara.integrations.garmin.GarminPage
import app.mauri.sukrara.integrations.garmin.WatchKind
import app.mauri.sukrara.integrations.healthconnect.HealthConnectPage
import app.mauri.sukrara.integrations.history.ImportPage
import app.mauri.sukrara.integrations.libreview.LibreViewPage
import app.mauri.sukrara.integrations.localserver.NightscoutApiPage
import app.mauri.sukrara.integrations.localserver.XdripPage
import app.mauri.sukrara.integrations.medtrum.EasyViewPage
import app.mauri.sukrara.integrations.nightscout.NightscoutPage
import app.mauri.sukrara.integrations.omnipod.Omnipod5Page
import app.mauri.sukrara.integrations.pebble.PebblePage
import app.mauri.sukrara.integrations.pebble.PebblePlugin
import app.mauri.sukrara.integrations.tidepool.TidepoolPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.util.concurrent.atomic.AtomicBoolean
import app.mauri.sukrara.core.designsystem.R as DsR
import app.mauri.sukrara.feature.settings.R as SettingsR
import app.mauri.sukrara.feature.sharing.R as SharingR
import app.mauri.sukrara.integrations.R as IntegrationsR

/**
 * The app's screens. Each is a key on the back stack (Navigation 3), with its parent, its motion and its Back
 * from AppPages.kt.
 */
@Serializable
data object HomeRoute : AppRoute

/** Home again, over something half-way that an alarm's *Open Sukrara* found open ([AppBackStack.showHome]). */
@Serializable
data object GlucoseRoute : AppRoute

@Serializable
data object SetupRoute : AppRoute

/** Settings › Sharing: followers, requests, the identity conflict. */
@Serializable
data object SharingRoute : AppRoute

@Serializable
data object ShareRoute : AppRoute

/** An invite link opened on a phone that can't follow with it (it wears the sensor, or follows someone already). */
@Serializable
data class InviteHereRoute(
    val link: String,
) : AppRoute

/** "How you appear": the wearer's name and picture for followers (home's profile row, Settings › Sharing). */
@Serializable
data object ProfileRoute : AppRoute

/** Settings › Sharing › Over Bluetooth nearby: its switch, the fix, Pair nearby, the devices nearby. */
@Serializable
data object NearbyRoute : AppRoute

/** Backup: password manager, recovery code, relay backup (home's "Not backed up" card, Settings › Sharing). */
@Serializable
data object BackupRoute : AppRoute

/** Backup › Replace this identity: restore another or start fresh over the working one (confirmed). */
@Serializable
data object ReplaceIdentityRoute : AppRoute

/** Setup opened on one [step] (Settings › Sharing's Set up opens the identity step); Back returns where it was opened. */
@Serializable
data class SetupStepRoute(
    val step: SetupStep,
    /**
     * The source step confirming your own sensor at once: the new-sensor flow opened while someone else's glucose
     * shows (a change of whose glucose, asked with its history first: docs/44 Appendix G finding 11).
     */
    val yourSensor: Boolean = false,
    /** The source step confirming this source of yours at once (a `SourceKind` id: a pump's page chose it). */
    val review: String? = null,
    /** The pump stored with the source picked there (`PumpSystem.id`), not before. */
    val pump: String? = null,
) : AppRoute

@Serializable
data object DataProblemsRoute : AppRoute

/** Settings › Share with apps (LibreView, Tidepool, Nightscout upload, the xDrip+ server, apps on this phone). */
@Serializable
data object AppsRoute : AppRoute

/** Settings › Share with apps › Nightscout upload. */
@Serializable
data object NightscoutUploadRoute : AppRoute

/** Settings › Import and export › Export data. */
@Serializable
data object ExportRoute : AppRoute

/** Settings › Import and export › Import history (also setup's *Bring your history back*). */
@Serializable
data object ImportRoute : AppRoute

/**
 * Import history with LibreView's page in Sukrara opened at once (home's and setup's *Bring back 90 days from LibreView*:
 * LibreView has no online way, the person downloads and Sukrara takes the file: docs/52 "LibreView in Sukrara").
 */
@Serializable
data object ImportLibreViewRoute : AppRoute

/** Export data on everything this phone keeps: setup's *Export CSV first* before a role change deletes it. */
@Serializable
data object ExportAllRoute : AppRoute

/** Home › Last 24 hours › See all: the Treatments page (#207). */
@Serializable
data object TreatmentsRoute : AppRoute

/** The Pump page (S3): the card's shape or its parts' badges. */
@Serializable
data object PumpRoute : AppRoute

/** Settings › Share with apps › LibreView. */
@Serializable
data object LibreViewRoute : AppRoute

/** Settings › Share with apps › Tidepool. */
@Serializable
data object TidepoolRoute : AppRoute

/** Settings › Insulin pump › Medtrum EasyView (docs/54 I5). */
@Serializable
data object MedtrumRoute : AppRoute

/** Settings › Insulin pump › Omnipod 5 (docs/54 I4). */
@Serializable
data object Omnipod5Route : AppRoute

/** Settings › Share with apps › Nightscout API on this phone. */
@Serializable
data object NightscoutApiRoute : AppRoute

/** Settings › Share with apps › Send glucose to apps. */
@Serializable
data object BroadcastsRoute : AppRoute

/** Settings › Share with apps › Garmin (Sukrara's link to the watch: the face, later its data field and app). */
@Serializable
data object GarminRoute : AppRoute

/**
 * Settings › Share with apps › Garmin › a watch's *Sukrara*: that watch's own settings (the watch as a place, docs/38);
 * [page] = one value's page ([WatchPage] by name), null = the watch's page. [name] = Garmin Connect's name for it.
 */
@Serializable
data class GarminWatchRoute(
    val watch: Long,
    val name: String,
    val page: String? = null,
) : AppRoute

/** Settings › Share with apps › Pebble (Sukrara's link to the watch, and its plugin in the Pebble app). */
@Serializable
data object PebbleRoute : AppRoute

/** Settings › Share with apps › xDrip+ server (also from the Garmin page, for other faces and data fields). */
@Serializable
data object XdripRoute : AppRoute

/** Settings › Share with apps › Health Connect (also what Health Connect opens as the privacy rationale). */
@Serializable
data object HealthConnectRoute : AppRoute

/** One settings page ([SettingsRoute]) on the back stack: [page] names it, [kind] is an alert kind page's contract id. */
@Serializable
data class SettingsKey(
    val page: String,
    val kind: String? = null,
    val serial: String? = null,
    val review: Boolean = false,
) : AppRoute {
    fun route(): SettingsRoute =
        when (page) {
            "pen" -> {
                serial?.let(SettingsRoute::Pen) ?: SettingsRoute.Pens
            }

            "penmodel" -> {
                serial?.let(SettingsRoute::PenModel) ?: SettingsRoute.Pens
            }

            "pendoses" -> {
                serial?.let { SettingsRoute.PenDoses(it, review) } ?: SettingsRoute.Pens
            }

            "alerts" -> {
                SettingsRoute.Alerts
            }

            "kind" -> {
                kind?.let(AlertKind::fromWire)?.let(SettingsRoute::AlertKindPage) ?: SettingsRoute.Alerts
            }

            "night" -> {
                SettingsRoute.NightAlerts
            }

            "nightkind" -> {
                kind?.let(AlertKind::fromWire)?.let(SettingsRoute::NightKindPage) ?: SettingsRoute.NightAlerts
            }

            "quiet" -> {
                kind?.let { k -> QuietKind.entries.firstOrNull { it.name == k } }?.let(SettingsRoute::QuietRulePage)
                    ?: SettingsRoute.Alerts
            }

            "finetuning" -> {
                SettingsRoute.AlertsFineTuning
            }

            "readings" -> {
                SettingsRoute.Readings
            }

            "trend" -> {
                SettingsRoute.TrendArrow
            }

            "graph" -> {
                SettingsRoute.Graph
            }

            "metrics" -> {
                SettingsRoute.Metrics
            }

            "metric" -> {
                kind?.let { k -> MetricSlot.entries.firstOrNull { it.name == k } }?.let(SettingsRoute::MetricPage)
                    ?: SettingsRoute.Metrics
            }

            "last" -> {
                SettingsRoute.LastTreatment
            }

            "tirrings" -> {
                SettingsRoute.TirRings
            }

            "metricsshown" -> {
                SettingsRoute.MetricsShown
            }

            "metricsorder" -> {
                SettingsRoute.MetricsOrder
            }

            "pumpstatus" -> {
                SettingsRoute.PumpStatus
            }

            "files" -> {
                SettingsRoute.ImportExport
            }

            "marks" -> {
                SettingsRoute.GraphMarks
            }

            "graphpart" -> {
                kind?.let { k -> GraphPart.entries.firstOrNull { it.name == k } }?.let(SettingsRoute::PartPage) ?: SettingsRoute.Graph
            }

            "lock" -> {
                SettingsRoute.LockScreen
            }

            "car" -> {
                SettingsRoute.AndroidAuto
            }

            "pens" -> {
                SettingsRoute.Pens
            }

            "pendetection" -> {
                SettingsRoute.PenDetection
            }

            "reliability" -> {
                SettingsRoute.Reliability
            }

            "statusbar" -> {
                SettingsRoute.StatusBar
            }

            "sensorend" -> {
                SettingsRoute.SensorEnd
            }

            "about" -> {
                SettingsRoute.About
            }

            "review" -> {
                SettingsRoute.ThresholdReview
            }

            "advanced" -> {
                SettingsRoute.Advanced
            }

            "log" -> {
                SettingsRoute.Log
            }

            "root" -> {
                SettingsRoute.Root
            }

            "from" -> {
                SettingsRoute.SettingsFrom
            }

            "pump" -> {
                SettingsRoute.Pump
            }

            "modenames" -> {
                SettingsRoute.ModeNames
            }

            "placement" -> {
                SettingsRoute.Placement
            }

            "timeshown" -> {
                SettingsRoute.TimeShown
            }

            "shape" -> {
                SettingsRoute.InsulinShape
            }

            "scale" -> {
                SettingsRoute.ShapeScale
            }

            "set" -> {
                SettingsRoute.InfusionSet
            }

            "mysets" -> {
                SettingsRoute.MySets
            }

            "addset" -> {
                SettingsRoute.AddSet
            }

            "setbrand" -> {
                SettingsRoute.SetBrand(kind)
            }

            "oneset" -> {
                kind?.let(SettingsRoute::OneSet) ?: SettingsRoute.MySets
            }

            "customset" -> {
                SettingsRoute.CustomSet
            }

            "sources" -> {
                SettingsRoute.AlertSources
            }

            "help" -> {
                SettingsRoute.Help
            }

            "guides" -> {
                SettingsRoute.Guides
            }

            "guide" -> {
                SettingsRoute.Guide
            }

            else -> {
                SettingsRoute.Overview
            }
        }

    companion object {
        fun of(route: SettingsRoute): SettingsKey =
            when (route) {
                SettingsRoute.Overview -> SettingsKey("overview")
                SettingsRoute.Alerts -> SettingsKey("alerts")
                is SettingsRoute.AlertKindPage -> SettingsKey("kind", route.kind.wire)
                SettingsRoute.NightAlerts -> SettingsKey("night")
                SettingsRoute.AlertSources -> SettingsKey("sources")
                is SettingsRoute.NightKindPage -> SettingsKey("nightkind", route.kind.wire)
                is SettingsRoute.QuietRulePage -> SettingsKey("quiet", route.which.name)
                SettingsRoute.AlertsFineTuning -> SettingsKey("finetuning")
                SettingsRoute.Readings -> SettingsKey("readings")
                SettingsRoute.TrendArrow -> SettingsKey("trend")
                SettingsRoute.Graph -> SettingsKey("graph")
                SettingsRoute.Metrics -> SettingsKey("metrics")
                is SettingsRoute.MetricPage -> SettingsKey("metric", route.slot.name)
                SettingsRoute.LastTreatment -> SettingsKey("last")
                SettingsRoute.TirRings -> SettingsKey("tirrings")
                SettingsRoute.MetricsShown -> SettingsKey("metricsshown")
                SettingsRoute.MetricsOrder -> SettingsKey("metricsorder")
                SettingsRoute.PumpStatus -> SettingsKey("pumpstatus")
                SettingsRoute.ImportExport -> SettingsKey("files")
                SettingsRoute.GraphMarks -> SettingsKey("marks")
                is SettingsRoute.PartPage -> SettingsKey("graphpart", route.part.name)
                SettingsRoute.LockScreen -> SettingsKey("lock")
                SettingsRoute.AndroidAuto -> SettingsKey("car")
                SettingsRoute.Pens -> SettingsKey("pens")
                SettingsRoute.PenDetection -> SettingsKey("pendetection")
                is SettingsRoute.Pen -> SettingsKey("pen", serial = route.serial)
                is SettingsRoute.PenModel -> SettingsKey("penmodel", serial = route.serial)
                is SettingsRoute.PenDoses -> SettingsKey("pendoses", serial = route.serial, review = route.review)
                SettingsRoute.Reliability -> SettingsKey("reliability")
                SettingsRoute.StatusBar -> SettingsKey("statusbar")
                SettingsRoute.SensorEnd -> SettingsKey("sensorend")
                SettingsRoute.About -> SettingsKey("about")
                SettingsRoute.ThresholdReview -> SettingsKey("review")
                SettingsRoute.Advanced -> SettingsKey("advanced")
                SettingsRoute.Log -> SettingsKey("log")
                SettingsRoute.Root -> SettingsKey("root")
                SettingsRoute.SettingsFrom -> SettingsKey("from")
                SettingsRoute.Pump -> SettingsKey("pump")
                SettingsRoute.ModeNames -> SettingsKey("modenames")
                SettingsRoute.Placement -> SettingsKey("placement")
                SettingsRoute.TimeShown -> SettingsKey("timeshown")
                SettingsRoute.InsulinShape -> SettingsKey("shape")
                SettingsRoute.ShapeScale -> SettingsKey("scale")
                SettingsRoute.InfusionSet -> SettingsKey("set")
                SettingsRoute.MySets -> SettingsKey("mysets")
                SettingsRoute.AddSet -> SettingsKey("addset")
                is SettingsRoute.SetBrand -> SettingsKey("setbrand", route.brand)
                is SettingsRoute.OneSet -> SettingsKey("oneset", route.id)
                SettingsRoute.CustomSet -> SettingsKey("customset")
                SettingsRoute.Guides -> SettingsKey("guides")
                SettingsRoute.Guide -> SettingsKey("guide")
                SettingsRoute.Help -> SettingsKey("help")
            }
    }
}

/** A pen page asked for from outside (the read card, a notification): the pen, and whether its big read's Review. */
data class PenTarget(
    val serial: String,
    val review: Boolean = false,
)

/** The new-sensor flow: home's Pair sensor, the "Sensor ended" notification, [SensorSetupActivity]. */
@Serializable
data object NewSensorKey : AppRoute

/** THE LibreView account screen (one account for the app): the new-sensor flow, Settings › Sensor, Share with apps › LibreView. */
@Serializable
data object LibreViewSignInKey : AppRoute

/** Settings › Sensor (the settings start page's Sensor row; the new-sensor flow's "change it in Settings › Sensor"). */
@Serializable
data object SensorSettingsKey : AppRoute

/** Settings › Sensor › Choose sensor: which one it is, for a source that doesn't say (#315). */
@Serializable
data object ChooseSensorKey : AppRoute

/** *Move to the Libre app* (#272): Settings › Sensor, the source picker, the two-apps state, an ended sensor. */
@Serializable
data object MoveBackKey : AppRoute

/** *Keep it in Sukrara* (two apps on one sensor). */
@Serializable
data object KeepHereKey : AppRoute

/** Settings › Source: whose glucose and where it comes from, with the source's own rows (docs/44). */
@Serializable
data object SourceKey : AppRoute

/** Settings › Source › the service that brings the glucose (Juggluco, a site, LibreLinkUp, MiniMed, another Sukrara). */
@Serializable
data object SourceServiceKey : AppRoute

/** Settings › Source › *Choose pump* › a pump ([system], a `PumpSystem` id). */
@Serializable
data class ConnectPumpKey(
    val system: String,
) : AppRoute

/** Settings › Source › MiniMed › CareLink: the MiniMed source's second channel (docs/51). */
@Serializable
data object CareLinkKey : AppRoute

/**
 * A pump with a page of its own was picked (*Choose pump*, setup's pump step): true = its page opens. From Settings
 * ([visit]) the page connects it; in the walk it is chosen already and only what it needs shows (AAPS's steps, the
 * notification access, EasyView's sign-in), over the step that follows.
 */
private fun openPump(
    backStack: AppBackStack,
    pump: PumpSystem?,
    visit: Boolean,
): Boolean {
    val page =
        when (pump) {
            PumpSystem.Medtrum -> MedtrumRoute
            PumpSystem.Omnipod5 -> if (visit) ConnectPumpKey(pump.id) else Omnipod5Route
            PumpSystem.Aaps -> ConnectPumpKey(pump.id)
            PumpSystem.MiniMed, PumpSystem.Tandem, PumpSystem.TandemMobi -> ConnectPumpKey(pump.id).takeIf { visit }
            PumpSystem.Nightscout, PumpSystem.Sukrara, PumpSystem.Other, null -> null
        } ?: return false
    backStack.push(page)
    return true
}

/** Invite links (`sukrara:` / `https://sukrara.mauri.app/join…`) open setup's join step (or say where they work). */
fun isInviteLink(uri: Uri?): Boolean =
    uri != null &&
        (uri.scheme == "sukrara" || (uri.scheme == "https" && uri.host == "sukrara.mauri.app" && uri.path.orEmpty().startsWith("/join")))

/**
 * The Garmin watch app's *Open on phone* (contracts/watchface/app SPEC §4.3): [GARMIN_SETUP_URL] (or its Spanish
 * `/es/garmin/setup/`) opens Settings › Share with apps › Garmin.
 */
fun isGarminSetupLink(uri: Uri?): Boolean =
    uri != null &&
        uri.scheme == "https" &&
        uri.host == "sukrara.mauri.app" &&
        uri.path.orEmpty().let { it.startsWith("/garmin/setup") || it.startsWith("/es/garmin/setup") }

/**
 * What Sukrara's plugin in the Pebble app opens to be allowed (docs/68 "The plugin's source"): [PEBBLE_CONNECT_URL] (or its Spanish
 * `/es/pebble/connect/`) with a key after the #, which only [PebblePlugin.ask] reads.
 */
fun isPebbleConnectLink(uri: Uri?): Boolean =
    uri != null &&
        uri.scheme == "https" &&
        uri.host == "sukrara.mauri.app" &&
        uri.path.orEmpty().let { it.startsWith("/pebble/connect") || it.startsWith("/es/pebble/connect") }

/**
 * The page a make of watch has in Share with apps. Garmin's where this version has none for a Pebble any more ([pebbleShown]): both list what
 * wasn't logged from any watch.
 */
internal fun watchPage(
    watch: WatchKind,
    pebbleShown: Boolean,
): AppRoute =
    when (watch) {
        WatchKind.Garmin -> GarminRoute
        WatchKind.Pebble -> if (pebbleShown) PebbleRoute else GarminRoute
    }

/** The page the plugin opens on the phone (the website says what to do where Sukrara didn't open). */
const val PEBBLE_CONNECT_URL = "https://sukrara.mauri.app/pebble/connect/"

/** The page the watch app opens on the phone (the website says how to get here without Sukrara). */
const val GARMIN_SETUP_URL = "https://sukrara.mauri.app/garmin/setup/"

@Composable
fun SukraraNavigation(
    graph: AppGraph,
    deepLink: Uri?,
    /** The app that opened [deepLink], as Android wrote it down ([PebblePlugin.openedBy]); null = it doesn't say. */
    deepLinkFrom: String?,
    openNewSensor: Boolean,
    onNewSensorShow: () -> Unit,
    modifier: Modifier = Modifier,
    openPen: PenTarget? = null,
    onPenShow: () -> Unit = {},
    openHealthConnect: Boolean = false,
    onHealthConnectShow: () -> Unit = {},
    openAbout: Boolean = false,
    onAboutShow: () -> Unit = {},
    /** The icon's shortcut (*Help and feedback*) or App info's link (Settings): that page, until it is open. */
    openSettings: SettingsRoute? = null,
    onSettingsShow: () -> Unit = {},
    openPump: Boolean = false,
    onPumpShow: () -> Unit = {},
    openSet: Boolean = false,
    onSetShow: () -> Unit = {},
    openGlucose: Boolean = false,
    onGlucoseShow: () -> Unit = {},
    /** *Not logged from your watch* was tapped: that watch's page, until it is open. */
    openWatch: WatchKind? = null,
    onWatchShow: () -> Unit = {},
    /** A CSV opened with Sukrara (MainActivity's [OpenedFile]), until it is handed to Import history. */
    openFile: Uri? = null,
    onFileShow: () -> Unit = {},
) {
    val backStack = rememberAppBackStack()
    // Health Connect's "why does this app need it" link: the page that says what is written and why
    val healthShown by rememberUpdatedState(onHealthConnectShow)
    LaunchedEffect(openHealthConnect) {
        if (!openHealthConnect) return@LaunchedEffect
        backStack.openFromOutside(HealthConnectRoute)
        healthShown()
    }
    // the update notification's tap (#188): Settings › About
    val aboutShown by rememberUpdatedState(onAboutShow)
    LaunchedEffect(openAbout) {
        if (!openAbout) return@LaunchedEffect
        backStack.openFromOutside(SettingsKey("about"))
        aboutShown()
    }
    // the icon's Help and feedback, App info's Additional settings in the app (#312)
    val settingsShown by rememberUpdatedState(onSettingsShow)
    LaunchedEffect(openSettings) {
        backStack.openFromOutside(SettingsKey.of(openSettings ?: return@LaunchedEffect))
        settingsShown()
    }
    // the set's reminder and the reservoir prompt (their tap): Settings › Infusion set
    val setShown by rememberUpdatedState(onSetShow)
    LaunchedEffect(openSet) {
        if (!openSet) return@LaunchedEffect
        backStack.openFromOutside(SettingsKey.of(SettingsRoute.InfusionSet))
        setShown()
    }
    // an alarm's page, *Open Sukrara*: the glucose, not the page the app was left on
    val glucoseShown by rememberUpdatedState(onGlucoseShow)
    LaunchedEffect(openGlucose) {
        if (!openGlucose) return@LaunchedEffect
        backStack.showHome()
        glucoseShown()
    }
    // the new-time-zone prompt (its tap): the Pump page
    val pumpShown by rememberUpdatedState(onPumpShow)
    LaunchedEffect(openPump) {
        if (!openPump) return@LaunchedEffect
        backStack.openFromOutside(PumpRoute)
        pumpShown()
    }
    // *Not logged from your watch* (its tap): the page of the watch it came from
    val watchShown by rememberUpdatedState(onWatchShow)
    LaunchedEffect(openWatch) {
        val watch = openWatch ?: return@LaunchedEffect
        backStack.openFromOutside(watchPage(watch, graph.integrations.pebbleShown.first()))
        watchShown()
    }
    // a CSV opened with Sukrara (Chrome's Open, Files' Open with, #299): Import history, which imports it at once or
    // says why not; before setup, over setup (Back returns to it)
    val fileShown by rememberUpdatedState(onFileShow)
    LaunchedEffect(openFile) {
        val file = openFile ?: return@LaunchedEffect
        graph.integrations.openedFile.value = file
        if (graph.spec.first() == null && SetupRoute !in backStack) backStack.push(SetupRoute)
        if (backStack.last() != ImportLibreViewRoute) backStack.openFromOutside(ImportRoute)
        fileShown()
    }
    // the pen read card's *Check it* / *Review*: Settings › Insulin pens › that pen (› its last big read)
    val penShown by rememberUpdatedState(onPenShow)
    LaunchedEffect(openPen) {
        val target = openPen ?: return@LaunchedEffect
        val serial = target.serial
        backStack.openFromOutside(
            SettingsKey.of(if (target.review) SettingsRoute.PenDoses(serial, review = true) else SettingsRoute.Pen(serial)),
        )
        penShown()
    }
    // a request (a notification tap, also while the app is open) opens the flow once
    val newSensorShown by rememberUpdatedState(onNewSensorShow)
    val launcher = LocalContext.current
    LaunchedEffect(openNewSensor) {
        if (openNewSensor) {
            // an online source's sensor is started elsewhere: Settings › Sensor says where, or takes its start
            // (*Sensor ended*'s *Replace sensor*, docs/44 decision 10)
            // an ended sensor whose new one starts in another app on this phone: that app, as home's button
            val spec = graph.spec.first()
            val itsApp =
                graph.home.sensorAppScreen(spec)?.takeIf {
                    // a cold start: the source says its sensor's state a moment later
                    withTimeoutOrNull(SENSOR_STATE_WAIT_MS) {
                        graph.monitor.hub.state
                            .first { it.sensor == SensorState.Ended || it.sensor is SensorState.PastEnd }
                    } != null
                }
            if (itsApp != null) {
                open(launcher, itsApp)
            } else {
                backStack.openFromOutside(if (spec?.online == true) SensorSettingsKey else NewSensorKey)
            }
            newSensorShown()
        }
    }
    // no answer stored (a first launch, or an install updated from before the question): setup opens on top of home;
    // Back on its first step leaves it. Once answered setup never opens by itself: home's Finish setup banner resumes a
    // walk left half-way
    LaunchedEffect(Unit) {
        if (graph.source.data
                .first()
                .spec == null && SetupRoute !in backStack
        ) {
            backStack.push(SetupRoute)
        }
    }
    // a wearer whose only step left is Bring your history back (setup done before it existed, or the database was
    // replaced by an update): that one step, once per launch (not again after a rotation or a restored process), never
    // over setup itself (which offers it as its last step)
    var historyOffered by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (historyOffered) return@LaunchedEffect
        graph.setup.historyDue.first { it }
        historyOffered = true
        if (backStack.routes.none { it is SetupRoute || it is SetupStepRoute }) backStack.push(SetupStepRoute(SetupStep.History))
    }
    // a live follow found behind the source in use at start (link.json `behind`): Settings › Source opens with Keep
    // following {name}?, once per launch (it stays asked there until answered)
    var behindShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (behindShown) return@LaunchedEffect
        graph.followBehind.first { it != null }
        behindShown = true
        if (SourceKey !in backStack) backStack.push(SourceKey)
    }
    // an invite link says where it works, once per link: a recreated activity keeps it
    var handledLink by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(deepLink) {
        val link = deepLink?.toString()
        if (link != null && isGarminSetupLink(deepLink) && link != handledLink) {
            handledLink = link
            // the Garmin page works for a wearer and a follower alike; before setup is done, setup is where to act
            if (graph.spec.first() == null) {
                if (SetupRoute !in backStack) backStack.push(SetupRoute)
            } else {
                backStack.openFromOutside(GarminRoute)
            }
        }
        // the link has a key: it is kept nowhere here, not even to know it was opened (the plugin asks about each once)
        if (link != null && isPebbleConnectLink(deepLink)) {
            // its key in use is read by then
            graph.ready.await()
            when {
                !graph.integrations.pebbleShown.first() -> {}

                graph.spec.first() == null -> {
                    if (SetupRoute !in backStack) backStack.push(SetupRoute)
                }

                else -> {
                    graph.integrations.pebblePlugin.ask(link, deepLinkFrom)
                    backStack.openFromOutside(PebbleRoute)
                }
            }
        }
        if (link != null && isInviteLink(deepLink) && link != handledLink) {
            handledLink = link
            val spec = graph.spec.first()
            val follow = graph.follower.engine.state.value
            if (spec != null && (!spec.stream || follow.following)) {
                backStack.openFromOutside(InviteHereRoute(link))
            } else {
                // a phone that can follow: setup's join step starts with the link (whose glucose and the source first if
                // there is no source yet)
                graph.setup.pendingInvite.value = link
                if (spec?.stream == true) {
                    backStack.openFromOutside(SetupStepRoute(SetupStep.Join))
                } else if (SetupRoute !in backStack) {
                    backStack.push(SetupRoute)
                }
            }
        }
    }
    val context = LocalContext.current
    val navScope = rememberCoroutineScope()
    // *Example* or *Your data* on the settings pages: one choice while Settings is open, a new one each time it opens
    val previewChoice = remember(backStack.routes.any { it is SettingsKey }) { PreviewChoice() }
    val home: @Composable () -> Unit = {
        HomeScreen(
            viewModel = viewModel(factory = HomeViewModel.factory(graph.home)),
            onAction = { route(it, backStack, context, graph.home) },
            onOpenDataProblems = { backStack.push(DataProblemsRoute) },
        )
    }
    Box(modifier) {
        AppScreens(
            backStack = backStack,
            entryProvider =
                entryProvider {
                    entry<HomeRoute> { home() }
                    entry<GlucoseRoute> { home() }
                    entry<TreatmentsRoute> {
                        TreatmentHistoryScreen(
                            viewModel = viewModel(factory = HomeViewModel.factory(graph.home, HomeViewModel.HISTORY_WINDOW)),
                            onAction = { route(it, backStack, context, graph.home) },
                            onBack = { backStack.pop(TreatmentsRoute) },
                        )
                    }
                    entry<PumpRoute> {
                        val vm: PumpViewModel = viewModel(factory = PumpViewModel.factory(graph.pumpPage))
                        val state by vm.state.collectAsStateWithLifecycle()
                        PumpPage(
                            state,
                            onBack = { backStack.pop(PumpRoute) },
                            onSet = { backStack.push(SettingsKey.of(SettingsRoute.InfusionSet)) },
                            onSettings = { backStack.push(SettingsKey("pump")) },
                        )
                    }
                    entry<SharingRoute> {
                        val close = { backStack.pop(SharingRoute) }
                        val loaded by graph.specLoaded.collectAsStateWithLifecycle(null)
                        val spec = loaded?.spec
                        // sharing is your glucose's, read here (docs/44): anywhere else the page says so and leads to Source
                        if (loaded != null && spec?.owner != true) {
                            SettingsPage(stringResource(SettingsR.string.st_sharing), close) {
                                FooterText(stringResource(SettingsR.string.st_sharing_not_here))
                                SettingsGroup {
                                    NavigationRow(
                                        stringResource(SettingsR.string.st_source_title),
                                        { backStack.push(SourceKey) },
                                        summary = spec?.let { sourceSummary(it) },
                                        icon = DsR.drawable.ds_ic_water_drop,
                                    )
                                }
                                DataLinks(DataPage.Sharing, wearer = false) { openData(it, backStack) }
                            }
                            return@entry
                        }
                        // the settings page's title and Back (system / predictive back comes with AppScreens)
                        SettingsPage(stringResource(SettingsR.string.st_sharing), close, scroll = false) {
                            SharingScreen(
                                viewModel = viewModel(factory = SharingViewModel.factory(graph.setup.sharing)),
                                onSetUpSharing = { backStack.push(SetupStepRoute(SetupStep.Identity)) },
                                onShare = { backStack.push(ShareRoute) },
                                onReview = graph.setup.laterRequests::review,
                                onProfile = { backStack.push(ProfileRoute) },
                                onBackup = { backStack.push(BackupRoute) },
                                onNearby = { backStack.push(NearbyRoute) },
                                onClose = close,
                                links = { DataLinks(DataPage.Sharing, wearer = true) { openData(it, backStack) } },
                                onUpdate = {
                                    AppUpdate.open(context, context.graph.updates != null) { backStack.push(SettingsKey("about")) }
                                },
                            )
                        }
                    }
                    entry<NearbyRoute> {
                        val close = { backStack.pop(NearbyRoute) }
                        SettingsPage(stringResource(SharingR.string.sh_nearby_title), close, scroll = false) {
                            NearbyScreen(viewModel = viewModel(factory = SharingViewModel.factory(graph.setup.sharing)), onClose = close)
                        }
                    }
                    entry<InviteHereRoute> { key ->
                        SettingsPage(stringResource(SharingR.string.sh_invite_here_page), { backStack.pop(key) }, scroll = false) {
                            val spec by graph.spec.collectAsStateWithLifecycle(null)
                            InviteHereScreen(key.link, spec)
                        }
                    }
                    entry<ProfileRoute> {
                        val close = { backStack.pop(ProfileRoute) }
                        SettingsPage(stringResource(SharingR.string.sh_profile_title), close) {
                            ProfilePage(
                                viewModel = viewModel(factory = SharingViewModel.factory(graph.setup.sharing)),
                                onDone = close,
                                onSetUpSharing = { backStack.push(SetupStepRoute(SetupStep.Identity)) },
                            )
                        }
                    }
                    entry<BackupRoute> {
                        SettingsPage(stringResource(SharingR.string.sh_backup_title), { backStack.pop(BackupRoute) }) {
                            BackupPage(
                                viewModel = viewModel(factory = BackupViewModel.factory(graph.setup.sharing)),
                                onSetUpSharing = { backStack.push(SetupStepRoute(SetupStep.Identity)) },
                                onReplace = { backStack.push(ReplaceIdentityRoute) },
                            )
                            // Backup is the wearer's page only
                            DataLinks(DataPage.Backup, wearer = true) { openData(it, backStack) }
                        }
                    }
                    entry<ReplaceIdentityRoute> {
                        val vm: ReplaceIdentityViewModel = viewModel(factory = ReplaceIdentityViewModel.factory(graph.setup))
                        val close = { backStack.pop(ReplaceIdentityRoute) }
                        SettingsPage(stringResource(SharingR.string.sh_replace_title), { vm.back(close) }) {
                            ReplaceIdentityPage(
                                viewModel = vm,
                                onClose = close,
                                // back to Backup (it is under this page)
                                onBackUp = close,
                                onInvite = {
                                    backStack.pop(ReplaceIdentityRoute)
                                    backStack.push(ShareRoute)
                                },
                            )
                        }
                    }
                    entry<ShareRoute> {
                        val vm: SharingViewModel = viewModel(factory = SharingViewModel.factory(graph.setup.sharing))
                        val invite by vm.invite.collectAsStateWithLifecycle()
                        val travel by vm.nearby.collectAsStateWithLifecycle()
                        val progress by vm.progress.collectAsStateWithLifecycle()
                        // what followers get: the pump card too while a pump source is on this phone's card (P1)
                        val hasPump =
                            remember {
                                graph.monitor.pumpHub.state
                                    .map { it.source != null }
                            }
                        val pump by hasPump.collectAsStateWithLifecycle(false)
                        ShareScreen(
                            invite,
                            onCreate = vm::createInvite,
                            onAnother = vm::newInvite,
                            onBack = { backStack.pop(ShareRoute) },
                            internetOff = !travel.internet,
                            onTurnOnInternet = { vm.setInternet(true) },
                            progress = progress,
                            onReview = graph.setup.laterRequests::review,
                            onDone = { backStack.pop(ShareRoute) },
                            pump = pump,
                        )
                    }
                    entry<SetupRoute> {
                        // LibreLinkUp: *Bring back 90 days from LibreView* opens LibreView's page in Sukrara at once
                        val load by graph.specLoaded.collectAsStateWithLifecycle(null)
                        SetupScreen(
                            viewModel = viewModel(factory = SetupViewModel.factory(graph.setup)),
                            // the sensor step embeds the new-sensor flow; its Done / Cancel lands back on setup
                            onOpenSensorSetup = { backStack.push(NewSensorKey) },
                            onMoveToLibreApp = { backStack.push(MoveBackKey) },
                            thresholdRows = { settings, onThreshold -> AlertThresholdRows(settings, onThreshold) },
                            onExportHistory = { backStack.push(ExportAllRoute) },
                            onDone = { backStack.pop(SetupRoute) },
                            sendTestAlert = rememberSendTestAlert(graph.settingsUi.deps),
                            onOpenHistoryImport = {
                                // MiniMed with its CareLink signed in: *Bring back 90 days from CareLink* starts it
                                graph.integrations.bringBackCareLink()
                                backStack.pop(SetupRoute)
                                backStack.push(historyImportRoute(load))
                            },
                            onUpdateGarmin = { app, newer -> updateGarmin(context, backStack, app, newer) },
                            onUpdateSukrara = {
                                AppUpdate.open(context, context.graph.updates != null) { backStack.push(SettingsKey("about")) }
                            },
                            careLink = { place -> CareLinkSetup(graph, place, null) },
                            setChoices = { SetupSets(graph) { backStack.push(SettingsKey.of(it)) } },
                            onOpenPump = { pump, visit -> openPump(backStack, pump, visit) },
                        )
                    }
                    entry<SetupStepRoute> { key ->
                        val load by graph.specLoaded.collectAsStateWithLifecycle(null)
                        SetupScreen(
                            viewModel =
                                viewModel(
                                    factory =
                                        SetupViewModel.factory(
                                            graph.setup,
                                            startAt = key.step,
                                            review =
                                                SourceSpec.YourSensor.takeIf { key.yourSensor }
                                                    ?: SourceKind.of(key.review)?.let { SourceSpec.of(Person.Yours, it) },
                                            pump = key.pump,
                                        ),
                                ),
                            onOpenSensorSetup = { backStack.push(NewSensorKey) },
                            onMoveToLibreApp = { backStack.push(MoveBackKey) },
                            thresholdRows = { settings, onThreshold -> AlertThresholdRows(settings, onThreshold) },
                            onExportHistory = { backStack.push(ExportAllRoute) },
                            onDone = { backStack.pop(key) },
                            sendTestAlert = rememberSendTestAlert(graph.settingsUi.deps),
                            onOpenHistoryImport = {
                                graph.integrations.bringBackCareLink()
                                backStack.pop(key)
                                backStack.push(historyImportRoute(load))
                            },
                            onUpdateGarmin = { app, newer -> updateGarmin(context, backStack, app, newer) },
                            onUpdateSukrara = {
                                AppUpdate.open(context, context.graph.updates != null) { backStack.push(SettingsKey("about")) }
                            },
                            careLink = { place -> CareLinkSetup(graph, place, null) },
                            setChoices = { SetupSets(graph) { backStack.push(SettingsKey.of(it)) } },
                            onOpenPump = { pump, visit -> openPump(backStack, pump, visit) },
                        )
                    }
                    entry<NewSensorKey> {
                        // a sensor paired here is your glucose: while someone else's shows, that change of whose glucose
                        // is asked first with what it deletes (setup's source step), never made by the pairing itself
                        val theirs by produceState<Boolean?>(null) { value = graph.spec.first()?.person == Person.Theirs }
                        when (theirs) {
                            true -> {
                                LaunchedEffect(Unit) {
                                    backStack.pop(NewSensorKey)
                                    backStack.push(SetupStepRoute(SetupStep.Source, yourSensor = true))
                                }
                            }

                            false -> {
                                // a pump's sensor (MiniMed the source, or MiniMed Mobile on this phone) is asked about
                                // first: pairing or taking it over here would cut SmartGuard's CGM (docs/51 "Sensor")
                                val pump by produceState<Pair<Boolean, Boolean>?>(null) {
                                    value =
                                        (graph.spec.first()?.kind == SourceKind.MiniMed) to
                                        (graph.integrations.miniMedPhone.installed() != null)
                                }
                                var pairHere by rememberSaveable { mutableStateOf(false) }
                                val (source, installed) = pump ?: return@entry
                                if ((source || installed) && !pairHere) {
                                    PumpSensorGate(
                                        onPump = {
                                            backStack.pop(NewSensorKey)
                                            // MiniMed already reads it: nothing to do; else its own step
                                            if (!source) backStack.push(SetupStepRoute(SetupStep.Source))
                                        },
                                        onPairHere = {
                                            if (source) {
                                                // never paired while MiniMed is the source: the source changes first
                                                backStack.pop(NewSensorKey)
                                                backStack.push(SetupStepRoute(SetupStep.Source, yourSensor = true))
                                            } else {
                                                pairHere = true
                                            }
                                        },
                                        onBack = { backStack.pop(NewSensorKey) },
                                    )
                                } else {
                                    // the ground a group's rows read on (its first step is one)
                                    BareScreen(MaterialTheme.colorScheme.groupsBackground) {
                                        NewSensorRoute(
                                            viewModel = viewModel(factory = graph.sensorUi.newSensorViewModels),
                                            onSignIn = { backStack.push(LibreViewSignInKey) },
                                            onDone = { backStack.pop(NewSensorKey) },
                                            onUseDexcomShare = {
                                                backStack.pop(NewSensorKey)
                                                backStack.push(SetupStepRoute(SetupStep.Source, review = SourceKind.DexcomShare.id))
                                            },
                                        )
                                    }
                                }
                            }

                            null -> {
                                Unit
                            }
                        }
                    }
                    entry<LibreViewSignInKey> {
                        BareScreen {
                            LibreViewSignInRoute(
                                viewModel = viewModel(factory = graph.sensorUi.libreViewViewModels),
                                onBack = { backStack.pop(LibreViewSignInKey) },
                            )
                        }
                    }
                    entry<SettingsKey> { key ->
                        SettingsScreen(
                            deps = graph.settingsUi.deps,
                            route = key.route(),
                            navigate = { backStack.push(SettingsKey.of(it)) },
                            onBack = { backStack.pop(key) },
                            openSensor = { backStack.push(SensorSettingsKey) },
                            openSource = { backStack.push(SourceKey) },
                            // Settings › Insulin pump's *Sets and reminders*: the Pump page (the set's home)
                            openSourceService = {
                                backStack.push(SourceKey)
                                // the sensor Sukrara reads has no service page: its row on Source leads on
                                navScope.launch {
                                    if (graph.spec
                                            .first()
                                            ?.kind
                                            .let { it != null && it != SourceKind.Sensor }
                                    ) {
                                        backStack.push(
                                            SourceServiceKey,
                                        )
                                    }
                                }
                            },
                            openChoosePump = { backStack.push(SetupStepRoute(SetupStep.Pump)) },
                            // Settings › Sharing: share / QR, followers, requests (no identity yet: its Set up opens setup)
                            openSharing = { backStack.push(SharingRoute) },
                            openApps = { backStack.push(AppsRoute) },
                            openClinicUpload = { backStack.push(LibreViewRoute) },
                            openClinicTidepool = { backStack.push(TidepoolRoute) },
                            openProfile = { backStack.push(ProfileRoute) },
                            openBackup = { backStack.push(BackupRoute) },
                            openExport = { backStack.push(ExportRoute) },
                            openImport = { backStack.push(ImportRoute) },
                            // the optional setup steps left for later: the walk goes on into them, on top of Settings
                            openFinishSetup = {
                                navScope.launch {
                                    graph.setup.continueExtras()
                                    if (SetupRoute !in backStack) backStack.push(SetupRoute)
                                }
                            },
                            // the Readings, Graph and Metrics pages show home's own panel, redrawn as each setting changes
                            preview = { PanelPreview(viewModel(factory = HomeViewModel.factory(graph.home))) },
                            // and the same on a preview's own ground: *Your data* beside *Example* (#315)
                            ownPreview = { all ->
                                PanelPreview(viewModel(factory = HomeViewModel.factory(graph.home)), sides = 0.dp, all = all)
                            },
                            ownNotification = { coloured ->
                                panelNotification(viewModel(factory = HomeViewModel.factory(graph.home)), coloured)
                            },
                            ownCard = { panelCard(viewModel(factory = HomeViewModel.factory(graph.home))) },
                            previewChoice = previewChoice,
                            // Import and export's Import history and Export data (`:integrations`' rows and state)
                            dataRows = {
                                DataFileRows(
                                    viewModel(factory = graph.integrations.appsViewModels),
                                    openImport = { backStack.push(ImportRoute) },
                                    openExport = { backStack.push(ExportRoute) },
                                )
                            },
                        )
                    }
                    entry<AppsRoute> {
                        val role by graph.specLoaded.collectAsStateWithLifecycle(null)
                        SettingsPage(stringResource(IntegrationsR.string.in_apps_title), { backStack.pop(AppsRoute) }) {
                            AppsPage(
                                viewModel = viewModel(factory = graph.integrations.appsViewModels),
                                now = graph.clock::now,
                                openNightscout = { backStack.push(NightscoutUploadRoute) },
                                openLibreView = { backStack.push(LibreViewRoute) },
                                openNightscoutApi = { backStack.push(NightscoutApiRoute) },
                                openTidepool = { backStack.push(TidepoolRoute) },
                                openBroadcasts = { backStack.push(BroadcastsRoute) },
                                openHealthConnect = { backStack.push(HealthConnectRoute) },
                                openGarmin = { backStack.push(GarminRoute) },
                                openPebble = { backStack.push(PebbleRoute) },
                                openXdrip = { backStack.push(XdripRoute) },
                            )
                            role?.let { r -> DataLinks(DataPage.Apps, r.spec?.owner == true) { openData(it, backStack) } }
                        }
                    }
                    for (key in listOf(ImportRoute, ImportLibreViewRoute)) {
                        entry(key) {
                            SettingsPage(stringResource(IntegrationsR.string.in_import_title), { backStack.pop(key) }) {
                                ImportPage(
                                    viewModel(factory = graph.integrations.importViewModels),
                                    openTidepool = { backStack.push(TidepoolRoute) },
                                    // the MiniMed source's own CareLink page: its *Sign in again* (Back returns here)
                                    openCareLinkSource = { backStack.push(CareLinkKey) },
                                    libreViewPage = key == ImportLibreViewRoute,
                                )
                            }
                        }
                    }
                    entry<BroadcastsRoute> {
                        SettingsPage(stringResource(IntegrationsR.string.in_bc_title), { backStack.pop(BroadcastsRoute) }) {
                            BroadcastsPage(viewModel(factory = graph.integrations.broadcastsViewModels), graph.clock::now)
                        }
                    }
                    entry<GarminRoute> {
                        SettingsPage(stringResource(IntegrationsR.string.in_garmin_title), { backStack.pop(GarminRoute) }) {
                            GarminPage(
                                viewModel(factory = graph.integrations.garminViewModels),
                                graph.clock::now,
                                openXdrip = { backStack.push(XdripRoute) },
                                openWatch = { id, name -> backStack.push(GarminWatchRoute(id, name)) },
                                updateSukrara = {
                                    AppUpdate.open(context, graph.updates != null) { backStack.push(SettingsKey("about")) }
                                },
                            )
                        }
                    }
                    entry<GarminWatchRoute> { r ->
                        val store = graph.integrations.watchSettings
                        val app by graph.integrations.watchAppConfig.collectAsStateWithLifecycle(null)
                        val own by remember(r.watch) {
                            store?.displays?.map { it[r.watch] ?: WatchDisplay() } ?: flowOf(WatchDisplay())
                        }.collectAsStateWithLifecycle(null)
                        val link by graph.integrations.aura.state
                            .collectAsStateWithLifecycle()
                        // Garmin Connect answered and no longer lists it: its page offers to let its values go
                        val gone = link.answering == true && link.watches.none { it.id == r.watch }
                        val set: (WatchDisplay) -> Unit = { d -> navScope.launch { store?.set(r.watch, d, r.name) } }
                        val back = { backStack.pop(r) }
                        val a = app
                        val o = own
                        if (a != null && o != null) {
                            when (val p = WatchPage.entries.firstOrNull { it.name == r.page }) {
                                null -> {
                                    WatchSettingsContent(
                                        r.name,
                                        a,
                                        o,
                                        set,
                                        { backStack.push(r.copy(page = it.name)) },
                                        back,
                                        gone = gone,
                                    )
                                }

                                else -> {
                                    val pump by graph.monitor.pumpHub.state
                                        .collectAsStateWithLifecycle()
                                    WatchValueContent(p, a, o, set, back, pump = pump.source)
                                }
                            }
                        }
                    }
                    entry<PebbleRoute> {
                        val separate = stringResource(SettingsR.string.st_alerts_separate)
                        SettingsPage(stringResource(IntegrationsR.string.in_pebble_title), { backStack.pop(PebbleRoute) }) {
                            PebblePage(
                                viewModel(factory = graph.integrations.pebbleViewModels),
                                graph.clock::now,
                                openAlerts = {
                                    SettingsHighlight.request(separate)
                                    backStack.push(SettingsKey.of(SettingsRoute.Alerts))
                                },
                                updateSukrara = {
                                    AppUpdate.open(context, graph.updates != null) { backStack.push(SettingsKey("about")) }
                                },
                            )
                        }
                    }
                    entry<XdripRoute> {
                        SettingsPage(stringResource(IntegrationsR.string.in_apps_xdrip), { backStack.pop(XdripRoute) }) {
                            XdripPage(viewModel(factory = graph.integrations.xdripViewModels), graph.clock::now)
                        }
                    }
                    entry<HealthConnectRoute> {
                        SettingsPage(stringResource(IntegrationsR.string.in_hc_title), { backStack.pop(HealthConnectRoute) }) {
                            HealthConnectPage(viewModel(factory = graph.integrations.healthConnectViewModels), graph.clock::now)
                        }
                    }
                    entry<MedtrumRoute> {
                        SettingsPage(stringResource(IntegrationsR.string.in_mt_title), { backStack.pop(MedtrumRoute) }) {
                            EasyViewPage(viewModel(factory = graph.integrations.easyViewViewModels))
                            // opened from *Choose pump*: signing in is choosing it; signed in already, one button does
                            UseMedtrum(
                                graph,
                                fromList = SetupStepRoute(SetupStep.Pump) in backStack,
                                openSource = {
                                    backStack.leavePumpLists()
                                    backStack.push(SetupStepRoute(SetupStep.Source, pump = PumpSystem.Medtrum.id))
                                },
                            )
                        }
                    }
                    entry<Omnipod5Route> {
                        SettingsPage(stringResource(IntegrationsR.string.in_op5_title), { backStack.pop(Omnipod5Route) }) {
                            Omnipod5Page(viewModel(factory = graph.integrations.omnipod5ViewModels))
                        }
                    }
                    entry<TidepoolRoute> {
                        SettingsPage(stringResource(IntegrationsR.string.in_tp_title), { backStack.pop(TidepoolRoute) }) {
                            TidepoolPage(viewModel(factory = graph.integrations.tidepoolViewModels))
                        }
                    }
                    entry<NightscoutApiRoute> {
                        SettingsPage(stringResource(IntegrationsR.string.in_nsapi_title), { backStack.pop(NightscoutApiRoute) }) {
                            NightscoutApiPage(viewModel(factory = graph.integrations.nightscoutApiViewModels), graph.clock::now)
                        }
                    }
                    entry<NightscoutUploadRoute> {
                        val role by graph.specLoaded.collectAsStateWithLifecycle(null)
                        SettingsPage(stringResource(IntegrationsR.string.in_ns_title), { backStack.pop(NightscoutUploadRoute) }) {
                            role?.let { r ->
                                NightscoutPage(viewModel(factory = graph.integrations.nightscoutViewModels(r.spec?.owner == true)))
                            }
                        }
                    }
                    entry<LibreViewRoute> {
                        val role by graph.specLoaded.collectAsStateWithLifecycle(null)
                        SettingsPage(stringResource(IntegrationsR.string.in_lv_title), { backStack.pop(LibreViewRoute) }) {
                            role?.let { r ->
                                LibreViewPage(
                                    viewModel(factory = graph.integrations.libreViewViewModels(r.spec?.owner == true)),
                                    openAccount = { backStack.push(LibreViewSignInKey) },
                                )
                            }
                        }
                    }
                    entry<ExportRoute> {
                        val role by graph.specLoaded.collectAsStateWithLifecycle(null)
                        SettingsPage(stringResource(IntegrationsR.string.in_export_title), { backStack.pop(ExportRoute) }) {
                            role?.let { r -> ExportPage(viewModel(factory = graph.integrations.exportViewModels(r.spec?.owner == false))) }
                        }
                    }
                    entry<ExportAllRoute> {
                        val role by graph.specLoaded.collectAsStateWithLifecycle(null)
                        SettingsPage(stringResource(IntegrationsR.string.in_export_title), { backStack.pop(ExportAllRoute) }) {
                            role?.let { r ->
                                ExportPage(
                                    viewModel(factory = graph.integrations.exportViewModels(r.spec?.owner == false, ExportPeriod.All)),
                                )
                            }
                        }
                    }
                    entry<SensorSettingsKey> {
                        SensorSettingsScreen(
                            viewModel = viewModel(factory = SensorSettingsViewModel.factory(graph.sensorSettings)),
                            clock = graph.clock,
                            onPairNewSensor = { backStack.push(NewSensorKey) },
                            onSignIn = { backStack.push(LibreViewSignInKey) },
                            onBack = { backStack.pop(SensorSettingsKey) },
                            onSensorEnd = { backStack.push(SettingsKey.of(SettingsRoute.SensorEnd)) },
                            onSource = { backStack.push(SourceKey) },
                            onMoveToLibreApp = { backStack.push(MoveBackKey) },
                            onKeepHere = { backStack.push(KeepHereKey) },
                            onChooseSensor = { backStack.push(ChooseSensorKey) },
                        )
                    }
                    entry<ChooseSensorKey> {
                        ChooseSensorScreen(
                            viewModel = viewModel(factory = SensorSettingsViewModel.factory(graph.sensorSettings)),
                            onBack = { backStack.pop(ChooseSensorKey) },
                        )
                    }
                    entry<MoveBackKey> {
                        MoveBackRoute(
                            viewModel = viewModel(factory = MoveBackViewModel.factory(graph.moveBack)),
                            onBack = { backStack.pop(MoveBackKey) },
                            onSeeHere = { backStack.push(SourceKey) },
                        )
                    }
                    entry<KeepHereKey> {
                        KeepHereRoute(
                            viewModel = viewModel(factory = KeepHereViewModel.factory(graph.moveBack.keepHerePort())),
                            onBack = { backStack.pop(KeepHereKey) },
                            onScan = { backStack.push(NewSensorKey) },
                        )
                    }
                    entry<SourceKey> {
                        SourceScreen(
                            graph,
                            openStep = { backStack.push(SetupStepRoute(it)) },
                            openSensor = { backStack.push(SensorSettingsKey) },
                            openService = { backStack.push(SourceServiceKey) },
                            openPump = { system ->
                                when (system) {
                                    PumpSystem.Omnipod5 -> backStack.push(Omnipod5Route)

                                    PumpSystem.Medtrum -> backStack.push(MedtrumRoute)

                                    PumpSystem.Aaps, PumpSystem.Tandem, PumpSystem.TandemMobi -> backStack.push(ConnectPumpKey(system.id))

                                    // nothing of it arrives: its infusion set is what Sukrara counts
                                    PumpSystem.Other -> backStack.push(SettingsKey.of(SettingsRoute.InfusionSet))

                                    // beside another sensor: its page says what it needs
                                    PumpSystem.MiniMed, PumpSystem.Nightscout -> backStack.push(SetupStepRoute(SetupStep.Pump))

                                    PumpSystem.Sukrara -> backStack.push(SourceServiceKey)
                                }
                            },
                            openInsulinPump = { backStack.push(SettingsKey.of(SettingsRoute.Pump)) },
                            openImport = { backStack.push(ImportRoute) },
                            openClinic = { backStack.push(if (it == FlowPlace.Tidepool) TidepoolRoute else LibreViewRoute) },
                            onBack = { backStack.pop(SourceKey) },
                        )
                    }
                    entry<SourceServiceKey> {
                        SourceServiceScreen(
                            graph,
                            openStep = { backStack.push(SetupStepRoute(it)) },
                            openSensor = { backStack.push(SensorSettingsKey) },
                            openNewSensor = { backStack.push(NewSensorKey) },
                            openImport = { backStack.push(ImportRoute) },
                            openSettingsFrom = { backStack.push(SettingsKey.of(SettingsRoute.SettingsFrom)) },
                            // the source is cleared: setup again, on top of home
                            onLeftStream = {
                                backStack.restartAt(SetupRoute)
                            },
                            onBack = { backStack.pop(SourceServiceKey) },
                        )
                    }
                    entry<ConnectPumpKey> { key ->
                        PumpSystem.of(key.system)?.let { system ->
                            ConnectPumpScreen(
                                graph,
                                system,
                                // the lists go: Back from the source's step returns to Source, where nothing changed
                                openSource = { review, pump ->
                                    if (pump != null) backStack.leavePumpLists()
                                    backStack.push(SetupStepRoute(SetupStep.Source, review = review?.kind?.id, pump = pump?.id))
                                },
                                openImport = { backStack.push(ImportRoute) },
                                // AAPS: what to turn on there stays on screen until its first data comes
                                onConnect = { if (system != PumpSystem.Aaps) backStack.leavePumpLists() },
                                onBack = { backStack.pop(key) },
                            )
                        }
                    }
                    entry<CareLinkKey> {
                        CareLinkScreen(
                            graph,
                            openSensor = { backStack.push(SensorSettingsKey) },
                            onBack = { backStack.pop(CareLinkKey) },
                            openImport = { backStack.push(ImportRoute) },
                        )
                    }
                    entry<DataProblemsRoute> {
                        val problems by graph.home.dataProblems.collectAsStateWithLifecycle()
                        LaunchedEffect(problems.isEmpty()) { if (problems.isEmpty()) backStack.pop(DataProblemsRoute) }
                        DataProblemScreen(
                            problems = problems,
                            onCopyReport = { copy(context, it) },
                            onAcknowledge = graph.home::acknowledge,
                            onBack = { backStack.pop(DataProblemsRoute) },
                            // damaged settings lead straight to the alert levels
                            onOpenAlertSettings = { backStack.push(SettingsKey.of(SettingsRoute.Alerts)) },
                        )
                    }
                },
        )
        // an access request shows over whatever is open, except where the wearer is busy setting up or pairing
        val busy = backStack.last().let { it is SetupRoute || it is SetupStepRoute || it is NewSensorKey || it is LibreViewSignInKey }
        if (!busy) {
            ApproveHost(viewModel(factory = SharingViewModel.factory(graph.setup.sharing)), graph.setup.laterRequests)
        }
    }
}

/** A data page's *See also* link (docs/35 §7): Sharing, Share with apps, Backup, Import and export. */
private fun openData(
    page: DataPage,
    backStack: AppBackStack,
) {
    backStack.push(
        when (page) {
            DataPage.Sharing -> SharingRoute
            DataPage.Apps -> AppsRoute
            DataPage.Backup -> BackupRoute
            DataPage.Files -> SettingsKey.of(SettingsRoute.ImportExport)
        },
    )
}

/**
 * THE VERSION RULE's *Update* for a Garmin watch app (home's banner, setup's Garmin step): Sukrara's own update when
 * the watch app is [newer] (the GitHub version: About's updater; Google Play: its listing), else the watch app's
 * Connect IQ listing in the phone's language.
 */
private fun updateGarmin(
    context: Context,
    backStack: AppBackStack,
    app: String,
    newer: Boolean,
) {
    if (newer) {
        AppUpdate.open(context, context.graph.updates != null) { backStack.push(SettingsKey("about")) }
        return
    }
    val watchApp = GarminApp.entries.firstOrNull { it.key == app } ?: return
    val language =
        context.resources.configuration.locales[0]
            .language
    context.openWeb(watchApp.storeUrl(language))
}

/**
 * Where setup's history step goes: LibreLinkUp's *Bring back 90 days from LibreView* opens LibreView's page in Sukrara at
 * once (its download comes straight back, #299); every other source Import history.
 */
private fun historyImportRoute(load: AppGraph.SpecLoad?): AppRoute =
    if (load?.spec?.kind == SourceKind.LibreLinkUp) ImportLibreViewRoute else ImportRoute

/**
 * Setup's *Send a test alert*: Settings' real test alert ([TestAlert.kind], the same notification as an alert's page and
 * Alert reliability); null while alerts are off or none is on.
 */
@Composable
private fun rememberSendTestAlert(deps: SettingsDeps): (() -> Unit)? {
    val alerts by deps.alertSettings.settings.collectAsStateWithLifecycle(null)
    val settings = alerts ?: return null
    val kind = TestAlert.kind(settings) ?: return null
    return remember(settings, kind) { { deps.alertPlayback.sendTest(kind, settings) } }
}

/** Where each home action leads: an in-app destination or the system / another feature's screen. */
private fun route(
    action: HomeAction,
    backStack: AppBackStack,
    context: Context,
    home: HomeModule,
) {
    when (action) {
        // the walk where it was left, or each skipped step (setup decides); a double tap opens it once
        HomeAction.OpenSetup -> {
            backStack.push(SetupRoute)
        }

        HomeAction.OpenSettings -> {
            backStack.push(SettingsKey.of(SettingsRoute.Overview))
        }

        HomeAction.PairSensor -> {
            backStack.push(NewSensorKey)
        }

        HomeAction.KeepSensorHere -> {
            backStack.push(KeepHereKey)
        }

        HomeAction.MoveToLibreApp, HomeAction.ContinueMoving -> {
            backStack.push(MoveBackKey)
        }

        HomeAction.TakeSensorBack -> {
            backStack.push(NewSensorKey)
        }

        HomeAction.SeeGlucoseHere -> {
            backStack.push(SourceKey)
        }

        // no readings from a running sensor: its state, source and account, not a new pairing
        HomeAction.OpenSensor -> {
            backStack.push(SensorSettingsKey)
        }

        // an online source's state, site and sign-in
        HomeAction.OpenSource -> {
            backStack.push(SourceKey)
        }

        HomeAction.AddTreatment -> {
            open(context, Intent(NavTargets.ACTION_QUICK_TREATMENT).putExtra(NavTargets.EXTRA_FROM_APP, true))
        }

        HomeAction.Treat -> {
            open(
                context,
                Intent(NavTargets.ACTION_QUICK_TREATMENT)
                    .putExtra(NavTargets.EXTRA_FROM_APP, true)
                    .putExtra(NavTargets.EXTRA_TREATMENT, true),
            )
        }

        is HomeAction.EditTreatment -> {
            open(
                context,
                Intent(NavTargets.ACTION_QUICK_TREATMENT)
                    .putExtra(NavTargets.EXTRA_TREATMENT_ID, action.id)
                    .putExtra(NavTargets.EXTRA_FROM_APP, true),
            )
        }

        HomeAction.OpenNightAlerts -> {
            backStack.push(SettingsKey.of(SettingsRoute.NightAlerts))
        }

        // the guide tip (#303): Settings › Graph and metrics, Back returns home
        HomeAction.OpenGuide -> {
            backStack.push(SettingsKey.of(SettingsRoute.Guide))
        }

        // the car tip (#366): the page has the switch, Back returns home
        HomeAction.OpenAndroidAuto -> {
            backStack.push(SettingsKey.of(SettingsRoute.AndroidAuto))
        }

        // #312: a failed alert step, the last crash
        HomeAction.ReportProblem -> {
            context.reportProblem()
        }

        HomeAction.ReportCrash -> {
            context.reportProblem(crash = true)
        }

        HomeAction.OpenAlertSettings -> {
            backStack.push(SettingsKey.of(SettingsRoute.Alerts))
        }

        HomeAction.OpenAlertReliability -> {
            backStack.push(SettingsKey.of(SettingsRoute.Reliability))
        }

        HomeAction.OpenChoosePump -> {
            backStack.push(SetupStepRoute(SetupStep.Pump))
        }

        HomeAction.OpenAlertSources -> {
            backStack.push(SettingsKey.of(SettingsRoute.AlertSources))
        }

        HomeAction.EnableBluetooth -> {
            openSystemScreen(context, Settings.ACTION_BLUETOOTH_SETTINGS)
        }

        // the notification read too (CareLink kept), then its step: the access to allow, the check
        HomeAction.ReadMiniMedMobile -> {
            home.readMiniMedMobile()
            backStack.push(SetupStepRoute(SetupStep.Sensor))
        }

        // the history tip: CareLink's import or the Nightscout read-back starts; its page opens (LibreView: its steps)
        HomeAction.BringBackHistory -> {
            when (home.bringBackHistory()) {
                null -> Unit
                HistoryPlace.Nightscout -> backStack.push(SourceKey)
                HistoryPlace.CareLink -> backStack.push(ImportRoute)
                HistoryPlace.LibreView -> backStack.push(ImportLibreViewRoute)
            }
        }

        // MiniMed's way out: Sukrara's access page, MiniMed Mobile, its notification settings (Settings › Source when
        // MiniMed isn't there; the checklist when Android may block the access as a restricted setting: its steps)
        HomeAction.MiniMedAccess, HomeAction.OpenMiniMed, HomeAction.MiniMedNotifications -> {
            home.miniMedScreen(action)?.let { open(context, it) }
                ?: backStack.push(if (action == HomeAction.MiniMedAccess) SetupStepRoute(SetupStep.Sensor) else SourceKey)
        }

        // the official app's own front page; gone meanwhile: Settings › Source
        HomeAction.OpenSensorApp -> {
            home.sensorAppScreen()?.let { open(context, it) } ?: backStack.push(SourceKey)
        }

        HomeAction.OpenDateSettings -> {
            openSystemScreen(context, Settings.ACTION_DATE_SETTINGS)
        }

        HomeAction.FreeUpSpace -> {
            openSystemScreen(context, StorageManager.ACTION_MANAGE_STORAGE)
        }

        HomeAction.ResumeMonitoring -> {
            home.resumeMonitoring()
        }

        // the launcher's own dialog places the combined widget; home re-checks on resume and the pin callback. A
        // refused request turns the banner into the hand-made way (touch & hold the home screen)
        HomeAction.AddWidget -> {
            context.findActivity()?.let {
                context.graph.widgets.presence
                    .pin(it) { context.graph.home.refresh() }
            }
        }

        HomeAction.OpenBackup -> {
            backStack.push(BackupRoute)
        }

        HomeAction.OpenProfile -> {
            backStack.push(ProfileRoute)
        }

        HomeAction.Share -> {
            backStack.push(ShareRoute)
        }

        HomeAction.OpenClinicUpload -> {
            backStack.push(LibreViewRoute)
        }

        HomeAction.OpenTreatments -> {
            backStack.push(TreatmentsRoute)
        }

        HomeAction.OpenPump -> {
            backStack.push(PumpRoute)
        }

        HomeAction.OpenTidepool -> {
            backStack.push(TidepoolRoute)
        }

        HomeAction.TurnOnUpdates -> {
            context.graph.updateSuggestion?.turnOn()
        }

        HomeAction.TurnOnGarmin -> {
            val graph = context.graph
            graph.scope.launch { graph.integrations.aura.setOn(true) }
        }

        is HomeAction.UpdateGarmin -> {
            updateGarmin(context, backStack, action.app, action.newer)
        }

        HomeAction.UpdateSukrara -> {
            AppUpdate.open(context, context.graph.updates != null) { backStack.push(SettingsKey("about")) }
        }

        HomeAction.AllowTaps -> {
            TagIntents.openAllow(context)
        }

        is HomeAction.OpenPen -> {
            backStack.push(SettingsKey("pen", serial = action.serial))
        }

        // the module's state changes by itself once System UI says hello again; a failure is said in a toast
        HomeAction.RestartSystemUi -> {
            val graph = context.graph
            val app = context.applicationContext
            // one restart at a time: a second tap while it runs would kill System UI again
            if (restartingSystemUi.compareAndSet(false, true)) {
                graph.scope.launch {
                    val problem =
                        try {
                            graph.monitor.root.access
                                .restartSystemUi()
                        } finally {
                            restartingSystemUi.set(false)
                        } ?: return@launch
                    withContext(Dispatchers.Main) {
                        Toast.makeText(app, app.getString(R.string.app_restart_systemui_failed, problem), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        // only what is blocked goes off (pen reading, *Open Sukrara when you scan a sensor*); Settings turns it on again
        is HomeAction.TurnOffTaps -> {
            val graph = context.graph
            graph.scope.launch {
                if (action.taps.pen) graph.pens.turnOff()
                if (action.taps.sensor) graph.sensor.tapLaunch.set(false)
                home.refresh()
            }
        }
    }
}

/** A *Restart System UI* from home is running. */
private val restartingSystemUi = AtomicBoolean(false)

private fun copy(
    context: Context,
    text: String,
) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Sukrara", text))
}

/**
 * A screen without its own page scaffold (New sensor, LibreView sign-in): the theme's background and content colour
 * under it and its content clear of the status and navigation bars (without it the window's dark background showed
 * through in the light theme and the step bar sat under the status bar).
 */
@Composable
private fun BareScreen(
    color: Color = MaterialTheme.colorScheme.background,
    content: @Composable () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = color) {
        Box(Modifier.safeDrawingPadding()) { content() }
    }
}

/** How long *Replace sensor* waits for the source to say its sensor ended before it opens the new-sensor flow instead. */
private const val SENSOR_STATE_WAIT_MS = 2_000L
