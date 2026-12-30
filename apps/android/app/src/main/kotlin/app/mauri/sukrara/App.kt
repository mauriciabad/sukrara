// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.LocaleList
import androidx.work.Configuration
import app.mauri.sukrara.car.CarDisplayHost
import app.mauri.sukrara.core.data.diag.CrashRecord
import app.mauri.sukrara.core.data.settings.CarSettings
import app.mauri.sukrara.core.data.userUnlocked
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.feature.treatments.TreatmentsHost
import app.mauri.sukrara.feature.treatments.TreatmentsModule
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.help.HelpProcess
import app.mauri.sukrara.help.StartGuard
import app.mauri.sukrara.integrations.pebble.PebbleHost
import app.mauri.sukrara.monitor.AlertsHost
import app.mauri.sukrara.monitor.MonitorHost
import app.mauri.sukrara.monitor.MonitorModule
import app.mauri.sukrara.monitor.alerts.AlertsModule
import app.mauri.sukrara.monitor.lockedboot.LockedBootReceiver
import app.mauri.sukrara.pen.PensHost
import app.mauri.sukrara.pen.PensModule
import app.mauri.sukrara.share.ShareOwnerModule
import app.mauri.sukrara.share.follower.LeaveHost
import app.mauri.sukrara.share.follower.LeaveSender
import app.mauri.sukrara.share.owner.requests.ShareOwnerHost
import app.mauri.sukrara.widgets.WidgetsHost
import app.mauri.sukrara.widgets.WidgetsModule
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import android.content.res.Configuration as ResConfiguration

/**
 * Builds the [AppGraph] and hands the runtime modules to their Android components (service, receivers): one `XxxHost`
 * interface per runtime module, each member one line delegating to the graph.
 */
class App :
    Application(),
    CarDisplayHost,
    MonitorHost,
    AlertsHost,
    PebbleHost,
    TreatmentsHost,
    ShareOwnerHost,
    WidgetsHost,
    PensHost,
    LeaveHost,
    Configuration.Provider {
    private val graphOnce =
        lazy {
            // before the first unlock after a restart only its device-protected part loads; the rest waits for the unlock
            AppGraph(this).also {
                it.monitorReady.start()
                it.ready.start()
            }
        }

    /** Built in [onCreate]; before the first unlock after a restart only its device-protected part runs (docs/30). */
    val graph: AppGraph get() = graphOnce.value

    override suspend fun carDisplay() =
        graph.run {
            ready.await()
            car.display()
        }

    override suspend fun toggleCarReadingSize() {
        graph.ready.await()
        graph.data.settings.update(CarSettings.Large) { !it }
    }

    override val monitor: MonitorModule get() = graph.monitor

    override suspend fun awaitAlerts(): AlertsModule? = graph.runningAlerts()

    override val alertsNow: AlertsModule? get() = graph.runningAlertsNow

    override val pebble: PebbleHost.Incoming? get() = graph.pebbleIncoming

    override suspend fun awaitReady() = graph.ready.await()

    override suspend fun awaitMonitor() = graph.awaitMonitor()

    /** Before anything else of the process, the providers included: what stops it is recorded, what can go on does. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        EdgeToEdge.follow(this)
        // the help pages' own process: its crashes aren't Sukrara's, and nothing of Sukrara runs there
        if (HelpProcess.here) return
        val screens = OpenScreens(this)
        registerActivityLifecycleCallbacks(screens)
        CrashRecord.install(
            this,
            "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE}",
            screens::failed,
        ) { StartGuard.crashed(this) }
    }

    /**
     * WorkManager's setup (the update check, a pen's reminder, the widgets' redraw), made at its first use: a database of
     * its own that can't be opened (a full phone) is noted instead of thrown, or it would end the process at every start.
     */
    override val workManagerConfiguration: Configuration
        get() =
            Configuration
                .Builder()
                .setInitializationExceptionHandler { Survived.report("work manager", it) }
                .setSchedulingExceptionHandler { Survived.report("work manager", it) }
                .build()

    /** One part of the start that nothing else waits for: failing, it is left out of this run. */
    @Suppress("TooGenericExceptionCaught")
    private fun part(
        what: String,
        start: () -> Unit,
    ) {
        try {
            start()
        } catch (e: Throwable) {
            Survived.report(what, e)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // every clock time in the phone's 12/24-hour setting, read live (the locked-boot notice too)
        part("clock") { PhoneClock.follow(this) }
        // the cards' rounded face (the value, the rings) on every surface, the app's panel included
        part("font") { RoundedFont.init(this) }
        if (HelpProcess.here) return
        part("start guard") { StartGuard.watch(this) }
        BuildVariant.plantedFault(this)
        locales = resources.configuration.locales
        night = resources.configuration.isNight
        graph
        // the GitHub version's updater (#188; none in the Google Play build): built now so its worker and receiver find
        // it in this process; it reads its settings only after the unlock
        part("updates") { Store.start(graph) }
        graph.scope.launch(graph.dispatchers.io) {
            CrashRecord.started(this@App)
            delay(WORKS)
            StartGuard.works(this@App)
        }
        if (!userUnlocked) afterUnlock()
    }

    /**
     * The process started before the first unlock after a restart (only the direct-boot-aware components run then:
     * docs/30-direct-boot.md). On the wearer's phone reading its own sensor, monitoring runs already (#160). At the
     * unlock: the locked-boot notice and its alarm go, and the graph opens its credential-encrypted part (the readings
     * taken before the unlock go into the history first); the boot broadcast that follows runs the alert check and
     * starts monitoring as after any restart (a running service just goes on).
     */
    private fun afterUnlock() {
        val unlock =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    runCatching { unregisterReceiver(this) }
                    unlocked()
                }
            }
        registerReceiver(unlock, IntentFilter(Intent.ACTION_USER_UNLOCKED), RECEIVER_NOT_EXPORTED)
        // unlocked between the check in onCreate and the registration: the broadcast is gone already
        if (userUnlocked) {
            runCatching { unregisterReceiver(unlock) }
            unlocked()
        }
    }

    private val unlockOnce = AtomicBoolean(false)

    private fun unlocked() {
        if (!unlockOnce.compareAndSet(false, true)) return
        LockedBootReceiver.lockedBoot(this).onUnlocked()
        graph.scope.launch { graph.onUnlocked() }
    }

    private var locales: LocaleList? = null

    private var night = false

    /**
     * A language change renames the notification channels, redraws the glucose notification and home's setup step at
     * once; a switch between the light and dark theme redraws the widgets and the notification's card (pictures in one
     * palette) without waiting for the next reading; any other change (text size, display size, font, bold text) posts
     * the glucose notification again: its chip says only what fits.
     */
    override fun onConfigurationChanged(newConfig: ResConfiguration) {
        super.onConfigurationChanged(newConfig)
        val language = newConfig.locales != locales
        val theme = newConfig.isNight != night
        locales = newConfig.locales
        night = newConfig.isNight
        if (!graphOnce.isInitialized()) return
        if (language) graph.locales.value = newConfig.locales
        graph.scope.launch {
            graph.ready.await()
            when {
                language -> graph.monitor.onLocaleChanged()
                theme -> graph.monitor.onThemeChanged()
            }
            graph.monitor.onDisplayChanged()
        }
    }

    private val ResConfiguration.isNight get() = uiMode and ResConfiguration.UI_MODE_NIGHT_MASK == ResConfiguration.UI_MODE_NIGHT_YES

    override val treatments: TreatmentsModule get() = graph.treatments

    override suspend fun leaveSender(): LeaveSender? {
        graph.ready.await()
        return graph.follower.leaves
    }

    override val shareOwner: ShareOwnerModule get() = graph.shareOwner

    override val widgets: WidgetsModule get() = graph.widgets

    override val pens: PensModule get() = graph.pens
}

/**
 * Up this long without a crash, Sukrara works again ([StartGuard.works]). Longer than the minute within which Android
 * counts two crashes as one too many: until then a crash must still count.
 */
private val WORKS = 90.seconds

val Context.graph: AppGraph get() = (applicationContext as App).graph
