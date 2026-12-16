// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import app.mauri.sukrara.core.model.omnipod.Omnipod5Reading
import app.mauri.sukrara.core.model.omnipod.Omnipod5State
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SuspendWhy
import kotlinx.serialization.Serializable

/** The status line as last read: its post's time, the mode (null = a word the app lacks), its word, active insulin. */
@Serializable
data class Omnipod5Status(
    val t: Long,
    val mode: String? = null,
    val modeWord: String? = null,
    val iob: Double? = null,
    val noPod: Boolean = false,
    val activity: Boolean = false,
)

/** A mode running since [since], with the app's word for it. */
@Serializable
data class Omnipod5Seen(
    val since: Long,
    val name: String? = null,
)

/**
 * One of the pump's alarms from an Omnipod 5 post: the notification's [key], the alarm [kind] (an `AlarmKind` id;
 * `other` = generic), the app's [title], raised at the post's time [t], [cleared] when the post went (null = showing).
 */
@Serializable
data class Omnipod5Alarm(
    val key: String,
    val kind: String,
    val title: String? = null,
    val t: Long,
    val cleared: Long? = null,
)

/** What the Omnipod 5 source keeps (typed state file `omnipod5`): the status, the modes running, the alarms of a day. */
@Serializable
data class Omnipod5Memory(
    val status: Omnipod5Status? = null,
    val modes: Map<String, Omnipod5Seen> = emptyMap(),
    val alarms: List<Omnipod5Alarm> = emptyList(),
    /** The newest post read (epoch s), 0 = none. */
    val lastPostS: Long = 0,
    /** The version whose words loaded ("" = none yet) and whether they were enough to read it. */
    val version: String = "",
    val wordsOk: Boolean? = null,
    /** When the app all this is of was installed (ms), 0 = not seen yet. */
    val installedAt: Long = 0,
)

/**
 * Omnipod 5's posts → THE pump model (docs/54 I4, docs/50 "In Sukrara" I4). Pure: each call takes the memory and gives
 * the update for the hub and the memory after it. The status line's mode is the automation (Automated, Limited, Manual;
 * Limited and Manual also as modes, Activity as less insulin), its active insulin the pump's (counting delivered basal
 * and boluses, never below 0). No rate, no doses, no live bolus: the card's neutral shape. The alarms are rows by kind
 * and post time, cleared when their post goes; the status's alarm is the newest open one (a generic one only alone).
 */
object Omnipod5Pump {
    const val ID = "omnipod5"

    /** Alarms kept this long after they ended. */
    const val KEEP_S = 86_400L

    /** Omnipod 5's Activity raises the target to 150 mg/dL (docs/53 §1.2). */
    const val ACTIVITY_TARGET_MGDL = 150.0

    private val ORDER = listOf(ModeKind.Limited, ModeKind.Manual, ModeKind.Less)

    /** The alarms that stop insulin (Omnipod 5's hazard alarms and a pause that ran out): stopped while they show. */
    val STOPPING = setOf(AlarmKind.Occlusion, AlarmKind.DeliveryStopped, AlarmKind.InsulinEmpty, AlarmKind.PodExpired)

    /**
     * Who the source is to the hub: an app on this phone, read as it posts. The status line reposts when it changes,
     * about every 5 min while active insulin moves (unverified: a capture will say).
     */
    val INFO =
        PumpSourceInfo(
            id = ID,
            model = "omnipod_5",
            algorithm = PumpAlgorithm.Pump,
            caps =
                PumpCaps(
                    liveRate = false,
                    separatesAutoBoluses = false,
                    sendsIob = true,
                    sendsMinus = false,
                    sendsMax = false,
                    liveBolus = false,
                ),
            rank = PumpRank.PhoneApp,
            everyS = 300,
            delayS = 0,
        )

    /** A status line [r] posted at [t]. */
    fun status(
        m: Omnipod5Memory,
        r: Omnipod5Reading,
        t: Long,
    ): Pair<PumpUpdate, Omnipod5Memory> {
        val noPod = r.state == Omnipod5State.NoPod
        val s = Omnipod5Status(t, r.mode, r.modeWord, r.iob, noPod, r.activity)
        val want = LinkedHashMap<ModeKind, Omnipod5Seen>()
        when {
            noPod -> {
                Unit
            }

            // a word the app lacks: the modes stay as they were
            r.mode == null -> {
                for (k in listOf(ModeKind.Limited, ModeKind.Manual)) m.modes[k.id]?.let { want[k] = it }
            }

            r.mode == "limited" -> {
                want[ModeKind.Limited] = Omnipod5Seen(t, r.modeWord)
            }

            r.mode == "manual" -> {
                want[ModeKind.Manual] = Omnipod5Seen(t, r.modeWord)
            }
        }
        if (r.activity) want[ModeKind.Less] = Omnipod5Seen(t)
        val modes = HashMap<String, Omnipod5Seen>()
        val rows = ArrayList<PumpMode>()
        for (kind in ORDER) {
            val had = m.modes[kind.id]
            val now = want[kind]
            if (now != null) {
                val seen = now.copy(since = had?.since ?: now.since)
                modes[kind.id] = seen
                rows += mode(kind, seen, null)
            } else if (had != null) {
                rows += mode(kind, had, t)
            }
        }
        val next = m.copy(status = s, modes = modes, lastPostS = maxOf(m.lastPostS, t))
        val u = update(next, t)
        return u.copy(modes = rows + u.modes.filter { it.kind == ModeKind.Stopped }) to next
    }

    /** An alarm (or a generic one) posted as [key] at [t]; the same key's open alarm of the same kind stays as it was. */
    fun alarm(
        m: Omnipod5Memory,
        key: String,
        kind: AlarmKind,
        title: String?,
        t: Long,
    ): Pair<PumpUpdate, Omnipod5Memory> {
        val same = m.alarms.any { it.key == key && it.cleared == null && it.kind == kind.id }
        val alarms =
            if (same) {
                m.alarms
            } else {
                m.alarms.map { if (it.key == key && it.cleared == null) it.copy(cleared = t) else it } +
                    Omnipod5Alarm(key, kind.id, title, t)
            }
        val next = m.copy(alarms = pruned(alarms, t), lastPostS = maxOf(m.lastPostS, t))
        return update(next, t) to next
    }

    /** The open alarms posted as one of [keys] ended at [t] (their post went); null = nothing changed. */
    fun cleared(
        m: Omnipod5Memory,
        t: Long,
        gone: (String) -> Boolean,
    ): Pair<PumpUpdate, Omnipod5Memory>? {
        if (m.alarms.none { it.cleared == null && gone(it.key) }) return null
        val next = m.copy(alarms = pruned(m.alarms.map { if (it.cleared == null && gone(it.key)) it.copy(cleared = t) else it }, t))
        return update(next, t) to next
    }

    /** Everything [m] says now, for the hub (the source's first update, and each one after with its changes). */
    fun update(
        m: Omnipod5Memory,
        now: Long,
    ): PumpUpdate {
        val s = m.status
        val alarms = m.alarms.map { PumpAlarm(AlarmKind.of(it.kind) ?: AlarmKind.Other, it.title, it.t, it.cleared) }
        val open = alarms.filter { it.cleared == null }
        val alarm = (open.filter { it.kind != AlarmKind.Other }.ifEmpty { open }).maxWithOrNull(compareBy({ it.t }, { it.kind.id }))
        val t = s?.t ?: alarms.maxOfOrNull { it.cleared ?: it.t } ?: return PumpUpdate()
        val automation =
            s?.takeIf { !it.noPod }?.let {
                val state =
                    when (it.mode) {
                        "automated" -> Automation.Automatic
                        "limited" -> Automation.Limited
                        "manual" -> Automation.Manual
                        else -> Automation.Unknown
                    }
                PumpAutomation(state, it.modeWord, m.modes[ModeKind.Limited.id]?.since ?: m.modes[ModeKind.Manual.id]?.since, it.t)
            }
        // an alarm that stops insulin: stopped by the pump while its post shows (the pod is changed after it)
        val stop = open.filter { it.kind in STOPPING }.minByOrNull { it.t }
        val delivery =
            stop?.let { PumpDeliveryNow(DeliveryKind.Suspended, SuspendWhy.Fault, t = it.t) }
                ?: automation
                    ?.takeIf { it.state == Automation.Automatic || it.state == Automation.Limited }
                    ?.let { PumpDeliveryNow(DeliveryKind.Automated, t = it.t) }
        val iob = s?.iob?.let { PumpIob(it, IobCounts.Delivered, s.t) }
        val status =
            PumpStatus(
                t = t,
                model = INFO.model,
                algorithm = PumpAlgorithm.Pump,
                automation = automation,
                delivery = delivery,
                iob = iob,
                alarm = alarm,
            )
        return PumpUpdate(
            status = status,
            iob = listOfNotNull(iob?.let { IobPoint(it.t, it.units) }),
            modes =
                m.modes.mapNotNull { (k, seen) -> ModeKind.of(k)?.let { mode(it, seen, null) } } +
                    alarms.filter { a -> a.kind in STOPPING && a.cleared.let { it == null || now - it < KEEP_S } }.map {
                        mode(ModeKind.Stopped, Omnipod5Seen(it.t), it.cleared)
                    },
            alarms = alarms.filter { a -> a.cleared.let { it == null || now - it < KEEP_S } },
        )
    }

    private fun pruned(
        alarms: List<Omnipod5Alarm>,
        now: Long,
    ) = alarms.filter { it.cleared == null || now - it.cleared < KEEP_S }

    private fun mode(
        kind: ModeKind,
        s: Omnipod5Seen,
        end: Long?,
    ) = PumpMode(
        id = "$ID-${kind.id}-${s.since}",
        kind = kind,
        name = s.name,
        target = ACTIVITY_TARGET_MGDL.takeIf { kind == ModeKind.Less },
        start = s.since,
        end = end,
        by =
            when (kind) {
                ModeKind.Limited -> ModeBy.Automation
                ModeKind.Stopped -> ModeBy.Pump
                else -> ModeBy.Person
            },
    )
}
