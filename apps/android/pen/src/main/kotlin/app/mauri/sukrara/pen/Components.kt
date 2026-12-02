// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.app.Activity
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.pen.opennov.NotAPenException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/*
 * Insulin pen NFC entry points, declared disabled in this module's manifest; both are enabled at runtime only while
 * pens can be read (the wearer's phone with NFC, Settings › Insulin pens not Off): the tap filter also matches bank
 * cards, so it must not be live when nobody reads pens.
 */

/**
 * The pen tap's entry point (manifest: TECH_DISCOVERED, IsoDep + NfcA, protected by DISPATCH_NFC_MESSAGE so only the
 * NFC service can start it). No UI: it hands the tag to [PenReadActivity] (not exported) and finishes.
 */
class PenTapActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)?.let { tag ->
            startActivity(
                Intent(this, PenReadActivity::class.java).putExtra(NfcAdapter.EXTRA_TAG, tag).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
    }
}

/**
 * The pen tap from any app: a small translucent window at the bottom (no scrim) shows *Reading your pen…* while the pen
 * is read on a background thread. A plain result ([PenShow.Notification]: logged, *Nothing new*, a failure) is then a
 * heads-up notification with its haptic, and the window goes at once: as an activity it takes every touch while it shows
 * (#235: Android's input sink outside it), so it never stays for something that asks nothing. A read that asks something
 * keeps the card, which closes by itself after the user's accessibility timeout (never while TalkBack is inside it); a
 * tap outside, Back or *Close* closes it at once. A tag that never answers the pen's selection (a bank card) shows
 * nothing at all.
 */
class PenReadActivity : ComponentActivity() {
    private val module get() = (application as PensHost).pens

    /** This window shows the card only once its own tag answered as a pen (a bank card leaves the last card alone). */
    private val showing = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        // a debug preview (a made-up read the debug receiver applied) shows the card it left; a recreated window
        // (rotation, dark mode) shows the card it had and never reads the tag again
        val preview = savedInstanceState == null && intent.getBooleanExtra(PREVIEW, false)
        if (savedInstanceState != null || preview) {
            showing.value = true
        } else {
            start(intent)
        }
        setContent {
            SukraraTheme {
                val st by module.pens.read.collectAsState()
                val progress by module.pens.progress.collectAsState()
                val shown by showing
                var touched by remember { mutableIntStateOf(0) }
                val s = st
                if (shown && s == null) LaunchedEffect(Unit) { finish() }
                if (shown && s != null) {
                    val card = remember(s) { PenCardText(this).card(s) }
                    PenReadCard(
                        card = card,
                        reading = s.stage == PenReadState.Stage.Reading,
                        canUndo = module.pens.canUndo(s.undo),
                        onAction = ::act,
                        onClose = ::finish,
                        onTouch = { touched++ },
                        text = PenCardText(this),
                        progress = progress,
                    )
                    // a card that asks for a decision waits 60 s; a plain result at least 6 s, longer with the
                    // accessibility timeout; any touch on the card restarts the time
                    LaunchedEffect(s, touched) {
                        if (s.stage == PenReadState.Stage.Reading) return@LaunchedEffect
                        val asks = card.actions.any { it !is PenAction.Undo && it !is PenAction.AddTreatment } || s.report?.first == true
                        val am = getSystemService(AccessibilityManager::class.java)
                        val ms =
                            maxOf(
                                6000,
                                am.getRecommendedTimeoutMillis(
                                    if (asks) 60_000 else 6000,
                                    AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
                                ),
                            )
                        // never closes under TalkBack: with touch exploration on it stays until *Close*, Back or a tap outside
                        if (am.isTouchExplorationEnabled) return@LaunchedEffect
                        delay(ms.toLong())
                        finish()
                    }
                }
            }
        }
        // the preview's result once the window has its content: result() reads the window off the main thread, and
        // before setContent that raced setContent's own window (a crash: "Window couldn't find content container view")
        if (preview) {
            module.pens.read.value?.let { st ->
                val m = if (st.stage == PenReadState.Stage.Failed) PenHaptics.Moment.Failure else PenHaptics.Moment.Success
                module.scope.launch { result(st, m) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        start(intent)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_OUTSIDE) {
            finish()
            return true
        }
        return super.onTouchEvent(event)
    }

    /**
     * Reads the tag in the module's scope, not this window's: closing the card (a tap outside, the screen locking)
     * never cancels a read or a write half way. The window only shows [Pens.read].
     */
    private fun start(i: Intent) {
        val tag = i.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        if (tag == null || !PenTag.isPen(tag)) {
            finish()
            return
        }
        val view = window.decorView
        val module = module
        module.scope.launch {
            module.ready()
            if (!module.availableNow()) {
                view.post { finish() }
                return@launch
            }
            var selected = false
            var lastProgress = 0f
            val res =
                withContext(Dispatchers.IO) {
                    runCatching {
                        PenTag.read(
                            tag,
                            onSelected = {
                                selected = true
                                module.pens.startedReading()
                                view.post {
                                    showing.value = true
                                    PenHaptics.play(view, PenHaptics.Moment.Tap)
                                }
                            },
                            progress = { p ->
                                module.pens.progressed(p)
                                if (p > lastProgress) view.post { PenHaptics.play(view, PenHaptics.Moment.Segment) }
                                lastProgress = p
                            },
                            stopBefore = { s -> runBlocking { module.pens.stopBefore(s) } },
                        )
                    }
                }
            val read = res.getOrNull()
            when (PenTag.outcome(selected, res.exceptionOrNull() ?: if (read == null) NotAPenException() else null)) {
                // not a pen: no card, no vibration, no notification, nothing logged
                PenTag.Outcome.NotPen -> {
                    view.post { if (!showing.value) finish() }
                }

                PenTag.Outcome.Failed -> {
                    module.pens.failed()
                    module.pens.read.value
                        ?.let { result(it, PenHaptics.Moment.Failure) }
                }

                PenTag.Outcome.Pen -> {
                    val st =
                        runCatching { module.pens.onRead(read!!) }
                            .onFailure { Log.e(TAG, "pen read not applied", it) }
                            .getOrElse {
                                module.pens.failed()
                                module.pens.read.value
                                    ?.let { result(it, PenHaptics.Moment.Failure) }
                                return@launch
                            }
                    if (st == null) {
                        view.post { finish() }
                        return@launch
                    }
                    val r = st.report
                    val nothing =
                        r != null && !r.first && r.created.isEmpty() && r.merged.isEmpty() && r.updated.isEmpty() && r.asked.isEmpty()
                    result(st, if (nothing) PenHaptics.Moment.Nothing else PenHaptics.Moment.Success)
                }
            }
        }
    }

    /**
     * A finished read: a plain result posts its heads-up, plays its haptic while this window is still in front, and
     * the window goes (nothing stays over the app); one that asks something stays on the card, and the last read's
     * notification goes (its *Undo* would only be refused now).
     */
    private suspend fun result(
        st: PenReadState,
        moment: PenHaptics.Moment,
    ) {
        val module = module
        val view = window.decorView
        val show = PenShow.of(st, PenCardText(this).card(st), module.notifyBlocked())
        if (show == PenShow.Notification) {
            runCatching { module.notices.read(st, module.pens.canUndo(st.undo)) }
            view.post {
                showing.value = false
                PenHaptics.play(view, moment)
                view.postDelayed({ finish() }, 250)
            }
        } else {
            runCatching { module.notices.cancelRead() }
            view.post { PenHaptics.play(view, moment) }
        }
    }

    companion object {
        /** Debug builds only: show the card of a read the debug receiver applied (no tag). */
        const val PREVIEW = "app.mauri.sukrara.pen.extra.PREVIEW"
        private const val TAG = "SukraraPen"
    }

    /** The card's buttons, in the module's scope (closing the card never cancels an answer half way). */
    private fun act(a: PenAction) {
        val view = window.decorView
        when (a) {
            PenAction.AddTreatment -> {
                // at the read's newest injection, the other insulin focused
                startActivity(
                    PenNotices.addTreatment(
                        this,
                        module.pens.read.value
                            ?.entries
                            ?.maxByOrNull { it.t },
                    ),
                )
                finish()
                return
            }

            is PenAction.Choose -> {
                // which typed entry it is: home's question card and its sheet list them
                PenNotices.home(this)?.let { runCatching { startActivity(it) } }
                finish()
                return
            }

            PenAction.No -> {
                finish()
            }

            is PenAction.OpenPen -> {
                runCatching { startActivity(PenNotices.penPage(this, a.serial)) }
                finish()
                return
            }

            is PenAction.Review -> {
                runCatching { startActivity(PenNotices.penPage(this, a.serial, review = true)) }
                finish()
                return
            }

            else -> {
                Unit
            }
        }
        val module = module
        module.scope.launch {
            val done =
                runCatching {
                    when (a) {
                        PenAction.Undo -> module.pens.undoLast().also { if (it) module.notices.cancelRead() }
                        PenAction.TurnOn -> module.pens.turnOn().let { true }
                        PenAction.No -> module.pens.decline().let { true }
                        is PenAction.Suggest -> module.pens.acceptSuggestion(a.question, a.keys)
                        is PenAction.AllPriming -> module.pens.allPriming(a.question, a.keys)
                        is PenAction.Same -> module.pens.answerMatch(a.question, a.entry, a.keys)
                        PenAction.AddTreatment, is PenAction.OpenPen, is PenAction.Review, is PenAction.Choose -> true
                    }
                }.onFailure { Log.e(TAG, "pen action failed", it) }
                    .getOrDefault(false)
            // a refused button (too late, the question changed) is felt, never silent
            view.post { PenHaptics.play(view, if (done) PenHaptics.Moment.Undo else PenHaptics.Moment.Failure) }
            runCatching { module.syncNotices() }
        }
    }
}
