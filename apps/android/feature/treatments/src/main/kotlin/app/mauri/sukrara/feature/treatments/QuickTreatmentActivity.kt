// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.Manifest
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import app.mauri.sukrara.core.data.nfc.ReaderMode
import app.mauri.sukrara.core.model.AmountText
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.PenFill
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.core.model.pump.SetWord
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.haptics.Haptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.pen.penSpoken
import app.mauri.sukrara.designsystem.sheet.SukraraSheet
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/**
 * The quick actions dialog over whatever is on screen (#315: what a person does without opening Sukrara): Add
 * treatment and, for a pump user, the set change on the other side of a switch ([QuickActions]). A tap on the glucose
 * notification, a low-side alert's *Log carbs*, a home-screen widget or the Quick Settings tile opens this instead of the app. Translucent, no task of its own in Recents; when this
 * phone can't add entries (no role yet, a follower without "Can add entries") it opens the app instead.
 *
 * Over the lock screen an entry needs no unlock, but the dialog closes by itself, unsaved, after *Time to save*
 * ([LockCountdown]) so a stray touch in a pocket can't log anything; the screen turning off closes it at once.
 * *Unlock* pauses the countdown for the unlock prompt (success: an ordinary dialog, every input kept). What the
 * countdown closes on is kept as a draft ([TreatmentDraft]) and offered on the next unlock and the next time this opens.
 *
 * After Save the dialog goes and a snackbar at the bottom says what was saved, with *Undo* ([SavedSnackbar]); the
 * window then covers only the snackbar and lets touches elsewhere through, so the app behind stays usable.
 *
 * With [NavTargets.EXTRA_TREATMENT_ID] (a row of home's list) it edits that stored entry instead: its kind's amount,
 * its time and its note, Save changes it (a newer version, synced) and *Undo* brings the old one back.
 *
 * On the wearer's phone with pens (reading On, unlocked) the dialog holds the NFC reader: a pen held to the phone is
 * read and logged at once like a tap anywhere ([DialogPen]); its newest injection fills Rapid / Long-acting (counting
 * up) and *When*, under the fields *Logged from your pen* with *Undo*. *Save* never logs that dose again; a field
 * changed afterwards is a typed dose again (and asks *Already logged by your pen?*).
 *
 * The microphone ([VoiceInput]) fills in the form from what the person says, also over the lock screen, where Android's
 * question about it needs the unlock first.
 *
 * The two sides keep their own form and time. It opens on *Treatment*, or on *Set* when a new reservoir waits for an
 * answer ([TreatmentsModule.side]); *Save* saves the side shown and goes to the other one while that still holds
 * something. A set change logged under 6 h ago shows on *Set* to correct or delete, never as a second one.
 */
class QuickTreatmentActivity : ComponentActivity() {
    private val module by lazy { treatmentsModule }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private var countdown by mutableStateOf<LockCountdown?>(null)
    private var now by mutableLongStateOf(0L)
    private var warnings by mutableIntStateOf(0)

    /** The one *Closes in 10 seconds* was due (TalkBack hears it once, politely). */
    private var announced by mutableStateOf(false)
    private var unlocking = false
    internal var form = TreatmentFormState()
        private set

    /** The *Set* side's form: a new set change, or [change] being corrected. */
    internal var setForm by mutableStateOf(TreatmentFormState.set())
        private set

    /** The change logged under 6 h ago that the *Set* side corrects, and the new reservoir a new change starts at. */
    private var change by mutableStateOf<Treatment?>(null)
    private var reservoir by mutableStateOf<Instant?>(null)

    /** The side shown, and whether it is known (a pump user's dialog waits a moment for it, so it never flips). */
    internal var side by mutableStateOf(QuickSide.Treatment)
        private set
    private var ready by mutableStateOf(false)

    /** Her sets when *Add infusion set* was opened from here ([setAdded]); null = it wasn't. */
    private var setsBefore by mutableStateOf<List<String>?>(null)

    /** The last set change, edit or delete the phone couldn't store, in words ([SetRowContext.problem]). */
    private var problem by mutableStateOf<String?>(null)

    /** What this dialog saved already while its other side was still open: said, with *Undo*, when it closes. */
    private val stored = mutableStateListOf<Confirmation>()

    private val place = DialogPlace()

    /** The microphone of the form (#200), once the dialog adds a treatment. */
    internal var voice by mutableStateOf<VoiceInput?>(null)
        private set

    /** The person closed the dialog, or saved. */
    private var left = false

    /** Android's question about the microphone is up: its answer is read when the dialog is back in front. */
    private var askedMicrophone = false

    private val voiceHost =
        object : VoiceHost {
            override fun allowed() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

            override fun askForMicrophone() =
                unlocked {
                    askedMicrophone = true
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 0)
                }

            override fun openSettings(app: String?) =
                unlocked {
                    // that page ends this dialog (`noHistory`): what is in it waits as a kept draft
                    val at = module.clock.now()
                    TreatmentDraft.of(form, at, module.clock.zone)?.takeIf { form.canSave(at, module.clock.zone) }?.let {
                        module.keepDraft(it, EntryWords.of(resources, form.entries.orEmpty(), mine()))
                    }
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app ?: packageName, null)))
                }

            override fun unlocked(then: () -> Unit) = if (countdown == null) then() else unlock(then)

            override fun keep(choice: VoiceChoice) = module.keepVoice(choice)

            /**
             * Over the lock screen the countdown stands still while it listens (a sentence takes most of *Time to save*).
             * With something filled in it starts anew, to look at it; else it goes on where it was: nothing gives a pocket time. Its
             * options are a page to read, so it stands still there too (the screen going off closes the dialog all the same).
             */
            override fun listening(
                on: Boolean,
                filled: Boolean,
                read: Boolean,
            ) {
                val cd = countdown ?: return
                val at = SystemClock.elapsedRealtime()
                when {
                    on -> {
                        cd.pause(at)
                    }

                    unlocking || duplicate != null -> {
                        Unit
                    }

                    filled -> {
                        cd.restart(at)
                        announced = false
                    }

                    else -> {
                        cd.resume(at, floor = if (read) LockCountdown.RESUME_FLOOR_MS else 0)
                    }
                }
            }
        }

    /** [listen]: opened by the icon's *Add by voice* just now; turned or drawn again it isn't a tap any more. */
    private fun startVoice(listen: Boolean) {
        val locales = resources.configuration.locales
        val phone = ears(this)
        val v =
            VoiceInput(
                phone,
                lifecycleScope,
                { form },
                voiceHost,
                module.clock::now,
                module.clock.zone,
                List(locales.size()) { locales[it] },
                locales[0],
                module::usual,
            )
        voice = v
        // an alert's process is this one: whatever fails here must never take it down. The phone's sound comes first and on another
        // thread: this one draws the new reading just then, and Android decides about the alert's sound 0.2 s after its post
        lifecycleScope.launch(Dispatchers.Default) {
            module.hints.ringAhead.collect { ahead -> if (ahead) runCatching { phone.takeSound() } }
        }
        lifecycleScope.launch {
            module.hints.ringAhead.collectLatest { ahead ->
                // longer than the alert's own word for it: Android may be late with the sound, and Sukrara then plays it itself
                if (!ahead && v.waits) delay(LATE_SOUND_MS)
                runCatching { v.alertAhead(ahead) }
            }
        }
        lifecycleScope.launch {
            v.chosen(module.voice.first())
            // never for somebody who has left meanwhile
            if (listen) lifecycle.withResumed { v.tap() }
        }
    }

    /** The countdown left before a configuration change: a recreated activity never gets more time. */
    private var carriedMs: Long? = null
    private var saved = false

    /** The stored entry this dialog edits (home's list), once read; null = adding (or still reading it). */
    private var editing by mutableStateOf<Treatment?>(null)
    private val editId by lazy { intent.getStringExtra(NavTargets.EXTRA_TREATMENT_ID) }

    /** Adding: the field focused, THE kinds' order's first ([TreatmentsModule.order]); null until known. */
    private var focus by mutableStateOf<TreatmentKind?>(null)

    /** The form holds the kept draft (when it was kept), with *Discard*; null = an ordinary form. */
    private var draftAt by mutableStateOf<Instant?>(null)

    /** Look for a kept draft once the form exists (a fresh dialog only). */
    private var offerDraft = false

    /** After Save: the dialog leaves, then [confirmation] shows the snackbar. */
    private var leaving by mutableStateOf(false)
    private var confirmation by mutableStateOf<Confirmation?>(null)

    /** What the snackbar will say once the dialog has left. */
    private var pending: Confirmation? = null

    private val screen =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                when (intent.action) {
                    // put away: discard, no toast (a late broadcast after the screen came back on is ignored)
                    Intent.ACTION_SCREEN_OFF -> if ((countdown != null || leaving) && !interactive()) finish()

                    // unlocked on the lock screen itself (fingerprint) while the dialog was up
                    Intent.ACTION_USER_PRESENT -> endLock()
                }
            }
        }

    /** The sets to pick from: a custom one's name, for the words about it. */
    private fun mine() =
        module.sets.choice.value
            ?.sets
            .orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // an alert's *Log carbs*: an answer to that alert on this phone (once: not again after a rotation)
        if (savedInstanceState == null) QuickTreatmentIntents.alertKind(intent)?.let(module.hints::answered)
        if (!module.canAdd()) {
            openApp()
            return
        }
        registerReceiver(
            screen,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            // the unlock is System UI's to tell, which reaches only an exported receiver; no other app can send either
            RECEIVER_EXPORTED,
        )
        // adding: the field THE kinds' order puts first (the alert this answers counts as ringing), once known (a moment)
        val answering = QuickTreatmentIntents.alertKind(intent)
        if (editId == null) lifecycleScope.launch { focus = module.order(answering).first() }
        if (editId == null && savedInstanceState == null) {
            // a pump user's side too, for a moment at most: the dialog never waits longer for it
            lifecycleScope.launch {
                try {
                    withTimeoutOrNull(SIDE_MS) {
                        side = module.side(answering, QuickTreatmentIntents.forTreatment(intent))
                        readSet()
                    }
                } finally {
                    ready = true
                }
            }
        } else {
            ready = true
        }
        // *Add treatment* after a pen read: at that injection's time (within the current minute it is simply now)
        val startAt = QuickTreatmentIntents.at(intent)?.takeIf { Duration.between(it, module.clock.now()) >= Duration.ofMinutes(1) }
        carriedMs = savedInstanceState?.getLong(KEY_LEFT, -1L)?.takeIf { it >= 0 }
        // a question open before a rotation is asked again (Save was already pressed for it)
        duplicate = PenDuplicate.restore(savedInstanceState)
        saved = duplicate != null
        // a field filled by a pen read stays the pen's after a rotation (its Undo stays with the read card)
        penLine = PenFills.restore(savedInstanceState)
        draftAt = savedInstanceState?.getLong(KEY_DRAFT, -1L)?.takeIf { it >= 0 }?.let(Instant::ofEpochMilli)
        savedInstanceState?.let(::restoreSet)
        setContent {
            val edited = editing
            // editing: nothing until the entry is read (a moment), then its own form
            if (editId != null && edited == null) return@setContent
            form = if (edited != null) rememberEditFormState(edited, module.clock.zone) else rememberTreatmentFormState(momentOf(startAt))
            // a pump known: the *Set* side, with her sets
            val set by module.sets.now.collectAsState()
            form.sets = set?.choice
            setForm.sets = set?.choice
            if (editId == null && set != null && !ready) return@setContent
            // the pump became known with the dialog open (the app just started)
            LaunchedEffect(set != null) { if (set != null && editId == null) readSet() }
            SukraraTheme {
                val c = confirmation
                if (c != null) {
                    ConfirmationLayer(c)
                } else {
                    FormLayer()
                }
            }
        }
        editId?.let { id ->
            lifecycleScope.launch {
                val t = module.editable(id)
                if (t == null) {
                    // deleted meanwhile, or no longer this phone's to change
                    Toast.makeText(this@QuickTreatmentActivity, R.string.treatment_edit_gone, Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    editing = t
                }
            }
        }
        if (editId == null) startVoice(savedInstanceState == null && QuickTreatmentIntents.listens(intent))
        // the kept draft fills a fresh form (a recreated one keeps what is typed); never an edit's
        offerDraft = savedInstanceState == null && editId == null
    }

    @Composable
    private fun FormLayer() {
        val cd = countdown
        val quiet by module.hints.quiet.collectAsState(QuietRules.NONE)
        val reduced = LocalReducedMotion.current
        LaunchedEffect(cd) { if (cd != null) runCountdown(cd) }
        PenFillEffects()
        LaunchedEffect(Unit) {
            if (!offerDraft) return@LaunchedEffect
            offerDraft = false
            val draft = module.draft() ?: return@LaunchedEffect
            if (form.hasInput || leaving) return@LaunchedEffect
            form.fill(draft.form(module.clock.zone))
            voice?.refilled()
            draftAt = draft.keptAt
        }
        // after Save: the scrim fades and the card leaves, then the window shrinks to the snackbar
        val scrim by animateFloatAsState(if (leaving) 0f else SCRIM_ALPHA, tween(if (reduced) 0 else LEAVE_MS), label = "scrim")
        LaunchedEffect(leaving) {
            if (!leaving) return@LaunchedEffect
            delay(if (reduced) 0L else LEAVE_MS.toLong())
            pending?.let(::confirm)
        }
        val set by module.sets.now.collectAsState()
        LaunchedEffect(set?.choice?.types, setsBefore) { set?.choice?.types?.let(::setAdded) }
        val quick = quickActions(set)
        val row = setRow(set, quick)
        // a side saved already: back closes like *Cancel* and says it, with *Undo*
        BackHandler(enabled = stored.isNotEmpty() && !leaving) { close() }
        // opened from the app (home's Add treatment, a list's row): the app's bottom sheet (#207 round 2)
        if (cd == null && (editId != null || QuickTreatmentIntents.fromApp(intent))) {
            SheetForm(quiet, quick, row)
            return
        }
        // M3 dialog scrim; a tap on it dismisses, like outside a dialog
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = scrim))
                // a tap outside dismisses (TalkBack users have Cancel and back; no unlabeled node)
                .pointerInput(Unit) { detectTapGestures { close() } }
                .safeDrawingPadding()
                .imePadding()
                .padding(16.dp),
            contentAlignment = dialogPlace(),
        ) {
            AnimatedVisibility(
                !leaving,
                enter = fadeIn(snap()),
                exit = fadeOut(tween(if (reduced) 0 else LEAVE_MS)) + scaleOut(tween(if (reduced) 0 else LEAVE_MS), targetScale = 0.92f),
            ) {
                TreatmentDialogContent(
                    form = form,
                    focus = focus,
                    zone = module.clock.zone,
                    now = module.clock::now,
                    onSave = ::save,
                    onCancel = ::close,
                    // over the lock screen Unlock takes Open Sukrara's place; opened from the app (an edit too), the
                    // app is already behind it
                    onOpenApp = if (cd == null && editId == null && !QuickTreatmentIntents.fromApp(intent)) ::openApp else null,
                    lock = cd?.let { lockInfo(it) },
                    quiet = quiet,
                    draft = draftAt?.let { DraftLine(it, ::discardDraft) },
                    penLine =
                        penLine?.let { line ->
                            { PenFillLine(line, onUndo = ::undoPen) }
                        },
                    onDelete = if (quick?.side == QuickSide.Set && change != null) ::deleteChange else null,
                    quick = quick,
                    setRow = row,
                    onUnfold = ::hold,
                    voice = voice,
                    // the card swallows taps so they don't reach the scrim
                    modifier = Modifier.pointerInput(Unit) { detectTapGestures { } },
                )
            }
            LoggedAlreadyQuestion()
        }
    }

    /** A pump user's two sides ([set] = her set now), null for a pen user and while editing one entry. */
    private fun quickActions(set: SetNow?): QuickActions? {
        if (set == null || editId != null) return null
        val now = module.clock.now()
        return QuickActions(side, ::show, setForm, set.word(now), set.part(now))
    }

    private fun setRow(
        set: SetNow?,
        quick: QuickActions?,
    ): SetRowContext {
        val start = set?.params?.dayStartMin ?: return SetRowContext(problem = problem)
        val word = quick?.word ?: set.word(module.clock.now())
        // the list is this phone's own person's: there is none to add to while it follows someone
        val add =
            ::addSet.takeIf {
                module.glucose.value.spec
                    ?.owner != false
            }
        return SetRowContext(start, reservoir, pod = word != SetWord.Set, problem = problem, onAddSet = add)
    }

    /** Where the floating dialog stands in the room the keyboard leaves ([DialogPlace]). */
    @Composable
    private fun dialogPlace(): Alignment {
        val density = LocalDensity.current
        val ime = WindowInsets.ime
        val bars = WindowInsets.systemBars
        return remember(density, ime, bars) {
            Alignment { size, space, _ ->
                val below = maxOf(ime.getBottom(density), bars.getBottom(density))
                IntOffset((space.width - size.width) / 2, place.y(space.height, size.height, below))
            }
        }
    }

    /** What opens next needs no keyboard: the dialog's top edge stays while it leaves. */
    private fun hold() {
        val insets = ViewCompat.getRootWindowInsets(window.decorView)
        place.hold(insets?.getInsets(WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.systemBars())?.bottom ?: 0)
    }

    /** The switch: the side it shows; each keeps its own fields and time. */
    private fun show(to: QuickSide) {
        if (to == QuickSide.Set) {
            hold()
            lifecycleScope.launch { readSet() }
        } else {
            voice?.shown()
        }
        side = to
    }

    /** What the *Set* side starts from, while nothing was changed there. */
    private suspend fun readSet() {
        val s = module.setSide() ?: return
        if (setForm.touched) return
        change = s.change
        reservoir = s.reservoir.takeIf { s.change == null }
        setForm =
            (
                s.change?.let { TreatmentFormState.editing(it, resources.configuration.locales[0], module.clock.zone) }
                    ?: TreatmentFormState.set(momentOf(reservoir))
            ).also {
                it.sets =
                    module.sets.now.value
                        ?.choice
            }
    }

    /** A form's time to start with: [t]'s, or *Now*. */
    private fun momentOf(t: Instant?): Moment = t?.let { Moment.of(it, module.clock.zone) } ?: Moment.Now

    private fun restoreSet(state: Bundle) {
        side = QuickSide.entries.firstOrNull { it.id == state.getString(KEY_SIDE) } ?: QuickSide.Treatment
        reservoir = state.getLong(KEY_RESERVOIR, -1L).takeIf { it >= 0 }?.let(Instant::ofEpochMilli)
        state.getSerializable(KEY_SET, ArrayList::class.java)?.let { setForm = TreatmentFormState.restored(it) }
        setsBefore = state.getStringArrayList(KEY_SETS_BEFORE)
        state.getString(KEY_CHANGE)?.let { id -> lifecycleScope.launch { change = module.editable(id) } }
    }

    /**
     * The form as the app's bottom sheet: swipe down, back or a tap above it cancel; after *Save* / *Delete* it slides
     * away and the snackbar follows.
     */
    @Composable
    private fun SheetForm(
        quiet: QuietRules,
        quick: QuickActions?,
        row: SetRowContext,
    ) {
        SukraraSheet(onDismiss = { if (!leaving) close() }, leaving = leaving) {
            TreatmentDialogContent(
                form = form,
                focus = focus,
                zone = module.clock.zone,
                now = module.clock::now,
                onSave = ::save,
                onCancel = ::close,
                quiet = quiet,
                draft = draftAt?.let { DraftLine(it, ::discardDraft) },
                penLine =
                    penLine?.let { line ->
                        { PenFillLine(line, onUndo = ::undoPen) }
                    },
                sheet = true,
                onDelete =
                    when {
                        editing != null -> ::deleteEntry
                        quick?.side == QuickSide.Set && change != null -> ::deleteChange
                        else -> null
                    },
                awaitEntrance = this::awaitEntrance,
                quick = quick,
                setRow = row,
                voice = voice,
            )
        }
        LoggedAlreadyQuestion()
    }

    /**
     * The snackbar after Save. It goes by itself after [SNACK_MS] (raised to Android's *Time to take action*, longer
     * with TalkBack), [UNDONE_MS] after an Undo; back closes it at once.
     */
    @Composable
    private fun ConfirmationLayer(c: Confirmation) {
        LaunchedEffect(c) {
            val ms =
                if (c.undo == null) {
                    UNDONE_MS
                } else if (c.long) {
                    LONG_SNACK_MS
                } else {
                    SNACK_MS
                }
            val a11y = getSystemService(AccessibilityManager::class.java)
            val flags = AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS
            // raised for TalkBack and *Time to take action*, never shorter than its own time
            delay(maxOf(ms, a11y.getRecommendedTimeoutMillis(ms, flags)).toLong())
            finish()
        }
        val reduced = LocalReducedMotion.current
        val shown = remember { MutableTransitionState(reduced) }.apply { targetState = true }
        Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(
                shown,
                enter = slideInVertically(tween(if (reduced) 0 else SNACK_IN_MS)) { it } + fadeIn(tween(if (reduced) 0 else LEAVE_MS)),
            ) { SavedSnackbar(c, onUndo = ::undo, modifier = Modifier.widthIn(max = 560.dp)) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (unlocking || isFinishing) return
        if (keyguard.isKeyguardLocked && countdown == null) {
            startLock()
        } else if (!keyguard.isKeyguardLocked) {
            endLock()
        }
        startPenReader()
        if (askedMicrophone) {
            askedMicrophone = false
            voice?.answered(voiceHost.allowed())
        }
    }

    override fun onPause() {
        stopPenReader()
        // nothing listens behind another screen, nor begins to
        if (voice?.listening == true) voice?.cancel()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        countdown?.let { outState.putLong(KEY_LEFT, it.remaining(SystemClock.elapsedRealtime())) }
        duplicate?.save(outState)
        (penLine as? PenLine.Filled)?.let { PenFills.save(it, outState) }
        draftAt?.let { outState.putLong(KEY_DRAFT, it.toEpochMilli()) }
        outState.putString(KEY_SIDE, side.id)
        outState.putSerializable(KEY_SET, setForm.saved())
        reservoir?.let { outState.putLong(KEY_RESERVOIR, it.toEpochMilli()) }
        change?.let { outState.putString(KEY_CHANGE, it.id) }
        setsBefore?.let { outState.putStringArrayList(KEY_SETS_BEFORE, ArrayList(it)) }
    }

    override fun onStop() {
        super.onStop()
        // the screen went off in lock mode (doesn't wait for the broadcast); after Save there's nothing left to do
        if ((countdown != null || leaving) && !interactive()) finish()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screen) }
        // the countdown, the alarm's page or another app took the dialog away, not the person
        if (isFinishing && !left && voice?.unsaid == true) module.unsaid()
        voice?.close()
        super.onDestroy()
    }

    /**
     * A typed insulin dose a pen already logged: the entries and time waiting for *Log anyway*. While it is asked the
     * lock-screen countdown stands still (the dialog must not close under the question); *Cancel* resumes it.
     */
    private var duplicate by mutableStateOf<PenDuplicate?>(null)

    /** Whether the lock-screen countdown stands still for *Already logged by your pen?* (tests). */
    internal val countdownPaused: Boolean get() = countdown?.paused == true

    private fun save(
        typed: List<NewEntry>,
        at: java.time.Instant?,
    ) {
        if (saved) return
        editing?.let { t ->
            saved = true
            storeEdit(t, typed.single(), at)
            return
        }
        if (typed.singleOrNull()?.kind == TreatmentKind.SiteChange) {
            saved = true
            storeSet(typed.single(), at)
            return
        }
        // a treatment, whatever the switch said before the pump went
        side = QuickSide.Treatment
        // the dose a pen read filled in is in the log already: Save never logs it again
        val entries = PenFills.withoutFilled(typed, penLine, form)
        if (entries.isEmpty()) {
            done(null)
            return
        }
        saved = true
        lifecycleScope.launch {
            // near a pen's entry or a pump bolus: the same insulin never twice without asking
            val near = module.loggedAlready(entries, at)
            if (near.isNotEmpty()) {
                duplicate = PenDuplicate(entries, near, at)
                countdown?.pause(SystemClock.elapsedRealtime())
            } else {
                store(entries, at)
            }
        }
    }

    /** *Already logged by your pen?* over the dialog. Asked again it is a new one, so that it is seen (and TalkBack reads it). */
    @Composable
    private fun LoggedAlreadyQuestion() {
        val d = duplicate ?: return
        key(d) { PenDuplicateDialog(d.near, onCancel = ::cancelDuplicate, onLog = { logAnyway(d) }, again = d.again) }
    }

    /** *Log anyway* is looking once more: another tap waits. */
    private var looking = false

    /**
     * *Log anyway* on [d]: saves everything typed, once, unless a dose that [d] didn't name is in the log by now (from another
     * phone, a bolus). Then a new question names that one too (#389).
     */
    private fun logAnyway(d: PenDuplicate) {
        if (duplicate !== d || looking) return
        looking = true
        lifecycleScope.launch {
            val near = module.loggedAlready(d.entries, d.at)
            // closed meanwhile (*Cancel*, or the pen was read): nothing to save
            if (duplicate === d) {
                if (d.names(near)) {
                    store(d.entries, d.at)
                } else {
                    duplicate = d.copy(near = near, again = true)
                    // the second tap of a quick pair doesn't answer what nobody has read yet
                    delay(READ_MS)
                }
            }
            looking = false
        }
    }

    /** *Cancel* on *Already logged by your pen?*: back to the form, nothing saved. */
    private fun cancelDuplicate() {
        duplicate = null
        countdown?.resume(SystemClock.elapsedRealtime())
        saved = false
    }

    private fun store(
        entries: List<NewEntry>,
        at: java.time.Instant?,
    ) {
        duplicate = null
        val outbox =
            module.sync.writer.value
                ?.throughOutbox == true
        val saved = module.save(entries, at, fromDraft = draftAt != null)
        if (saved == null) {
            finish()
            return
        }
        val text =
            getString(
                if (outbox) R.string.treatment_sent_snack else R.string.treatment_saved_snack,
                EntryWords.of(resources, entries, mine()),
            )
        // rapid insulin typed by hand while a pen is read: once a day, three times, the quicker way
        val hint = tapHint && entries.any { it.kind == TreatmentKind.RapidInsulin }
        if (hint) module.pen()?.tapHintShown()
        done(Confirmation(if (hint) getString(R.string.treatment_saved_tap_hint, text) else text, saved))
    }

    /**
     * Save on *Set*: a new set change, or [change] corrected. Waits for the write: the dialog goes on only once it is
     * stored, else it stays with what she chose and says so.
     */
    private fun storeSet(
        entry: NewEntry,
        at: Instant?,
    ) {
        val now = module.clock.now()
        write(entry.kind, R.string.quick_not_saved, { module.saveSetChange(change, entry, at) }) { kept ->
            val text =
                if (module.sync.writer.value
                        ?.throughOutbox == true
                ) {
                    getString(R.string.treatment_sent_snack, EntryWords.one(resources, entry, mine()))
                } else {
                    setChanged(resources, entry.site, at ?: now, now, module.clock.zone, mine())
                }
            done(Confirmation(text, kept))
        }
    }

    /** *Delete* on *Set*: the change just logged goes, the badge counts from the one before again. */
    private fun deleteChange() {
        val t = change ?: return
        if (saved) return
        saved = true
        write(t.kind, R.string.quick_not_deleted, { module.delete(t) }) { done(Confirmation(deletedText(t), it, long = true)) }
    }

    /**
     * The [write] of a [kind], then [after] once it is stored; refused, the dialog stays as it is and says [words] ("Set
     * change not saved. Try again.").
     */
    private fun write(
        kind: TreatmentKind,
        words: Int,
        write: suspend () -> Saved?,
        after: (Saved) -> Unit,
    ) {
        problem = null
        lifecycleScope.launch {
            val kept = write()
            if (kept != null) {
                after(kept)
            } else {
                saved = false
                window.decorView.performHapticFeedback(HapticFeedbackConstants.REJECT)
                val what =
                    if (kind == TreatmentKind.SiteChange) {
                        setChangeTitle(
                            module.sets.now.value
                                ?.word(module.clock.now()) ?: SetWord.Set,
                        )
                    } else {
                        R.string.quick_treatment
                    }
                problem = getString(words, getString(what))
            }
        }
    }

    private fun deletedText(t: Treatment): String =
        getString(R.string.treatment_deleted_snack, EntryWords.one(resources, NewEntry(t.kind, t.amount, t.note, t.site), mine()))

    /**
     * The side shown is done ([c] = what it stored): its fields empty and the other side shows if it still holds
     * something she typed or picked; else the dialog leaves.
     */
    private fun done(c: Confirmation?) {
        c?.let(stored::add)
        val typed = form.hasInput && form.entries?.let { PenFills.withoutFilled(it, penLine, form).isNotEmpty() } != false
        val other =
            when (side) {
                QuickSide.Set -> QuickSide.Treatment.takeIf { typed }
                QuickSide.Treatment -> QuickSide.Set.takeIf { setForm.touched }
            }
        if (other == null) {
            close()
            return
        }
        if (side == QuickSide.Set) {
            change = null
            reservoir = null
            setForm = TreatmentFormState.set()
        } else {
            form.fill(TreatmentFormState())
            draftAt = null
            penLine = penLine?.let { PenLine.Ready }
        }
        saved = false
        show(other)
    }

    /**
     * *Cancel*, back, a tap outside, or the last side done: the dialog goes, at once with nothing saved, else with the
     * snackbar for everything it saved. What is still shown isn't saved.
     */
    private fun close() {
        left = true
        if (leaving) return
        if (stored.isEmpty()) {
            finish()
            return
        }
        val all = stored.toList()
        // each on its own: one that can't be taken back leaves the others taken back
        val undo = Saved { all.asReversed().map { it.undo?.undo() != false }.all { it } }
        leave(Confirmation(all.joinToString("\n") { it.text }, undo, long = all.any { it.long }))
    }

    /** The + after the sets: *Add infusion set* opens over the dialog (after the unlock prompt when locked). */
    private fun addSet() {
        val open = {
            setsBefore = mine().map { it.id }
            startActivity(QuickTreatmentIntents.addSet(this))
        }
        if (countdown == null) open() else unlock(open)
    }

    /** Back from *Add infusion set*: the set that is new in [types] is the one that went in (one taken out no longer is). */
    private fun setAdded(types: List<String>) {
        val before = setsBefore ?: return
        val f = if (editing != null) form else setForm
        val new = types.lastOrNull { it !in before }
        if (new != null) {
            f.siteType = new
        } else if (f.siteType !in types) {
            f.siteType = f.storedSet?.type
        }
    }

    /** Save on an edit: [t] becomes [entry] at [at]; the snackbar's *Undo* brings [t] back. */
    private fun storeEdit(
        t: Treatment,
        entry: NewEntry,
        at: Instant?,
    ) {
        val text = getString(R.string.treatment_changed_snack, EntryWords.one(resources, entry, mine()))
        write(t.kind, R.string.quick_not_saved, { module.edit(t, entry, at) }) { leave(Confirmation(text, it)) }
    }

    /** *Delete* in the edit sheet: the entry goes, the snackbar names it with *Undo*. */
    private fun deleteEntry() {
        val t = editing ?: return
        if (saved) return
        saved = true
        write(t.kind, R.string.quick_not_deleted, { module.delete(t) }) { leave(Confirmation(deletedText(t), it, long = true)) }
    }

    /** The dialog leaves (the countdown ends with it, the pen reader and the keyboard go), then [c] shows. */
    private fun leave(c: Confirmation) {
        left = true
        endLock()
        stopPenReader()
        voice?.cancel()
        pending = c
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
        leaving = true
    }

    /**
     * The snackbar shows: the window shrinks to it at the bottom and lets every touch outside it through
     * (`FLAG_NOT_TOUCH_MODAL`), so whatever is behind can be used at once.
     */
    private fun confirm(c: Confirmation) {
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM)
        confirmation = c
    }

    /**
     * *Undo*: what this Save stored is taken back (a newer deleted version of each); the snackbar says so and goes. What the
     * phone couldn't take back is still there, and so is *Undo*.
     */
    private fun undo() {
        val c = confirmation ?: return
        val back = c.undo ?: return
        lifecycleScope.launch {
            confirmation =
                if (back.undo()) {
                    Confirmation(getString(R.string.treatment_undone), null)
                } else {
                    window.decorView.performHapticFeedback(HapticFeedbackConstants.REJECT)
                    Confirmation(getString(R.string.treatment_not_undone), back, long = true)
                }
        }
    }

    /** *Discard* on the kept draft: the form empties and the draft (and its notification) is dropped. */
    private fun discardDraft() {
        form.fill(TreatmentFormState())
        draftAt = null
        module.dropDraft()
    }

    /** What the dialog shows of the pen (null = pens can't be read into it now). */
    private var penLine by mutableStateOf<PenLine?>(null)

    private var penReader: DialogPen? = null
    private var tapHint = false

    /** Holds the NFC reader while the dialog is open, unlocked, and pens can be read (Android reads tags unlocked only). */
    private fun startPenReader() {
        if (editId != null || leaving) return
        val pen = module.pen() ?: return
        lifecycleScope.launch {
            val ok = runCatching { pen.readable() }.getOrDefault(false)
            tapHint = ok && runCatching { pen.tapHintDue() }.getOrDefault(false)
            val nfc = NfcAdapter.getDefaultAdapter(this@QuickTreatmentActivity)
            if (!ok || nfc == null || keyguard.isKeyguardLocked || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
            if (penLine == null) penLine = PenLine.Ready
            penReader = pen
            runCatching {
                nfc.enableReaderMode(this@QuickTreatmentActivity, { tag -> onTag(pen, tag) }, ReaderMode.PEN, null)
            }
        }
    }

    private fun stopPenReader() {
        if (penReader == null) return
        penReader = null
        runCatching { NfcAdapter.getDefaultAdapter(this)?.disableReaderMode(this) }
    }

    /** A tag while the reader is held (a binder thread): a pen is read and logged, anything else is left alone. */
    private fun onTag(
        pen: DialogPen,
        tag: Tag,
    ) {
        if (!pen.mightBePen(tag)) return
        val view = window.decorView
        lifecycleScope.launch {
            val fill = runCatching { pen.read(tag, view) { penLine = PenLine.Reading } }.getOrNull()
            if (fill == null) {
                if (penLine == PenLine.Reading) penLine = PenLine.Ready
            } else {
                penRead(fill)
            }
        }
    }

    /** What a pen read brought into the dialog (also the tests' way in: Robolectric and the emulator have no NFC). */
    internal fun penRead(fill: PenFill) {
        when (fill) {
            is PenFill.Logged -> filled(fill)
            is PenFill.Said -> penLine = PenLine.Said(fill.text, fill.error)
        }
    }

    /**
     * A logged dose goes into its field at once (a field shows what it holds; the line under the fields says it came
     * from the pen) and *When* moves to its time.
     */
    private fun filled(f: PenFill.Logged) {
        // an open question is answered: the dose is in its field now, and *Save* leaves it out
        if (duplicate != null) cancelDuplicate()
        // the dose and its *Undo* are on *Treatment*
        side = QuickSide.Treatment
        val text = PenFills.number(f.units, resources.configuration.locales[0])
        PenFills.setField(f.kind, form, text)
        val at = Instant.ofEpochSecond(f.t).takeIf { Duration.between(it, module.clock.now()) >= Duration.ofMinutes(1) }
        form.startAt(at, module.clock.zone)
        // the injection's time, not that of what is said after it
        form.saidMoment = form.moment
        penLine = PenLine.Filled(f, text)
    }

    /** A field changed after the fill is typed again; the read's words go after 3 s. */
    @Composable
    private fun PenFillEffects() {
        LaunchedEffect(form.rapid, form.long) {
            val l = penLine as? PenLine.Filled ?: return@LaunchedEffect
            if (PenFills.fieldText(l, form) != l.text) penLine = PenLine.Ready
        }
        val line = penLine
        LaunchedEffect(line) {
            if (line is PenLine.Said) {
                delay(SAID_MS)
                if (penLine === line) penLine = if (penReader != null) PenLine.Ready else null
            }
        }
    }

    /** *Undo* under the fields: the read back (refused, and said, once something changed since). */
    private fun undoPen() {
        val l = penLine as? PenLine.Filled ?: return
        val pen = module.pen() ?: return
        lifecycleScope.launch {
            if (runCatching { pen.undo() }.getOrDefault(false)) {
                if (PenFills.fieldText(l, form) == l.text) PenFills.setField(l.fill.kind, form, "")
                if (form.at(module.clock.now(), module.clock.zone)?.epochSecond == l.fill.t) form.startAt(null, module.clock.zone)
                window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                penLine = PenLine.Said(getString(R.string.treatment_pen_undone))
            } else {
                window.decorView.performHapticFeedback(HapticFeedbackConstants.REJECT)
                penLine = PenLine.Said(getString(R.string.treatment_pen_undo_failed), error = true)
            }
        }
    }

    /**
     * The countdown as the dialog shows it: the digits and TalkBack's 5 s steps recompose only when they change; the
     * ring reads the time in its draw (every frame, stepped once a second with reduced motion).
     */
    @Composable
    private fun lockInfo(cd: LockCountdown): LockInfo {
        val seconds by remember(cd) { derivedStateOf { cd.wholeSeconds(now) } }
        val spoken by remember(cd) { derivedStateOf { cd.spokenSeconds(now) } }
        val reduced = LocalReducedMotion.current
        return LockInfo(seconds, ::unlock, spoken, { cd.fraction(now, stepped = reduced) }, warnings, announced)
    }

    private suspend fun runCountdown(cd: LockCountdown) {
        cd.firstFrame(SystemClock.elapsedRealtime())
        var warned = cd.warning(SystemClock.elapsedRealtime())
        while (countdown === cd && !cd.stopped) {
            now = SystemClock.elapsedRealtime()
            if (!warned && cd.warning(now)) {
                warned = true
                // the last 5 s: the ring pulses once; one haptic tick only when something was typed (in a pocket, none)
                warnings++
                if (form.hasInput || setForm.touched) Haptics.tick(window.decorView)
            }
            if (!announced && cd.announceDue(now)) announced = true
            if (cd.expired(now)) {
                // nothing is saved (no haptic: from a pocket it means nothing). Entries that could be saved are kept as a
                // draft, offered after the unlock; anything else typed, and a set change, only gets the toast
                val at = module.clock.now()
                val zone = module.clock.zone
                val draft = TreatmentDraft.of(form, at, zone)?.takeIf { form.canSave(at, zone) && editId == null }
                if (draft != null) {
                    module.keepDraft(draft, EntryWords.of(resources, form.entries.orEmpty(), mine()))
                    Toast.makeText(this, R.string.treatment_lock_draft_kept, Toast.LENGTH_LONG).show()
                } else if (form.hasInput || setForm.touched) {
                    Toast.makeText(this, R.string.treatment_lock_not_saved, Toast.LENGTH_SHORT).show()
                }
                finish()
                return
            }
            // every frame: the ring empties smoothly (its draw reads [now]; the dialog recomposes only for the digits)
            withFrameMillis { }
        }
    }

    private fun startLock() {
        val seconds = module.lockSeconds.value.toInt()
        val a11y = getSystemService(AccessibilityManager::class.java)
        val recommended =
            a11y.getRecommendedTimeoutMillis(
                seconds * 1000,
                AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_TEXT,
            )
        val start = SystemClock.elapsedRealtime()
        now = start
        val full = LockCountdown.duration(seconds, recommended.toLong(), a11y.isTouchExplorationEnabled)
        val left = carriedMs?.coerceAtMost(full) ?: full
        carriedMs = null
        announced = false
        countdown =
            LockCountdown(full, start - (full - left)).also {
                if (left < full) it.firstFrame(start - (full - left))
                if (duplicate != null || speaking) it.pause(start)
            }
    }

    private fun endLock() {
        countdown?.stop()
        countdown = null
        // unlocked: a pen can be read into the dialog now
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && penReader == null && !leaving) startPenReader()
    }

    private fun unlock() = unlock {}

    /** The unlock prompt, the countdown standing still under it; [then] once it is unlocked. */
    private fun unlock(then: () -> Unit) {
        val cd = countdown ?: return
        cd.pause(SystemClock.elapsedRealtime())
        unlocking = true
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    unlocking = false
                    endLock()
                    then()
                }

                override fun onDismissCancelled() = resumeAfterPrompt()

                override fun onDismissError() = resumeAfterPrompt()
            },
        )
    }

    /** It listens, or its options are there to read: the time stands still, and shows so. */
    private val speaking get() = voice?.let { it.listening || it.options } == true

    private fun resumeAfterPrompt() {
        unlocking = false
        if (duplicate == null && !speaking) countdown?.resume(SystemClock.elapsedRealtime())
        if (!keyguard.isKeyguardLocked) endLock()
    }

    private fun interactive() = getSystemService(PowerManager::class.java).isInteractive

    /** Opens the app (after the unlock prompt when locked) and closes the dialog. */
    private fun openApp() =
        open(
            packageManager
                .getLaunchIntentForPackage(packageName)
                ?.putExtra(NavTargets.EXTRA_BY_PERSON, true)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )

    private fun open(launch: Intent?) {
        if (launch == null) {
            finish()
            return
        }
        if (keyguard.isKeyguardLocked) {
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        startActivity(launch)
                        finish()
                    }
                },
            )
        } else {
            startActivity(launch)
            finish()
        }
    }

    internal companion object {
        /** What hears the person; tests put words in its place. */
        internal var ears: (Context) -> Ears = ::PhoneEars

        /** What an alert's sound may still take once it said that it is decided: a notice before it, Sukrara's own player after it. */
        const val LATE_SOUND_MS = 2_500L

        const val KEY_LEFT = "lock_left_ms"
        const val KEY_DRAFT = "draft_kept_ms"
        const val KEY_SIDE = "quick_side"
        const val KEY_SET = "quick_set"
        const val KEY_RESERVOIR = "quick_reservoir_ms"
        const val KEY_CHANGE = "quick_change"
        const val KEY_SETS_BEFORE = "quick_sets_before"

        /** The longest a pump user's dialog waits to know its side. */
        const val SIDE_MS = 500L
        const val SCRIM_ALPHA = 0.32f

        /** The dialog's way out after Save, before the snackbar slides in. */
        const val LEAVE_MS = 180
        const val SNACK_IN_MS = 250

        /** How long the snackbar offers Undo (a short snackbar's 4 s), and how long *Undone* stays. */
        const val SNACK_MS = 4_000

        /** A delete's *Undo* stays longer (M3's long snackbar, 10 s): taking a delete back is what it is for. */
        const val LONG_SNACK_MS = 10_000
        const val UNDONE_MS = 1_500
        const val SAID_MS = 3000L

        /** *Log anyway* does nothing for this long on a question that was asked again: nobody has read it yet. */
        const val READ_MS = 500L
    }
}

/**
 * *Already logged by your pen?*: every dose of the typed insulin in the log this close to it, one a line, then one question for all
 * that is typed; [again]: some of them came while it was open. The PoC's dialog: an M3 alert over the treatment dialog with its
 * scrim ([DialogScrim]), *Log anyway* the filled button (a second injection is the person's call) and *Cancel* back to the form;
 * back and a tap on the scrim cancel too.
 */
@Composable
internal fun PenDuplicateDialog(
    near: List<LoggedAlready>,
    onCancel: () -> Unit,
    onLog: () -> Unit,
    again: Boolean = false,
) {
    val locale = LocalConfiguration.current.locales[0]
    val doses =
        near.map { n ->
            val insulin = if (n.kind == TreatmentKind.LongInsulin) R.string.treatment_entry_long else R.string.treatment_entry_rapid
            stringResource(
                if (n.pump) R.string.treatment_pump_duplicate_text else R.string.treatment_pen_duplicate_text,
                stringResource(insulin, AmountText.units(n.dose.units, locale)),
                app.mauri.sukrara.graph.ClockText
                    .time(n.dose.t),
            )
        }
    val text = (doses + stringResource(R.string.treatment_duplicate_ask)).joinToString("\n")
    val spoken = penSpoken(text)
    val title =
        when {
            again -> R.string.treatment_duplicate_again
            near.all { it.pump } -> R.string.treatment_pump_duplicate_title
            else -> R.string.treatment_pen_duplicate_title
        }
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            DialogScrim()
            Text(stringResource(title))
        },
        text = { Text(text, Modifier.semantics { contentDescription = spoken }) },
        confirmButton = { Button(onClick = onLog) { Text(stringResource(R.string.treatment_pen_duplicate_log)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.treatment_cancel)) } },
    )
}
