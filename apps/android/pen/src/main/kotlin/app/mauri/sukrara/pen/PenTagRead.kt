// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.util.Log
import app.mauri.sukrara.pen.opennov.NotAPenException
import app.mauri.sukrara.pen.opennov.PenRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** How a tag reached Sukrara, in the diagnostic log's words (#234: they tell a slow tap's causes apart). */
enum class PenWay(
    val words: String,
) {
    /** Android found it and opened Sukrara: after its own NDEF check, which a NovoPen fails by timing out. */
    Android("through Android"),

    /** Found again by [PenReadActivity] after Android's tag was lost. */
    SecondTry("second try"),

    /** Directly, on a page of Sukrara. */
    Open("Sukrara open"),

    /** Directly, while another read's result shows. */
    Moment("a read showing"),

    /** Directly, in Add treatment. */
    Dialog("Add treatment open"),
}

/** What came of a tag held to the phone. */
sealed interface TagRead {
    /** Nothing to say: not a pen, the pen just read and still there, or reading is off. */
    data object Nothing : TagRead

    /** It stopped answering before it said whether it is a pen: a pen that moved, or a bank card pulled away. */
    data object Lost : TagRead

    /** A pen: [state] says how it went, [feel] is the haptic for it. */
    data class Shown(
        val state: PenReadState,
        val feel: PenHaptics.Moment,
    ) : TagRead
}

/**
 * THE read of a tag held to the phone, for every way in ([PenWay]): one at a time, the read's states ([Pens.read]), its
 * haptics while it runs, the notification after it, and one line in the diagnostic log (never a dose, a serial number or
 * a card's id). A pen left on the phone after its read is found again whenever another window takes the reader over:
 * until [SAME_MS] after it was last there, or after its result left the screen ([resultLeft]), it is read without a
 * word, and only a dose it didn't have shows. So *Nothing new* never replaces the result it has just brought nor comes
 * up again and again while the pen lies there, and an injection given meanwhile is never missed.
 */
class PenTagRead(
    private val pens: Pens,
    private val notify: suspend (PenReadState) -> Unit,
    private val log: (String) -> Unit,
    private val elapsed: () -> Long,
    /** A read whose doses couldn't be saved (logcat; the diagnostic log's line only says that). */
    private val notSaved: (Throwable) -> Unit = { Log.e("SukraraPen", "pen read not applied", it) },
) {
    /** The exchange with the tag ([PenTag.read]); blocking. */
    fun interface Exchange {
        fun read(
            onSelected: () -> Unit,
            progress: (Float) -> Unit,
            stopBefore: (String) -> Long?,
        ): PenRead?
    }

    /** The pen read last: its clock and its newest dose then (its own seconds), and when it may last have been there. */
    private data class Last(
        val serial: String,
        val penNow: Long,
        val newest: Long,
        val at: Long,
    ) {
        /** Whether [read] of this pen has a dose it didn't have (or its clock started again: nothing tells then). */
        fun misses(read: PenRead) = read.penRelNow in 0 until penNow || read.doses.any { it.relTime > newest }
    }

    private val one = Mutex()

    @Volatile
    private var last: Last? = null

    /** The window with the last read's result left the screen: the pen may still lie there, and the next reader finds it. */
    fun resultLeft() {
        last = last?.copy(at = elapsed())
    }

    /**
     * [reading]: it is a pen, *Reading your pen…* can show. [check]: what is known of Android's own check of the tag.
     */
    suspend fun read(
        way: PenWay,
        exchange: Exchange,
        check: String? = null,
        feel: (PenHaptics.Moment) -> Unit = {},
        reading: () -> Unit = {},
    ): TagRead =
        one.withLock {
            val start = elapsed()
            val held = last?.takeIf { start - it.at < SAME_MS }
            var answered: Long? = null
            var shown = false
            var top = 0f

            fun show() {
                if (shown) return
                shown = true
                pens.startedReading()
                reading()
                feel(PenHaptics.Moment.Tap)
            }
            val res =
                withContext(Dispatchers.IO) {
                    runCatching {
                        exchange.read(
                            onSelected = {
                                answered = elapsed() - start
                                // just after a read it waits for the serial number: it may be the same pen
                                if (held == null) show()
                            },
                            progress = { p ->
                                if (shown) {
                                    pens.progressed(p)
                                    if (p > top) feel(PenHaptics.Moment.Segment)
                                    top = p
                                }
                            },
                            stopBefore = { serial ->
                                if (serial != held?.serial) show()
                                runBlocking {
                                    pens.reading(serial)
                                    pens.stopBefore(serial)
                                }
                            },
                        )
                    }
                }
            val error = res.exceptionOrNull()

            fun say(what: String) {
                val times = listOfNotNull(answered?.let { "answered after $it ms" }, "${elapsed() - start} ms in all")
                log("pen tap, ${(listOfNotNull(way.words, check) + what + times).joinToString(", ")}")
            }
            val read = res.getOrNull()
            when (PenTag.outcome(answered != null, error ?: if (read == null) NotAPenException() else null)) {
                PenTag.Outcome.NotPen -> {
                    say("not a pen")
                    TagRead.Nothing
                }

                PenTag.Outcome.Lost -> {
                    say("lost before it answered${(error as? LostTagException)?.let { " (${it.step.words}, ${it.why})" }.orEmpty()}")
                    TagRead.Lost
                }

                PenTag.Outcome.Failed -> {
                    say("broke off (${error?.javaClass?.simpleName})")
                    if (shown) return@withLock failed()
                    // the result on the screen stays, and the hand feels that this one wasn't read. Right after a read it is
                    // nearly always the pen just read, being lifted: only the click of a pen that touched, no failure
                    feel(if (held == null || start - held.at >= LIFTED_MS) PenHaptics.Moment.Failure else PenHaptics.Moment.Tap)
                    TagRead.Nothing
                }

                PenTag.Outcome.Pen -> {
                    if (read!!.serial == held?.serial && !held.misses(read)) {
                        say("the pen just read, nothing new")
                        last = held.copy(at = elapsed())
                        return@withLock TagRead.Nothing
                    }
                    show()
                    val result = applied(read)
                    // one that couldn't be saved is no read to leave alone: the same pen is read again at once. Nor is one that
                    // still asks: nothing of it is logged
                    val stage = (result as? TagRead.Shown)?.state?.stage
                    val kept = stage != null && stage != PenReadState.Stage.Failed
                    last =
                        if (kept && stage != PenReadState.Stage.Ask) {
                            Last(read.serial, read.penRelNow, read.doses.maxOfOrNull { it.relTime } ?: Long.MIN_VALUE, elapsed())
                        } else {
                            null
                        }
                    say(if (result is TagRead.Shown && !kept) "read, but it couldn't be saved" else "read")
                    result
                }
            }
        }

    private fun failed(): TagRead {
        pens.failed()
        return pens.read.value?.let { TagRead.Shown(it, PenHaptics.Moment.Failure) } ?: TagRead.Nothing
    }

    private suspend fun applied(read: PenRead): TagRead {
        val st =
            runCatching { pens.onRead(read) }
                .onFailure(notSaved)
                .getOrElse { return failed() } ?: return TagRead.Nothing
        // Settings › Insulin pens › *Notification after each read* (off by default)
        runCatching { notify(st) }
        val r = st.report
        val nothing = r != null && !r.first && r.created.isEmpty() && r.merged.isEmpty() && r.updated.isEmpty() && r.asked.isEmpty()
        return TagRead.Shown(st, if (nothing) PenHaptics.Moment.Nothing else PenHaptics.Moment.Success)
    }

    companion object {
        /** A pen found again this soon is still the same tap (Android's own check of it can take seconds). */
        const val SAME_MS = 8_000L

        /** A pen that breaks off this soon after a read, or after its result left, is the one just read, being lifted. */
        const val LIFTED_MS = 2_000L
    }
}
