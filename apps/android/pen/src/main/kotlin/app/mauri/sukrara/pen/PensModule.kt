// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.mauri.sukrara.core.data.nfc.TagIntents
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.PenFill
import app.mauri.sukrara.core.model.PenQuestionInfo
import app.mauri.sukrara.core.model.PenReadAt
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.UploadHold
import app.mauri.sukrara.pen.engine.Ledger
import app.mauri.sukrara.pen.engine.PenEngine
import app.mauri.sukrara.pen.engine.PenRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * The pens area (`AppGraph` composes it with one line): [pens] (the runtime), the read's notifications, the tap
 * component that is enabled only while pens can be read, and the pen timer.
 */
class PensModule(
    private val context: Context,
    log: PenLog,
    private val settings: SettingsRepository,
    clock: Clock,
    private val roleSource: Flow<SourceSpec?>,
    val scope: CoroutineScope,
    ports: PenNotificationPorts,
    /** Emits whenever the treatment log changes (an entry edited or deleted elsewhere): *Doses read* follows it. */
    val logChanges: Flow<Any> = kotlinx.coroutines.flow.flowOf(Unit),
    /** *Next time, just tap your pen*: how often it was shown (typed state "pen-hints"). */
    private val tapHints: StateStore<PenTapHint>? = null,
    /** The diagnostic log: never a dose or a pen's serial number. */
    private val diag: (String) -> Unit = {},
    /** The exchange with a tag (the tests' made-up pens; Robolectric's tags answer nothing). */
    private val exchange: (Tag) -> PenTagRead.Exchange = { tag ->
        PenTagRead.Exchange { onSelected, progress, stopBefore -> PenTag.read(tag, onSelected, progress, stopBefore) }
    },
) {
    private val hasNfc = context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC)
    private val log = log

    /** Debug builds only (a made-up read on an emulator without NFC): show the pen surfaces anyway. */
    val fakeNfc = kotlinx.coroutines.flow.MutableStateFlow(false)

    private val role: StateFlow<SourceSpec?> = roleSource.keptReading("pens source").stateIn(scope, SharingStarted.Eagerly, null)

    /** Pens exist only on the wearer's own phone with NFC (a follower would log into someone else's log). */
    fun available(): Boolean = role.value?.owner == true && (hasNfc || fakeNfc.value)

    /** [available] once the stored source is loaded (a cold start by a pen tap or the timer must not read "no source"). */
    suspend fun availableNow(): Boolean = roleSource.first()?.owner == true && (hasNfc || fakeNfc.value)

    val notices = PenNotices(context, ports)

    val pens =
        Pens(
            log = log,
            clock = clock,
            rules = { rules() },
            available = { availableNow() },
            reading = { reading() },
            setReading = { settings.set(Reading, it.value) },
            changed = { l -> changed(l) },
            diagnostic = ::said,
        )

    /** One injection's window (s): doses this close are one session (setting `pens.cluster`). */
    private val clusterS: StateFlow<Long> =
        settings
            .flow(
                Cluster,
            ).map { (it * 60).toLong() }
            .keptReading("pens cluster")
            .stateIn(scope, SharingStarted.Eagerly, PenRules().cluster)

    /**
     * The uploads hold a pen entry until its session closes (one injection's window after its last dose): a top-up
     * then joins the first version instead of going up as a change of it.
     */
    val uploadHold = UploadHold { r -> PenRecords.lastDose(r)?.let { it + clusterS.value } }

    /** The reading setting (Ask / On / Off). */
    val readingFlow: Flow<PenReading> = settings.flow(Reading).map { PenReading.of(it) }

    /**
     * Setup's *Insulin pens* step: whether reading is answered (on or off, anywhere; false = still *Ask*); null = this
     * phone can't read pens (no NFC, outside the debug build's made-up NFC).
     */
    val setupAnswer: Flow<Boolean?> by lazy {
        combine(fakeNfc, readingFlow) { fake, r -> if (hasNfc || fake) r != PenReading.Ask else null }.distinctUntilChanged()
    }

    /** *Read my pens* in setup: reading on. */
    suspend fun turnOnReading() = settings.set(Reading, PenReading.On.value)

    suspend fun reading(): PenReading = PenReading.of(settings.flow(Reading).first())

    suspend fun notifyAfterRead(): Boolean = settings.flow(Notify).first()

    suspend fun rules(): PenRules =
        PenRules(
            primeBelow = settings.flow(PrimeBelow).first(),
            cluster = (settings.flow(Cluster).first() * 60).toLong(),
            primeBefore = (settings.flow(PrimeBefore).first() * 60).toLong(),
            pending = (settings.flow(Pending).first() * 60).toLong(),
            match = (settings.flow(Match).first() * 60).toLong(),
            matchUnits = settings.flow(MatchUnits).first(),
            matchShare = settings.flow(MatchShare).first() / 100.0,
            offer = (settings.flow(Offer).first() * 3600).toLong(),
        )

    /** Loads the ledger; the notification and the timer follow it. Called from `AppGraph.ready`. */
    suspend fun ready() {
        pens.load()
    }

    /** Keeps the tap component in step with the source and the setting, and reposts what waits (app start). */
    fun start() {
        scope.keep("pens") {
            combine(roleSource, readingFlow, fakeNfc) { r, reading, fake ->
                r?.owner == true && (hasNfc || fake) &&
                    reading != PenReading.Off
            }.distinctUntilChanged()
                .collect { on -> runCatching { setComponents(on) } }
        }
        scope.keep("pens") {
            roleSource.distinctUntilChanged().collect { r ->
                if (r?.owner == true) {
                    ready()
                    syncNotices()
                    schedule(pens.ledger.value)
                } else {
                    // not the wearer: nothing about pens may stay on screen or run
                    notices.cancelRead()
                    notices.sync(Ledger(), emptyList())
                    runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK) }
                }
            }
        }
    }

    private fun setComponents(on: Boolean) {
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        for (c in listOf(PenTapActivity::class.java, PenReadActivity::class.java)) {
            context.packageManager.setComponentEnabledSetting(ComponentName(context, c), state, PackageManager.DONT_KILL_APP)
        }
    }

    private suspend fun changed(l: Ledger) {
        if (!availableNow()) return
        notices.sync(l, log.all().map(PenRecords::entry))
        schedule(l)
    }

    suspend fun syncNotices() {
        if (!availableNow()) return
        notices.sync(pens.ledger.value, log.all().map(PenRecords::entry))
    }

    /** The notification's *Undo*: the read's, while nothing changed since. */
    suspend fun undoLast() {
        val undone =
            pens.read.value
                ?.undo
                ?.let { pens.undo(it) } == true
        if (undone) notices.cancelRead() else notices.undoFailed()
    }

    /** The timer: pending small doses become a question; then the next wake-up. */
    suspend fun tick() {
        ready()
        pens.refresh()
        if (availableNow()) schedule(pens.ledger.value)
    }

    /** NFC is off (the pens page offers Android's NFC settings). */
    fun nfcOff(): Boolean = hasNfc && NfcAdapter.getDefaultAdapter(context)?.isEnabled == false

    /**
     * Android lets the user block an app's tag intents (Settings › Apps › Sukrara, or Android muting them until
     * allowed): then no pen tap reaches Sukrara. Checked again whenever a screen comes back.
     */
    fun tagsBlocked(): Boolean = TagIntents.blocked(context)

    /** Debug builds only (`DebugReceiver`): the emulator shows *Juggluco also reads pens*. */
    val fakeJuggluco = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Juggluco is installed (manifest `<queries>`): it reads NovoPens too, so one tap could log a dose in both apps. */
    fun jugglucoInstalled(): Boolean =
        fakeJuggluco.value || runCatching { context.packageManager.getPackageInfo(JUGGLUCO, 0) }.isSuccess

    fun taps() =
        app.mauri.sukrara.core.model.PenTaps(
            blocked = tagsBlocked(),
            nfcOff = nfcOff(),
            notifyBlocked = runCatching { notices.readBlocked() }.getOrDefault(false),
            juggluco = jugglucoInstalled(),
        )

    /** Home's banner: reading On on the wearer's phone, and Android blocks the taps (re-read on every resume). */
    suspend fun tapsBlockedWhileOn(): Boolean = availableNow() && reading() == PenReading.On && tagsBlocked()

    /** Add treatment can read a pen: the wearer's phone with pens, reading On, NFC on. */
    suspend fun dialogReadable(): Boolean = availableNow() && reading() == PenReading.On && !nfcOff()

    /** NFC is on, followed (it is switched from Android's quick settings with Sukrara on the screen). */
    private val nfcOn: Flow<Boolean> =
        callbackFlow {
            val changed =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        context: Context,
                        intent: Intent,
                    ) {
                        trySend(!nfcOff())
                    }
                }
            ContextCompat.registerReceiver(
                context,
                changed,
                IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED),
                // the NFC app sends it, not the system itself: a receiver that isn't exported never hears it. Only the
                // system's own may send it (a protected broadcast), and nothing is taken from it
                ContextCompat.RECEIVER_EXPORTED,
            )
            trySend(!nfcOff())
            awaitClose { context.unregisterReceiver(changed) }
        }

    /**
     * Sukrara's pages look for a pen themselves (#234): the wearer's phone with pens, reading On, NFC on. Never while it
     * is still *Ask*: whoever doesn't read pens keeps paying with the phone also with Sukrara on the screen.
     */
    val readable: Flow<Boolean> by lazy {
        combine(readsPens, readingFlow, nfcOn) { can, reading, nfc -> can && reading == PenReading.On && nfc }.distinctUntilChanged()
    }

    private val tagRead =
        PenTagRead(
            pens,
            notify = { st -> notices.read(st, notifyAfterRead(), pens.canUndo(st.undo)) },
            log = ::said,
            elapsed = SystemClock::elapsedRealtime,
        )

    /**
     * Reads a [tag] held to the phone, in the module's scope: closing the window it was held to never cancels a read or a
     * write half way. Its haptics play on [view] while it runs (the caller plays the last one, [TagRead.Shown.feel]);
     * [reading] runs on the main thread once it is a pen.
     */
    suspend fun readTag(
        tag: Tag,
        view: View,
        way: PenWay,
        reading: () -> Unit = {},
    ): TagRead = readingTag(tag, view, way, reading).await()

    /** [readTag] under way: the read's window keeps it ([windowRead]), so a window recreated meanwhile goes on with it. */
    internal fun readingTag(
        tag: Tag,
        view: View,
        way: PenWay,
        reading: () -> Unit = {},
    ): Deferred<TagRead> =
        scope.async {
            ready()
            if (!availableNow()) return@async TagRead.Nothing
            tagRead
                .read(
                    way,
                    exchange(tag),
                    check = if (way == PenWay.Android) "its NDEF check ${if (Ndef.get(tag) != null) "passed" else "failed"}" else null,
                    feel = { m -> view.post { PenHaptics.play(view, m) } },
                    reading = { view.post(reading) },
                ).also { if (way == PenWay.Open && it is TagRead.Shown) unseen.came(it) }
        }

    /** The result of a read on Sukrara's pages until its window opens. */
    val unseen = PenUnseen(SystemClock::elapsedRealtime)

    /** The read of [PenReadActivity] that it hasn't shown yet (main thread). */
    internal var windowRead: Deferred<TagRead>? = null

    /**
     * The read's window goes while it still reads a pen without a word ([PenTagRead]): a dose it brings shows on Sukrara's pages,
     * as one read there.
     */
    internal fun showLater(read: Deferred<TagRead>) {
        scope.launch { (read.await() as? TagRead.Shown)?.let(unseen::came) }
    }

    /** The window with a read's result left the screen ([PenTagRead.resultLeft]). */
    fun resultLeft() = tagRead.resultLeft()

    /** A pen held to the phone while Add treatment is open; null = nothing to show (not a pen). */
    suspend fun readInDialog(
        tag: Tag,
        view: View,
        reading: () -> Unit,
    ): PenFill? {
        val r = readTag(tag, view, PenWay.Dialog, reading)
        if (r is TagRead.Shown) view.post { PenHaptics.play(view, r.feel) }
        return r.fill(PenCardText(view.context))
    }

    private var toldLooking: Boolean? = null

    /** Once per change, for the diagnostic log: Sukrara looks for pens itself; whether Android would bring one. */
    fun looking() {
        val blocked = tagsBlocked()
        if (toldLooking == blocked) return
        toldLooking = blocked
        said("Sukrara's pages look for pens; from other apps Android ${if (blocked) "blocks them" else "may bring them"}")
    }

    /** A line of the diagnostic log (and logcat): never a dose or a serial number. */
    internal fun said(line: String) {
        Log.i(TAG, line)
        diag(line)
    }

    private fun today() = System.currentTimeMillis() / 86_400_000

    /** *Next time, just tap your pen* is due: a pen known, reading On, not shown today, shown fewer than 3 times. */
    suspend fun tapHintDue(): Boolean {
        val store = tapHints ?: return false
        return dialogReadable() && pens.load().pens.isNotEmpty() && store.data.first().due(today())
    }

    fun tapHintShown() {
        val store = tapHints ?: return
        val day = today()
        scope.launch { runCatching { store.update { it.shownOn(day) } } }
    }

    /** Home banner's *Turn off*: pen reading off (Settings › Insulin pens turns it on again). */
    suspend fun turnOff() = settings.set(Reading, PenReading.Off.value)

    /** Every pen entry of the log as the engine sees it (tombstones included). */
    suspend fun penEntries() = log.all().map(PenRecords::entry)

    /** Settings › Insulin pens over this module. */
    val port: app.mauri.sukrara.core.model.PensPort by lazy { PensPortImpl(context, this) }

    /** Pens can be read on this phone: the wearer's, with NFC (or the debug build's made-up NFC). */
    private val readsPens: Flow<Boolean> =
        combine(roleSource, fakeNfc) { r, fake -> r?.owner == true && (hasNfc || fake) }.distinctUntilChanged()

    /** Home's question card: the open questions while this phone reads pens, else none (a follower has no pens). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val homeQuestions: Flow<List<PenQuestionInfo>> by lazy {
        readsPens.flatMapLatest { on -> if (on) port.questions else flowOf(emptyList()) }
    }

    /** The pen hints: with reading On on a phone that reads pens, the newest read (serial, epoch s); else null. */
    val lastRead: Flow<Pair<String, Long>?> by lazy {
        combine(readsPens, readingFlow, pens.ledger.onStart { pens.load() }) { on, reading, l ->
            if (!on || reading != PenReading.On) {
                null
            } else {
                l.pens.values
                    .filter { it.lastScan > 0 }
                    .maxByOrNull { it.lastScan }
                    ?.let { it.serial to it.lastScan }
            }
        }.distinctUntilChanged()
    }

    /**
     * THE kinds' order's pen fact ([app.mauri.sukrara.core.model.KindOrder]): the newest read on this phone with
     * reading On, its pen's insulin and when (the ledger's last scan: kept across restarts, as the read's notification
     * is); null otherwise.
     */
    suspend fun newestRead(): PenReadAt? {
        if (!availableNow() || reading() != PenReading.On) return null
        return pens
            .load()
            .pens.values
            .filter { it.lastScan > 0 }
            .maxByOrNull { it.lastScan }
            ?.let { PenReadAt(if (it.kind == "long") TreatmentKind.LongInsulin else TreatmentKind.RapidInsulin, it.lastScan) }
    }

    /**
     * The treatment dialog's *Already logged by your pen?*: every live pen entry of the typed kind within the match window
     * of the typed time ([PenEngine.near], the PoC's rule), read from the (synced) log on any role, so a follower typing
     * into the wearer's log is warned too. Never the other insulin: long-acting typed at a rapid pen injection's time
     * (both pens at a meal) is a second injection, not this one again.
     */
    val duplicates =
        app.mauri.sukrara.core.model.PenDuplicates { kind, at ->
            val window = (settings.flow(Match).first() * 60).toLong()
            PenEngine.near(penEntries(), kind, at, window = window).map {
                app.mauri.sukrara.core.model
                    .PenNearEntry(it.id, it.a, it.t)
            }
        }

    private suspend fun schedule(l: Ledger) {
        val wake = PenEngine.nextWake(l, rules()) ?: return
        val nowS = System.currentTimeMillis() / 1000
        val req =
            OneTimeWorkRequestBuilder<PenWork>()
                .setInitialDelay(maxOf(0, wake - nowS + 5), TimeUnit.SECONDS)
                .build()
        runCatching { WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req) }
    }

    companion object {
        private const val TAG = "SukraraPen"
        private const val WORK = "pen"

        /** Juggluco's package (the app's manifest declares it in `<queries>`). */
        const val JUGGLUCO = "tk.glucodata"
        val Reading = SchemaSettings.text("pens.reading", PenReading.Ask.value, PenReading.entries.map { it.value }.toSet())
        val Notify = SchemaSettings.bool("pens.notify", default = false)
        val PrimeBelow = SchemaSettings.number("pens.primeBelow")
        val Cluster = SchemaSettings.number("pens.cluster")
        val PrimeBefore = SchemaSettings.number("pens.primeBefore")
        val Pending = SchemaSettings.number("pens.pending")
        val Match = SchemaSettings.number("pens.match")
        val MatchUnits = SchemaSettings.number("pens.matchUnits")
        val MatchShare = SchemaSettings.number("pens.matchShare")
        val Offer = SchemaSettings.number("pens.offer")

        /** The detection numbers, in the order of Settings › Insulin pens › Automatic detection. */
        val Detection = listOf(PrimeBelow, PrimeBefore, Cluster, Pending, Offer, Match, MatchUnits, MatchShare)
    }
}

/** The `Application` gives the pen components (read moment, notification buttons, timer) their module. */
interface PensHost {
    val pens: PensModule
}

/** The pen timer: pending small doses become a question when their wait ends. */
class PenWork(
    ctx: Context,
    p: WorkerParameters,
) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        (applicationContext as PensHost).pens.tick()
        return Result.success()
    }
}
