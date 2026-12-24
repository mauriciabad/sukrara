// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.platform.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The wearer's pump as the check needs it: she uses one, and when the set went in ([start], null = not known). */
data class PumpSetNow(
    val start: Long?,
)

/** What the check does (SPEC §9): ask (without sound when her *Alert sources* quiet highs), or take it away. */
sealed interface HighCheckEffect {
    data class Ask(
        val quiet: Boolean,
    ) : HighCheckEffect

    /** On screen again without sound after a restart (unless swiped away). */
    data object Resume : HighCheckEffect

    data object Clear : HighCheckEffect
}

/** The check as saved: asked in this high, up on screen, swiped away, when it asked, and its own recent readings. */
@Serializable
data class HighCheckState(
    val asked: Boolean = false,
    val up: Boolean = false,
    val seen: Boolean = false,
    val askedAt: Long = 0,
    val recent: List<AlertReading> = emptyList(),
)

/**
 * THE unexplained-high checklist (contracts/alerts/SPEC.md §9, docs/50 "Alerts and prompts"; the Mac's HighCheck the
 * same), pure: a pump wearer's high that isn't coming down some time after a bolus she gave, on a set past day 1, asks
 * once per high to check the site, the tubing and ketones. Never a dose. Runs on the wearer's own phone only.
 */
class HighCheck(
    saved: HighCheckState? = null,
) {
    private var st = saved ?: HighCheckState()

    /** Its notification is up now. */
    val showing: Boolean get() = st.up && !st.seen

    /** A new reading (an older one than the newest is kept too: it may be the reference a fall is read from). */
    fun reading(r: AlertReading) {
        val all = (st.recent.filter { it.t != r.t } + r).sortedBy { it.t }
        val newest = all.last().t
        st = st.copy(recent = all.filter { newest - it.t <= KEEP_S })
    }

    /** The clock was set back by [delta] s: what it keeps moves with it, as the alert engine's ([AlertEngine.shiftBack]). */
    fun shiftBack(delta: Long) {
        st = st.copy(askedAt = st.askedAt.shiftedBack(delta), recent = st.recent.map { it.shiftedBack(delta) })
    }

    /**
     * The rules at [now]: [s] this phone's alert settings, [pump] the wearer's pump (null = not a pump wearer, or not the
     * wearer's phone), [rapid] the times of the boluses she gave (rapid treatments: never an automatic dose, SPEC §2),
     * [muteAllUntil] this phone's Mute all, [zone] for the set's days.
     */
    fun evaluate(
        s: AlertSettings,
        pump: PumpSetNow?,
        rapid: List<Long>,
        muteAllUntil: Long,
        now: Long,
        zone: ZoneId,
    ): List<HighCheckEffect> {
        val out = mutableListOf<HighCheckEffect>()
        val r = st.recent.lastOrNull()?.takeIf { Rules.fresh(it, now) }
        if (pump == null || !s.on || !s.highCheck) {
            clear(out)
            return out
        }
        // the high is over: back under the high alert's threshold (or 250 when that is higher)
        if (r != null && !r.isHi && r.mgdl < minOf(s.rule(AlertKind.HIGH).threshold, HIGH_MGDL.toDouble())) {
            clear(out)
            st = st.copy(asked = false)
            return out
        }
        // she changed the set since it asked: that was the answer
        if (st.up && pump.start != null && pump.start > st.askedAt) clear(out)
        if (!st.asked && r != null && muteAllUntil <= now && due(r, pump, rapid, s, now, zone)) {
            st = st.copy(asked = true, up = true, seen = false, askedAt = now)
            out += HighCheckEffect.Ask(quiet = s.ring(AlertKind.HIGH) == AlertRing.SILENT)
        }
        return out
    }

    private fun due(
        r: AlertReading,
        pump: PumpSetNow,
        rapid: List<Long>,
        s: AlertSettings,
        now: Long,
        zone: ZoneId,
    ): Boolean {
        if (!r.isHi && r.mgdl < HIGH_MGDL) return false
        val bolus = rapid.filter { it <= now }.maxOrNull() ?: return false
        if (now - bolus < AFTER_S || now - bolus > WITHIN_S) return false
        if (falling(r) != false) return false
        val start = pump.start ?: return true
        val day = PumpDays.dayOf(now, s.night.toMin, zone) - PumpDays.dayOf(start, s.night.toMin, zone)
        return day >= FROM_DAY
    }

    /**
     * Whether the readings are coming down: the newest at least [FALL_MGDL] below the reading nearest [FALL_S] before
     * it (one taken 10–20 min before); null = no such reading (a gap): can't tell, so it waits.
     */
    private fun falling(r: AlertReading): Boolean? {
        val ref =
            st.recent
                .filter { r.t - it.t in FALL_FROM_S..FALL_TO_S }
                .minByOrNull { kotlin.math.abs(r.t - it.t - FALL_S) } ?: return null
        return r.mgdl <= ref.mgdl - FALL_MGDL
    }

    /** The person swiped it away: it stays away (it asks once per high). */
    fun seen() {
        st = st.copy(seen = true)
    }

    /** After a restart: still up, shown again without sound (unless swiped away). */
    fun resume(): List<HighCheckEffect> = if (showing) listOf(HighCheckEffect.Resume) else emptyList()

    /** Not the wearer's phone any more ("Start fresh", another person): it goes, nothing is kept. */
    fun clearAll(): List<HighCheckEffect> {
        val out = mutableListOf<HighCheckEffect>()
        clear(out)
        st = HighCheckState()
        return out
    }

    fun snapshot(): HighCheckState = st

    private fun clear(out: MutableList<HighCheckEffect>) {
        if (st.up) {
            if (!st.seen) out += HighCheckEffect.Clear
            st = st.copy(up = false, seen = false)
        }
    }

    companion object {
        /** At or above this (or a HI): ISPAD's 14 mmol/L, pump makers' and clinics' "unexplained 250" (SPEC §9). */
        const val HIGH_MGDL = 250

        /** Her newest bolus at least this long ago (rapid insulin works within 1–2 h: SPEC §9) … */
        const val AFTER_S = 90 * 60L

        /** … and at most this long ago (a rapid dose's action is over by then). */
        const val WITHIN_S = 4 * 3600L

        /** The set's day from which it asks: day 0 is the day it went in (contracts/pump "Set days"). */
        const val FROM_DAY = 2

        /** Coming down: at least this much lower than [FALL_S] before. */
        const val FALL_MGDL = 10
        const val FALL_S = 15 * 60L
        const val FALL_FROM_S = 10 * 60L
        const val FALL_TO_S = 20 * 60L

        /** The readings kept: enough for the fall. */
        const val KEEP_S = FALL_TO_S

        private val json =
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            }

        fun encode(s: HighCheckState): String = json.encodeToString(HighCheckState.serializer(), s)

        fun decode(text: String): HighCheckState? = runCatching { json.decodeFromString(HighCheckState.serializer(), text) }.getOrNull()
    }
}
