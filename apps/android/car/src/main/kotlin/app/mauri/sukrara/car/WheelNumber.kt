// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.graph.WheelTitle
import app.mauri.sukrara.graph.valueOldAt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A number that may stand behind the wheel (docs/58 "Behind the wheel"). A real car keeps one picture for each title there, and brings it
 * back whenever the title comes again. So **a number only ever goes out with a title that no other number had, and a song's own title
 * only ever with the song's own cover**: whatever ends a number, its song's own title takes it away.
 */
data class WheelNumber(
    val mark: WheelMark,
    /** What the song's title gets ([WheelTitle]). */
    val stamp: String,
)

/** The newest reading whose number went out for behind the wheel: what the next one's title is held against, also after a restart. */
@Serializable
data class WheelMark(
    /** Its minute as the phone's clock writes it in a title, counted from 1970: the same one twice as summer time ends. */
    val minute: Long,
    /** Its second, and its value, mg/dL. */
    val t: Long,
    val mgdl: Int,
    /** Whose it is and from which source, as one number: a name isn't written down here. */
    val whose: Int,
    /** From when on it may not stand there, s: every surface strikes the first number of this minute then. */
    val until: Long,
)

/** Which number may go behind the wheel. Pure: the one place that decides it. */
object WheelRule {
    /**
     * [state]'s newest number, if it is current at [nowS] and its title is new after [last]'s; null = none, the song's own title and cover.
     * Titles only ever go forward: a minute before the last one's may have been another number's, and so may the same minute, unless it is
     * the same person's from the same source, not corrected since. Then the car may still have the first number of that minute, so the title
     * goes when that one does.
     */
    fun of(
        state: GlucoseState,
        nowS: Long,
        last: WheelMark?,
    ): WheelNumber? {
        val reading = state.latest ?: return null
        val t = reading.t.epochSecond
        // one from a clock that is ahead would be current for too long, and hold back all that come after it
        if (t > nowS + AHEAD_S) return null
        val oldAt = state.valueOldAt(nowS) ?: return null
        val minute =
            Math.floorDiv(
                reading.t
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime()
                    .toEpochSecond(ZoneOffset.UTC),
                60L,
            )
        val mark = WheelMark(minute, t, reading.mgdl, "${state.spec}|${state.name}".hashCode(), oldAt)
        val fits =
            when {
                last == null || minute > last.minute -> mark
                minute < last.minute || mark.whose != last.whose || nowS >= last.until -> null
                t < last.t || (t == last.t && mark.mgdl != last.mgdl) -> null
                else -> mark.copy(until = minOf(oldAt, last.until))
            }
        return fits?.let { WheelNumber(it, WheelTitle.stamp(t)) }
    }

    private const val AHEAD_S = 60L
}

/** The [WheelMark] of the last number that went out, kept for good. */
interface WheelMemory {
    val last: WheelMark?

    /** Writes [mark] down before its title goes out. False = it couldn't: no number goes out. */
    suspend fun keep(mark: WheelMark): Boolean
}

/** [WheelMemory] in the car's own record. Until [load] has read it, and if it can't be read, no number goes out. */
internal class StoredWheel(
    private val store: StateStore<CarRecord>,
) : WheelMemory {
    override var last: WheelMark? = UNKNOWN
        private set

    /** What is surely in the record. */
    private var written: WheelMark? = null

    suspend fun load() {
        written = tried(UNKNOWN) { store.data.first().wheel }
        last = written
    }

    override suspend fun keep(mark: WheelMark): Boolean {
        if (mark == written) return true
        // at once: nobody may take its title meanwhile
        last = mark
        return tried(false) {
            store.update { it.copy(wheel = mark) }
            written = mark
            true
        }
    }

    @Suppress("TooGenericExceptionCaught") // a full disk costs the number there, never the alerts beside it
    private suspend fun <T> tried(
        otherwise: T,
        work: suspend () -> T,
    ): T =
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Survived.report("car wheel", e)
            otherwise
        }

    private companion object {
        /** After every minute there is. */
        val UNKNOWN = WheelMark(Long.MAX_VALUE, 0, 0, 0, 0)
    }
}
