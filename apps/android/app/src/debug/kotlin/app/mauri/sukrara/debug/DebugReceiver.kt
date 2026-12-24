// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import app.mauri.sukrara.LaunchPlan
import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.data.userUnlocked
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.dexcomapp.DexcomApps
import app.mauri.sukrara.core.model.dexcomapp.DexcomLayout
import app.mauri.sukrara.graph
import app.mauri.sukrara.integrations.aaps.AapsReceiver
import app.mauri.sukrara.monitor.MonitoringService
import app.mauri.sukrara.monitor.alerts.AlertChannels
import app.mauri.sukrara.monitor.alerts.DueRing
import app.mauri.sukrara.monitor.alerts.TimedCalls
import app.mauri.sukrara.monitor.service.StartReason
import app.mauri.sukrara.pen.PenReadActivity
import app.mauri.sukrara.pen.opennov.PenDose
import app.mauri.sukrara.pen.opennov.PenRead
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action ?: return
        val handled = DebugFakes.run(context, action, intent)
        if (!handled) Log.w(TAG, "unknown debug action $action")
    }

    private companion object {
        const val TAG = "SukraraDebug"
    }
}

/**
 * Every debug command that replaces the sensor or shows / writes made-up data (CLAUDE.md: debug builds only, this
 * whole source set is compiled out of release).
 * `adb shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver -a app.mauri.sukrara.debug.<NAME> …`.
 */
object DebugFakes {
    private const val PREFIX = "app.mauri.sukrara.debug."

    private val commands =
        mapOf<String, (Context, Intent) -> Unit>(
            PREFIX + "SYNTHETIC" to ::synthetic,
            PREFIX + "PEN_READ" to ::penRead,
            PREFIX + "PEN_TAGS" to ::penTags,
            PREFIX + "PEN_JUGGLUCO" to ::penJuggluco,
            PREFIX + "ALERTS" to ::alerts,
            PREFIX + "RELAYS" to ::relays,
            PREFIX + "FAULT" to DebugFault::set,
            PREFIX + "UPDATES" to ::updates,
            PREFIX + "GARMIN_SIM" to ::garminSim,
            PREFIX + "GARMIN_FAKE" to ::garminFake,
            PREFIX + "LIBRELINKUP" to ::libreLinkUp,
            PREFIX + "MINIMED" to ::miniMed,
            PREFIX + "CARELINK" to ::careLink,
            PREFIX + "TANDEM" to ::tandem,
            PREFIX + "DEXCOMSHARE" to ::dexcomShare,
            PREFIX + "DEXCOMAPP" to ::dexcomApp,
            PREFIX + "MEDTRUM" to ::medtrum,
            PREFIX + "CARELINK_REPORT" to ::careLinkReport,
            PREFIX + "LIBREVIEW_WEB" to ::libreViewPage,
            PREFIX + "HISTORY_BENCH" to HistoryBench::run,
            PREFIX + "PUMP" to ::pump,
            PREFIX + "AAPS" to ::aaps,
            PREFIX + "OMNIPOD" to ::omnipod,
        )

    /** Runs [action] when it is a known fake; false otherwise. */
    fun run(
        context: Context,
        action: String,
        intent: Intent,
    ): Boolean {
        val command = commands[action] ?: return false
        command(context, intent)
        return true
    }

    /**
     * `SYNTHETIC --ez on true|false [--ez frozen true] [--ei cycle M] [--ei endsInMin N] [--ei warmupMin W] [--ei lateMin L] [--ei every 5]
     * [--ei hours 40] [--ei history 90] [--ei level 280]`: the synthetic wearer source replaces the sensor (and makes this
     * phone the wearer if setup hasn't chosen a role), or goes away again. `cycle` puts "now" at minute M of the curve's
     * 3-hour cycle (135 = its lowest point, 45 mg/dL; 45 = its highest); `endsInMin` makes the sensor end N minutes from now
     * (the sensor-end warning shows from 6 h before); `warmupMin` makes it a new sensor warming up for W more minutes (no
     * readings, the warm-up countdown on the card and the notification; ready → readings start, `lateMin` minutes later: *Waiting for the first reading*); `every` = minutes between
     * readings (5: a MiniMed-like source), `hours` = the backfill (40: a new source's first days; default three days),
     * `history` = days of the same curve stored straight into the history before the backfill, as an import would (90:
     * the glucose report's longest period; 1095: three years, the long-history measure with `HISTORY_BENCH`; through the
     * hub, weeks of readings take minutes), `level` = a flat value instead of the curve (a high that stays: the
     * unexplained-high checklist, contracts/alerts/SPEC.md §9). The monitoring service
     * restarts with the
     * new source; from the background Android may refuse that start (then "Monitoring stopped" shows: open the app).
     */
    private fun synthetic(
        context: Context,
        intent: Intent,
    ) {
        val on = intent.getBooleanExtra("on", true)
        val graph = context.graph
        graph.scope.launch {
            graph.ready.await()
            val cycleMinute = intent.getIntExtra("cycle", -1)
            val shift = if (cycleMinute >= 0) SyntheticSource.shiftFor(graph.clock.now(), cycleMinute) else 0L
            val endsInMin = intent.getIntExtra("endsInMin", -1)
            val endsAt = if (endsInMin >= 0) graph.clock.now() + java.time.Duration.ofMinutes(endsInMin.toLong()) else null
            val warmupMin = intent.getIntExtra("warmupMin", -1)
            val readyAt = if (warmupMin > 0) graph.clock.now() + java.time.Duration.ofMinutes(warmupMin.toLong()) else null
            val every = intent.getIntExtra("every", 1).toLong().coerceIn(1, 15)
            val hours = intent.getIntExtra("hours", 72).toLong()
            val historyDays = intent.getIntExtra("history", 0).toLong().coerceIn(0, 4 * 365)
            if (on && historyDays > 0) {
                // the days before the backfill, in Room batches (the source's own backfill then joins them)
                val now = graph.clock.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES)
                val until = now - java.time.Duration.ofHours(hours)
                val first = now - java.time.Duration.ofDays(historyDays)
                val times = generateSequence(first) { it + java.time.Duration.ofMinutes(every) }.takeWhile { it < until }
                var stored = 0
                times.map { SyntheticSource.reading(it, shift) }.chunked(5_000).forEach {
                    graph.hubReadings.upsert(it)
                    stored += it.size
                }
                Log.i("SukraraDebug", "SYNTHETIC: $stored readings stored over $historyDays days")
            }
            SyntheticSource.set(
                context,
                on,
                frozen = intent.getBooleanExtra("frozen", false),
                shift = shift,
                endsAt = endsAt,
                readyAt = readyAt,
                every = every,
                hours = hours,
                level = intent.getIntExtra("level", 0).coerceIn(0, 400),
                late = intent.getIntExtra("lateMin", 0).toLong(),
            )
            if (on) graph.source.update { if (it.spec == null) SourceRecord.of(SourceSpec.YourSensor) else it }
            context.stopService(Intent(context, MonitoringService::class.java))
            graph.monitor.starter.start(StartReason.App)
        }
    }

    /**
     * `AAPS` with AAPS's own extras (`--el pumpTimeStamp <ms> --ed iob 2.4 --ei progressPercent 40 …`, typed as AAPS puts
     * them, docs/53 §3.2): AAPS's broadcast as the receiver takes it, without the AAPS-installed check (no AAPS on an
     * emulator). Logs the hub's state (tag SukraraDebug, "AAPS hub: …").
     */
    private fun aaps(
        context: Context,
        intent: Intent,
    ) {
        AapsReceiver.take(intent)
        val graph = context.graph
        graph.scope.launch {
            kotlinx.coroutines.delay(500)
            Log.i("SukraraDebug", "AAPS hub: " + SyntheticPump.describe(graph.monitor.pumpHub.state.value, graph.clock.now().epochSecond))
        }
    }

    /**
     * `OMNIPOD [--es post status|alarm] [--es mode auto|limited|manual|nopod] [--es iob 0.85|-] [--ez activity true]
     * [--es alarm occlusion|expired|expired-advisory|low|exit|start|glucose|info|unknown] [--es title "…"] [--es text "…"]
     * [--es lang en|es] [--ei id N] [--ez cancel true] | OMNIPOD --ez reader true|false`: `reader` turns the reader
     * (Settings › Insulin pump › Omnipod 5) on or off and posts nothing; otherwise posts an Omnipod 5-like notification from this build on its
     * stand-in channel ([Omnipod5App.FAKE_CHANNEL]), which the reader takes as Omnipod 5's (debug builds only). The words
     * are this build's own stand-in resources under Omnipod 5's names (res/values/omnipod5_fake.xml), loaded by the
     * reader by name like Omnipod 5's. `status` (the default) is ongoing, id 5001: the mode word in the status format
     * with `iob` ("-" shows dashes), `activity` puts the Activity line in its text. `alarm` is an alerting post, id 5100
     * + the alarm's place; `title` / `text` replace the words. `cancel` takes post `id` down (an alarm cleared). Turn
     * the reader on in Settings › Source › Choose pump › Omnipod 5 first. Logs the pump hub after it (tag SukraraDebug).
     */
    private fun omnipod(
        context: Context,
        intent: Intent,
    ) {
        if (intent.hasExtra("reader")) {
            val on = intent.getBooleanExtra("reader", true)
            val graph = context.graph
            graph.scope.launch {
                graph.pump.choose(
                    app.mauri.sukrara.core.model.pump.PumpSystem.Omnipod5
                        .takeIf { on },
                )
                Log.i("SukraraDebug", "OMNIPOD: reader ${if (on) "on" else "off"}")
            }
            return
        }
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        val alarms = listOf("occlusion", "expired", "expired-advisory", "low", "exit", "start", "glucose", "info", "unknown")
        val post = intent.getStringExtra("post") ?: "status"
        val alarm = intent.getStringExtra("alarm") ?: "occlusion"
        val id = intent.getIntExtra("id", if (post == "status") 5001 else 5100 + alarms.indexOf(alarm).coerceAtLeast(0))
        if (intent.getBooleanExtra("cancel", false)) {
            nm.cancel(id)
            Log.i("SukraraDebug", "OMNIPOD: post $id taken down")
            return
        }
        val res =
            intent.getStringExtra("lang")?.let { tag ->
                val conf = android.content.res.Configuration(context.resources.configuration)
                conf.setLocale(java.util.Locale.forLanguageTag(tag))
                context.createConfigurationContext(conf).resources
            } ?: context.resources
        nm.createNotificationChannel(
            android.app.NotificationChannel(
                app.mauri.sukrara.integrations.omnipod.Omnipod5App.FAKE_CHANNEL,
                res.getString(app.mauri.sukrara.R.string.debug_omnipod5_channel),
                if (post == "status") android.app.NotificationManager.IMPORTANCE_LOW else android.app.NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        val title: String
        var text: String? = null
        if (post == "status") {
            val mode =
                when (intent.getStringExtra("mode")) {
                    "limited" -> app.mauri.sukrara.R.string.status_bar_limited_mode
                    "manual" -> app.mauri.sukrara.R.string.status_bar_manual_mode
                    "nopod" -> app.mauri.sukrara.R.string.status_bar_no_active_pod
                    else -> app.mauri.sukrara.R.string.status_bar_automated_mode
                }
            val iob = intent.getStringExtra("iob") ?: "0.85"
            title = res.getString(app.mauri.sukrara.R.string.status_bar_notification, res.getString(mode), if (iob == "-") "--" else iob)
            if (intent.getBooleanExtra("activity", false)) text = res.getString(app.mauri.sukrara.R.string.hypo_protect_is_active)
        } else {
            title =
                when (alarm) {
                    "expired", "expired-advisory" -> res.getString(app.mauri.sukrara.R.string.pod_expired)
                    "low" -> res.getString(app.mauri.sukrara.R.string.low_reservoir)
                    "exit" -> res.getString(app.mauri.sukrara.R.string.exit_cl_title_1)
                    "start" -> res.getString(app.mauri.sukrara.R.string.nav_menu_resume_insulin)
                    "glucose" -> res.getString(app.mauri.sukrara.R.string.high_glucose)
                    "info" -> res.getString(app.mauri.sukrara.R.string.turn_bluetooth_on_title)
                    "unknown" -> "Pod Out of Insulin (stand-in)"
                    else -> res.getString(app.mauri.sukrara.R.string.occlusion_alarm)
                }
            text =
                when (alarm) {
                    "expired-advisory" -> res.getString(app.mauri.sukrara.R.string.pod_expired_text)
                    "expired" -> "Insulin delivery stopped (stand-in)."
                    else -> null
                }
        }
        val n =
            android.app.Notification
                .Builder(context, app.mauri.sukrara.integrations.omnipod.Omnipod5App.FAKE_CHANNEL)
                .setSmallIcon(app.mauri.sukrara.core.designsystem.R.drawable.ds_ic_dia_pump)
                .setContentTitle(intent.getStringExtra("title") ?: title)
                .setContentText(intent.getStringExtra("text") ?: text)
                .setOngoing(post == "status")
                .build()
        nm.notify(id, n)
        Log.i("SukraraDebug", "OMNIPOD: posted $id \"${intent.getStringExtra("title") ?: title}\"")
        val graph = context.graph
        graph.scope.launch {
            kotlinx.coroutines.delay(1500)
            Log.i(
                "SukraraDebug",
                "OMNIPOD hub: " + SyntheticPump.describe(graph.monitor.pumpHub.state.value, graph.clock.now().epochSecond),
            )
        }
    }

    /** The synthetic pump attached to the pump hub, null = none (the PUMP command; gone with the process). */
    private var pumpJob: kotlinx.coroutines.Job? = null

    /**
     * `PUMP [--es state auto|holding|pause|bolus,set-late,…] [--es kind pump|loop] [--ez on false] [--ez dump true]`:
     * the synthetic pump ([SyntheticPump], contracts/pump/synthetic.json: nine made-up days ending now, as a dose-only
     * pump-run 780G-like source or a phone-run loop reporting rates, with any of its states, comma-separated) feeds the
     * pump hub until `--ez on false` or the process ends; off by default. The hub stores what it sends (`pump.db`), so
     * after a restart the hub replays it until `--ez on false` detaches it. Every PUMP logs the hub's state (tag
     * SukraraDebug, "PUMP hub: …"); `--ez dump true` only logs it. No UI reads the hub yet (docs/54 A2, A3).
     */
    private fun pump(
        context: Context,
        intent: Intent,
    ) {
        val graph = context.graph
        val hub = graph.monitor.pumpHub
        val dump = intent.getBooleanExtra("dump", false)
        val on = intent.getBooleanExtra("on", true)
        graph.scope.launch {
            // the pump stores are open (their replay in the hub) once the graph is ready
            graph.ready.await()
            if (!dump) {
                // what the previous made-up state left open ends now, as on a real pump (read before it leaves the hub)
                val before = hub.state.value
                val open = if (before.source?.id == SyntheticPump.ID) before.alarms.filter { it.cleared == null } else emptyList()
                pumpJob?.cancelAndJoin()
                pumpJob = null
                // replayed from an earlier run, not attached in this one
                if (!on) graph.monitor.pumpHubImpl.detach(SyntheticPump.ID)
                if (on) {
                    val asked =
                        intent
                            .getStringExtra("state")
                            .orEmpty()
                            .split(',')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .toSet()
                    val unknown = asked - SyntheticPump.STATES.toSet()
                    val kind = SyntheticPump.Kind.of(intent.getStringExtra("kind") ?: "pump")
                    if (unknown.isNotEmpty() || kind == null) {
                        Log.w(
                            "SukraraDebug",
                            "PUMP: unknown state $unknown or kind; states: ${SyntheticPump.STATES.joinToString(",")}; kinds: pump, loop",
                        )
                        return@launch
                    }
                    val source = SyntheticPump(graph.clock, kind, asked, open)
                    pumpJob = graph.scope.launch { hub.attach(source) }
                    // the hub has merged an update once the source's emit returns
                    kotlinx.coroutines.withTimeoutOrNull(10_000) { source.emitted.await() }
                    Log.i("SukraraDebug", "PUMP: synthetic ${kind.id} ${asked.ifEmpty { setOf("auto") }.joinToString(",")}")
                }
            }
            Log.i("SukraraDebug", "PUMP hub: " + SyntheticPump.describe(hub.state.value, graph.clock.now().epochSecond))
        }
    }

    /**
     * `UPDATES --es server http://10.0.2.2:8765/|off [--es cert <sha256>]`: the GitHub version's updater (#188) reads
     * its releases from a local test server instead of GitHub (`<server>releases` in GitHub's List-releases form, APKs
     * under `<server>download/`) and trusts the certificate [cert] (SHA-256, upper-case hex as apksigner prints it; by
     * default this build's own, the debug key) instead of the release key; it checks once at every start too. `off` =
     * GitHub and the release key again. Saved, then the app process ends: open the app. The full flavor only (the
     * play flavor has no updater). Release builds have no such choice.
     */
    private fun updates(
        context: Context,
        intent: Intent,
    ) {
        val server = intent.getStringExtra("server")?.trim().orEmpty()
        val prefs = context.getSharedPreferences(UPDATES_PREFS, Context.MODE_PRIVATE)
        if (server == "off") {
            // written before the process ends below
            prefs.edit(commit = true) { clear() }
        } else {
            // an http(s) URL ending in / (OkHttp parses only those); cleartext reaches 10.0.2.2 / loopback only (the
            // debug network security config)
            if (server.toHttpUrlOrNull() == null || !server.endsWith("/")) {
                Log.w("SukraraDebug", "UPDATES: '$server' isn't off or a server URL ending in /; nothing changed")
                return
            }
            val cert = intent.getStringExtra("cert")?.trim()?.uppercase() ?: ownCert(context)
            prefs.edit(commit = true) {
                putString("server", server)
                putString("cert", cert)
            }
        }
        Log.i("SukraraDebug", "UPDATES: $server from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * `GARMIN_SIM --ez on true|false`: Sukrara Aura's push goes to the Connect IQ simulator (adb forward tcp:7381
     * tcp:7381, simulator › Connection › Start) instead of Garmin Connect ([SimulatorConnectIq]). Saved, then the app
     * process ends: open the app. Release builds have no such choice.
     */
    private fun garminSim(
        context: Context,
        intent: Intent,
    ) {
        val on = intent.getBooleanExtra("on", true)
        SimulatorConnectIq.set(context, on)
        Log.i("SukraraDebug", "GARMIN_SIM: $on from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * `GARMIN_FAKE --es apps aura,app,field|none|off`: a made-up Garmin Connect with one connected watch that has those
     * Sukrara apps ([FakeGarminConnect]). Saved, then the app process ends: open the app. Release builds have no such
     * choice.
     */
    private fun garminFake(
        context: Context,
        intent: Intent,
    ) {
        val apps = intent.getStringExtra("apps")
        FakeGarminConnect.set(context, apps)
        Log.i("SukraraDebug", "GARMIN_FAKE: apps $apps from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * `LIBRELINKUP --es server http://127.0.0.1:8766|off`: LibreLinkUp's login and calls (the LibreLinkUp source and the
     * LibreView sign-in) and LibreView's app API (the LibreView upload, on loopback only) go to a local fake
     * (`tools/librelinkup-probe/fake.py`, synthetic data; `adb reverse tcp:8766 tcp:8766`, or 10.0.2.2) for every region,
     * instead of Abbott's `api(-<region>).libreview.io` and `fsll*.freestyleserver.com`. Saved, then the app process
     * ends: open the app. `off` = Abbott's hosts again. Release builds have no such choice.
     */
    private fun libreLinkUp(
        context: Context,
        intent: Intent,
    ) {
        val server = intent.getStringExtra("server")?.trim().orEmpty()
        val prefs = context.getSharedPreferences(LIBRELINKUP_PREFS, Context.MODE_PRIVATE)
        if (server == "off") {
            prefs.edit(commit = true) { clear() }
        } else {
            // cleartext reaches 10.0.2.2 / loopback only (the debug network security config)
            val url = server.toHttpUrlOrNull()
            if (url == null || url.encodedPath != "/" || url.query != null) {
                Log.w("SukraraDebug", "LIBRELINKUP: '$server' isn't off or a server URL such as http://127.0.0.1:8766; nothing changed")
                return
            }
            prefs.edit(commit = true) { putString("server", server) }
        }
        Log.i("SukraraDebug", "LIBRELINKUP: $server from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * `MINIMED --es package <pkg>|off`: the MiniMed source also reads the notification of [pkg] (tools/minimed-fake:
     * `app.mauri.sukrara.fake.minimed`, its `<queries>` in this build's manifest only), without Medtronic's pinned
     * certificate. Saved, then the app process ends: open the app. `off` = MiniMed Mobile's packages only, as in a release
     * build, which has no such choice.
     */
    private fun miniMed(
        context: Context,
        intent: Intent,
    ) {
        val pkg = intent.getStringExtra("package")?.trim().orEmpty()
        val prefs = context.getSharedPreferences(MINIMED_PREFS, Context.MODE_PRIVATE)
        if (pkg == "off") {
            prefs.edit(commit = true) { clear() }
        } else {
            if (!Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+").matches(pkg)) {
                Log.w("SukraraDebug", "MINIMED: '$pkg' isn't off or a package name; nothing changed")
                return
            }
            prefs.edit(commit = true) { putString("package", pkg) }
        }
        Log.i("SukraraDebug", "MINIMED: $pkg from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** The `MINIMED` command's package (the fake), or null: MiniMed Mobile's packages only. */
    fun miniMedPackage(context: Context): String? {
        // its preferences are credential-encrypted: none before the first unlock
        if (!context.userUnlocked) return null
        return context.getSharedPreferences(MINIMED_PREFS, Context.MODE_PRIVATE).getString("package", null)
    }

    private const val MINIMED_PREFS = "debug_minimed"

    /**
     * `DEXCOMAPP --es package <pkg>|off [--es layout g7|g6]`: the Dexcom app source also reads the notification of [pkg]
     * (tools/dexcom-fake: `app.mauri.sukrara.fake.dexcom`, its `<queries>` in this build's manifest only), without Dexcom's
     * pinned certificates, as the G7 and ONE+ apps' layout or the G6 app's. Saved, then the app process ends: open the app.
     * `off` = Dexcom's apps only, as in a release build, which has no such choice.
     */
    private fun dexcomApp(
        context: Context,
        intent: Intent,
    ) {
        val pkg = intent.getStringExtra("package")?.trim().orEmpty()
        val layout = intent.getStringExtra("layout")?.trim() ?: "g7"
        val prefs = context.getSharedPreferences(DEXCOMAPP_PREFS, Context.MODE_PRIVATE)
        if (pkg == "off") {
            prefs.edit(commit = true) { clear() }
        } else {
            if (!Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+").matches(pkg) || layout !in setOf("g7", "g6")) {
                Log.w("SukraraDebug", "DEXCOMAPP: '$pkg' isn't off or a package name, or '$layout' isn't g7 or g6; nothing changed")
                return
            }
            prefs.edit(commit = true) {
                putString("package", pkg)
                putString("layout", layout)
            }
        }
        Log.i("SukraraDebug", "DEXCOMAPP: $pkg from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** The `DEXCOMAPP` command's package (the fake) and its layout, or null: Dexcom's packages only. */
    fun dexcomStandIn(context: Context): Pair<String, DexcomLayout>? {
        // its preferences are credential-encrypted: none before the first unlock
        if (!context.userUnlocked) return null
        val prefs = context.getSharedPreferences(DEXCOMAPP_PREFS, Context.MODE_PRIVATE)
        val pkg = prefs.getString("package", null) ?: return null
        return pkg to if (prefs.getString("layout", null) == "g6") DexcomApps.Persistent else DexcomApps.QuickGlance
    }

    private const val DEXCOMAPP_PREFS = "debug_dexcomapp"

    /**
     * `CARELINK --es server http://127.0.0.1:8767|off [--ez webview true]`: the MiniMed source's CareLink channel (discovery,
     * the sign-in page, the tokens, users/me, links/patients, display/message) goes to a local fake
     * (`tools/carelink-probe/fake.py`, synthetic data; `adb reverse tcp:8767 tcp:8767` and 127.0.0.1: 10.0.2.2 is a local
     * network address, which Android 17 lets an app reach only with local network access): only
     * the scheme, host and port of Medtronic's URLs are swapped, so the host checks run as in a release build. `webview`
     * opens the sign-in in the WebView even where the browser has an Auth Tab (the fallback's walk). Saved, then the app
     * process ends: open the app. `off` = Medtronic's hosts and the Auth Tab again. Release builds have no such choice.
     * `adb shell am start -n app.mauri.sukrara/.debug.DebugCareLinkActivity --es country ES` then signs in from no page.
     */
    private fun careLink(
        context: Context,
        intent: Intent,
    ) {
        val server = intent.getStringExtra("server")?.trim().orEmpty()
        val prefs = context.getSharedPreferences(CARELINK_PREFS, Context.MODE_PRIVATE)
        if (server == "off") {
            prefs.edit(commit = true) { clear() }
        } else {
            // cleartext reaches 10.0.2.2 / loopback only (the debug network security config)
            val url = server.toHttpUrlOrNull()
            if (url == null || url.encodedPath != "/" || url.query != null) {
                Log.w("SukraraDebug", "CARELINK: '$server' isn't off or a server URL such as http://127.0.0.1:8767; nothing changed")
                return
            }
            prefs.edit(commit = true) {
                putString("server", server)
                putBoolean("webview", intent.getBooleanExtra("webview", false))
            }
        }
        Log.i("SukraraDebug", "CARELINK: $server from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * `CARELINK_REPORT --es from 2026-12-10 --es to 2026-12-12`: docs/52 X1, whether CareLink's report API takes the
     * MiniMed source's CareLink Connect session ([CareLinkReportProbe]: its existing session, never a sign-in; logs only
     * statuses, content types, sizes and section kinds under `Sukrara.CareLinkProbe`). Dates `YYYY-MM-DD`, the pump's
     * days; without them the last 3 days. Changes nothing stored.
     */
    private fun careLinkReport(
        context: Context,
        intent: Intent,
    ) {
        val graph = context.graph
        val today = java.time.LocalDate.now(graph.clock.zone)
        val (from, to) =
            try {
                val to = intent.getStringExtra("to")?.trim()?.let(java.time.LocalDate::parse) ?: today
                (intent.getStringExtra("from")?.trim()?.let(java.time.LocalDate::parse) ?: to.minusDays(2)) to to
            } catch (e: java.time.DateTimeException) {
                Log.w(PROBE_TAG, "CARELINK_REPORT: from / to aren't YYYY-MM-DD; nothing asked")
                return
            }
        if (from > to) {
            Log.w(PROBE_TAG, "CARELINK_REPORT: from is after to; nothing asked")
            return
        }
        graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            graph.ready.await()
            try {
                CareLinkReportProbe(graph.integrations.careLinkAccount, { Log.i(PROBE_TAG, it) }).run(from, to)
            } catch (e: Exception) {
                Log.w(PROBE_TAG, "CARELINK_REPORT: ${e.javaClass.simpleName}")
            }
        }
    }

    private const val PROBE_TAG = "Sukrara.CareLinkProbe"

    /**
     * `MEDTRUM --es server http://127.0.0.1:8768|off`: the Medtrum EasyView pump source (docs/54 I5) signs in and reads
     * from a local fake EasyView (synthetic answers; `adb reverse tcp:8768 tcp:8768` and 127.0.0.1) instead of
     * `easyview.medtrum.eu` / `.fr`, whichever server the sign-in picks. Saved, then the app process ends: open the app.
     * `off` = Medtrum's hosts again. Release builds have no such choice.
     */
    private fun medtrum(
        context: Context,
        intent: Intent,
    ) {
        val server = intent.getStringExtra("server")?.trim().orEmpty()
        val prefs = context.getSharedPreferences(MEDTRUM_PREFS, Context.MODE_PRIVATE)
        if (server == "off") {
            prefs.edit(commit = true) { clear() }
        } else {
            // cleartext reaches 10.0.2.2 / loopback only (the debug network security config)
            val url = server.toHttpUrlOrNull()
            if (url == null || url.encodedPath != "/" || url.query != null) {
                Log.w("SukraraDebug", "MEDTRUM: '$server' isn't off or a server URL such as http://127.0.0.1:8768; nothing changed")
                return
            }
            prefs.edit(commit = true) { putString("server", server) }
        }
        Log.i("SukraraDebug", "MEDTRUM: $server from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** The `MEDTRUM` command's fake (scheme to host:port, BuildVariant), or null: Medtrum's hosts. */
    fun easyViewServer(context: Context): Pair<String, String>? {
        // its preferences are credential-encrypted: none before the first unlock
        if (!context.userUnlocked) return null
        val server = context.getSharedPreferences(MEDTRUM_PREFS, Context.MODE_PRIVATE).getString("server", null)
        val url = server?.toHttpUrlOrNull() ?: return null
        return url.scheme to "${url.host}:${url.port}"
    }

    private const val MEDTRUM_PREFS = "debug_medtrum"

    /** The `CARELINK` command's fake (scheme to host:port, BuildVariant), or null: Medtronic's hosts. */
    fun careLinkServer(context: Context): Pair<String, String>? {
        // its preferences are credential-encrypted: none before the first unlock
        if (!context.userUnlocked) return null
        val server = context.getSharedPreferences(CARELINK_PREFS, Context.MODE_PRIVATE).getString("server", null)
        val url = server?.toHttpUrlOrNull() ?: return null
        return url.scheme to "${url.host}:${url.port}"
    }

    /** The `CARELINK` command's `webview` choice. */
    fun careLinkWebView(context: Context): Boolean =
        context.userUnlocked && context.getSharedPreferences(CARELINK_PREFS, Context.MODE_PRIVATE).getBoolean("webview", false)

    private const val CARELINK_PREFS = "debug_carelink"

    /**
     * `TANDEM --es server http://127.0.0.1:8771|off`: Import history's Tandem Source (docs/54 I6: the sign-in page, the
     * token, the pumper and the pump log) goes to a local fake (synthetic data; `adb reverse tcp:8771 tcp:8771` and
     * 127.0.0.1): only the scheme, host and port of Tandem's URLs are swapped, so the paths and the redirect check run as
     * in a release build. Saved, then the app process ends: open the app. `off` = Tandem's hosts. Release builds have no
     * such choice.
     */
    private fun tandem(
        context: Context,
        intent: Intent,
    ) {
        val server = intent.getStringExtra("server")?.trim().orEmpty()
        val prefs = context.getSharedPreferences(TANDEM_PREFS, Context.MODE_PRIVATE)
        if (server == "off") {
            prefs.edit(commit = true) { clear() }
        } else {
            // cleartext reaches 10.0.2.2 / loopback only (the debug network security config)
            val url = server.toHttpUrlOrNull()
            if (url == null || url.encodedPath != "/" || url.query != null || url.host !in setOf("127.0.0.1", "localhost", "10.0.2.2")) {
                Log.w("SukraraDebug", "TANDEM: '$server' isn't off or a loopback server URL such as http://127.0.0.1:8771; nothing changed")
                return
            }
            prefs.edit(commit = true) { putString("server", server) }
        }
        Log.i("SukraraDebug", "TANDEM: $server from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** The `TANDEM` command's fake (scheme to host:port, BuildVariant), or null: Tandem's hosts. */
    fun tandemServer(context: Context): Pair<String, String>? {
        // its preferences are credential-encrypted: none before the first unlock
        if (!context.userUnlocked) return null
        val server = context.getSharedPreferences(TANDEM_PREFS, Context.MODE_PRIVATE).getString("server", null)
        val url = server?.toHttpUrlOrNull() ?: return null
        return url.scheme to "${url.host}:${url.port}"
    }

    private const val TANDEM_PREFS = "debug_tandem"

    /**
     * `DEXCOMSHARE --es server http://127.0.0.1:8772|off`: Dexcom Share's sign-in and readings (docs/56) go to a local fake
     * (`python3 tools/dexcom-share-fake/fake.py`, synthetic data; `adb reverse tcp:8772 tcp:8772` and 127.0.0.1), each
     * region at its own path of it (`/us`, `/ous`, `/jp`). Saved, then the app process ends: open the app. `off` =
     * Dexcom's servers. Release builds have no such choice.
     */
    private fun dexcomShare(
        context: Context,
        intent: Intent,
    ) {
        val server = intent.getStringExtra("server")?.trim().orEmpty()
        val prefs = context.getSharedPreferences(DEXCOMSHARE_PREFS, Context.MODE_PRIVATE)
        if (server == "off") {
            prefs.edit(commit = true) { clear() }
        } else {
            // cleartext reaches 10.0.2.2 / loopback only (the debug network security config)
            val url = server.toHttpUrlOrNull()
            if (url == null || url.encodedPath != "/" || url.query != null || url.host !in setOf("127.0.0.1", "localhost", "10.0.2.2")) {
                Log.w(
                    "SukraraDebug",
                    "DEXCOMSHARE: '$server' isn't off or a loopback server URL such as http://127.0.0.1:8772; nothing changed",
                )
                return
            }
            prefs.edit(commit = true) { putString("server", server.trimEnd('/')) }
        }
        Log.i("SukraraDebug", "DEXCOMSHARE: $server from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** The `DEXCOMSHARE` command's fake (BuildVariant), or null: Dexcom's servers. */
    fun dexcomShareServer(context: Context): String? {
        // its preferences are credential-encrypted: none before the first unlock
        if (!context.userUnlocked) return null
        return context.getSharedPreferences(DEXCOMSHARE_PREFS, Context.MODE_PRIVATE).getString("server", null)
    }

    private const val DEXCOMSHARE_PREFS = "debug_dexcomshare"

    /**
     * `LIBREVIEW_WEB --es page http://127.0.0.1:8766/web/|off`: Import history's LibreView page (docs/52 "LibreView in
     * Sukrara") opens a local fake of LibreView's download step instead of www.libreview.com
     * (`tools/librelinkup-probe/fake.py` `/web/`, synthetic files; `adb reverse tcp:8766 tcp:8766` and 127.0.0.1), and that
     * page's origin may load inside and hand over its download. Saved, then the app process ends: open the app. `off` =
     * LibreView's site again. Release builds have no such choice.
     */
    private fun libreViewPage(
        context: Context,
        intent: Intent,
    ) {
        val page = intent.getStringExtra("page")?.trim().orEmpty()
        val prefs = context.getSharedPreferences(LIBREVIEW_WEB_PREFS, Context.MODE_PRIVATE)
        if (page == "off") {
            prefs.edit(commit = true) { clear() }
        } else {
            // cleartext reaches 10.0.2.2 / loopback only (the debug network security config)
            val url = page.toHttpUrlOrNull()
            if (url == null || url.host !in setOf("127.0.0.1", "localhost", "10.0.2.2")) {
                Log.w(
                    "SukraraDebug",
                    "LIBREVIEW_WEB: '$page' isn't off or a loopback page such as http://127.0.0.1:8766/web/; nothing changed",
                )
                return
            }
            prefs.edit(commit = true) { putString("page", page) }
        }
        Log.i("SukraraDebug", "LIBREVIEW_WEB: $page from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** The `LIBREVIEW_WEB` command's fake page, or null: LibreView's site. */
    fun libreViewWeb(context: Context): String? =
        if (context.userUnlocked) context.getSharedPreferences(LIBREVIEW_WEB_PREFS, Context.MODE_PRIVATE).getString("page", null) else null

    private const val LIBREVIEW_WEB_PREFS = "debug_libreview_web"

    /** The `LIBRELINKUP` command's fake (scheme to host:port, BuildVariant), or null: Abbott's hosts. */
    fun libreLinkUpServer(context: Context): Pair<String, String>? {
        // its preferences are credential-encrypted: none before the first unlock (the app starts then too)
        if (!context.userUnlocked) return null
        val server = context.getSharedPreferences(LIBRELINKUP_PREFS, Context.MODE_PRIVATE).getString("server", null)
        val url = server?.toHttpUrlOrNull() ?: return null
        return url.scheme to "${url.host}:${url.port}"
    }

    private const val LIBRELINKUP_PREFS = "debug_librelinkup"

    /** The `UPDATES` command's test server and certificate (BuildVariant), or null: GitHub and the release key. */
    fun updateServer(context: Context): Pair<String, String>? {
        // read at the app's start, which may be before the first unlock: reading these preferences then crashed it
        if (!context.userUnlocked) return null
        val prefs = context.getSharedPreferences(UPDATES_PREFS, Context.MODE_PRIVATE)
        val server = prefs.getString("server", null) ?: return null
        val cert = prefs.getString("cert", null) ?: return null
        return server to cert
    }

    private const val UPDATES_PREFS = "debug_updates"

    /** This build's signing certificate (the debug key), SHA-256 upper-case hex. */
    private fun ownCert(context: Context): String {
        val info =
            context.packageManager.getPackageInfo(
                context.packageName,
                android.content.pm.PackageManager.PackageInfoFlags
                    .of(
                        android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                            .toLong(),
                    ),
            )
        val der = checkNotNull(info.signingInfo).apkContentsSigners.first().toByteArray()
        return java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(der)
            .joinToString("") { "%02X".format(it) }
    }

    /**
     * `RELAYS --es urls ws://10.0.2.2:7447[,…]|public|off`: where this debug build's relay connections go, for both
     * roles (`LaunchPlan`; nothing saved = off: no relay). URLs = only those (a local test relay, tools/relay; the
     * emulator reaches the computer's `127.0.0.1` as `10.0.2.2`), whatever relays the wearer's invite names;
     * `public` = the public relays on purpose. Saved, then the app process ends so every relay connection is made
     * again from it on the next start (open the app). A choice that isn't one is refused and nothing changes.
     */
    private fun relays(
        context: Context,
        intent: Intent,
    ) {
        val choice = intent.getStringExtra("urls")?.trim().orEmpty()
        val access = LaunchPlan.relays(choice)
        if (access == null) {
            Log.w("SukraraDebug", "RELAYS: '$choice' isn't off, public or ws:// / wss:// URLs; nothing changed")
            return
        }
        DebugRelays.save(context, choice)
        Log.i("SukraraDebug", "RELAYS: $access from the next start; ending the app process now")
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * `ALERTS [--es kinds low,falling_fast] [--el gapMs 0] [--el slowMs 3400] [--ez reminder true]`: posts made-up alerts of [kinds] (contract ids) through the
     * real presenter (the glucose notification rings, docs/36), one after another [gapMs] apart, with the alert settings in use (each kind's alarm, sound,
     * channel). Outside the alert runtime: their actions change nothing, and they replace a real alert showing in the
     * same slot (emulator only). For checking how Android plays alerts that
     * come close together (`adb logcat -b events -s notification_alert`: politeness state and mute reason), and whether
     * Android or Sukrara's own player sounded them (`adb logcat -s SukraraDebug`: `ALERTS: low SUKRARA: …`, #372).
     * [slowMs]: Android takes that long for each post, which is given up after 3 s as the runtime does, and lands after all (#367).
     * `reminder`: plain notifications on the same channels as `CATEGORY_REMINDER` instead (the comparison).
     */
    private fun alerts(
        context: Context,
        intent: Intent,
    ) {
        val graph = context.graph
        graph.scope.launch {
            graph.ready.await()
            val settings =
                graph.alerts.store.settings
                    .first()
            val gap = intent.getLongExtra("gapMs", 0L)
            val slow = intent.getLongExtra("slowMs", 0L)
            val calls = TimedCalls(3_000)
            val reminder = intent.getBooleanExtra("reminder", false)
            // through the presenter: the glucose notification rings (or, with Separate alert notifications, separate alerts)
            val notifier = graph.alerts.presenter
            val kinds =
                (intent.getStringExtra("kinds") ?: "low,falling_fast").split(',').mapNotNull { w ->
                    AlertKind.entries.firstOrNull { it.wire == w.trim() }.also {
                        if (it ==
                            null
                        ) {
                            Log.w("SukraraDebug", "ALERTS: no kind $w")
                        }
                    }
                }
            val due = mutableListOf<DueRing>()

            // as the runtime does: Sukrara plays what Android didn't (RingProof), and says which it was
            suspend fun prove() {
                val how = notifier.prove(due)
                due.zip(how).forEach { (ring, rang) -> Log.i("SukraraDebug", "ALERTS: ${ring.kind.wire} ${rang.by}: ${rang.words}") }
                due.clear()
            }
            kinds.forEachIndexed { i, kind ->
                if (i > 0 && gap > 0) kotlinx.coroutines.delay(gap)
                val now = graph.clock.now().epochSecond
                val reading = AlertReading(now, if (kind.side == Side.HIGH) 260 else 62, -3.0)
                if (reminder) {
                    // the control: a plain notification on the kind's channel posted as CATEGORY_REMINDER
                    val channel = AlertChannels.id(context, kind, settings.rule(kind).alarm)
                    val n =
                        android.app.Notification
                            .Builder(context, channel)
                            .setSmallIcon(context.applicationInfo.icon)
                            .setContentTitle("Debug reminder ${kind.wire}")
                            .setCategory(android.app.Notification.CATEGORY_REMINDER)
                            .build()
                    context.getSystemService(android.app.NotificationManager::class.java).notify(9100 + i, n)
                } else {
                    val posted =
                        runCatching {
                            calls.run(late = { notifier.late(kind.group) }) {
                                notifier.landed()
                                if (slow > 0) Thread.sleep(slow)
                                notifier.show(
                                    Firing(kind, "debug-$now-$i", 1, reading, 70.0, now),
                                    settings,
                                    silent = false,
                                    who = null,
                                    relaxedMin = 0,
                                )
                            }
                        }.onFailure { Log.w("SukraraDebug", "ALERTS: ${kind.wire} not posted: ${it.javaClass.simpleName}") }.isSuccess
                    due += DueRing(kind.group.wire, kind, settings.rule(kind).alarm, posted, late = !posted)
                    if (gap > 0) prove()
                }
            }
            prove()
        }
    }

    /**
     * `PEN_READ [--es doses "-9:8.5,-8:1"] [--es serial AB1234567] [--ez first true] [--el firstAgo 7200] [--ez fail
     * true]`: a made-up NovoPen read (minutes from now : units) goes through the real pen path (ledger, engine, treatment
     * log) and its full-screen moment shows over the current app (`fail`: a read that failed; nothing applied). Emulators have no NFC: this also shows the pen surfaces there. `first` = a first
     * read `firstAgo` minutes ago (default 10; nothing older is logged), so the doses that follow are new. A big read
     * (*N injections logged · Review*): `--ez first true --el firstAgo 7200 --es doses "-6000:6,-3000:5,-30:4"`.
     */
    private fun penRead(
        context: Context,
        intent: Intent,
    ) {
        val graph = context.graph
        graph.scope.launch {
            graph.ready.await()
            graph.pens.fakeNfc.value = true
            val now = graph.clock.now().epochSecond
            val penNow = 400 * 86400L
            val serial = intent.getStringExtra("serial") ?: "AB1234567"

            fun read(at: Long, doses: List<Pair<Long, Double>>) =
                PenRead(serial, "NovoPen", at, penNow + (at - now), doses.map { (t, u) -> PenDose(penNow - (now - t), t, u, 0x08000000) })
            // an earlier half-unit dose identifies the pen as an Echo Plus (an empty read would be the untested NovoPen 6)
            if (intent.getBooleanExtra("first", false)) {
                val firstAt = now - intent.getLongExtra("firstAgo", 10) * 60
                graph.pens.pens.onRead(read(firstAt, listOf(firstAt - 86400L to 4.5)))
            }
            val doses =
                (intent.getStringExtra("doses") ?: "-1:1,-1:8.5").split(',').mapIndexed { i, d ->
                    val (min, u) = d.split(':')
                    (now + min.toLong() * 60 + i) to u.toDouble()
                }
            if (intent.getBooleanExtra("fail", false)) graph.pens.pens.failed() else graph.pens.pens.onRead(read(now, doses))
            // the read's moment is enabled a moment after fakeNfc (or never while reading is Off): a refused start is only logged
            kotlinx.coroutines.delay(500)
            runCatching {
                context.startActivity(
                    Intent(context, PenReadActivity::class.java)
                        .putExtra(PenReadActivity.PREVIEW, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure { Log.w("SukraraDebug", "pen moment not shown", it) }
        }
    }

    /**
     * `PEN_TAGS --ez blocked true|false`: shows the taps-blocked state (home banner, Settings › Insulin pens and
     * Settings › Sensor) as if Android blocked Sukrara's tag intents; real NFC is untouched. Also shows the pen surfaces on an emulator
     * without NFC. The screens read it on resume.
     */
    private fun penTags(
        context: Context,
        intent: Intent,
    ) {
        val graph = context.graph
        graph.pens.fakeNfc.value = true
        app.mauri.sukrara.core.data.nfc.TagIntents.fakeBlocked.value = intent.getBooleanExtra("blocked", true)
        graph.home.refresh()
    }

    /**
     * `PEN_JUGGLUCO --ez installed true|false`: Settings › Insulin pens shows its Juggluco footer as if Juggluco
     * were installed (pen reading On). The page reads it on resume.
     */
    private fun penJuggluco(
        context: Context,
        intent: Intent,
    ) {
        val graph = context.graph
        graph.pens.fakeNfc.value = true
        graph.pens.fakeJuggluco.value = intent.getBooleanExtra("installed", true)
    }
}
