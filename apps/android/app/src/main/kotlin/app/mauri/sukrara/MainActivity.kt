// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.Intent
import android.net.Uri
import android.nfc.Tag
import android.nfc.tech.NfcV
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import app.mauri.sukrara.core.data.nfc.ReaderMode
import app.mauri.sukrara.core.data.nfc.ReaderModeHost
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.designsystem.dialog.LocalGlucoseUnit
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.LocalMySets
import app.mauri.sukrara.help.HelpActivity
import app.mauri.sukrara.integrations.garmin.WatchKind
import app.mauri.sukrara.integrations.history.OpenedFile
import app.mauri.sukrara.integrations.pebble.PebblePlugin
import app.mauri.sukrara.monitor.service.StartReason
import app.mauri.sukrara.pen.PenPageRead
import app.mauri.sukrara.pen.PenReadingHere
import app.mauri.sukrara.pen.PenSearch
import app.mauri.sukrara.pen.PenTag
import app.mauri.sukrara.sensor.pairing.PairingLoad
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * The one activity: launcher, invite links (`sukrara:` / `https://sukrara.mauri.app/join`), the Garmin watch app's setup
 * link (`https://sukrara.mauri.app/garmin/setup/`), the Pebble plugin's (`https://sukrara.mauri.app/pebble/connect/`), a CSV opened with Sukrara (Chrome's *Open*, Files' *Open with*:
 * [OpenedFile], Import history imports it).
 */
class MainActivity :
    OpenedByPersonActivity(),
    ReaderModeHost {
    /** THE owner of this activity's reader mode: insulin pens on any page, a sensor alone on the new-sensor page. */
    override val readerMode = ReaderMode.of(this)

    /** Reads a pen held to the phone on any page. */
    private val penRead by lazy { PenPageRead(this, graph.pens) }

    private var deepLink by mutableStateOf<Uri?>(null)

    /** The app that opened [deepLink] (the Pebble plugin's link counts only from the Pebble app). */
    private var deepLinkFrom: String? = null

    /** A request to open the new-sensor flow, until the navigation has opened it. */
    private var openNewSensor by mutableStateOf(false)

    /** The pen whose page a pen read card asked for, until the navigation has opened it. */
    private var openPen by mutableStateOf<PenTarget?>(null)

    /** Health Connect asked for the privacy rationale, until the navigation has opened the Health Connect page. */
    private var openHealth by mutableStateOf(false)

    /** The update notification asked for Settings › About, until the navigation has opened it. */
    private var openAbout by mutableStateOf(false)
    private var openPump by mutableStateOf(false)
    private var openSet by mutableStateOf(false)
    private var openGlucose by mutableStateOf(false)

    /** The make of watch whose page *Not logged from your watch* asked for, until the navigation has opened it. */
    private var openWatch by mutableStateOf<WatchKind?>(null)

    /** Settings or Help and feedback, asked for from outside (the icon's shortcut, App info), until it is open. */
    private var openSettings by mutableStateOf<SettingsRoute?>(null)

    /** A CSV opened with Sukrara ([OpenedFile]: checked, never its extras), until the navigation has handed it over. */
    private var openFile by mutableStateOf<Uri?>(null)

    /** The 24-hour setting and time zone the screens show times in ([ClockText.signature]), read again on every return. */
    private var clockLook by mutableStateOf(ClockText.signature())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            deepLinkFrom = PebblePlugin.openedBy(this)
            deepLink = intent?.data
            askNewSensor(intent)
            openPen = penPage(intent)
            openHealth = healthRationale(intent)
            openAbout = intent?.action == NavTargets.ACTION_ABOUT_PAGE
            openPump = intent?.action == NavTargets.ACTION_PUMP_PAGE
            openSet = intent?.action == NavTargets.ACTION_INFUSION_SET
            openGlucose = intent?.action == NavTargets.ACTION_GLUCOSE
            openWatch = askedWatch(intent)
            openSettings = settingsPage(intent)
            openFile = OpenedFile.of(this, intent)
            updateSukrara(intent)
        }
        lookForPens()
        val graph = graph
        setContent {
            // the person's glucose unit: every number the screens show and every number input follows it
            val unit by remember { graph.graphConfig.map { it.unit }.distinctUntilChanged() }.collectAsState(GlucoseUnit.MGDL)
            SukraraTheme {
                // her custom sets' names and looks, for every set a screen names
                val mine by remember { graph.mySets }.collectAsState(emptyList())
                CompositionLocalProvider(
                    LocalGlucoseUnit provides unit,
                    LocalClockLook provides clockLook,
                    LocalMySets provides mine,
                ) {
                    SukraraNavigation(
                        graph,
                        deepLink,
                        deepLinkFrom,
                        openNewSensor,
                        { openNewSensor = false },
                        Modifier.fillMaxSize(),
                        openPen = openPen,
                        onPenShow = { openPen = null },
                        openHealthConnect = openHealth,
                        onHealthConnectShow = { openHealth = false },
                        openAbout = openAbout,
                        onAboutShow = { openAbout = false },
                        openSettings = openSettings,
                        onSettingsShow = { openSettings = null },
                        openPump = openPump,
                        onPumpShow = { openPump = false },
                        openSet = openSet,
                        onSetShow = { openSet = false },
                        openGlucose = openGlucose,
                        onGlucoseShow = { openGlucose = false },
                        openWatch = openWatch,
                        onWatchShow = { openWatch = null },
                        openFile = openFile,
                        onFileShow = { openFile = null },
                    )
                    if (penRead.reading) PenReadingHere(graph.pens)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Android says it only during this call
        deepLinkFrom = PebblePlugin.openedBy(this)
        deepLink = intent.data
        askNewSensor(intent)
        penPage(intent)?.let { openPen = it }
        if (healthRationale(intent)) openHealth = true
        if (intent.action == NavTargets.ACTION_ABOUT_PAGE) openAbout = true
        if (intent.action == NavTargets.ACTION_PUMP_PAGE) openPump = true
        if (intent.action == NavTargets.ACTION_INFUSION_SET) openSet = true
        if (intent.action == NavTargets.ACTION_GLUCOSE) openGlucose = true
        askedWatch(intent)?.let { openWatch = it }
        settingsPage(intent)?.let { openSettings = it }
        OpenedFile.of(this, intent)?.let { openFile = it }
        updateSukrara(intent)
    }

    /** A follower's *No data* alarm's *Update* ([NavTargets.ACTION_UPDATE_SUKRARA]): what home's *Update* does. */
    private fun updateSukrara(i: Intent?) {
        if (i?.action != NavTargets.ACTION_UPDATE_SUKRARA) return
        AppUpdate.open(this, graph.updates != null) { openAbout = true }
    }

    /**
     * The new-sensor flow for [i] (a notification, a widget, a sensor tap), only when Sukrara asked for it
     * ([SensorSetupGate]: another app's intent just opens the app). A tap only when no sensor is being read
     * ([SensorSetupGate.tapOpensPairing]); else the app just opens.
     */
    private fun askNewSensor(i: Intent?) {
        val request = SensorSetupGate.request(i) ?: return
        if (!request.fromSensorTap) {
            openNewSensor = true
            return
        }
        askForTappedSensor()
    }

    /** A sensor tapped, *Open Sukrara when you scan a sensor* on: its flow, only when no sensor is being read. */
    private fun askForTappedSensor() {
        lifecycleScope.launch {
            val current = (graph.sensor.pairings.load() as? PairingLoad.Ok)?.pairing
            val shown = graph.monitor.hub.state.value
            val reads = shown.source != SourceStatus.NotStarted
            if (SensorSetupGate.tapOpensPairing(current, shown.sensor.takeIf { reads })) openNewSensor = true
        }
    }

    /**
     * Whoever reads pens has them read by whatever page is open (#234): Android's own way, which opens Sukrara, first
     * runs a check that a NovoPen fails by timing out. Paying with the phone is off meanwhile (reader mode turns card
     * emulation off), so for anyone else it is never asked for. Tapping a sensor keeps opening its flow.
     */
    private fun lookForPens() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                graph.ready.await()
                launch { penRead.showResults() }
                combine(graph.pens.readable, graph.sensor.tapLaunch.on, ::Pair).collect { (pens, sensors) ->
                    readerMode.always(PenSearch.flags(pens, sensors)?.let { ReaderMode.Search(it, onTag = ::onTag) })
                    if (pens) graph.pens.looking()
                }
            }
        }
    }

    private fun onTag(tag: Tag) =
        runOnUiThread {
            when {
                NfcV.get(tag) != null -> askForTappedSensor()
                PenTag.isPen(tag) -> penRead.read(tag)
            }
        }

    override fun onPause() {
        readerMode.paused()
        penRead.paused()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        graph.data.diagLog.log("app", "opened")
    }

    override fun onResume() {
        super.onResume()
        readerMode.resumed()
        // *Use 24-hour format* or the time zone changed while Sukrara was away (#166): every time shown redraws now
        clockLook = ClockText.signature()
        // permissions and the checklist change outside the app
        graph.home.refresh()
        // opening the app is an allowed foreground-service start: (re)start monitoring if something is set up; not
        // once the app has gone to the background again (Android would refuse and "Monitoring stopped" would show)
        onceOnScreen({ graph.ready.await() }) { graph.startMonitoring(StartReason.App) }
    }

    /**
     * An answer to what is up on this phone: its sound stops, and the followers aren't told that a very low has none (#39). It
     * waits for the alerts' turn also when the phone is turned meanwhile: the screen made again doesn't answer a second time.
     */
    override fun opened(at: Instant?): Boolean {
        if (at != null && graph.alerts.runtime.begunSince(at)) return false
        graph.scope.launch { graph.alerts.runtime.acknowledge() }
        return true
    }

    override val carMayTap get() = graph.car.port.carMayTap
}

/**
 * From `onResume`: [block] once [ready] and on screen; left before that, when it is back. Waited for, not asked: during
 * `onResume` the activity doesn't count as resumed yet, so with everything ready (Sukrara opened again) asking said no and
 * a stopped service stayed stopped (#315).
 */
internal fun ComponentActivity.onceOnScreen(
    ready: suspend () -> Unit,
    block: suspend () -> Unit,
) {
    lifecycleScope.launch {
        ready()
        lifecycle.withResumed { }
        block()
    }
}

/**
 * What the screens' clock times were drawn with ([ClockText.signature]). Nothing reads it: a static local, so a new value
 * recomposes everything below (the remembered state stays) and every time shown formats again in the new setting.
 */
private val LocalClockLook = staticCompositionLocalOf { "" }

/**
 * The pen page a pen read card's *Check it* / *Review* asks for (only the wearer's phone has pens; Settings checks
 * again).
 */
private fun penPage(i: Intent?): PenTarget? =
    i
        ?.takeIf { it.action == NavTargets.ACTION_PEN_PAGE }
        ?.getStringExtra(NavTargets.EXTRA_PEN_SERIAL)
        ?.takeIf { it.isNotBlank() }
        ?.let { PenTarget(it, i.getBooleanExtra(NavTargets.EXTRA_PEN_REVIEW, false)) }

/** The make of watch whose page [i] asks for ([NavTargets.ACTION_WATCH_PAGE]); null = it asks for none. */
internal fun askedWatch(i: Intent?): WatchKind? =
    i
        ?.takeIf { it.action == NavTargets.ACTION_WATCH_PAGE }
        ?.getStringExtra(NavTargets.EXTRA_WATCH)
        ?.let { asked -> WatchKind.entries.firstOrNull { it.name == asked } }

/** The icon's shortcut (*Help and feedback*) and App info's *Additional settings in the app* ([HelpActivity] sends them on). */
private fun settingsPage(i: Intent?): SettingsRoute? =
    when (i?.action) {
        NavTargets.ACTION_HELP -> SettingsRoute.Help
        NavTargets.ACTION_SETTINGS -> SettingsRoute.Overview
        else -> null
    }

/** Health Connect's link to this app's privacy rationale (the manifest's `.HealthPermissionsRationale` alias). */
private fun healthRationale(i: Intent?): Boolean =
    i?.action == Intent.ACTION_VIEW_PERMISSION_USAGE && i.hasCategory(HEALTH_PERMISSIONS_CATEGORY)

private const val HEALTH_PERMISSIONS_CATEGORY = "android.intent.category.HEALTH_PERMISSIONS"
