// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.Context
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.KindOrder
import app.mauri.sukrara.core.model.PenDuplicates
import app.mauri.sukrara.core.model.PenNearEntry
import app.mauri.sukrara.core.model.PenReadAt
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.pump.PumpList
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.designsystem.message.AppMessage
import app.mauri.sukrara.designsystem.message.AppMessages
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.stats.Bands
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * The treatments area (`AppGraph` composes it with one line): the log, whether this phone may add entries, THE kinds'
 * order (the focused field), and the lock-screen countdown setting.
 */
class TreatmentsModule(
    private val repository: TreatmentsRepository,
    val sync: TreatmentSync,
    val clock: Clock,
    val glucose: StateFlow<GlucoseState>,
    settings: SettingsRepository,
    private val scope: CoroutineScope,
    /** This phone's alert rules as the dialog needs them (the kinds' order, the quiet line). */
    val hints: AlertHints,
    /** A pen entry near a typed insulin dose (*Already logged by your pen?*); none without pens. */
    private val penDuplicates: PenDuplicates = PenDuplicates { _, _ -> null },
    /** The lock-screen countdown's kept entry (typed state `treatment-draft`), offered on the next unlock. */
    private val drafts: StateStore<TreatmentDraft> = MemoryDraftStore(),
    /** *Treatment not saved*, the notification that offers [drafts]' entry. */
    private val draftNotice: DraftNotice = DraftNotice.None,
    /** Reading a pen into the open dialog (the wearer's phone with pens); a function: pens are built later. */
    val pen: () -> DialogPen? = { null },
    /** The newest pen read on this phone (the kinds' order), null without pens or reads; a function: pens are built later. */
    private val newestPenRead: suspend () -> PenReadAt? = { null },
    /**
     * THE pump hub's state, the one place everything here asks for a pump: the pump of the person whose glucose the card
     * shows and whom a treatment here is logged for ([app.mauri.sukrara.core.model.pump.PumpPerson]; none when it isn't
     * known to be theirs). The *Set* side with its badge and days, the Carbs cursor, *Already given by your pump?*.
     */
    private val pump: StateFlow<PumpState> = MutableStateFlow(PumpState()),
    /** The card's pump settings (when a pump day starts, her sets): the set's badge and due day as the card counts them. */
    pumpParams: Flow<PumpParams> = GraphSettings.config(settings).map { it.pumpParams() }.distinctUntilChanged(),
    /** The new reservoir *Did you change the set too?* asks about and nobody answered (epoch s), or null. */
    private val pendingRefill: suspend () -> Long? = { null },
    /** Where the sheet inside the app leaves what it did, for the page under it to say ([sayInApp]). */
    private val messages: AppMessages = AppMessages(),
) {
    val log = TreatmentLog(repository, sync, clock, pumpBolus = { id -> pump.value.boluses.any { it.treatment == id } })

    private val person: Flow<SourceSpec?> = glucose.map { it.spec }.distinctUntilChanged()

    /**
     * A pump is linked (the hub has a source): its boluses come in by themselves, so *Add treatment* starts in Carbs
     * ([KindOrder]) and a dose near a pump bolus asks first (docs/50 "Treatments").
     */
    val pumpLinked: StateFlow<Boolean> =
        pump
            .map { it.source != null }
            .distinctUntilChanged()
            .keptReading("pump linked")
            .stateIn(scope, SharingStarted.Eagerly, pump.value.source != null)

    /** *Set changed*: what a change records now and the writes (*Changed now*, the quick actions dialog's *Set*). */
    val sets =
        SetCare(
            log,
            pump,
            pumpParams,
            // the pump chosen is this device's person's, not a followed one's
            combine(GraphSettings.usesPump(settings), person) { used, spec -> used && spec?.theirs != true },
            repository.since(clock.now().minusSeconds(SetCare.RECENT_S)),
            scope,
            clock,
            ::canAdd,
        )

    /** Seconds the quick dialog stays over the lock screen (schema `lock.treatmentTime`). */
    val lockSeconds: StateFlow<Double> =
        settings
            .flow(
                LockTreatmentTime,
            ).keptReading("lock time")
            .stateIn(scope, SharingStarted.Eagerly, LockTreatmentTime.default)

    /** The person's glucose ranges (the tile says the value's range in words, as the card shows it). */
    val bands: StateFlow<Bands> =
        GraphSettings
            .config(settings)
            .map {
                it.bands
            }.keptReading("treatment bands")
            .stateIn(scope, SharingStarted.Eagerly, Bands())

    /** The person's glucose unit: the tile writes the value in it. */
    val unit: StateFlow<GlucoseUnit> =
        GraphSettings
            .config(
                settings,
            ).map { it.unit }
            .keptReading("treatment unit")
            .stateIn(scope, SharingStarted.Eagerly, GlucoseUnit.MGDL)

    /**
     * Saves [entries] at [at] (null = now) in the app's scope, so it completes after the quick dialog has closed.
     * Returns null (nothing saved) when this phone may not add entries, else the way to take it back ([Saved.undo]).
     * [fromDraft]: they are the kept draft's, which goes only once they are stored (dropped beside a failing save, the
     * dose it keeps would be gone with it).
     */
    fun save(
        entries: List<NewEntry>,
        at: Instant?,
        fromDraft: Boolean = false,
    ): Saved? {
        if (!canAdd()) return null
        val now = clock.now()
        var refused = false
        val added =
            scope.async {
                try {
                    log.add(entries, at).also { if (fromDraft) forgetDraft() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // a refused write (a full phone) never crashes the app, and never loses the dose quietly: alerts and
                    // followers go by it, and the person saw it saved. *Treatment not saved* offers what isn't stored, and
                    // only that: a dose offered again counts twice (#315)
                    refused = true
                    val half = e as? TreatmentLog.NotStored
                    Survived.report("treatment save", half?.cause ?: e)
                    runCatching {
                        val left = TreatmentDraft.of(half?.left ?: entries, at ?: now, now)
                        // the draft it came from never offers again what is stored now
                        if (left != null || fromDraft) drafts.update { left ?: TreatmentDraft.EMPTY }
                        draftNotice.show("")
                    }
                    half?.stored.orEmpty()
                }
            }
        // a newer deleted version of each, synced like any delete (Undo on home's list works the same way)
        // what couldn't be stored is cancelled too: *Treatment not saved* must not offer a dose just taken back
        return undo {
            val stored = added.await()
            if (refused) forgetDraft()
            takeBack(stored)
        }
    }

    /**
     * What takes a write back: waited for like the write itself ([written]), so *Undone* is never said of what stayed: the
     * phone refused it, or this phone may no longer change it ([back] false: the wearer took it away meanwhile, #324).
     */
    private fun undo(back: suspend () -> Boolean) = Saved { written("treatment undo", back) == true }

    /** Takes [saves] back, all of them even if the window that asked closes meanwhile; false = one is still there. */
    suspend fun undoAll(saves: List<Saved>): Boolean = scope.async { saves.map { it.undo() }.all { it } }.await()

    /**
     * [c] said by the app's page under the closing sheet (home, Treatments), like that page's own deletes. Its *Undo*
     * runs here, not on the page: it ends, and says so ([undone], [notUndone] with *Undo* again), wherever the person goes.
     */
    fun sayInApp(
        c: Confirmation,
        undone: String,
        notUndone: String,
    ) = sayInApp(c.text, c, undone, notUndone)

    /** [what] was done: named again when it couldn't be undone, which may be read much later. */
    private fun sayInApp(
        what: String,
        c: Confirmation,
        undone: String,
        notUndone: String,
    ) {
        val undo =
            c.undo?.let { saved ->
                {
                    scope.launch {
                        if (saved.undo()) {
                            messages.post(AppMessage(undone))
                        } else {
                            sayInApp(what, Confirmation("$notUndone\n$what", saved, done = false), undone, notUndone)
                        }
                    }
                    Unit
                }
            }
        messages.post(AppMessage(c.text, c.done, undo))
    }

    /** Deletes what one save [added]; false = one of them is still there. */
    private suspend fun takeBack(added: List<Treatment>): Boolean = added.map { log.delete(it.id) != null }.all { it }

    /**
     * A write, waited for (#315, #324): the dialog says *Set changed* or *Changed* only once it is stored, and keeps what
     * was typed when the phone refuses it (a full phone). In the app's scope, so it completes whatever the dialog does.
     */
    private suspend fun <T> written(
        what: String,
        write: suspend () -> T?,
    ): T? =
        scope
            .async {
                try {
                    write()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Survived.report(what, e)
                    null
                }
            }.await()

    /** Logs a set change ([original] null) or corrects [original] to it, at [at] (null = now); null = not stored. */
    suspend fun saveSetChange(
        original: Treatment?,
        entry: NewEntry,
        at: Instant?,
    ): Saved? {
        if (!canAdd()) return null
        if (original == null) {
            val added = written("set change") { log.add(listOf(entry), at) } ?: return null
            return undo { takeBack(added) }
        }
        return edit(original, entry, at)
    }

    /** Stored entry [id] while this phone may change it (home's list opens its edit), else null. */
    suspend fun editable(id: String): Treatment? =
        runCatching {
            if (log.mayChange(id)) repository.get(id)?.treatment?.takeUnless { it.deleted } else null
        }.getOrNull()

    /**
     * Saves [original] changed to [entry]'s amount and note at [at] (null = now; the kind never changes); [Saved.undo]
     * brings the version it replaced back. Null = nothing changed: the phone refused the write, or this phone may not
     * change it.
     */
    suspend fun edit(
        original: Treatment,
        entry: NewEntry,
        at: Instant?,
    ): Saved? {
        if (!canAdd()) return null
        val changed = original.copy(amount = entry.amount, note = entry.note, at = at ?: clock.now(), site = entry.site ?: original.site)
        val previous = written("treatment edit") { log.edit(changed) } ?: return null
        return undo { log.undo(previous) }
    }

    /**
     * Deletes [original] (the edit sheet's *Delete*, #207) like home's delete: a tombstone version through the log, synced,
     * retracted from LibreView / Tidepool by their uploads; [Saved.undo] brings it back as a newer version. Null = it is
     * still there (as [edit]).
     */
    suspend fun delete(original: Treatment): Saved? {
        if (!canAdd()) return null
        val previous = written("treatment delete") { log.delete(original.id) } ?: return null
        return undo { log.undo(previous) }
    }

    /** The draft the lock-screen countdown kept, while it is offered ([TreatmentDraft.offered]); else null. */
    suspend fun draft(): TreatmentDraft? = runCatching { drafts.data.first() }.getOrNull()?.takeIf { it.offered(clock.now()) }

    /**
     * The countdown closed on [draft] (something typed, nothing saved): it is kept and *Treatment not saved* offers it
     * ([summary]: the valid entries in words). In the app's scope: the dialog is closing.
     */
    fun keepDraft(
        draft: TreatmentDraft,
        summary: String,
    ) {
        scope.launch {
            runCatching {
                drafts.update { draft }
                draftNotice.show(summary)
            }
        }
    }

    /** The draft was saved or discarded: it is no longer offered (store and notification). */
    fun dropDraft() {
        scope.launch { forgetDraft() }
    }

    private suspend fun forgetDraft() {
        runCatching {
            draftNotice.clear()
            drafts.update { TreatmentDraft.EMPTY }
        }
    }

    /**
     * The pen entry that already logged one of [entries]' insulin doses at [at] (null = now), if any: the dialog asks
     * before logging it twice. A failure to look is no warning (the dose is the user's to log).
     */
    suspend fun penDuplicate(
        entries: List<NewEntry>,
        at: Instant?,
    ): Pair<NewEntry, PenNearEntry>? {
        val t = (at ?: clock.now()).epochSecond
        return entries
            .filter { it.kind == TreatmentKind.RapidInsulin || it.kind == TreatmentKind.LongInsulin }
            .firstNotNullOfOrNull { e ->
                runCatching { penDuplicates.near(if (e.kind == TreatmentKind.LongInsulin) "long" else "rapid", t) }
                    .getOrNull()
                    ?.let { e to it }
            }
    }

    /**
     * The pump bolus near a rapid dose of [entries] at [at] (null = now) while a pump is linked ([PumpList.near]): the
     * dialog asks before logging the same insulin twice. Null = none, no pump, or no rapid dose.
     */
    fun pumpDuplicate(
        entries: List<NewEntry>,
        at: Instant?,
    ): PenNearEntry? {
        val p = pump.value
        if (p.source == null || entries.none { it.kind == TreatmentKind.RapidInsulin }) return null
        val t = (at ?: clock.now()).epochSecond
        return PumpList.near(p.boluses, t)?.let { (bt, units) -> PenNearEntry("pump", units, bt) }
    }

    /** Whether this phone offers Add treatment right now ([WriterScope]). */
    fun canAdd(): Boolean = WriterScope.canAdd(glucose.value.spec, sync.writer.value)

    /** [canAdd] as it changes (Sukrara on the watch offers logging only then). */
    val canAddFlow: Flow<Boolean> =
        combine(glucose, sync.writer) { g, w -> WriterScope.canAdd(g.spec, w) }.distinctUntilChanged()

    private val watchLock = Mutex()

    /**
     * An entry from Sukrara on the watch (its own [id], a UUID v4 it made), through exactly what Save in the treatment
     * dialog runs: never a second time for a known id, the form's amount rules ([TreatmentForm.parse], only an exact
     * amount: the watch's value is never rounded behind the person's back), a time of its last day (up to
     * [WATCH_AGO_S] back; up to [aheadS] ahead, the watch's clock estimate, stored as now), whether this
     * phone may add ([canAdd]), *Already logged by your pen?* (unless [force]), then the log ([TreatmentLog.add]: sync,
     * uploads, and the alert runtime's quiet rules from the stored entry).
     */
    suspend fun fromWatch(
        id: String,
        kind: TreatmentKind,
        amount: String,
        at: Instant,
        force: Boolean,
        aheadS: Long = WATCH_AHEAD_S,
    ): FromWatch =
        watchLock.withLock {
            repository.get(id)?.let { return@withLock FromWatch.Known(it.treatment.takeUnless { t -> t.deleted }) }
            val grams = kind == TreatmentKind.Carbs
            val value = (TreatmentForm.parse(amount, grams) as? TreatmentForm.Amount.Valid)?.value
            if (kind == TreatmentKind.Note || value == null || !TreatmentForm.exact(amount, grams)) return@withLock FromWatch.Amount
            val now = clock.now()
            if (at < now.minusSeconds(WATCH_AGO_S) || at > now.plusSeconds(aheadS)) return@withLock FromWatch.When
            if (!canAdd()) return@withLock FromWatch.Off
            val entry = NewEntry(kind, value)
            val t = minOf(at, now)
            if (!force) penDuplicate(listOf(entry), t)?.let { return@withLock FromWatch.Pen(it.second) }
            val stored =
                runCatching { log.add(listOf(entry), t, id, TreatmentRecord.FROM_WATCH) }.getOrNull() ?: return@withLock FromWatch.Off
            FromWatch.Stored(stored.single())
        }

    /**
     * The watch's *Undo* of entry [id] (contracts/watchface/payload README "Undo from the watch"): only an entry stored
     * from the watch ([TreatmentRecord.fromWatch]), deleted through the phone's own delete ([TreatmentLog.delete], as
     * home's: synced, deleted from Nightscout, retracted from LibreView / Tidepool by their uploads, no longer counted by
     * the quiet rules).
     */
    suspend fun undoFromWatch(id: String): UndoFromWatch =
        watchLock.withLock {
            val stored = repository.get(id) ?: return@withLock UndoFromWatch.Unknown
            if (!stored.fromWatch) return@withLock UndoFromWatch.Foreign
            if (stored.treatment.deleted) return@withLock UndoFromWatch.Gone
            runCatching { log.delete(id) }.getOrNull() ?: return@withLock UndoFromWatch.Off
            UndoFromWatch.Done
        }

    /** What THE kinds' order is decided from now: the alerts' facts, the newest pen read (a failed read: none), the pump. */
    suspend fun kindFacts(): KindFacts =
        hints.kindFacts().copy(pen = runCatching { newestPenRead() }.getOrNull(), pump = pump.value.source != null)

    /** [kindFacts] with [answering] (the alert whose *Treatment* opened the dialog, its wire name) counted as ringing. */
    private suspend fun factsFor(answering: String?): KindFacts =
        kindFacts().let { f -> answering?.let { f.copy(ringing = f.ringing + it) } ?: f }

    /** THE kinds' order now ([KindOrder]); [answering] = the alert the dialog answers ([factsFor]). */
    suspend fun order(answering: String? = null): List<TreatmentKind> = KindOrder.of(factsFor(answering), clock.now().epochSecond)

    /**
     * The side the quick actions dialog opens on ([PumpSets.opens]); [treatment] = it was opened to log one (an alert's
     * *Treatment*, home's *Eat carbs* / *Take insulin*, a pen read's *Add treatment*, the kept draft).
     */
    suspend fun side(
        answering: String?,
        treatment: Boolean,
    ): QuickSide {
        val set = setSide() ?: return QuickSide.Treatment
        val f = factsFor(answering)
        return PumpSets.opens(
            refill = set.reservoir != null,
            correcting = set.change != null,
            low = KindOrder.low(f),
            ringing = f.ringing.isNotEmpty(),
            treatment = treatment || answering != null || draft() != null,
        )
    }

    /**
     * What the dialog's Set side starts from: a change logged under 6 h ago that this phone may change, else the new
     * reservoir's time, else now. Null = no pump known.
     */
    suspend fun setSide(): SetSide? {
        val set = runCatching { sets.read() }.getOrNull() ?: return null
        val now = clock.now()
        val change = set.correct(now)?.takeIf { runCatching { log.mayChange(it.id) }.getOrDefault(false) }
        val refill = runCatching { pendingRefill() }.getOrNull()?.takeIf { now.epochSecond - it in 0 until PumpSets.ASK_WITHIN_S }
        return SetSide(change, refill?.let(Instant::ofEpochSecond))
    }

    companion object {
        val LockTreatmentTime = SchemaSettings.number("lock.treatmentTime")

        /** How far ahead of this phone a watch entry's time may be (s; the watch's clock estimate, the contract's). */
        const val WATCH_AHEAD_S = 300L

        /** How old a watch entry may be (s): under a day, the contract's. */
        const val WATCH_AGO_S = 1439 * 60L
    }
}

/** What the dialog's Set side starts from: the [change] it corrects, or a new one, with the new [reservoir]'s time if any. */
data class SetSide(
    val change: Treatment?,
    val reservoir: Instant?,
)

/** What one Save (or edit) stored: [undo] takes it back, as a newer version synced like any change. */
fun interface Saved {
    /** False = the phone couldn't store that: what was saved is still there. */
    suspend fun undo(): Boolean
}

/** The `Application` gives the treatment components (quick dialog, tile) their module. */
interface TreatmentsHost {
    val treatments: TreatmentsModule
}

internal val Context.treatmentsModule: TreatmentsModule
    get() = (applicationContext as TreatmentsHost).treatments
