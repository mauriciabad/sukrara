// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.CareLevel
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpFresh
import app.mauri.sukrara.core.model.pump.PumpList
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpPeak
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpTimeLeft
import app.mauri.sukrara.core.model.pump.PumpUsual
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SiteEntry
import app.mauri.sukrara.core.model.pump.SiteLook

/**
 * The active-insulin shape's body (Settings › Pump › Shape, not mirrored): the same states and layers, only the outline
 * differs (docs/50 "The active-insulin shape"; the Mac's `PumpShapeKind`).
 */
enum class PumpShapeKind(
    val id: String,
) {
    DROP("drop"),
    COOKIE("cookie"),
    ;

    companion object {
        fun of(id: String?): PumpShapeKind = entries.firstOrNull { it.id == id } ?: DROP
    }
}

/**
 * What the card's active-insulin shape shows: the renderer's pump input, decided by the caller from the pump hub
 * ([of]), so the renderer reads no store (docs/54 G1; the Mac's `PumpCard` the same). [t] = the pump data's own time
 * (struck separately from glucose); [iob] = the pump's own active insulin (null = no data); [sendsIob] false = the
 * source sends none (iLet: no shape); [rate] = what goes in now, u/h (null = no live rate: the neutral form); [usual] =
 * her usual, u/h (null under a day); [peak] = her typical daily peak (the fill's scale); [states] = the states that
 * take a header slot, most important first, with their times and the mode's own words ([PumpSlots] draws them);
 * [alarm] = the pump's alarm while not cleared (the action pills, [StatusBadge.pump]); [stale] = the age (s) from
 * which it is old (struck, "22m ago": [PumpFresh.staleAfterS]); [lost] = the age from which the shape says "no data"
 * ([PumpFresh.lostAfterS]); [chart] = what the chart draws under its plot ([PumpChart]: the stored active insulin, the
 * floor line; null = none); [automation] = the automation level the source said (null = it says none) and
 * [automationT] its own time (null = [t]): while it is automatic, unsaid, unknown or old, the pump corrects highs itself or may, so the card
 * hides *Take insulin* ([StatusBadge.card]); [parts] = the parts she looks after (the badge stack over the sensor
 * badge, [PumpBadges]); [iobT] = active insulin's own time when it came after the rest (null = [t]: [numberT]).
 */
data class PumpCard(
    val t: Long,
    val iob: Double?,
    val sendsIob: Boolean = true,
    val rate: Double?,
    val flow: PumpFlow = PumpFlow.Flowing,
    val usual: Double? = null,
    val peak: Double = PumpPeak.UNTIL_WEEK,
    val bolus: Bolus? = null,
    val extended: Extended? = null,
    val states: List<State> = emptyList(),
    val alarm: AlarmKind? = null,
    val stale: Long = PumpFresh.FLOOR_S,
    val lost: Long = PumpFresh.LOST_S,
    val chart: PumpChart? = null,
    val automation: Automation? = null,
    val automationT: Long? = null,
    val parts: List<Part> = emptyList(),
    val iobT: Long? = null,
) {
    /**
     * Active insulin's own time: [iobT] when it is newer than the rest ([t]), else [t]. It alone decides whether the
     * number is struck, gone or said old; the rate, the states and the bolus are live only by [t]. Last heard paused or
     * stopped, the number never stands alone as fresh: it ages with the pause, so an old pause is never just left out.
     */
    val numberT: Long
        get() =
            when (flow) {
                PumpFlow.Flowing, PumpFlow.Holding -> maxOf(t, iobT ?: t)
                PumpFlow.Paused, PumpFlow.PauseOver, PumpFlow.Stopped -> t
            }

    /**
     * The card with only the statuses she wants beside the glucose ([on], `pump.statusMetrics`): the others take no slot
     * and the shape doesn't wear them. Insulin stopped always stays, and so does [flow]: whatever is hidden, the shape
     * never shows insulin going in while it isn't.
     */
    fun showing(on: Set<OverrideKind>): PumpCard =
        copy(
            states = states.filter { it.kind in on || it.kind == OverrideKind.Stopped || it.kind == OverrideKind.PauseOver },
            bolus = bolus.takeIf { OverrideKind.Bolus in on },
            extended = extended.takeIf { OverrideKind.Extended in on },
        )

    /** The kinds of [states], most important first. */
    val overrides: List<OverrideKind> get() = states.map { it.kind }

    /**
     * A state that takes a header slot ([app.mauri.sukrara.core.model.pump.PumpOverride]): since when, its set end
     * (an end: a ring; none: a square), and a mode's own words: its [name] as her system says it ("Temp Target",
     * "Boost"), its [target] (mg/dL) and its [percent] of normal insulin (70, 135).
     */
    data class State(
        val kind: OverrideKind,
        val since: Long? = null,
        val end: Long? = null,
        val name: String? = null,
        val target: Double? = null,
        val percent: Double? = null,
    )

    /**
     * A part she looks after, as the badge stack shows it (docs/50 "Badges and parts"; [PumpBadges] decides the text,
     * the colour and the order): the set or pod's whole [days] left (day 0 = the day it went in), insulin left
     * ([units], or only [atLeast], ">50u") and its time, a battery's level ([pct]) and time, [charging]; [leftS] = time
     * left (s, null = not known); [alarm] = the pump's own level for it (its low / empty / expired alarm).
     */
    data class Part(
        val kind: PartKind,
        val look: SiteLook? = null,
        val days: Int? = null,
        val units: Double? = null,
        val atLeast: Double? = null,
        val pct: Double? = null,
        val charging: Boolean = false,
        val leftS: Long? = null,
        val alarm: CareLevel? = null,
    )

    /** A bolus going in: delivered of programmed (units), or only the share given ([percent], 0–100: AAPS's progress). */
    data class Bolus(
        val delivered: Double,
        val programmed: Double,
        val percent: Double? = null,
    ) {
        /** The ring's share: the percent said, else delivered of programmed. */
        val share: Double get() = percent?.let { it / 100.0 } ?: (delivered / kotlin.math.max(programmed, 0.01))
    }

    /**
     * An extended bolus's slow part still going in: its end (epoch s), its whole length (s) and its units (null =
     * unknown): what is still to come is the share of them its time left says.
     */
    data class Extended(
        val end: Long,
        val length: Long,
        val units: Double? = null,
    )

    companion object {
        /**
         * How far back (s) the treatments given to a card reach on every surface, however few hours its chart shows: the set she
         * wears was logged days ago, and insulin's time left counts a week of boluses (contracts/pump/README.md "The log a card
         * is given"). A shorter log gives another set and another time than home's (#443).
         */
        const val LOG_S = 31 * 86_400L

        /**
         * The card's pump input from the pump hub's [state] at [now] ([PumpState.now]: the rate and flow, her usual, her
         * typical peak, the overrides, the bolus now, the source's freshness, the parts); null = no pump source, or
         * nothing heard. [boluses] = her boluses (time, units) of the last 7 days: insulin's time left counts them in her
         * average daily dose.
         */
        fun of(
            state: PumpState,
            now: Long,
            params: PumpParams = PumpParams(),
            boluses: List<Pair<Long, Double>> = emptyList(),
            sites: List<SiteEntry> = emptyList(),
        ): PumpCard? {
            val src = state.source ?: return null
            val st = state.status ?: return null
            val n = state.now(now, params) ?: return null
            val b = n.bolus
            val stale = PumpFresh.staleAfterS(src.everyS, src.delayS)
            // a dual wave's slow part hasn't started: its whole length to come, from its end when the source says it
            val slow = b?.extMinutes?.takeIf { (b.extUnits ?: 0.0) > 0 && it > 0 }?.let { it * 60L }
            val extended =
                when {
                    b == null || slow == null -> null
                    b.phase == BolusPhase.Extended -> b.end?.let { Extended(it, slow, b.extUnits) }
                    b.phase == BolusPhase.Starting || b.phase == BolusPhase.Delivering -> Extended(b.end ?: (now + slow), slow, b.extUnits)
                    else -> null
                }
            return PumpCard(
                t = st.t,
                iob = n.iob?.units,
                iobT = n.iob?.t?.takeIf { it > st.t },
                sendsIob = src.caps.sendsIob,
                rate = n.rate.uh,
                flow = n.rate.flow,
                usual = n.usual,
                peak = n.peak,
                // a bolus with neither its dose nor its share (a follower of AAPS's: the wire carries no share) draws no ring
                bolus =
                    b
                        ?.takeIf { it.phase == BolusPhase.Starting || it.phase == BolusPhase.Delivering }
                        ?.takeIf { it.programmed != null || it.percent != null }
                        ?.let { Bolus(it.delivered ?: 0.0, it.programmed ?: 0.0, it.percent?.takeIf { _ -> it.programmed == null }) },
                extended = extended,
                states = n.overrides.map { o -> state(o.kind, o.since, o.end, n.modes, st.automation?.name) },
                alarm = n.alarm?.kind,
                stale = stale,
                lost = PumpFresh.lostAfterS(stale),
                chart = PumpFloor.chart(state, now),
                automation = st.automation?.state,
                automationT = st.automation?.t,
                parts = parts(state, now, params, boluses, sites),
            )
        }

        /**
         * The parts as the badge stack shows them (docs/50 "Badges and parts"; the Mac's `PumpCard.parts` the same): the
         * site's days (its type's life from the day it went in, [PumpDays]), insulin left with the sooner of her supply
         * at her average daily dose and its own life (a cartridge's, else a pod's), the pump's battery with its drop
         * since the part's start (a new or charged battery is full), the controller phone's battery; each with the
         * pump's own level from its uncleared alarms. Insulin's and the battery's time count from the status's own time.
         */
        fun parts(
            state: PumpState,
            now: Long,
            params: PumpParams = PumpParams(),
            boluses: List<Pair<Long, Double>> = emptyList(),
            sites: List<SiteEntry> = emptyList(),
        ): List<Part> {
            val st = state.status ?: return emptyList()
            val newest = HashMap<PartKind, PumpPart>()
            for (p in state.parts) {
                if (p.start <= now && p.start >= (newest[p.kind]?.start ?: Long.MIN_VALUE)) newest[p.kind] = p
            }
            // the set: the pump's own part or her *Set changed* entries, whichever is newer (contracts/pump/cases/sets.json)
            val site = site(state, now, params, sites)
            val siteLife = site?.lifeDays
            val out = ArrayList<Part>()
            sitePart(state, now, params, sites)?.let { out += it }

            fun own(
                error: List<AlarmKind>,
                warning: List<AlarmKind>,
            ): CareLevel? = alarmLevel(state, now, error, warning)
            st.insulin?.let { ins ->
                val mine = newest[PartKind.Insulin]
                val ownEnd =
                    mine?.lifeDays?.let { mine.start + it * 86_400L }
                        ?: siteLife?.takeIf { site.look == SiteLook.Pod }?.let { site.start + it * 86_400L }
                val daily = PumpUsual.daily(now, state.slots, state.intervals, boluses)
                val left = PumpTimeLeft.insulin(ins.units, daily, ownEnd, ins.t)?.let { maxOf(0L, it - maxOf(0L, now - ins.t)) }
                out +=
                    Part(
                        PartKind.Insulin,
                        units = ins.units,
                        atLeast = ins.atLeast,
                        leftS = left,
                        alarm = own(listOf(AlarmKind.InsulinEmpty), listOf(AlarmKind.InsulinLow)),
                    )
            }
            st.battery?.let { b ->
                val charging = b.charging == true
                // the drop since it was new or charged (full then), read as a straight line inside the 72 h it looks back
                val look = b.t - PumpTimeLeft.BATTERY_LOOKBACK_S + 60
                val since =
                    newest[PartKind.Battery]
                        ?.takeIf { it.start < b.t && b.pct < 100 }
                        ?.let { p ->
                            val t0 = maxOf(p.start, look)
                            listOf(t0 to 100 - (100 - b.pct) * (t0 - p.start).toDouble() / (b.t - p.start))
                        }.orEmpty()
                val left = PumpTimeLeft.battery(since + (b.t to b.pct), b.t, charging, null)?.let { maxOf(0L, it - maxOf(0L, now - b.t)) }
                out +=
                    Part(
                        PartKind.Battery,
                        pct = b.pct,
                        charging = charging,
                        leftS = left,
                        alarm = own(listOf(AlarmKind.BatteryEmpty), listOf(AlarmKind.BatteryLow)),
                    )
            }
            st.controller?.let { out += Part(PartKind.Controller, pct = it.pct, charging = it.charging == true) }
            return out
        }

        /**
         * The set or pod as its badge shows it ([parts]' site; the quick actions dialog's *Set* badge too, also without a
         * live pump): its days left and the pump's own level; null = no set known, or no length.
         */
        fun sitePart(
            state: PumpState,
            now: Long,
            params: PumpParams,
            sites: List<SiteEntry>,
        ): Part? {
            val site = site(state, now, params, sites) ?: return null
            val life = site.lifeDays ?: return null
            return Part(
                PartKind.Site,
                look = site.look ?: SiteLook.Set,
                days = PumpDays.left(site.start, life, now, params.dayStartMin, params.zone),
                alarm = alarmLevel(state, now, listOf(AlarmKind.PodExpired, AlarmKind.SiteDetached), emptyList()),
            )
        }

        /** The pump's own level for a part: one of its [error] or [warning] alarms not cleared at [now]. */
        private fun alarmLevel(
            state: PumpState,
            now: Long,
            error: List<AlarmKind>,
            warning: List<AlarmKind>,
        ): CareLevel? {
            val alarms =
                state.alarms
                    .filter { it.cleared == null && it.t <= now }
                    .map { it.kind }
                    .toSet()
            return when {
                error.any { it in alarms } -> CareLevel.Error
                warning.any { it in alarms } -> CareLevel.Warning
                else -> null
            }
        }

        /** A slot's state with the running mode's own words (its name, target, percent) when one of its kind runs. */
        private fun state(
            kind: OverrideKind,
            since: Long?,
            end: Long?,
            modes: List<PumpMode>,
            automation: String?,
        ): State {
            val mk =
                when (kind) {
                    OverrideKind.Limited -> ModeKind.Limited
                    OverrideKind.Manual -> ModeKind.Manual
                    OverrideKind.More -> ModeKind.More
                    OverrideKind.Less -> ModeKind.Less
                    OverrideKind.Sleep -> ModeKind.Sleep
                    else -> null
                }
            val m = mk?.let { k -> modes.lastOrNull { it.kind == k } }
            val name = m?.name ?: automation.takeIf { kind == OverrideKind.Limited }
            return State(kind, since, end, name, m?.target, m?.percent)
        }

        /**
         * THE pump card every card surface draws (docs/54 G7: the app panel, the widgets, the notification card, the
         * lock-screen widget): [of] with her boluses taken from the [treatments] the surface already has (the pump's
         * boluses when it sends their details, else the rapid insulin she logged; deleted ones never count:
         * [PumpList.given]; those of the last [LOG_S]), at the surface's own [now], so a picture drawn long after the data strikes it by its own age.
         * Pump data this can't work out (a source's or a stored row's) leaves the card without its pump's numbers and states
         * ([unread]), never the person without their glucose: it is asked at every start, for every surface (#315).
         */
        @Suppress("TooGenericExceptionCaught") // out of memory too
        fun forCard(
            state: PumpState,
            now: Long,
            treatments: List<Treatment>,
            params: PumpParams = PumpParams(),
        ): PumpCard? {
            if (state.source == null) return null
            val status = state.status ?: return null
            val rapid = treatments.filter { it.kind == TreatmentKind.RapidInsulin && !it.deleted }.map { it.at.epochSecond to it.amount }
            // each unit once: with the pump's bolus details, only its boluses came from the reservoir (PumpList.given)
            return try {
                of(state, now, params, PumpList.given(rapid, state.boluses), siteEntries(treatments))
            } catch (e: Throwable) {
                Survived.report("pump card", e)
                unread(status)
            }
        }

        /**
         * A pump is used but its data couldn't be worked out: nothing of it is drawn (no shape, state or part), and with its
         * automation unsaid a high shows no *Take insulin* ([StatusBadge.shown]): the pump may be correcting it (#339).
         */
        private fun unread(status: PumpStatus) = PumpCard(t = status.t, iob = null, sendsIob = false, rate = null)

        /** Her *Set changed* entries as the set's rules read them (a writer follower's as [PartBy.Follower]). */
        fun siteEntries(treatments: List<Treatment>): List<SiteEntry> =
            treatments.filter { it.kind == TreatmentKind.SiteChange }.map {
                SiteEntry(
                    it.at.epochSecond,
                    it.site?.type,
                    it.site?.days,
                    if (it.origin == TreatmentOrigin.Follower) PartBy.Follower else PartBy.Person,
                    it.deleted,
                    it.modifiedAt.epochSecond,
                )
            }

        /**
         * The set the site badge counts from at [now]: [PumpSets.site] over the source's parts and [sites], with
         * her own sets ([PumpParams.sets]).
         */
        fun site(
            state: PumpState,
            now: Long,
            params: PumpParams,
            sites: List<SiteEntry>,
        ): PumpPart? =
            // through another Sukrara the pump's part comes with the wearer's own set and days ([told])
            PumpSets.site(state.parts, sites, now, if (state.source?.rank == PumpRank.Sukrara) SetConfig() else params.sets)

        /** [state] as the wearer's phone tells it to followers: the set she wears with her own type and days ([PumpSets.told]). */
        fun told(
            state: PumpState,
            now: Long,
            params: PumpParams,
            sites: List<SiteEntry>,
        ): PumpState = state.copy(parts = PumpSets.told(state.parts, sites, now, params.sets))

        /**
         * The next moment after [now] a card of [card] changes by itself without new pump data: the data turning old
         * (struck, "22m ago") and then lost ("no data"), a state reaching its set end while the data is fresh (a pause
         * turning into *Pause over*, a mode ending), an extended bolus's end. The surfaces that keep a picture (the widgets, the notification) fold
         * it into the one redraw step they already plan for the glucose ([nextCardChangeAt]); null = nothing will.
         */
        fun nextChangeAt(
            card: PumpCard?,
            now: Long,
        ): Long? {
            card ?: return null
            val old = card.t + card.stale
            val times = mutableListOf(old, card.numberT + card.stale, card.numberT + card.lost)
            // a state shows only while the data is fresh: an end after that changes nothing drawn
            card.states.mapNotNullTo(times) { it.end?.takeIf { e -> e < old } }
            card.extended
                ?.end
                ?.takeIf { it < old }
                ?.let { times += it }
            return times.filter { it > now }.minOrNull()
        }
    }
}
