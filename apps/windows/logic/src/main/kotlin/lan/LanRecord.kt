// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco.lan

import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.secure.SecretName
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.sensor.juggluco.JugglucoTurns
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * One person whose Juggluco is read (#323). Juggluco says neither whose phone it is on nor a name of its own, only its sensors' names:
 * a person is the [sensors] read as theirs. A new sensor of theirs is in the same Juggluco as the one before.
 */
@Serializable
data class LanPerson(
    val sensors: Set<String> = emptySet(),
    /** A moment they were read at (epoch s): their phone still has the sensor of then, whatever it reads now. 0 = never read. */
    val seenS: Long = 0,
    /** The sensor whose readings count, or the phone's address when it names none; "" = no reading yet. */
    val reads: String = "",
    /** Whose readings counted while Juggluco read two sensors at once (#374). */
    val turns: JugglucoTurns = JugglucoTurns(),
    /** How far back Juggluco's history was read (#299). */
    val fill: FillMemory = FillMemory(),
    /** The days this computer was away that are still to be read; null = none. */
    val missed: LanMissed? = null,
    /** The phone read last names no sensor: it is known only by its readings, once they are here ([seenS] is 0 until then). */
    val unnamed: Boolean = false,
) {
    /** Their phone names no sensor and nothing of it is here yet: only its address says that it is theirs. */
    val untold: Boolean get() = unnamed && seenS == 0L

    /** The person said that the phone with [found] is theirs. One that names none is so when it is read, whoever's sensors were read before. */
    fun joined(found: Set<String>) = copy(sensors = sensors + found, unnamed = found.isEmpty(), seenS = if (found.isEmpty()) 0 else seenS)

    /** The person said that the phone with [found] is somebody else's. */
    fun parted(found: Set<String>) =
        copy(
            sensors = sensors - found,
            turns = if (turns.serial in found) JugglucoTurns() else turns,
            reads = if (reads in found) "" else reads,
        )
}

/** What is missing between two moments (epoch s): read from [toS] back to [fromS]. */
@Serializable
data class LanMissed(
    val fromS: Long,
    val toS: Long,
)

/** Another Juggluco, with none of the sensors of whoever is read: nothing of it is read until the person says whose it is. */
@Serializable
data class LanStranger(
    val address: String,
    val sensors: Set<String>,
    /** The person chose it: only they end its question, never whoever is read answering again. */
    val chosen: Boolean = false,
) {
    /** What a *Cancel* about it is remembered by: one that names no sensor has only its address. */
    val names: Set<String> get() = sensors.ifEmpty { setOf(address) }
}

/** What is kept of the phones with Juggluco on this network. */
@Serializable
data class LanRecord(
    /** The phone the person chose, or where it was found again since; "" = none. */
    val address: String = "",
    /** Whom it is of, one of [people]; "" = nobody's yet. */
    val read: String = "",
    val people: Map<String, LanPerson> = emptyMap(),
    val waits: LanStranger? = null,
    /** The person chose [address] and nothing says that it is of whom is read: only their answer goes on from there, never a look. */
    val picked: Boolean = false,
    /** The sensors ([LanStranger.names]) of a phone the person didn't want to answer about: it isn't asked about by itself again. */
    val declined: Set<String> = emptySet(),
) {
    val person: LanPerson get() = people[read] ?: LanPerson()

    /** The person said no to the one that waits. */
    val refused: Boolean get() = waits?.names.orEmpty().any { it in declined }

    /** The one other person who has any of [sensors], when there is only one, and none of [not]. */
    fun other(
        sensors: Set<String>,
        not: Set<String> = emptySet(),
    ): String? = people.filter { (key, p) -> key != read && key !in not && p.sensors.any { it in sensors } }.keys.singleOrNull()

    /**
     * Into whose history the phone with [sensors] is read. [same]: the person said that the history that is here goes on with it, or
     * that it is somebody else's; null = nobody was asked. [here]: the keys of whom that history is; [read] may be another's, from
     * before another source was read. [theirs]: it is [read]'s phone.
     */
    fun whom(
        sensors: Set<String>,
        theirs: Boolean,
        same: Boolean?,
        here: Set<String>,
    ): String =
        when (same) {
            true -> read.takeIf { it in here } ?: here.firstOrNull()
            false -> read.takeIf { theirs && it.isNotEmpty() && it !in here } ?: other(sensors, not = here)
            null -> read.ifEmpty { other(sensors) }
        } ?: newKey()

    /** The phone with [sensors] is none of [those]' any more: the person said so. */
    fun parted(
        those: Set<String>,
        sensors: Set<String>,
    ) = copy(people = people.mapValues { (key, p) -> if (key in those) p.parted(sensors) else p })

    fun with(
        key: String,
        change: (LanPerson) -> LanPerson,
    ) = copy(people = people + (key to change(people[key] ?: LanPerson())))

    /** Without what is known of [gone]: their history was deleted. */
    fun without(gone: Set<String>) = copy(people = people - gone, read = if (read in gone) "" else read)

    companion object {
        /** A key nobody has or had: one used again could open somebody else's history. */
        fun newKey(): String = UUID.randomUUID().toString()
    }
}

/** Whose a phone is ([whose]). */
sealed interface LanWhose {
    /** Theirs, with these sensors. */
    data class Theirs(
        val sensors: Set<String>,
    ) : LanWhose

    /** It has no reading yet: nothing says whose it is. */
    data object Unsaid : LanWhose

    data class Another(
        val sensors: Set<String>,
    ) : LanWhose
}

/**
 * Whether the phone that answered with [page] is this person's. [waits]: the one that is known not to be. [older] = what it has from
 * before a moment (epoch s); [same] = those are the readings stored here. Null = it didn't say.
 */
suspend fun LanPerson.whose(
    page: LanPage,
    waits: LanStranger?,
    older: suspend (Long) -> LanPage?,
    same: suspend (LanPage) -> Boolean,
): LanWhose? {
    if (page.sensors.any { it in sensors }) return LanWhose.Theirs(page.sensors)
    if (page.readings.isEmpty() && page.sensors.isEmpty()) return LanWhose.Unsaid
    // the first one that is read is whose it is said to be
    val first = seenS == 0L && (if (unnamed) page.sensors.isEmpty() else sensors.isEmpty())
    if (first) return LanWhose.Theirs(page.sensors)
    // one that names none can't be told from another that names none
    if (waits != null && page.sensors.isNotEmpty() && waits.sensors.containsAll(page.sensors)) return LanWhose.Another(waits.sensors)
    // a new sensor: the same phone still has the one read before, at the time it was read
    val then = older(seenS + 1) ?: return null
    val all = page.sensors + then.sensors
    // read by a Juggluco that didn't name them: its readings are the ones here. Whoever's sensors are known has a phone that names them
    val theirs = all.any { it in sensors } || ((unnamed || sensors.isEmpty()) && same(then))
    return if (theirs) LanWhose.Theirs(all) else LanWhose.Another(all)
}

/**
 * The secret typed for a phone, until that phone is the one that is read: whoever is read meanwhile keeps their own. It is kept with
 * the phone's address and counts for no other. [secure]: a store of its own, for it has the name of the one that is read.
 */
class LanTypedSecret(private val secure: SecureStore) {
    /** [typed]: empty = it takes none; null = nothing was typed. */
    suspend fun keep(
        address: String,
        typed: String?,
    ) = if (typed == null) forget() else secure.write(NAME, "$address $typed".encodeToByteArray())

    /** Null = nothing was typed for [address]. */
    suspend fun of(address: String): String? =
        try {
            secure.read(NAME)?.decodeToString()?.takeIf { it.substringBefore(' ') == address }?.substringAfter(' ')
        } catch (_: SecretUnreadableException) {
            null // it is typed again
        }

    suspend fun forget() = secure.delete(NAME)

    private companion object {
        const val NAME = SecretName.JUGGLUCO
    }
}

/**
 * The [LanRecord], in two files, so that one damaged file never stops the glucose. [now] is what counts: a change is in it once it is
 * on the disk.
 */
class LanMemory(
    private val primary: StateStore<LanRecord>,
    private val backup: StateStore<LanRecord>,
) {
    private val turn = Mutex()
    private val state = MutableStateFlow(LanRecord())
    val now: StateFlow<LanRecord> = state.asStateFlow()

    /** Whose history the phone chosen is read into; "" = nobody's. */
    private val whose = MutableStateFlow("")
    val who: StateFlow<String> = whose.asStateFlow()

    suspend fun load() =
        turn.withLock {
            val none = LanRecord()
            set(primary.data.first().takeIf { it != none } ?: backup.data.first())
        }

    private fun set(r: LanRecord) {
        state.value = r
        whose.value = if (r.address.isEmpty()) "" else r.read
    }

    /** One change after the other, each whole: what asked for it may be ended meanwhile. */
    suspend fun update(change: (LanRecord) -> LanRecord) =
        withContext(NonCancellable) {
            turn.withLock {
                val next = change(state.value)
                if (next == state.value) return@withLock
                primary.update { next }
                backup.update { next }
                set(next)
            }
        }

    /** The fill's memory of the person at [key], who is still known. */
    fun fillOf(key: String): StateStore<FillMemory> =
        object : StateStore<FillMemory> {
            override val data: Flow<FillMemory> = now.map { it.people[key]?.fill ?: FillMemory() }.distinctUntilChanged()

            override suspend fun update(transform: (FillMemory) -> FillMemory) {
                // a connection that was ended says nothing more: it didn't fail
                currentCoroutineContext().ensureActive()
                this@LanMemory.update { r -> if (key in r.people) r.with(key) { it.copy(fill = transform(it.fill)) } else r }
            }
        }
}
