// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.pumpcare

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.RefillFirst
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.pump.SetReminderPlan
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.monitor.alerts.AlertAlarm
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * What the set-care notifier is told (`:app` builds it from the pump hub, the entries and the settings): [wearer] =
 * this phone reads its own glucose (only it reminds, as the sensor's reminders); [site] = the set now (the card's,
 * `PumpCard.site`); [refill] = the pump's newest refill event (an insulin part it reported); [units] at [unitsT] = the
 * insulin left the pump last said (a jump is a refill for a source without refill events).
 */
data class SetCareInputs(
    val wearer: Boolean,
    val site: PumpPart?,
    val refill: Long? = null,
    val units: Double? = null,
    val unitsT: Long? = null,
    /** The pump's clock from CareLink (the new-time-zone prompt); null = not a CareLink pump, or not known yet. */
    val clock: PumpClockNow? = null,
)

/** The settings the notifier plans with: the reminders and THE night (its end is the set day's start). */
data class SetCareSettings(
    val reminders: SetReminderConfig = SetReminderConfig(),
    val nightFrom: Int = 22 * 60,
    val nightTo: Int = 7 * 60,
    /** The new-time-zone prompt's switch (`pump.clockPrompt`). */
    val clockPrompt: Boolean = true,
    /** From how far apart it asks (s, `pump.clockApartMin`). */
    val clockApartS: Long = PumpClockPrompt.APART_S,
    /** *My infusion sets* (a custom one's name). */
    val sets: List<MySet> = emptyList(),
)

/** [NO_DAYS]: the set's reminders stopped because nobody says any more how many days it lasts. */
enum class SetNotice { REMINDER, REFILL, CLOCK, NO_DAYS }

/** What the notifier shows (Android: [AndroidSetCarePresenter]; tests: a fake). */
interface SetCarePresenter {
    /** The set's reminder: [left] whole days (0 = due today, below 0 late); [name] = a custom set's. */
    fun remind(
        start: Long,
        type: String?,
        pod: Boolean,
        left: Int,
        name: String?,
    )

    /** *Choose your infusion set*: how many days the new one lasts isn't known, so nothing reminds her. */
    fun askSet()

    /** *New reservoir: did you change the set too?* about the [refill]; [first] = the button that comes first. */
    fun askRefill(
        refill: Long,
        first: RefillFirst,
        choose: Boolean,
    )

    /** *Your pump's clock is 6 h behind*: [apartS] = how far behind this phone's (negative: ahead). */
    fun askClock(apartS: Long)

    /** Silent confirmation, opening the editable last change. */
    fun detected(at: Long) = Unit

    fun cancel(notice: SetNotice)
}

/** The writes the notifier's answers make (`:app`: the treatments log and the settings). */
interface SetCareActions {
    /** A *Set changed* entry at [at] (null = now); false = nothing logged (the log is locked, no pump). */
    suspend fun changed(at: Long?): Boolean

    /** The set reminders' switch off (the notification's *Turn off*; Settings › Infusion set turns it back on). */
    suspend fun turnOff()

    /** The new-time-zone prompt's switch off (its *Turn off*; Settings › Insulin pump turns it back on). */
    suspend fun clockOff()
}

/**
 * The set's reminders and the reservoir-jump prompt for the wearer (docs/50 "The infusion set"; [SetCarePlan] has
 * the timing). Like the sensor's notifier, every trigger recomputes what shows **now** and sets one alarm:
 * - [update]: the set, the refills and the settings while the app runs;
 * - [check]: the alarm, boot, app update, time change (from the saved set when nothing better is read);
 * - the notification's answers: [changedNow], [snooze], [turnOff], [answerRefill] (also the Infusion set page's).
 * The memory is saved before anything is posted, so a process killed in between never shows the same thing twice.
 */
class SetCareNotifier(
    private val store: StateStore<SetCareMemory>,
    private val presenter: SetCarePresenter,
    private val alarm: AlertAlarm,
    private val clock: Clock,
    private val actions: SetCareActions,
    private val settings: suspend () -> SetCareSettings,
) {
    private val mutex = Mutex()

    /** The refill the prompt asks about and she hasn't answered (the Pump page asks the same), or null. */
    val pendingRefill: Flow<Long?> = store.data.map { it.pendingRefill(clock.now().epochSecond) }.distinctUntilChanged()

    /** The day whose set-and-sensor hint she closed (docs/54 L3; 0 = none). */
    val sameDayClosed: Flow<Long> = store.data.map { it.sameDayClosed }.distinctUntilChanged()

    /** When a reminder of the set last showed (epoch s; 0 = none): that day has had its one (the Pump page's *Next*). */
    val reminded: Flow<Long> = store.data.map { it.reminded }.distinctUntilChanged()

    /** How far the pump's clock is behind this phone's while they don't match (the Pump page's line), else null. */
    val clockOff: Flow<Long?> = store.data.map { it.clockOff }.distinctUntilChanged()

    /** The hint's close: that day's hint stays away (another shared day shows again). */
    suspend fun closeSameDay(day: Long) = mutex.withLock { store.update { it.copy(sameDayClosed = day) } }

    suspend fun update(
        inputs: SetCareInputs,
        s: SetCareSettings,
    ) = mutex.withLock {
        val now = clock.now().epochSecond
        val before = store.data.first()
        if (!inputs.wearer) return@withLock forget(before)
        var mem = before
        // the pump's insulin rising by a refill's worth (a source without refill events)
        val u = inputs.units
        val ut = inputs.unitsT
        if (u != null && ut != null && ut > mem.unitsT) {
            if (PumpSets.jumped(mem.units, u)) mem = mem.copy(jump = ut)
            mem = mem.copy(units = u, unitsT = ut)
        }
        mem = mem.copy(clockOffset = inputs.clock?.offsetS, clockT = inputs.clock?.t ?: 0)
        val site = inputs.site
        val life = site?.lifeDays ?: 0
        if (before.gone && (life > 0 || !s.reminders.on)) presenter.cancel(SetNotice.NO_DAYS)
        mem =
            when {
                site == null || life <= 0 -> {
                    // not forgotten: the pump's data may only be late (a start, a source away), then the same set is back
                    if (mem.known) presenter.cancel(SetNotice.REMINDER)
                    // a set is on, but not for how long (a change with no set chosen): the reminders she counted on stop,
                    // so it says so, once; also when the pump was heard a moment after the start, the set already marked gone
                    val ask = mem.siteStart > 0 && site != null && s.reminders.on && !mem.toldNoDays
                    if (ask) presenter.askSet()
                    mem.copy(gone = true, toldNoDays = mem.toldNoDays || ask)
                }

                mem.siteStart <= 0 || abs(site.start - mem.siteStart) > PumpSets.SAME_CHANGE_S -> {
                    // a new set: the old one's reminder goes, the new one's past slots never fire
                    if (mem.known) presenter.cancel(SetNotice.REMINDER)
                    mem.copy(
                        siteStart = site.start,
                        lifeDays = life,
                        type = site.type,
                        pod = site.look == SiteLook.Pod,
                        gone = false,
                        toldNoDays = false,
                        since = now,
                        config = s.reminders.hashCode(),
                        lastSlot = 0,
                        reminded = 0,
                        snooze = 0,
                        wait = 0,
                    )
                }

                else -> {
                    // the same change told again (the pump's time for her tap, a time picked): the slots move with it
                    val same =
                        mem.copy(
                            siteStart = site.start,
                            lifeDays = life,
                            type = site.type,
                            pod = site.look == SiteLook.Pod,
                            gone = false,
                            toldNoDays = false,
                        )
                    if (life == mem.lifeDays) {
                        same
                    } else {
                        // corrected to another set: what is up says the wrong days, and what passed was the wrong time
                        presenter.cancel(SetNotice.REMINDER)
                        same.copy(since = now, snooze = 0, wait = 0)
                    }
                }
            }
        // one refill told again within the hour (a source restating it) is the one already asked about
        val refill =
            listOfNotNull(inputs.refill, mem.jump.takeIf { it > 0 })
                .maxOrNull()
                ?.takeUnless { mem.refillAsked > 0 && abs(it - mem.refillAsked) <= PumpSets.WITH_REFILL_S }
        apply(mem, before, s, now, refill)
    }

    /**
     * Re-plans now (alarm, boot, time change), with what is known ([inputs]): a change logged while nothing watched the
     * set ends its reminders here too. From the saved set alone while the set can't be read (null, or no set yet in an app
     * that just started): better one too many than none.
     */
    suspend fun check(inputs: SetCareInputs? = null) {
        if (inputs != null && (inputs.site != null || !inputs.wearer)) return update(inputs, settings())
        mutex.withLock {
            val before = store.data.first()
            if (!before.known && before.pendingRefill(clock.now().epochSecond) == null && before.clock == null) {
                return@withLock alarm.set(null)
            }
            apply(before, before, settings(), clock.now().epochSecond, null)
        }
    }

    /** *Log change* (the reminder's button): the entry; the new set takes the reminder away. */
    suspend fun changedNow() {
        if (actions.changed(null)) mutex.withLock { presenter.cancel(SetNotice.REMINDER) }
    }

    /** *Snooze*: back in an hour (at the night's end if that falls in the night). */
    suspend fun snooze() =
        mutex.withLock {
            val s = settings()
            val now = clock.now().epochSecond
            val until = SetCarePlan.snoozeUntil(now, s.nightFrom, s.nightTo, clock.zone)
            store.update { it.copy(snooze = until) }
            presenter.cancel(SetNotice.REMINDER)
            val mem = store.data.first()
            apply(mem, mem, s, now, null)
        }

    /** *Turn off*: the set's reminders off (the Pump page turns them on again). */
    suspend fun turnOff() {
        actions.turnOff()
        mutex.withLock {
            store.update { it.copy(snooze = 0, wait = 0) }
            presenter.cancel(SetNotice.REMINDER)
        }
    }

    /** The new-time-zone prompt swiped away: that mismatch stays quiet (a new one, or a later trip, asks again). */
    suspend fun clockSeen() =
        mutex.withLock {
            store.update { it.copy(clockSeen = it.clockAsked.ifEmpty { it.clockSeen }, clockAsked = "") }
        }

    /** The new-time-zone prompt's *Turn off*: the switch off, the prompt gone (Settings › Insulin pump turns it on). */
    suspend fun clockOff() {
        actions.clockOff()
        mutex.withLock {
            store.update { it.copy(clockAsked = "", clockSeen = "", clockApart = 0) }
            presenter.cancel(SetNotice.CLOCK)
        }
    }

    /**
     * The reservoir prompt's answer: [setToo] = *Yes, now* logs the set at the refill's time (she changed both then);
     * *No, only insulin* keeps the set's clock. Either way never asked again for this refill.
     */
    suspend fun answerRefill(setToo: Boolean, expected: Long? = null) =
        mutex.withLock {
            val refill = store.data.first().pendingRefill(clock.now().epochSecond) ?: return@withLock
            if (expected != null && refill != expected) return@withLock
            if (setToo && expected != null && settings().sets.size != 1) return@withLock
            if (setToo && !actions.changed(refill)) return@withLock
            store.update { it.copy(refillAnswered = refill) }
            presenter.cancel(SetNotice.REFILL)
        }

    /** Don't request another report for a question she already answered or a change she already logged. */
    suspend fun needsReport(signal: Long): Boolean {
        val mem = store.data.first()
        return mem.unanswered(signal) && (!mem.known || mem.siteStart < signal - PumpSets.WITH_REFILL_S)
    }

    private fun SetCareMemory.unanswered(signal: Long): Boolean =
        (refillAnswered == 0L || refillAnswered < signal - PumpSets.WITH_REFILL_S) && refillAsked <= signal + PumpSets.WITH_REFILL_S

    /** Serialize the answer and the log write, never the network request. A previous No still wins tomorrow. */
    suspend fun detected(signal: Long, filled: Long, save: suspend () -> Boolean) =
        mutex.withLock {
            val mem = store.data.first()
            if (!mem.unanswered(signal) || !save()) return@withLock
            val answered = maxOf(signal, mem.refillAsked)
            store.update { it.copy(refillAnswered = answered, refillAsked = answered) }
            presenter.cancel(SetNotice.REFILL)
            presenter.detected(filled)
        }

    private suspend fun forget(before: SetCareMemory) {
        SetNotice.entries.forEach(presenter::cancel)
        if (before != SetCareMemory()) store.update { SetCareMemory() }
        alarm.set(null)
    }

    private suspend fun apply(
        m0: SetCareMemory,
        before: SetCareMemory,
        s: SetCareSettings,
        now: Long,
        refill: Long?,
    ) {
        var mem = m0.until(now)
        // edited reminders: the slots already past never fire
        val cfg = s.reminders.hashCode()
        if (mem.known && mem.config != cfg) mem = mem.copy(config = cfg, since = now, snooze = 0, wait = 0)
        if (!s.reminders.on && before.known) presenter.cancel(SetNotice.REMINDER)
        val slots =
            if (mem.known) {
                SetReminderPlan.slots(mem.siteStart, mem.lifeDays, s.reminders, s.nightTo, clock.zone, now)
            } else {
                emptyList()
            }
        val shown = mem
        val p =
            SetCarePlan.plan(mem, slots, now, s.nightFrom, s.nightTo, clock.zone) { slot ->
                SetReminderPlan.had(slot, shown.siteStart, shown.lifeDays, s.nightTo, clock.zone, now, shown.reminded)
            }
        mem = p.mem
        // the reservoir prompt: once per refill, while no set went in with it
        val ask =
            refill != null &&
                PumpSets.refillAsk(now, refill, mem.siteStart.takeIf { mem.known }, mem.refillAsked.takeIf { it > 0 })
        if (ask) mem = mem.copy(refillAsked = refill!!)
        // the new-time-zone prompt: the pump's clock against this phone's zone now
        val phoneOffset =
            clock.zone.rules
                .getOffset(java.time.Instant.ofEpochSecond(now))
                .totalSeconds
                .toLong()
        val clockStep = PumpClockPrompt.step(s.clockPrompt, mem.clock, phoneOffset, now, mem.clockAsked, mem.clockSeen, s.clockApartS)
        mem =
            when (clockStep) {
                is PumpClockPrompt.Step.Ask -> {
                    mem.copy(clockAsked = clockStep.key, clockSeen = "", clockApart = clockStep.apartS)
                }

                is PumpClockPrompt.Step.Clear -> {
                    mem.copy(
                        clockAsked = "",
                        clockSeen = if (clockStep.forget) "" else mem.clockSeen,
                        clockApart = 0,
                    )
                }

                PumpClockPrompt.Step.Keep -> {
                    mem
                }
            }.let { m ->
                // the Pump page's line: the mismatch asked about or swiped, while CareLink still says it
                val apart = PumpClockPrompt.apart(s.clockPrompt, m.clock, phoneOffset, now, s.clockApartS)
                val k = m.clock?.let { PumpClockPrompt.key(it.offsetS, phoneOffset) }
                m.copy(clockApart = if (apart != null && (k == m.clockAsked || k == m.clockSeen)) apart else 0)
            }
        // saved, it is shown: a check whose time is over ends after it (#361)
        withContext(NonCancellable) {
            store.update { mem }
            when (clockStep) {
                is PumpClockPrompt.Step.Ask -> {
                    presenter.askClock(clockStep.apartS)
                }

                is PumpClockPrompt.Step.Clear -> {
                    if (before.clockAsked.isNotEmpty() ||
                        m0.clockAsked.isNotEmpty()
                    ) {
                        presenter.cancel(SetNotice.CLOCK)
                    }
                }

                PumpClockPrompt.Step.Keep -> {
                    Unit
                }
            }

            if (p.remind && mem.known && s.reminders.on) {
                val name = s.sets.firstOrNull { it.id == mem.type }?.name
                val left = PumpDays.left(mem.siteStart, mem.lifeDays, now, s.nightTo, clock.zone)
                presenter.remind(mem.siteStart, mem.type, mem.pod, left, name)
            }
            if (ask) {
                val left = if (mem.known) PumpDays.left(mem.siteStart, mem.lifeDays, now, s.nightTo, clock.zone) else null
                presenter.askRefill(refill!!, PumpSets.first(mem.lifeDays.takeIf { mem.known }, left), s.sets.size != 1)
            } else if (before.pendingRefill(now) != null && mem.pendingRefill(now) == null) {
                // a set logged otherwise (or too late to ask): the question goes
                presenter.cancel(SetNotice.REFILL)
            }
            alarm.set(listOfNotNull(p.next, mem.pendingRefill(now)?.let { it + PumpSets.ASK_WITHIN_S }).minOrNull())
        }
    }
}
