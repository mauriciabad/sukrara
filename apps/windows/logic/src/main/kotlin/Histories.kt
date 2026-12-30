// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.storage.StateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.util.UUID

/** Whom source [kind] reads, by its own [id] of them (a patient, an account, a site, the followed phone's key). */
data class Whom(val kind: SourceKind, val id: String, val name: String? = null) {
    val key get() = "${kind.id}:$id"
}

/** One person's history: its folder is `histories/<id>`. */
@Serializable
data class History(
    val id: String,
    /** Everybody it is of, by [Whom.key]: one person, read through one source or, once somebody said so, through several. */
    val people: Set<String> = emptySet(),
    /** The source that read it last, and the name it gave. */
    val kind: String? = null,
    val name: String? = null,
    /** When it was read last (epoch s). */
    val at: Long? = null,
    /** The last reading of the source before the one in use, for the same person (`HistoryFence`); 0 = none. */
    val fenceS: Long = 0,
    /**
     * The followed Sukrara it was read from is being left, and whether what it sent stays: noted before, struck out once all of it is done
     * ([Following.leave]). A start finds here what the process before it ended on.
     */
    val leaving: Boolean? = null,
) {
    /** Nobody was read into it yet: it is for whoever is next. One that was somebody's stays theirs, also once nobody knows whose it is. */
    val untaken get() = people.isEmpty() && at == null
}

/**
 * What the person said of the next one [kind] reads, until it is known who that is. [same]: null = nobody was asked. [back] = to this
 * history. [of]: whom it was said of ([Whom.key]), null = of whoever it turns out to be. It is written before they are read: in a process
 * that ends in between it counts for nobody else, least of all for who was read before them.
 */
@Serializable
data class SaidOf(val kind: String? = null, val same: Boolean? = null, val back: String? = null, val of: String? = null) {
    companion object {
        /** [back] to one that is empty. */
        const val NEW = ""
    }
}

@Serializable
data class HistoryIndex(
    val now: String = "",
    val all: List<History> = emptyList(),
    val said: SaidOf? = null,
    val follow: AskedFollow? = null,
    /**
     * Each person's own id in the source's record (`SourceRecord.shown`: whom what was said of a pump is about), by [Whom.key], as they came
     * to be shown. Another person never has it, and who comes back has it again.
     */
    val shown: Map<String, String> = emptyMap(),
    /** The id of who was shown last. */
    val person: String = "",
) {
    /**
     * With [whom] as who shows from now on. [same]: what was said of them and of who was here before; [record]: the id the record has. They
     * are one person, with one id, only when somebody said so and the record still has it: a follow that started or left names its own
     * wearer, whatever was said.
     */
    fun shows(
        whom: Whom,
        same: Boolean?,
        record: String,
    ): HistoryIndex {
        // one person until now, and somebody said that they aren't: whose of them what was said is about nobody knows, so the id is nobody's
        val apart = same == false && person.isNotEmpty() && shown[whom.key] == person
        val left = if (apart) shown.filterValues { it != person } else shown
        val id = person.takeIf { same == true && it.isNotEmpty() && record == it } ?: left[whom.key] ?: UUID.randomUUID().toString()
        return copy(shown = left + (whom.key to id), person = id)
    }

    /** What was said that counts for [whom], read through [kind]; null = nobody known yet. */
    fun saidOf(
        kind: SourceKind,
        whom: Whom?,
    ) = said?.takeIf { (it.kind == null || it.kind == kind.id) && (it.of == null || whom == null || it.of == whom.key) }

    /** Whose history is here, or what is read, is changing: what was said of it for a follow that waits holds no more. */
    fun changed() = copy(follow = follow?.takeIf { !it.done || it.mixed }?.copy(same = null))

    val current: History get() = all.first { it.id == now }
    val others: List<History> get() = all.filter { it.id != now }

    /** With the fence of the history here at [s]; null = as it is. */
    fun fenced(s: Long?) = if (s == null) this else with(current.copy(fenceS = s))

    /** The index with [h] in it, or as it is now. */
    fun with(h: History) = copy(all = all.filter { it.id != h.id } + h)

    /** An id no history here has or had a folder of. */
    fun free(folders: Collection<String>) = (((all.map { it.id } + folders).mapNotNull(String::toIntOrNull).maxOrNull() ?: 0) + 1).toString()
}

/** What [Histories.next] says is to be done before [Whom] is read. */
sealed interface Settle {
    /** The history that is open is theirs. */
    data object Stay : Settle

    /** [to] is theirs: it is opened. */
    data class Open(val to: HistoryIndex) : Settle
}

/**
 * Whose each history on this PC is (docs/67 "The histories"): one folder with its databases a person, and this index. **A folder never
 * becomes another's**, and nothing is copied, moved or emptied at a change of person; only [delete] takes one away. The index is
 * kept twice: with both lost, a new history begins and the ones there stay, of nobody known.
 */
class Histories(
    private val primary: StateStore<HistoryIndex>,
    private val backup: StateStore<HistoryIndex>,
    private val storage: DesktopStorage,
    private val clock: Clock,
    /** Whether the index is on the disk, tried once more if it isn't: Windows refuses to write a file that another program has open. */
    private val stored: suspend () -> Boolean = { true },
) {
    val data: Flow<HistoryIndex> = combine(primary.data, backup.data) { p, b -> p.takeIf { it.now.isNotEmpty() } ?: b }

    suspend fun now() = data.first()

    /** One change at a time: each reads the index and writes what came of it, so two at once would undo each other's. */
    private val turn = Mutex()

    /** The history that the disk says is the one here: a start opens it, whatever is said in memory. It is never deleted. */
    @Volatile private var named = ""

    /** Before the databases open. */
    suspend fun open() {
        var i = now()
        named = i.now
        val folders = storage.histories()
        // written before its folder was made, or its folder came without a word of it: nothing is left out of the list
        for (f in folders) if (i.all.none { it.id == f }) i = i.with(History(f))
        if (i.all.none { it.id == i.now }) i.free(folders).let { new -> i = i.with(History(new)).copy(now = new) }
        save(i)
        storage.history = i.now
    }

    private suspend fun save(i: HistoryIndex) {
        primary.update { i }
        backup.update { i }
        if (stored()) named = i.now
    }

    /** Whether the index is on the disk; waits a moment for a program that has it open. */
    private suspend fun noted(): Boolean {
        repeat(TRIES) { n ->
            if (n > 0) delay(AGAIN_MS)
            if (stored()) {
                named = now().now
                return true
            }
        }
        return false
    }

    suspend fun update(change: (HistoryIndex) -> HistoryIndex) = turn.withLock { save(change(now())) }

    /** [History.leaving] of the history here, on the disk before anything else is done; a disk that goes on refusing keeps nobody from leaving. */
    suspend fun leaves(keep: Boolean?) {
        turn.withLock {
            save(now().let { it.with(it.current.copy(leaving = keep)) })
            noted()
        }
    }

    /**
     * What is to be done before source [kind] is read: [whom] it reads, null = nobody yet. The answer that waits ([HistoryIndex.said])
     * counts once: *the same person* joins them to the history that is here, *someone else* parts them from it, also when it was read
     * through the same account or site ([SaidOf.of]). Without one they go where they were before, else beside what is here.
     */
    suspend fun next(
        kind: SourceKind,
        whom: Whom?,
    ): Settle = turn.withLock { settled(kind, whom) }

    private suspend fun settled(
        kind: SourceKind,
        whom: Whom?,
    ): Settle {
        val i = now()
        val here = i.current
        val said = i.saidOf(kind, whom)
        said?.back?.let { id ->
            if (id == SaidOf.NEW) return new(i, kind, whom)
            if (id != i.now && i.all.any { it.id == id }) return Settle.Open(i.copy(now = id, said = null))
        }
        if (said?.same == true) {
            if (whom != null) save(i.copy(all = i.all.map { it.copy(people = it.people - whom.key) }, said = null).with(here.readBy(whom)))
            return Settle.Stay
        }
        val parted = said?.same == false && (whom == null || here.kind != kind.id || said.of == whom.key)
        val all = if (parted && whom != null && whom.key in here.people) i.with(here.copy(people = here.people - whom.key)) else i
        val theirs = whom?.let { w -> all.all.firstOrNull { w.key in it.people } }
        return when {
            theirs != null && theirs.id == i.now -> Settle.Stay.also { save(i.copy(said = null).with(here.readBy(whom))) }

            theirs != null -> Settle.Open(all.copy(said = null).with(theirs.readBy(whom)).copy(now = theirs.id))

            // nobody's yet: what this PC logged while the source had no one to read is about who it reads now
            here.untaken && (whom == null || !parted) && (here.kind == null || here.kind == kind.id) -> {
                Settle.Stay.also { save(i.copy(said = null).with(if (whom != null) here.readBy(whom) else here.copy(kind = kind.id))) }
            }

            // the source has nobody to read, and nothing said that it is someone else's: what is here stays
            whom == null && (said == null || here.kind == kind.id) -> Settle.Stay

            else -> new(all, kind, whom)
        }
    }

    private fun new(
        i: HistoryIndex,
        kind: SourceKind,
        whom: Whom?,
    ): Settle {
        val new = History(i.free(storage.histories()), kind = kind.id)
        return Settle.Open(i.copy(said = null).with(if (whom != null) new.readBy(whom) else new).copy(now = new.id))
    }

    private fun History.readBy(w: Whom) = copy(people = people + w.key, kind = w.kind.id, name = w.name ?: name.takeIf { kind == w.kind.id }, at = clock.now().epochSecond)

    /** The history of [to] is the one here from now on: said on the disk first, then its files are the ones that open. */
    suspend fun open(to: HistoryIndex) =
        turn.withLock {
            save(to)
            // a disk that goes on refusing is no reason to show nobody's glucose: the one before stays until it is said there
            noted()
            storage.history = to.now
        }

    /** Takes [id], which isn't the one here, away for good; its databases are closed. */
    suspend fun delete(id: String): Boolean = turn.withLock { deleted(id) }

    /** [delete], as soon as it can go; false = it is the one here again, or gone already. */
    suspend fun deleteOnceItCan(id: String): Boolean {
        while (!delete(id)) {
            if (now().others.none { it.id == id }) return false
            delay(LATER_MS)
        }
        return true
    }

    private suspend fun deleted(id: String): Boolean {
        val i = now()
        if (id == i.now || i.all.none { it.id == id }) return false
        // a start would open it, empty, and what was logged since would be in none that is here
        if (id == named && !noted()) return false
        // first its files: one that can't go stays in the list
        if (!storage.delete(id)) return false
        val all = i.others.filter { it.id != id } + i.current
        // nor is anything known any more of who was in it alone
        save(i.copy(all = all, shown = i.shown.filterKeys { k -> all.any { k in it.people } }))
        return true
    }

    private companion object {
        /** Two seconds for a program that has the file open. */
        const val TRIES = 20
        const val AGAIN_MS = 100L
        const val LATER_MS = 15_000L
    }
}
