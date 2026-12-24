// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import app.mauri.sukrara.core.model.GlucoseUnit

/**
 * A Dexcom app's posts → readings (contracts/sources/dexcom-app/readings.json, docs/56 D12, D13). The notification doesn't
 * say when its glucose was measured, the app posts it again every 30 s, and it may keep the last number while the sensor is
 * out of range. So a post is a reading only when its number is another one than the number before it, watched arriving; its
 * time is the post's. The same number again is never a new reading. The first number after connecting ([connect]), or one
 * in another unit, is held: how old it is isn't known. So is the first one after more than [ALIVE_S] without a post, or after a
 * time in which nobody read them ([forget]). Another number within [REVISE_S] of a reading corrects that one.
 *
 * Fed in the order the posts come ([post]). [state] carries it over a restart; what shows then may be old, so a new one
 * starts as after a [connect].
 */
class DexcomReadings(
    state: State = State(),
) {
    /** What is kept between posts: the number shown and its unit, the last reading (its time, mg/dL, rate), the newest post's time. */
    data class State(
        val shown: Int? = null,
        val shownUnit: GlucoseUnit? = null,
        val lastT: Long? = null,
        val lastMgdl: Int? = null,
        val lastRate: Double? = null,
        val postT: Long? = null,
    )

    /** What a post did (readings.json `did`). */
    enum class Did(
        val id: String,
    ) {
        /** A number of unknown age: no reading. */
        Held("held"),

        /** The number that was there already. */
        Same("same"),

        Reading("reading"),

        /** The last reading's number or arrow, corrected: its time stays. */
        Revised("revised"),

        /** No glucose in it. */
        None("none"),

        /** Older than the newest one: skipped. */
        Older("older"),
    }

    /** A glucose at [t] (epoch s) with the sensor's [rate] (mg/dL/min, null for HI, LO and no arrow). */
    data class Glucose(
        val t: Long,
        val mgdl: Int,
        val rate: Double? = null,
    )

    /**
     * What came of a post: a [reading] (new, or the last one again with the same time and other numbers), or a held number
     * that isn't the last reading's ([unsure]): for the alert engine alone, which judges it for a low (alerts SPEC §1 "A
     * number of unknown age"), never stored, drawn or sent.
     */
    data class Step(
        val did: Did,
        val reading: Glucose? = null,
        val unsure: Glucose? = null,
    )

    private var s = state

    /** What is shown was posted under this connection. */
    private var fresh = false

    /** The next post is the first of this connection: it may be one from before, handed again. */
    private var handed = true

    /** What to keep for a restart. */
    val state: State get() = s

    /** The number shown is a held one, not the last reading's (health.json `held`). */
    val holding: Boolean get() = s.shown != null && s.shown != s.lastMgdl

    /** The listener (re)connects: what it hands next may be old. */
    fun connect() {
        fresh = false
        handed = true
    }

    /** They are read again after a time in which nobody did: nothing from before is known, also not that a number is the same. */
    fun forget() {
        s = State()
        connect()
    }

    /** A post at [t] (epoch s) that says [r]. */
    fun post(
        t: Long,
        r: DexcomReading,
    ): Step {
        val again = handed
        handed = false
        s.postT?.let { newest ->
            val back = newest - t
            if (back >= 0 && (back <= CLOCK_BACK_S || (again && back < HANDED_BACK_S))) return Step(Did.Older)
            // the phone's clock went back, or nobody saw what it showed for long: nothing before compares
            if (back >= 0 || -back > ALIVE_S) {
                s = State()
                fresh = false
            }
        }
        s = s.copy(postT = t)
        val mgdl = r.mgdl
        if (!r.state.glucose || mgdl == null) return Step(Did.None)
        val before = s
        // HIGH and LOW come without a unit: the one shown before stays
        val unit = if (r.state == DexcomState.Value) r.unit else before.shownUnit
        val changed = mgdl != before.shown
        val known = before.shown != null && (unit == null || before.shownUnit == null || unit == before.shownUnit)
        val watched = fresh
        s = s.copy(shown = mgdl, shownUnit = unit)
        fresh = true
        if (!known || (changed && !watched)) {
            return Step(Did.Held, unsure = Glucose(t, mgdl).takeIf { mgdl != before.lastMgdl })
        }
        val rate = if (r.state == DexcomState.Value) r.arrow?.let { DexcomApps.RATES[it] } else null
        val lastT = before.lastT
        // a held number posted again corrects nothing: only one seen changing, or the reading's own with its arrow
        val otherArrow = !changed && mgdl == before.lastMgdl && rate != null && rate != before.lastRate
        return when {
            lastT != null && t - lastT < REVISE_S && (changed || otherArrow) -> {
                s = s.copy(lastMgdl = mgdl, lastRate = rate)
                Step(Did.Revised, reading = Glucose(lastT, mgdl, rate))
            }

            !changed -> {
                Step(Did.Same)
            }

            else -> {
                s = s.copy(lastT = t, lastMgdl = mgdl, lastRate = rate)
                Step(Did.Reading, reading = Glucose(t, mgdl, rate))
            }
        }
    }

    companion object {
        /** Another number this soon after a reading corrects it (s): half a slot of the sensor (dedup.json `slot_s`). */
        const val REVISE_S = 150L

        /** A post older than the newest one by more than this (s): the phone's clock was set back (alerts SPEC §1 "The clock"). */
        const val CLOCK_BACK_S = 60L

        /** The first post after connecting may be older by less than this (s): the listener hands again what shows. */
        const val HANDED_BACK_S = 600L

        /** How long a post counts as a sign that the app works (s): after a longer silence nothing from before is known. */
        const val ALIVE_S = 720L
    }
}
