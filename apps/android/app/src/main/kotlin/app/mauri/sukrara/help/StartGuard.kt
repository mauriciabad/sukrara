// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.help

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.ApplicationStartInfo
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresApi
import app.mauri.sukrara.core.data.diag.CrashRecord
import app.mauri.sukrara.designsystem.opensOneOf
import app.mauri.sukrara.monitor.service.AndroidAlarms
import app.mauri.sukrara.monitor.service.AndroidStoppedNotice
import java.time.Duration
import java.time.Instant
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * What happens when Sukrara crashes again and again (#312): the person gets a page that still works (*Sukrara can't
 * open*, [HelpActivity], in a process of its own) and Sukrara keeps trying to start in the background.
 *
 * **It never decides whether Sukrara starts.** It runs only after a crash, in the process that is ending; every start
 * (a tap, the service, an alarm, the boot) goes the normal way, so the first one that works is the normal app again and
 * nothing has to be undone. Whatever fails in here falls back to Android's own handling of a crash.
 *
 * Why the process ends itself from the second crash on: Android marks a process that crashes twice within a minute as
 * bad and refuses every background start of it (the service, the alarms, the boot) until the person opens the app.
 * For an app whose alerts must come back by themselves that is the worst answer.
 */
internal object StartGuard {
    private const val TAG = "Sukrara.start"

    /** From this crash on the notification says that Sukrara isn't monitoring. */
    private const val SAYS = 3

    @Volatile private var resumed = 0

    @Volatile private var opened = false

    /** Where the count lives, beside the crash record. */
    fun count(context: Context) = CrashCount(CrashRecord.dir(context))

    /**
     * At each start, before anything that could fail: follows whether the person is looking (the page opens only then),
     * and says on the notification what a crash of the native code or a start that hung couldn't say itself.
     */
    fun watch(app: Application) {
        thread(name = "start guard") {
            if (ends(app, Instant.now()) >= SAYS) {
                step("notice") { AndroidStoppedNotice(app).keepsStopping(HelpActivity.cannotOpen(app)) }
            }
        }
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(
                    activity: android.app.Activity,
                    state: Bundle?,
                ) {
                    opened = true
                }

                override fun onActivityResumed(activity: android.app.Activity) {
                    resumed++
                }

                override fun onActivityPaused(activity: android.app.Activity) {
                    resumed--
                }

                override fun onActivityStarted(activity: android.app.Activity) = Unit

                override fun onActivityStopped(activity: android.app.Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: android.app.Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: android.app.Activity) = Unit
            },
        )
    }

    /**
     * The last thing a crashing process does, after the crash is recorded; false = Android's own handling goes on. [end]:
     * how the process ends (tests only look).
     */
    @Suppress("TooGenericExceptionCaught")
    fun crashed(
        context: Context,
        end: () -> Unit = { endProcess() },
    ): Boolean =
        try {
            // a count that can't be kept is a first crash: Android's own handling, as without this guard
            val times = runCatching { count(context).add(Instant.now()) }.getOrDefault(1)
            // whatever comes next, Sukrara tries again by itself
            AndroidAlarms(context).scheduleHealthCheck(again(times))
            if (times < 2) {
                false
            } else {
                val page = personOpens(context) && context.opensOneOf(HelpActivity.cannotOpen(context))
                if (times >= SAYS) step("notice") { AndroidStoppedNotice(context).keepsStopping(HelpActivity.cannotOpen(context)) }
                Log.e(TAG, "crash $times in a row, page=$page: ending quietly, trying again by itself")
                end()
                true
            }
        } catch (e: Throwable) {
            Log.e(TAG, "guard failed: ${e.javaClass.simpleName}")
            false
        }

    /**
     * Until it is tried again: 1, 2, 4, then every 8 minutes, for as long as it takes (a sleeping phone lets an app ring
     * such an alarm about every 9 minutes). Always sooner than [CrashCount.WINDOW], so a loop stays one.
     */
    internal fun again(times: Int): Duration = Duration.ofMinutes(1L shl (times - 1).coerceIn(0, 3))

    /**
     * Whether Sukrara keeps stopping now: two ends in a row, none that worked since, and it isn't running at this moment.
     * For the ways in that a person chooses on purpose (the icon's shortcut, App info): never for a start. Told wrongly
     * that it works, they only see the page one crash later.
     */
    fun stopping(context: Context): Boolean =
        runCatching {
            val now = Instant.now()
            !running(context) && maxOf(count(context).recent(now).size, ends(context, now)) >= 2
        }.getOrDefault(false)

    /**
     * Whether Sukrara came back while the crash page was out of sight: it runs, and its last crash isn't of this moment (a
     * crashing Sukrara is still there for an instant when its page comes up again).
     */
    fun mended(context: Context): Boolean =
        runCatching {
            val now = Instant.now()
            val last = count(context).recent(now).lastOrNull()
            running(context) && (last == null || Duration.between(last, now) > JUST_NOW)
        }.getOrDefault(false)

    private val JUST_NOW = Duration.ofSeconds(15)

    private fun running(context: Context): Boolean =
        context
            .getSystemService(ActivityManager::class.java)
            .runningAppProcesses
            .orEmpty()
            .any { it.processName == context.packageName }

    /** How often Android ended Sukrara for a fault of its own lately, since it last worked and since the last update. */
    private fun ends(
        context: Context,
        now: Instant,
    ): Int =
        runCatching {
            val from =
                maxOf(
                    now.minus(CrashCount.WINDOW).toEpochMilli(),
                    count(context).workedAt,
                    context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime,
                )
            context
                .getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, 0, 8)
                .count { it.processName == context.packageName && it.timestamp > from && it.reason in FAULTS }
        }.getOrDefault(0)

    private val FAULTS =
        setOf(
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        )

    /** Sukrara has started and run for a while: the next crash is a first one, and the notice has nothing to say. */
    fun works(context: Context) {
        step("works") { count(context).clear() }
        step("notice") { AndroidStoppedNotice(context).cancelKeepsStopping() }
    }

    /**
     * An activity is in front or on its way there: Android says so also of a process it had started for something else
     * (the service, an alarm) when the person tapped the icon. Else this process was started to open one and never did.
     */
    private fun personOpens(context: Context): Boolean {
        val now = RunningAppProcessInfo().apply { importance = RunningAppProcessInfo.IMPORTANCE_GONE }
        runCatching { ActivityManager.getMyMemoryState(now) }
        if (resumed > 0 || now.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return true
        if (opened) return false
        // Android 15 keeps why a process started; before it, only an activity in front counts
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        val start = context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessStartReasons(1)?.firstOrNull()
        return start?.reason in opened()
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun opened() =
        setOf(
            ApplicationStartInfo.START_REASON_LAUNCHER,
            ApplicationStartInfo.START_REASON_LAUNCHER_RECENTS,
            ApplicationStartInfo.START_REASON_START_ACTIVITY,
        )

    @Suppress("TooGenericExceptionCaught")
    private fun step(
        what: String,
        block: () -> Unit,
    ): Boolean =
        try {
            block()
            true
        } catch (e: Throwable) {
            Log.w(TAG, "$what: ${e.javaClass.simpleName}")
            false
        }

    private fun endProcess() {
        Process.killProcess(Process.myPid())
        exitProcess(10)
    }
}
