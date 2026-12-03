// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import app.mauri.sukrara.core.model.KindOrder
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.treatments.TreatmentsHost
import app.mauri.sukrara.feature.treatments.TreatmentsModule
import app.mauri.sukrara.pen.opennov.NotAPenException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.concurrent.CancellationException
import java.util.function.Consumer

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
 * The pen tap from any app: the read's full-screen moment ([PenMomentScreen]) over what was on screen, in its own task
 * (#235: a window over another app takes every touch, so it owns the whole screen openly and leaves fast). It shows
 * *Reading your pen…* while the pen is read on a background thread, then the result, with *Undo* on it; a plain
 * result closes itself after its countdown on *Done* ([PenMoment.closeAfter]), one that asks stays until answered or
 * *Decide later*. With *Notification after each read* on (off by default) the result also goes to *Pen reads*, as
 * before the moment ([PenNotices.read]). Every exit (*Done* /
 * *Save*, the countdown, Back, Home, the screen going off) runs [leave] once: what was typed in *Also took* is saved at
 * the injection's time. A tag that never answers the pen's selection (a bank card) shows nothing at all.
 */
class PenReadActivity : ComponentActivity() {
    private val module get() = (application as PensHost).pens
    private val treatments: TreatmentsModule? get() = (application as? TreatmentsHost)?.treatments

    /** This window shows the moment only once its own tag answered as a pen (a bank card leaves the last one alone). */
    private val showing = mutableStateOf(false)

    /** Cross-window blur is on (off: battery saver, a device without it, the developer setting): the solid fallback. */
    private val glass = mutableStateOf(true)

    /** The close is playing ([PenMomentClose]); the window finishes when it ends. */
    private val closing = mutableStateOf(false)

    /** THE kinds' order now (*Also took*'s fields follow it), read once the window opens. */
    private val order = MutableStateFlow(KindOrder.USUAL)

    private lateinit var also: PenAlsoTook

    /** The fields the moment offers now: every exit saves what they hold. */
    private var fields: List<TreatmentKind> = emptyList()

    /** An exit ran: later exits do nothing (a read still running goes on in the module's scope). */
    @Volatile private var left = false

    private val blurListener = Consumer<Boolean> { glass.value = it }

    private val blurPx get() = (BLUR_DP * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the app behind stays in sight, blurred under this window's own surface (frame-synced, so the close can
        // unwind it; the theme is translucent, edge to edge). The blur lives on the decor view: create it first
        window.decorView
        window.setBackgroundDrawable(ColorDrawable(0))
        window.setBackgroundBlurRadius(blurPx)
        // the close is the app's own animation ([PenMomentClose]): no system one after it
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        windowManager.addCrossWindowBlurEnabledListener(blurListener)
        also =
            PenAlsoTook(
                PenAlsoTook.KINDS
                    .mapNotNull { k -> savedInstanceState?.getString(ALSO + k.name)?.let { k to it } }
                    .toMap(),
            )
        lifecycleScope.launch { treatments?.let { t -> runCatching { order.value = t.order() } } }
        // a debug preview (a made-up read the debug receiver applied) shows the moment it left; a recreated window
        // (rotation, dark mode) shows the moment it had and never reads the tag again
        val preview = savedInstanceState == null && intent.getBooleanExtra(PREVIEW, false)
        if (savedInstanceState != null || preview) {
            showing.value = true
        } else {
            start(intent)
        }
        val am = getSystemService(AccessibilityManager::class.java)
        setContent {
            SukraraTheme {
                val st by module.pens.read.collectAsState()
                val progress by module.pens.progress.collectAsState()
                val kinds by order.collectAsState()
                val shown by showing
                val s = st
                if (shown && s == null) LaunchedEffect(Unit) { finish() }
                if (shown && s != null) {
                    val text = remember { PenCardText(this) }
                    val canUndo = module.pens.canUndo(s.undo)
                    val m = remember(s, canUndo) { PenMoment.of(s, text.card(s), text, canUndo) }
                    val t = treatments
                    val offered = if (t != null && t.canAdd()) PenMoment.fields(m.penKind, kinds) else emptyList()
                    // after *Undo* the fields stay only for what was already typed (never lost)
                    val f = if (m.stage == PenMoment.Stage.Dose || (s.undone && also.typed(offered))) offered else emptyList()
                    SideEffect { fields = f }
                    val glucose = t?.glucose?.collectAsState()
                    val nowS = System.currentTimeMillis() / 1000
                    val chip =
                        glucose?.value?.let { g ->
                            remember(g, nowS / 60) { PenGlucoseChip.of(g, nowS, t.unit.value, t.bands.value, resources) }
                        }
                    val reduced = LocalReducedMotion.current
                    val scope = rememberCoroutineScope()
                    val close = remember(reduced) { PenMomentClose(reduced) }
                    // the blur follows the close and the back swipe, frame by frame
                    LaunchedEffect(close) {
                        snapshotFlow { close.blur(blurPx) }.collect { window.setBackgroundBlurRadius(it) }
                    }
                    if (closing.value) {
                        LaunchedEffect(Unit) {
                            close.play()
                            finish()
                        }
                    }
                    // Back is the app's (predictive: the moment shrinks toward the swipe's edge, then dissolves); while
                    // reading it stays Android's (the read goes on in the module's scope)
                    PredictiveBackHandler(enabled = m.stage != PenMoment.Stage.Reading && !closing.value) { events ->
                        try {
                            events.collect { e -> close.backTo(e.progress, e.swipeEdge) }
                            leave(animated = true)
                        } catch (e: CancellationException) {
                            scope.launch { close.backCancelled() }
                            throw e
                        }
                    }
                    PenMomentScreen(
                        m = m,
                        text = text,
                        nowS = nowS,
                        onAction = ::act,
                        onDone = { leave(animated = true) },
                        modifier = with(close) { Modifier.screen() },
                        penName = s.serial?.let { Pens.displayName(it, s.ledger.pens) },
                        glucose = chip,
                        glass = glass.value,
                        progress = progress,
                        also = also,
                        fields = f,
                        tintLeft = close::tint,
                        contentModifier = with(close) { Modifier.content() },
                        closeAfter = { typing ->
                            PenMoment.closeAfter(m, typing, am.isTouchExplorationEnabled) {
                                am
                                    .getRecommendedTimeoutMillis(
                                        it.toInt(),
                                        AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
                                    ).toLong()
                            }
                        },
                    )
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

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        also.texts().forEach { (k, v) -> outState.putString(ALSO + k.name, v) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // another tap while the moment shows: what was typed for the last read is saved first
        if (showing.value && !left) saveTyped(module.pens.read.value)
        start(intent)
    }

    /** Back, Home, Recents, the screen going off: the moment leaves (Back previews the app behind, Android's own). */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && showing.value) leave(animated = false)
    }

    override fun onDestroy() {
        windowManager.removeCrossWindowBlurEnabledListener(blurListener)
        super.onDestroy()
    }

    /**
     * The moment leaves (once): what was typed is saved ([PenMoment.leave]), then the close plays ([animated]: *Done*,
     * the countdown) or the window just goes.
     */
    private fun leave(animated: Boolean) {
        if (left) return
        left = true
        saveTyped(module.pens.read.value)
        if (animated && !isFinishing) closing.value = true else finish()
    }

    /**
     * *Also took* saved (any exit with something typed: never lost), at the read's newest injection's time, through
     * Add treatment's own save (afterwards it is in the treatment list, where a swipe or its sheet deletes it).
     */
    private fun saveTyped(st: PenReadState?) {
        val t = treatments ?: return
        val kinds = fields
        if (PenMoment.leave(also.typed(kinds)) != PenMoment.Leave.Save) return
        val entries = also.valid(kinds)
        also.clear()
        if (entries.isEmpty()) return
        t.save(
            entries,
            st
                ?.entries
                ?.maxByOrNull { it.t }
                ?.t
                ?.let(Instant::ofEpochSecond),
        )
    }

    /**
     * Reads the tag in the module's scope, not this window's: closing the moment (Back, the screen locking) never
     * cancels a read or a write half way. The window only shows [Pens.read].
     */
    private fun start(i: Intent) {
        val tag = i.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        if (tag == null || !PenTag.isPen(tag)) {
            if (!showing.value) finish()
            return
        }
        val view = window.decorView
        val module = module
        module.scope.launch {
            module.ready()
            if (!module.availableNow()) {
                view.post { if (!showing.value) finish() }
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
                // not a pen: no moment, no vibration, no notification, nothing logged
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
                    // Settings › Insulin pens › *Notification after each read* (off by default)
                    runCatching { module.notices.read(st, module.notifyAfterRead(), module.pens.canUndo(st.undo)) }
                }
            }
        }
    }

    /**
     * A finished read: its haptic as the result settles on the moment. A moment closed while reading shows nothing more
     * (what the read logged is in the treatment list).
     */
    @Suppress("UNUSED_PARAMETER")
    private suspend fun result(
        st: PenReadState,
        moment: PenHaptics.Moment,
    ) {
        val view = window.decorView
        withContext(Dispatchers.Main) {
            if (!left && !isFinishing && !isDestroyed) PenHaptics.play(view, moment)
        }
    }

    companion object {
        /** Debug builds only: show the moment of a read the debug receiver applied (no tag). */
        const val PREVIEW = "app.mauri.sukrara.pen.extra.PREVIEW"
        private const val TAG = "SukraraPen"
        private const val ALSO = "also."

        /** The blur of the app behind (dp). */
        private const val BLUR_DP = 32
    }

    /** The moment's buttons, in the module's scope (closing it never cancels an answer half way). */
    private fun act(a: PenAction) {
        val view = window.decorView
        when (a) {
            is PenAction.Choose -> {
                // which typed entry it is: home's question card and its sheet list them
                PenNotices.home(this)?.let { runCatching { startActivity(it) } }
                leave(animated = false)
                return
            }

            is PenAction.OpenPen -> {
                runCatching { startActivity(PenNotices.penPage(this, a.serial)) }
                leave(animated = false)
                return
            }

            is PenAction.Review -> {
                runCatching { startActivity(PenNotices.penPage(this, a.serial, review = true)) }
                leave(animated = false)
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
