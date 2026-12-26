// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import app.mauri.sukrara.core.model.NavTargets
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * THE place that decides whether Sukrara was opened by a person, which answers what rings (SPEC §4 "An answer on the wearer's
 * phone"). Coming to the front is no sign of one: on a phone without a screen lock, with Sukrara left in front, Android resumes it
 * as an alarm wakes the screen, and the alarm would end its own sound and tell the followers that somebody is there (#372). The
 * same when the alarm's page over it closes, a charger lights the screen, or the phone is turned.
 *
 * What a person does is, once each time it comes to the front ([opened]):
 * - an intent: the icon, a tap on a notification, a widget, a tile or a link. Not one Sukrara sends by itself ([byItself]), nor an
 *   activity that Android makes again (it has a saved state), nor one that may come from a car (below);
 * - without one (the recent apps, an unlock that lands here), the first touch, key or click of TalkBack, a switch or a voice. Only
 *   the first: later ones are about the app, and would cut an alarm short that starts under a finger.
 *
 * **In a car** a tap on the music's card opens Sukrara, and nothing in a car answers (#366). Android Auto sends what the phone's own icon
 * does, to the letter, so while its tap is possible ([carMayTap]) an intent counts only with Sukrara's own mark in it
 * ([NavTargets.EXTRA_BY_PERSON]: its notifications, widgets and buttons). Any other waits for the touch. The same while nobody knows
 * whether a car is there, as in the first second of a process: then it counts once there is known to be none, if Sukrara is still in
 * front and no alert has begun meanwhile ([onceKnown]).
 *
 * Never `onUserInteraction`: Android calls it also as the alarm's own page opens over this one. What isn't recognised only lets an alarm
 * ring on: TalkBack's swipes between items, which look like the focus it sets by itself, and a touch in a dialog's own window.
 */
abstract class OpenedByPersonActivity : ComponentActivity() {
    /** In front without a sign of a person yet. */
    private var unseen = false

    /** Opened by an intent of the person's: this time in front needs no touch. */
    private var asked = false

    /** An opening that may be a car's or a person's, until that is known. */
    private var opening: Job? = null

    /** Whether a tap in a car may be what opens Sukrara now, null = not known (`CarPort.carMayTap`). */
    protected abstract val carMayTap: StateFlow<Boolean?>

    /** A person opened Sukrara; at [at], when that is known only now. false = an alert has begun since: it isn't answered, nor is any. */
    protected abstract fun opened(at: Instant? = null): Boolean

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) byIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        byIntent(intent)
    }

    private fun byIntent(intent: Intent?) {
        opening?.cancel()
        if (intent.isByItself) return
        when (if (intent.isByPerson) false else carMayTap.value) {
            false -> {
                asked = true
                opened()
            }

            // a touch says more
            true -> {
                Unit
            }

            null -> {
                val at = Instant.now()
                opening = lifecycleScope.launch { onceKnown(at) }
            }
        }
    }

    /** The intent of [at] counts now that no car is there. Left meanwhile it never does ([onPause]), nor after a touch, which has. */
    private suspend fun onceKnown(at: Instant) {
        if (carMayTap.filterNotNull().first()) return
        lifecycle.withResumed { if (unseen && opened(at)) unseen = false }
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        findViewById<View>(android.R.id.content).accessibilityDelegate = clicks
    }

    override fun onResume() {
        super.onResume()
        unseen = !asked
        asked = false
    }

    override fun onPause() {
        unseen = false
        opening?.cancel()
        super.onPause()
    }

    /** Also when it never came to the front: opened under a lock screen, it isn't answered by the unlock. */
    override fun onStop() {
        opening?.cancel()
        super.onStop()
    }

    private fun touched() {
        if (!unseen) return
        unseen = false
        opening?.cancel()
        opened()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) touched()
        return super.dispatchTouchEvent(ev)
    }

    /** A finger that explores with TalkBack, and a mouse's wheel. A mouse that only lies there hovers over what opens under it. */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val explores = ev.actionMasked == MotionEvent.ACTION_HOVER_ENTER && ev.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
        if (explores || ev.actionMasked == MotionEvent.ACTION_SCROLL) touched()
        return super.dispatchGenericMotionEvent(ev)
    }

    /** A keyboard's key. Not the phone's own: the volume is pressed in a pocket, and headphones send keys by themselves. */
    @SuppressLint("RestrictedApi") // Android's own method: only androidx's override of it is marked
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !event.isSystem) touched()
        return super.dispatchKeyEvent(event)
    }

    /** What TalkBack, Switch Access and Voice Access press comes as no touch, only as the click it was. */
    private val clicks =
        object : View.AccessibilityDelegate() {
            override fun onRequestSendAccessibilityEvent(
                host: ViewGroup,
                child: View,
                event: AccessibilityEvent,
            ): Boolean {
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) touched()
                return super.onRequestSendAccessibilityEvent(host, child, event)
            }
        }

    companion object {
        private const val EXTRA_BY_ITSELF = "app.mauri.sukrara.extra.BY_ITSELF"

        /** Marks an intent that opens Sukrara without a person asking for it now. */
        fun Intent.byItself(): Intent = putExtra(EXTRA_BY_ITSELF, true)

        internal val Intent?.isByItself get() = has(EXTRA_BY_ITSELF)

        /** Something of Sukrara's own that a person tapped on the phone. */
        internal val Intent?.isByPerson get() = has(NavTargets.EXTRA_BY_PERSON)

        /** Another app's extras may not even unparcel: that isn't Sukrara's own. */
        private fun Intent?.has(extra: String) = runCatching { this?.getBooleanExtra(extra, false) }.getOrNull() == true
    }
}
