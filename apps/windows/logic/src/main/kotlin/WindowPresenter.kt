// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.monitor.alerts.AlertPresenter
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.alerts.DueRing
import app.mauri.sukrara.monitor.alerts.HighCheckPresenter
import app.mauri.sukrara.monitor.alerts.Rang
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * What the alert runtime shows, as messages: the windows' process posts the notification, plays its sound and answers each ring with
 * how it came out. No answer in time means that nobody heard it, and the rules ring again.
 */
class WindowPresenter(
    private val send: (ToWindow) -> Unit,
    private val because: (now: Long) -> Because?,
    private val now: () -> Long,
    /** What was said of a ring has changed: it was heard after all ([AlertRuntime.heardLate]), or it wasn't ([AlertRuntime.lostTurn]). */
    private val afterAll: (DueRing, heard: Boolean, how: String) -> Unit,
) : AlertPresenter, HighCheckPresenter {
    private val questions = AtomicInteger()

    /** The rings waiting for their answer, by `q`; and the last one of each slot. */
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<RangSo?>>()
    private val asked = ConcurrentHashMap<String, Int>()

    /** What each slot rang last, with its `q`: a second answer is still about it. */
    private val rung = ConcurrentHashMap<String, Pair<Int, DueRing>>()

    /** The alert each slot rings for, and since when (epoch s): its tries count from there. */
    private val since = ConcurrentHashMap<String, Pair<String, Long>>()

    /** What each slot shows: the kind a click or a swipe is about. */
    private val shown = ConcurrentHashMap<String, String>()

    /** The side whose *muted* note each slot shows. */
    private val muted = ConcurrentHashMap<String, String>()

    private fun unmuted(slot: String): Boolean = muted.remove(slot)?.also { send(Muted(it, null)) } != null

    fun kindIn(slot: String): String? = shown[slot]

    override fun show(
        firing: Firing,
        settings: AlertSettings,
        silent: Boolean,
        who: String?,
        relaxedMin: Int,
        now: Long,
    ) = ring(
        ringOf(firing, settings, silent, who).copy(
            relaxed = relaxedMin,
            canRelax = relaxedMin == 0 && settings.canRelax(firing.kind),
            because = if (firing.kind == AlertKind.NO_DATA) because(now) else null,
        ),
    )

    override fun showPlain(
        firing: Firing,
        settings: AlertSettings,
        silent: Boolean,
        who: String?,
    ) = ring(ringOf(firing, settings, silent, who))

    override fun showProblem(
        group: AlertGroup,
        kind: AlertKind,
        silent: Boolean,
    ) = ring(bare(group.wire, kind.wire, silent, alarm = true, who = null).copy(side = kind.side.wire))

    override fun showMuted(
        group: AlertGroup,
        side: Side,
        kind: AlertKind,
        until: Long,
        settings: AlertSettings,
        now: Long,
    ) {
        shown[group.wire] = kind.wire
        if (muted[group.wire] != side.wire) unmuted(group.wire)
        muted[group.wire] = side.wire
        send(Muted(side.wire, until))
    }

    override fun clear(group: AlertGroup) = clear(group.wire)

    override fun showPump(
        kind: PumpAlertKind,
        cause: PumpAlarm,
        who: String?,
        silent: Boolean,
    ) = ring(bare(kind.wire, cause.kind.id, silent, alarm = false, who).copy(at = cause.t))

    override fun clearPump(kind: PumpAlertKind) = clear(kind.wire)

    override fun showSensorEnded(
        who: String?,
        sure: Boolean,
        alarm: Boolean?,
        silent: Boolean,
    ) = ring(bare(DueRing.SENSOR_ENDED, DueRing.SENSOR_ENDED, silent || alarm == null, alarm == true, who).copy(sure = sure))

    override fun clearSensorEnded() = clear(DueRing.SENSOR_ENDED)

    /** Each question with an id of its own: closed, only that one stays away. */
    override fun ask(silent: Boolean) =
        ring(bare(HIGH_CHECK, HIGH_CHECK, silent, alarm = false, who = null).copy(id = "${UUID.randomUUID()}", side = Side.HIGH.wire))

    override fun clear() = clear(HIGH_CHECK)

    /**
     * After a start: the slots whose end the window can't tell by `alerts` (a pump's, *Sensor ended*, the checklist) and that aren't
     * up. What the process before this one showed there is over.
     */
    fun clearWhatEnded() =
        (PumpAlertKind.entries.map { it.wire } + DueRing.SENSOR_ENDED + HIGH_CHECK).filterNot(shown::containsKey).forEach { send(Clear(it)) }

    /** One time limit for all of a moment's rings: while they wait, the rules do nothing else. */
    override suspend fun prove(due: List<DueRing>): List<Rang> {
        val end = System.nanoTime() + ANSWER_MS * 1_000_000
        for (ring in due) asked[ring.slot]?.let { rung[ring.slot] = it to ring }
        return due.map { ring ->
            val q = asked[ring.slot]
            val left = ((end - System.nanoTime()) / 1_000_000).coerceAtLeast(1)
            val so = q?.let { waiting[it] }?.let { answer -> withTimeoutOrNull(left) { answer.await() } }
            q?.let(waiting::remove)
            when (so?.heard) {
                Heard.SUKRARA -> Rang(Rang.By.SUKRARA, RANG)
                Heard.WINDOWS -> Rang(Rang.By.ANDROID, BY_WINDOWS)
                Heard.NOBODY -> Rang(Rang.By.NOBODY, "not heard: ${so.why}", vibrated = so.why in AS_IT_IS_SET && triedLong(ring.slot))
                null -> Rang(Rang.By.NOBODY, "the window didn't answer")
            }
        }
    }

    /**
     * As this PC is set nothing comes out, and each try is one more banner: they end [TRIES_S] after the first, by the ring's own age and
     * however long the alert lasts. The runtime ends them as those of a phone that only vibrates, after [AlertRuntime.VIBRATES_MOST] more.
     */
    private fun triedLong(slot: String): Boolean {
        val first = since[slot]?.second ?: return false
        return now() - first !in 0 until TRIES_S - AlertRuntime.VIBRATES_MOST * 60
    }

    /**
     * The windows' process says how a ring came out: from the thread that reads, as the rules wait for it. A second answer to the same ring
     * says that it was heard later than anybody waits (speakers over Bluetooth, a PC that just woke), or that its turn behind another's
     * sound never came.
     */
    fun rang(so: RangSo) {
        if (waiting[so.q]?.complete(so) == true) return
        val ring = rung.values.firstOrNull { it.first == so.q }?.second ?: return
        when (so.heard) {
            Heard.SUKRARA -> afterAll(ring, true, "heard later: $RANG")
            Heard.WINDOWS -> afterAll(ring, true, "heard later: $BY_WINDOWS")
            Heard.NOBODY -> afterAll(ring, false, "not heard after all: ${so.why}")
        }
    }

    private fun clear(slot: String) {
        shown.remove(slot)
        rung.remove(slot)
        since.remove(slot)
        asked.remove(slot)?.let { waiting.remove(it)?.complete(null) }
        if (!unmuted(slot)) send(Clear(slot))
    }

    private fun ring(r: Ring) {
        shown[r.slot] = r.kind
        unmuted(r.slot)
        if (!r.sound) return send(r)
        since.compute(r.slot) { _, was -> was?.takeIf { it.first == r.id } ?: (r.id to now()) }
        val q = questions.incrementAndGet()
        // the rules wait for no answer to the checklist: it is asked, and that is all
        if (r.slot == HIGH_CHECK) return send(r.copy(q = q))
        waiting[q] = CompletableDeferred()
        asked.put(r.slot, q)?.let(waiting::remove)
        send(r.copy(q = q))
    }

    private fun bare(
        slot: String,
        kind: String,
        silent: Boolean,
        alarm: Boolean,
        who: String?,
    ) = Ring(
        id = slot,
        slot = slot,
        kind = kind,
        side = null,
        sound = !silent,
        alarm = alarm,
        escalated = false,
        treated = 0,
        n = 1,
        at = now(),
        threshold = null,
        reading = null,
        who = who,
        relaxed = 0,
        canRelax = false,
        because = null,
    )

    private fun ringOf(
        f: Firing,
        settings: AlertSettings,
        silent: Boolean,
        who: String?,
    ) = bare(f.kind.group.wire, f.kind.wire, silent, settings.rule(f.kind).alarm || f.escalated, who).copy(
        id = f.id,
        side = f.kind.side.wire,
        escalated = f.escalated,
        treated = f.treated,
        n = f.n,
        at = f.at,
        threshold = f.threshold,
        reading = f.reading?.let(::valueOf),
    )

    companion object {
        const val ANSWER_MS = 3_000L

        /** How long a ring that this PC keeps silent is tried again, from its first (s): as long as a reading is news. */
        const val TRIES_S = 15 * 60L

        /** Why nobody hears it: how this PC is set, not a fault that may pass. */
        private val AS_IT_IS_SET = setOf("muted", "no_device", "notifications_off")
        private const val RANG = "rang"
        private const val BY_WINDOWS = "rang, played by Windows"

        /** The unexplained-high checklist (SPEC §9). */
        const val HIGH_CHECK = "high_check"

        fun valueOf(r: AlertReading) = Value(r.t, r.mgdl, flagOf(r.mgdl), r.rate, r.arrowBand, null)

        fun flagOf(mgdl: Int) = if (GlucoseRange.isLo(mgdl)) "lo" else if (GlucoseRange.isHi(mgdl)) "hi" else null
    }
}
