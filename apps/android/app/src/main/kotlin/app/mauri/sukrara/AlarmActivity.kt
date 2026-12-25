// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.MuteLine
import app.mauri.sukrara.core.model.AlarmsNow
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.designsystem.alerts.AlertWords
import app.mauri.sukrara.designsystem.alerts.MuteText
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.home.alarm.AlarmActions
import app.mauri.sukrara.feature.home.alarm.AlarmGlucose
import app.mauri.sukrara.feature.home.alarm.AlarmPage
import app.mauri.sukrara.feature.home.alarm.AlarmScreen
import app.mauri.sukrara.feature.home.alarm.outranks
import app.mauri.sukrara.monitor.alerts.AlarmPageFront
import app.mauri.sukrara.monitor.notify.AppActivities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * An alarm over the lock screen (#368): what the full-screen intent of an alert that rings *Like an alarm* opens
 * ([NavTargets.ACTION_ALARM], from `AlertNotifier`), with the phone locked or its screen off. A page of its own
 * ([AlarmScreen]) and never the app: over the keyguard whoever holds the phone could go anywhere in it.
 *
 * It only shows and answers what is up; the ring is the notification's and never waits for it. While it is in front it says
 * so ([AlarmPageFront]), and what rings then shows here instead of coming down over it. Over the lock screen, without
 * unlocking: the card, *Mute* (the lengths dialog, a second touch) and *Treatment* (the quick dialog with its own countdown).
 * Opening either is no answer yet (#39), only muting or saving is: a pocket's stray touch must not tell the followers that
 * somebody is there. *Close* stops the sound and the vibration and leaves the alert on its notification: no answer either, and it rings
 * again as it would have (`AlertRuntime.closed`). Back, which a stray swipe does too, leaves it with its sound. *Open Sukrara* asks for the
 * unlock.
 *
 * It goes by itself once the alert is over or quiet ([AlarmPage.done]): after a moment while it is looked at, at once with
 * the screen off. With the screen off and the alert still up it stays, so the next look at the phone finds it; another ring
 * turns this same page to its alert. On an unlocked phone it goes when something else comes in front.
 */
open class AlarmActivity : ComponentActivity() {
    /** What the page reads and does in the app ([of]; a test's are made up). */
    internal interface Ports {
        /** What is up, in its notifications' words, and what is quiet; null = no alerts run here now. */
        suspend fun alerts(): Flow<AlarmsNow>?

        fun glucose(): Flow<AlarmGlucose>

        suspend fun firstLength(): Int

        /** Seconds a dialog stays over the lock screen before it closes by itself (*Time to save*). */
        fun lockSeconds(): Int

        /** All three go on when the page is gone already: a tap on *Close* right after never loses them. */
        fun mute(
            kind: String,
            minutes: Int,
        )

        fun unmute(kind: String)

        /** What sounds stops; the alert stays, unanswered. */
        fun close()

        companion object {
            fun of(graph: AppGraph) =
                object : Ports {
                    override suspend fun alerts() = graph.runningAlerts()?.alarmsUp

                    override fun glucose() = graph.alarmGlucose()

                    override suspend fun firstLength() = graph.firstMuteLength()

                    override fun lockSeconds() =
                        graph.treatments.lockSeconds.value
                            .toInt()

                    override fun mute(
                        kind: String,
                        minutes: Int,
                    ) {
                        graph.scope.launch { graph.runningAlerts()?.runtime?.mute(kind, minutes) }
                    }

                    override fun unmute(kind: String) {
                        graph.scope.launch { graph.runningAlerts()?.runtime?.unmute(kind) }
                    }

                    override fun close() {
                        graph.scope.launch { graph.runningAlerts()?.runtime?.closed() }
                    }
                }
        }
    }

    internal open val ports: Ports by lazy { Ports.of(graph) }

    /** What the page shows, kept while it is turned. */
    internal class Shown : ViewModel() {
        var page by mutableStateOf<AlarmPage>(AlarmPage.Opening(null))

        /** The alert whose lengths dialog is open (its wire name). */
        var muting by mutableStateOf<String?>(null)
    }

    internal val shown: Shown by viewModels()
    private var leaving: Job? = null

    /** The page was on screen for the person once. */
    private var seen = false
    private var resumed = false

    /** Whether the phone is locked, for what the page may show. */
    private var locked by mutableStateOf(true)
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = shown.page
        if (page is AlarmPage.Opening && page.title == null) opening() else show(page)
        lifecycleScope.launch { follow() }
        setContent {
            SukraraTheme {
                val glucose by remember { ports.glucose() }.collectAsState(null)
                AlarmScreen(
                    shown.page,
                    glucose,
                    AlarmActions(
                        treatment = ::treatment,
                        mute = { lengths((shown.page as? AlarmPage.Up)?.alarm?.kind) },
                        unmute = ::unmute,
                        close = ::close,
                        openApp = ::openApp,
                    ),
                    locked = locked,
                )
                shown.muting?.let(AlertKind::fromWire)?.let { Lengths(it) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // another ring while the page was saying goodbye: it waits for that alert as when it opens
        if (shown.page !is AlarmPage.Up) opening()
    }

    private fun opening() {
        show(AlarmPage.Opening(intent.getStringExtra(NavTargets.EXTRA_ALARM_TITLE).orEmpty()))
    }

    /** The page follows what is up for as long as it exists, the screen off too: an alert that ends then takes it away. */
    private suspend fun follow() {
        try {
            val alerts = ports.alerts() ?: return finish()
            alerts.collect { now ->
                val was = shown.page
                show(was.next(now))
                // a worse alert, or one of another kind of trouble: seen at once, not behind the lengths of the one before
                if (shown.page.outranks(was)) lengths(null)
                if (shown.page.done) {
                    lengths(null)
                    if (shown.page is AlarmPage.Gone || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) finish()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // the same process rings: whatever fails here takes only this page away, the notification has the alert
            Log.w(TAG, "alarm page: ${e.javaClass.simpleName}")
            finish()
        }
    }

    /** Shows [page], and closes it after a while when nothing is left to answer, or when its alert was gone before it opened. */
    private fun show(page: AlarmPage) {
        val was = shown.page
        shown.page = page
        tellFront()
        if (leaving != null && page::class == was::class) return
        leaving?.cancel()
        leaving = null
        val wait =
            when {
                page.done -> {
                    maxOf(GOODBYE_MS, readingTime(GOODBYE_MS)).toLong()
                }

                page is AlarmPage.Opening -> {
                    OPENING_MS
                }

                else -> {
                    return
                }
            }
        leaving =
            lifecycleScope.launch {
                delay(wait)
                finish()
            }
    }

    /** [ms], longer with TalkBack and Android's *Time to take action*. */
    private fun readingTime(ms: Int): Int =
        getSystemService(AccessibilityManager::class.java)
            .getRecommendedTimeoutMillis(ms, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS)

    /** *Mute*: the lengths dialog of the notification's own *Mute* ([MuteSheet]), about the alert it was opened for. */
    @Composable
    private fun Lengths(kind: AlertKind) {
        val words = remember { AlertWords.of(this) }
        val haptics = rememberHaptics()
        val first by produceState<Int?>(null) { value = ports.firstLength() }
        // a touch in a pocket can open the lengths, so over the lock screen they don't wait for a second one for long
        if (locked) {
            LaunchedEffect(kind) {
                val ms = ports.lockSeconds() * 1000
                delay(maxOf(ms, readingTime(ms)).toLong())
                lengths(null)
            }
        }
        first?.let { min ->
            MuteSheet(
                side = MuteText.sideName(kind.side, words).lowercase(resources.configuration.locales[0]),
                first = min,
                label = { MuteText.line(MuteLine.Choice(it), words) },
                onMute = { m ->
                    haptics.confirm()
                    lengths(null)
                    ports.mute(kind.wire, m)
                },
                onCancel = { lengths(null) },
            )
        }
    }

    private fun close() {
        ports.close()
        finish()
    }

    private fun unmute() {
        val kind = (shown.page as? AlarmPage.Quiet)?.alarm?.kind ?: return
        ports.unmute(kind)
    }

    /** The quick treatment dialog over this page, on its *Treatment* side; no alert kind in it (opening is no answer). */
    private fun treatment() {
        startActivity(
            Intent(NavTargets.ACTION_QUICK_TREATMENT)
                .setPackage(packageName)
                .putExtra(NavTargets.EXTRA_TREATMENT, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** The app on the glucose, wherever it was left, after Android's unlock prompt; cancelled, the page stays. */
    internal fun openApp() {
        val app = AppActivities.launch(this).setAction(NavTargets.ACTION_GLUCOSE)
        if (!keyguard.isKeyguardLocked) return leaveTo(app)
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = leaveTo(app)
            },
        )
    }

    private fun leaveTo(app: Intent) {
        startActivity(app)
        finish()
    }

    override fun onResume() {
        super.onResume()
        locked = keyguard.isKeyguardLocked
        resumed = true
        tellFront()
    }

    override fun onPause() {
        resumed = false
        tellFront()
        super.onPause()
    }

    /** Opens the lengths of [kind]'s *Mute*, or closes them. */
    internal fun lengths(kind: String?) {
        shown.muting = kind
        tellFront()
    }

    /** Whether an alarm that rings now is seen here, so that its notification needn't come down ([AlarmPageFront]). */
    private fun tellFront() = AlarmPageFront.set(resumed && !isFinishing && shown.page is AlarmPage.Up && shown.muting == null)

    override fun finish() {
        AlarmPageFront.set(false)
        super.finish()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) seen = true
        // unlocked under the page (a fingerprint, the PIN), or locked again
        locked = keyguard.isKeyguardLocked
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations || isFinishing) return
        // something else is in front of an unlocked phone's page: the person moved on, and the notification has the alert.
        // Locked (a call, an alarm clock) or with the screen off it waits underneath
        // (nor while the phone is still waking up for it, on one that isn't locked yet)
        val inUse = seen && getSystemService(PowerManager::class.java).isInteractive && !keyguard.isKeyguardLocked
        if (shown.page.done || inUse) finish()
    }

    internal companion object {
        const val TAG = "Sukrara.alarm"

        /** How long the page says that the alert is over or quiet: a short snackbar's time. */
        const val GOODBYE_MS = 4_000

        /** How long it waits for the alerts to say what rang: the runtime tells it within the same second. */
        const val OPENING_MS = 5_000L
    }
}
