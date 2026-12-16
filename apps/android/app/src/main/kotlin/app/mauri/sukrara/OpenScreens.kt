// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.compositionContext
import androidx.lifecycle.ViewModelStoreOwner

/**
 * The app's open screens, and what happens to them when one fails (#315). Compose draws, and view models read, in
 * coroutines: a failure nobody catches ends only that coroutine, and the screen would stay up with the last glucose it
 * drew, as if it were now. So after one ([failed]):
 * - a screen that no longer draws closes and says so. Not drawn again by itself: failing in its first drawing is a crash.
 * - on the main thread it may have been what a view model reads: the open screens start over where the person was, with
 *   new view models; again within [AGAIN_MS], they close too.
 *
 * The process stays up: two crashes within a minute and Android no longer starts it in the background, and with it would
 * go the readings and the alarms.
 */
class OpenScreens(
    private val app: Application,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : Application.ActivityLifecycleCallbacks {
    private val main = Handler(Looper.getMainLooper())

    // the main thread only
    private val open = mutableListOf<Activity>()
    private var failedAt: Long? = null

    /** A coroutine failed and nobody caught it; from any thread. */
    fun failed(onMain: Boolean) {
        // before the next frame
        main.postAtFrontOfQueue { check(readers = onMain) }
        // an effect's failure on another thread ends the drawing only once everything beside it ended
        main.postDelayed({ check(readers = false) }, LATER_MS)
    }

    private fun check(readers: Boolean) {
        val up = open.filterNot { it.isFinishing }
        val frozen = up.filter(::frozen)
        val again = readers && failedAt?.let { now() - it < AGAIN_MS } == true
        val closing = if (again) up else frozen
        closing.forEach(Activity::finish)
        if (closing.isNotEmpty()) Toast.makeText(app, R.string.app_screen_failed, Toast.LENGTH_LONG).show()
        if (!readers || up.isEmpty()) return
        failedAt = now()
        for (screen in up - closing.toSet()) {
            // a view model outlives a recreated screen, and one whose reading ended would show its last value for good
            (screen as? ViewModelStoreOwner)?.viewModelStore?.clear()
            screen.recreate()
        }
    }

    /** Whether [screen] is drawn by Compose and no longer draws: its recomposer ended, or left the window having ended. */
    private fun frozen(screen: Activity): Boolean {
        val content = screen.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) as? AbstractComposeView ?: return false
        if (!content.isAttachedToWindow) return false
        val drawing = content.compositionContext ?: return true
        return drawing is Recomposer && drawing.currentState.value < Recomposer.State.Idle
    }

    override fun onActivityCreated(
        activity: Activity,
        savedInstanceState: Bundle?,
    ) {
        open += activity
    }

    override fun onActivityDestroyed(activity: Activity) {
        open -= activity
    }

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(
        activity: Activity,
        outState: Bundle,
    ) = Unit

    private companion object {
        const val AGAIN_MS = 60_000L
        const val LATER_MS = 500L
    }
}
