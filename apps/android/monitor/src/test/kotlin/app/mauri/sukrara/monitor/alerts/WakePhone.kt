// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.Headlines
import app.mauri.sukrara.alerts.PumpAlertKind
import java.util.TreeMap

/**
 * An iPhone as the looks see it: files that outlive both processes, and a system that rings by itself what was planned, also with
 * everything of Sukrara's asleep or dead. [nowMs] is its clock that never jumps; the one on the wall can ([offset]).
 */
internal class WakePhone(
    private val t0: Long,
    private val nowMs: () -> Long,
    /** Between any two steps of a look: where a process can be suspended, end, or be overtaken. */
    private val between: suspend (String) -> Unit = {},
    private val pauses: suspend (Long) -> Unit = {},
) : WakeShelf,
    WakeDevice {
    /** A ring that was heard, [s] seconds after [t0]. */
    data class Heard(
        val s: Long,
        val what: String,
        val ring: Ring,
        val planned: Boolean,
    )

    val heard = mutableListOf<Heard>()
    val files = TreeMap<Long, String>()
    var offset = 0L
    var zone = "UTC"

    /** Screen, as the last look left it, and what its sound was stopped of. */
    var standing = emptyList<Standing>()
    val stopped = mutableListOf<String>()

    /** The system refuses to ring now, or takes only so many of a plan. */
    var refuses = false
    var takes = Int.MAX_VALUE

    private class Pending(
        val ring: Ring,
        val atMs: Long,
    )

    private var plan = listOf<Pending>()
    val planned get() = plan.map { it.ring }
    private val rungIds = HashSet<String>()
    private val bySwift = HashSet<String>()

    private var boot = 1
    private var bootAt = 0L

    override fun now() = Moment(t0 + offset + nowMs() / 1000, nowMs() / 1000 - bootAt, "$boot", zone)

    /** The phone starts again; the system keeps what is planned. */
    fun restarts() {
        boot++
        bootAt = nowMs() / 1000
    }

    /** The newest look can't be read any more. */
    fun damages() {
        files[files.lastKey()] = "{"
    }

    /** What the system has rung by now. [before]: not what is due this very moment. */
    fun settle(before: Boolean = false) {
        val due = plan.filter { if (before) it.atMs < nowMs() else it.atMs <= nowMs() }.sortedBy { it.atMs }
        plan = plan - due.toSet()
        due.forEach { hear(it.ring, it.atMs / 1000, planned = true) }
    }

    private fun hear(
        ring: Ring,
        s: Long,
        planned: Boolean,
    ) {
        if (rungIds.add(ring.id)) heard += Heard(s, words(ring), ring, planned)
    }

    /** Swift rings the wearer's alert [e] before anything of Kotlin runs, if the last look's table lets it; its id, for [AlertWakes.look]. */
    fun swift(
        e: AlertEvent,
        anyway: Boolean = false,
    ): Set<String> {
        val hush =
            files
                .lastEntry()
                ?.value
                ?.let(AlertWakes::decode)
                ?.hush ?: Hushes()
        if (!anyway && !hush.rings(e, now().t)) return emptySet()
        val firing = e.toFiring(escalated = hush.takesEscalations)
        hear(Ring(e.k.group.wire, now().t, now().elapsed, firing = firing, id = Ring.of(e)), nowMs() / 1000, planned = false)
        bySwift += Ring.of(e)
        return setOf(Ring.of(e))
    }

    private fun words(r: Ring) =
        r.firing?.let { Headlines.english(it.kind, it.treated, it.escalated) }
            ?: PumpAlertKind.fromWire(r.slot)?.let(Headlines::pump)
            ?: if (r.slot == DueRing.SENSOR_ENDED) "Sensor ended" else "Set check"

    override suspend fun pause(ms: Long) = pauses(ms)

    override suspend fun ring(ring: Ring): Boolean {
        check(ring.id !in bySwift) { "Swift rang ${ring.id}, and it was told" }
        between("ring")
        settle(before = true)
        // the system is asked for this very time: one that is over never rings
        if (refuses || now().elapsed - ring.elapsed > LATE_S) return false
        hear(ring, nowMs() / 1000, planned = false)
        return true
    }

    override suspend fun stop(ids: Set<String>) {
        stopped += ids
    }

    override suspend fun show(standing: List<Standing>) {
        between("show")
        this.standing = standing
    }

    override suspend fun plan(
        rings: List<Ring>,
        at: Moment,
    ): Int {
        between("plan")
        settle(before = true)
        if (now().elapsed - at.elapsed >= AlertWakes.CRASHED_AFTER_S) return 0
        check(rings.size <= 64) { "iOS keeps 64, not ${rings.size}" }
        check(rings == rings.sortedBy { it.at }) { "a plan in order" }
        val kept = plan.associateBy { it.ring.id }
        val taken = rings.take(takes)
        plan =
            taken
                .map { r -> kept[r.id]?.let { Pending(r, it.atMs) } ?: Pending(r, (bootAt + r.elapsed) * 1000) }
        return taken.size
    }

    private companion object {
        const val LATE_S = 5L
    }

    override suspend fun all(): List<Pair<Long, String>> {
        between("read")
        return files
            .descendingMap()
            .entries
            .take(3)
            .map { it.key to it.value }
    }

    override suspend fun put(
        rev: Long,
        look: String,
    ): WakeShelf.Put {
        between("claim")
        if (rev in files) return WakeShelf.Put.TAKEN
        files[rev] = look
        return WakeShelf.Put.DONE
    }

    override suspend fun replace(
        rev: Long,
        look: String,
    ) {
        between("confirm")
        files[rev] = look
    }
}
