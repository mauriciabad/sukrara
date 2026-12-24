// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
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
import app.mauri.sukrara.core.data.nfc.ReaderMode
import app.mauri.sukrara.core.model.KindOrder
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.treatments.TreatmentsHost
import app.mauri.sukrara.feature.treatments.TreatmentsModule
import app.mauri.sukrara.pen.engine.UndoRecord
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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
 * the injection's time, after *Undo* only by *Save*. A tag that never answers the pen's selection (a bank card) shows nothing at all.
 *
 * With one of Sukrara's own pages open the page reads the pen itself, and this window only shows the result ([LAST]):
 * opening it for the reading would end the page's reader mode, and with it the pen's connection (#234).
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

    internal lateinit var also: PenAlsoTook
        private set

    /** The fields the moment offers now: every exit saves what they hold. */
    internal var fields: List<TreatmentKind> = emptyList()
        private set

    /** An exit ran: later exits do nothing (a read still running goes on in the module's scope). */
    private var left = false

    /** The moment closes, or has. */
    internal val leaving get() = left

    /** THE owner of this window's reader mode. */
    private val readerMode = ReaderMode.of(this)

    /** The countdown ended while a pen was being read without a word: what comes of it decides ([came]). */
    private var timeUp = false

    /**
     * The read whose *Undo* was tapped: it counts as undone from the touch on, though writing that takes a moment ([undone]). null
     * again once it was refused.
     */
    @Volatile
    private var undoing: UndoRecord? = null

    /** Waiting for a pen that was lost ([waitForPen]); null = not. */
    private var waiting: Job? = null

    private val blurListener = Consumer<Boolean> { glass.value = it }

    private val blurPx get() = (BLUR_DP * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the app behind stays in sight, blurred under this window's own surface (frame-synced, so the close can
        // unwind it; the theme is translucent, edge to edge) once there is something to show: a bank card, or a pen
        // that may come back, changes nothing on the screen. The blur lives on the decor view: create it first
        window.decorView
        window.setBackgroundDrawable(ColorDrawable(0))
        // the close is the app's own animation ([PenMomentClose]): no system one after it
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        windowManager.addCrossWindowBlurEnabledListener(blurListener)
        also =
            PenAlsoTook(
                PenAlsoTook.KINDS
                    .mapNotNull { k -> savedInstanceState?.getString(ALSO + k.name)?.let { k to it } }
                    .toMap(),
            )
        lifecycleScope.launch { treatments?.let { t -> runCatching { order.value = t.order() } } }
        // a debug preview (a made-up read the debug receiver applied) shows the moment it left
        val preview = savedInstanceState == null && intent.getBooleanExtra(PREVIEW, false)
        if (preview) {
            showing.value = true
            lookForPens()
        } else if (savedInstanceState != null) {
            recreated(savedInstanceState.getBoolean(SHOWING))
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
                    // after *Undo* the fields stay only for what was already typed, to *Save* it or let it go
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
                            gone()
                        }
                    } else {
                        LaunchedEffect(Unit) { close.reopen() }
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
                        onAction = { act(it, s) },
                        onDone = { leave(animated = true, bySave = true) },
                        onKeyboardAction = { if (!undone(s)) leave(animated = true) },
                        onTimeUp = ::timeUp,
                        modifier = with(close) { Modifier.screen() },
                        penName = s.serial?.let { Pens.displayName(it, s.ledger.pens) },
                        look = s.look,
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
        // the preview's haptic (the debug receiver has no view to play it on)
        if (preview) {
            val failed =
                module.pens.read.value
                    ?.stage == PenReadState.Stage.Failed
            window.decorView.post {
                PenHaptics.play(window.decorView, if (failed) PenHaptics.Moment.Failure else PenHaptics.Moment.Success)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SHOWING, showing.value)
        also.texts().forEach { (k, v) -> outState.putString(ALSO + k.name, v) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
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
     * The moment leaves (once): what was typed is saved ([PenMoment.leave]; [bySave]: by the button that says so), then the close
     * plays ([animated]: *Done*, the countdown) or the window just goes.
     */
    internal fun leave(
        animated: Boolean,
        bySave: Boolean = false,
    ) {
        if (left) return
        left = true
        saveTyped(module.pens.read.value, bySave = bySave)
        if (animated && !isFinishing) closing.value = true else gone()
    }

    /**
     * The window goes. A pen it still reads without a word may bring a dose that nobody would see ([PensModule.showLater]); one
     * whose *Reading your pen…* was on the screen was left on purpose.
     */
    private fun gone() {
        val visible =
            module.pens.read.value
                ?.stage == PenReadState.Stage.Reading
        if (!visible && !isFinishing) module.windowRead?.let(module::showLater)
        finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    /** The countdown ended: the moment closes, but never under a pen that is being read. */
    internal fun timeUp() {
        if (module.windowRead != null) timeUp = true else leave(animated = true)
    }

    /** A pen's result comes while the moment closes: it stays for it. */
    private fun stay() {
        timeUp = false
        if (!closing.value || isFinishing) return
        closing.value = false
        left = false
    }

    /**
     * *Also took* saved (any exit with something typed: never lost, but for a read that was undone: [PenMoment.leave]), at the read's newest
     * injection's time, through Add treatment's own save (afterwards it is in the treatment list, where a swipe or its sheet deletes it).
     * Saved or not, it goes with its read: a pen that comes now has nothing of it.
     */
    private fun saveTyped(
        st: PenReadState?,
        kinds: List<TreatmentKind> = fields,
        bySave: Boolean = false,
    ) {
        val t = treatments ?: return
        val saves = PenMoment.leave(also.typed(kinds), undone = undone(st), bySave = bySave) == PenMoment.Leave.Save
        val entries = if (saves) also.valid(kinds) else emptyList()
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

    /** The person has taken [st]'s doses back, or is just doing so. */
    private fun undone(st: PenReadState?) = st != null && (st.undone || (st.undo != null && st.undo == undoing))

    /** What [i] brings: a tag Android found, or the read Sukrara has just made itself ([LAST]). */
    private fun start(i: Intent) {
        if (i.getBooleanExtra(LAST, false)) {
            // an earlier window's read, left before it ended, isn't this one's
            module.windowRead = null
            showing.value = true
            lookForPens()
            return
        }
        val tag = i.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        if (tag == null || !PenTag.isPen(tag)) {
            if (!showing.value) finish()
            return
        }
        read(tag, PenWay.Android)
    }

    /**
     * Recreated (rotation, dark mode): it goes on with the read it had, else with the moment it showed ([shown]), and
     * never reads its tag again. One that showed nothing (a tap that lost its pen) has nothing to go on with: it leaves,
     * and never brings up the last read of before.
     */
    private fun recreated(shown: Boolean) {
        showing.value = shown
        val read = module.windowRead
        when {
            read != null -> lifecycleScope.launch { came(read) }
            shown -> lookForPens()
            else -> finish()
        }
    }

    /** Reads [tag] ([PensModule.readTag]) and shows what came of it; the window only shows [Pens.read]. */
    private fun read(
        tag: Tag,
        way: PenWay,
    ) {
        waiting?.cancel()
        waiting = null
        // another pen while the moment shows: once it is one, what was typed for the last read is saved first
        val before = module.pens.read.value
        val typedFor = fields
        val read =
            module.readingTag(tag, window.decorView, way) {
                if (showing.value && !left) saveTyped(before, typedFor)
                stay()
                showing.value = true
            }
        module.windowRead = read
        lifecycleScope.launch { came(read) }
    }

    /** What came of the window's [read]. */
    private suspend fun came(read: Deferred<TagRead>) {
        val r = read.await()
        if (module.windowRead === read) module.windowRead = null
        when (r) {
            is TagRead.Shown -> {
                stay()
                showing.value = true
                // the haptic as the result settles; a moment closed while reading shows nothing more (what the read
                // logged is in the treatment list)
                if (!left && !isFinishing) PenHaptics.play(window.decorView, r.feel)
            }

            // not a pen, or one that may be: no moment, no vibration, no notification
            TagRead.Lost -> {
                if (!showing.value) waitForPen()
            }

            TagRead.Nothing -> {
                if (!showing.value) finish()
            }
        }
        if (timeUp) leave(animated = true)
        // only now, never while the first tag is being read: the pen is looked for here, without Android's check
        if (!isFinishing) lookForPens()
    }

    /** Looks for a pen directly while this window is in front: the one just lost, or the other pen of a meal. */
    private fun lookForPens() {
        lifecycleScope.launch { if (module.dialogReadable()) readerMode.always(pens) }
    }

    private val pens =
        ReaderMode.Search(ReaderMode.PEN) { tag ->
            runOnUiThread {
                if (!left && !isFinishing && PenTag.isPen(tag)) read(tag, if (waiting != null) PenWay.SecondTry else PenWay.Moment)
            }
        }

    /**
     * The tag was gone before it said whether it is a pen: this window, still showing nothing, waits a moment for it to
     * come back ([lookForPens]). Not while reading is *Ask* (whoever doesn't read pens keeps the phone as it was); a touch
     * ends it ([dispatchTouchEvent]).
     */
    private fun waitForPen() {
        waiting =
            lifecycleScope.launch {
                if (module.dialogReadable()) {
                    delay(SECOND_TRY_MS)
                    module.said("pen tap, second try: no pen came back in ${SECOND_TRY_MS / 1000} s")
                }
                if (!showing.value) finish()
            }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // any touch starts the countdown again
        timeUp = false
        if (waiting != null && !showing.value) {
            finish()
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onResume() {
        super.onResume()
        readerMode.resumed()
    }

    override fun onPause() {
        readerMode.paused()
        if (showing.value) module.resultLeft()
        super.onPause()
    }

    companion object {
        /** Shows the last read ([Pens.read]): Sukrara made it itself, with one of its pages open. */
        const val LAST = "app.mauri.sukrara.pen.extra.LAST"

        /** Debug builds only: show the moment of a read the debug receiver applied (no tag), with its haptic. */
        const val PREVIEW = "app.mauri.sukrara.pen.extra.PREVIEW"
        private const val TAG = "SukraraPen"
        private const val ALSO = "also."
        private const val SHOWING = "showing"

        /** The blur of the app behind (dp). */
        private const val BLUR_DP = 32

        /** How long a tap that lost its pen waits for it. */
        private const val SECOND_TRY_MS = 3_000L

        /** Opens the moment of the read Sukrara has just made itself; false = it can't be shown now (pens just switched off). */
        fun showLast(context: Context): Boolean =
            runCatching {
                context.startActivity(
                    Intent(context, PenReadActivity::class.java).putExtra(LAST, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
    }

    /** The moment's buttons, in the module's scope (closing it never cancels an answer half way). */
    internal fun act(
        a: PenAction,
        st: PenReadState,
    ) {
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
        if (a == PenAction.Undo) undoing = st.undo
        module.scope.launch {
            val done =
                runCatching {
                    when (a) {
                        // the read on the screen, never one that came in meanwhile
                        PenAction.Undo -> (st.undo?.let { module.pens.undo(it) } ?: false).also { if (it) module.notices.cancelRead() }

                        PenAction.TurnOn -> module.pens.turnOn()

                        PenAction.No -> module.pens.decline().let { true }

                        is PenAction.Suggest -> module.pens.acceptSuggestion(a.question, a.keys)

                        is PenAction.AllPriming -> module.pens.allPriming(a.question, a.keys)

                        is PenAction.Same -> module.pens.answerMatch(a.question, a.entry, a.keys)

                        PenAction.AddTreatment, is PenAction.OpenPen, is PenAction.Review, is PenAction.Choose -> true
                    }
                }.onFailure { Log.e(TAG, "pen action failed", it) }
                    .getOrDefault(false)
            // the dose stays, and so does what was typed beside it
            if (a == PenAction.Undo && !done && undoing == st.undo) undoing = null
            // a refused button (too late, the question changed) is felt, never silent
            view.post { PenHaptics.play(view, if (done) PenHaptics.Moment.Undo else PenHaptics.Moment.Failure) }
            runCatching { module.syncNotices() }
        }
    }
}
