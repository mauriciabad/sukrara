// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.alerts.ScenarioWays.heard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * #394: whatever comes in, all that is due by then is looked at before the next look is set. The wearer's own *No data* that came in
 * the second a follower's was due took the follower's away for good.
 */
class EveryInputLooksTest {
    private val t0 = 1_760_000_040L

    /** No data is due 20 min after the last reading. */
    private val due = t0 + 20 * 60

    private fun machine(role: AlertRole, s: AlertSettings = AlertSettings()): AlertMachine {
        var ids = 0
        return AlertMachine(role, s, newId = { "$role${ids++}" }, zone = { ZoneOffset.UTC })
    }

    /** A phone whose last reading was at [t0]. */
    private fun read(role: AlertRole, mgdl: Int = 120, s: AlertSettings = AlertSettings()) =
        machine(role, s).apply {
            start(null, null, null, t0)
            handle(AlertInput.Reading(AlertReading(t0, mgdl)), t0)
        }

    private fun List<AlertEffect>.rang() = filterIsInstance<AlertEffect.Fire>().filter { !it.silent }.map { it.firing.kind }

    private fun List<AlertEffect>.sent() =
        filterIsInstance<AlertEffect.Mirror>().map { it.event }.filter { it.state == AlertEvent.State.FIRE }.map { it.k }

    private fun List<AlertEffect>.next() = (last() as AlertEffect.Schedule).at

    private fun theirs(k: AlertKind, at: Long, state: AlertEvent.State = AlertEvent.State.FIRE) =
        AlertInput.Remote(AlertEvent(id = "theirs", k = k, state = state, at = at, t = t0, sgv = 120, th = 20.0, n = 1))

    private val followers = listOf(AlertRole.FOLLOWER_MIRROR, AlertRole.FOLLOWER_OWN)

    @Test fun theWearersNoDataInTheSameSecondNeverTakesTheFollowersAway() {
        for (role in followers) {
            val f = read(role)
            val heard = f.handle(theirs(AlertKind.NO_DATA, due), due)
            assertEquals("$role", listOf(AlertKind.NO_DATA), heard.rang())
            // this phone's own alarm, late, and the same event over another relay
            assertEquals("$role: once", emptyList<AlertKind>(), f.handle(AlertInput.Tick, due + 1).rang())
            assertEquals("$role: once", emptyList<AlertKind>(), f.handle(theirs(AlertKind.NO_DATA, due), due + 2).rang())
            assertEquals("$role: its repeat", due + 3600, heard.next())
            assertEquals("$role: its repeat", listOf(AlertKind.NO_DATA), f.handle(theirs(AlertKind.NO_DATA, due), due + 3600).rang())
        }
    }

    /** Their clock may be ahead of this one: No data is this phone's own, and rings when it is due here. */
    @Test fun theWearersNoDataBeforeItRingsNothing() {
        for (role in followers) {
            val f = read(role)
            val heard = f.handle(theirs(AlertKind.NO_DATA, due), due - 1)
            assertEquals("$role", emptyList<AlertKind>(), heard.rang())
            assertEquals("$role", due, heard.next())
            assertEquals("$role", listOf(AlertKind.NO_DATA), f.handle(AlertInput.Tick, due).rang())
        }
    }

    /** Every input there is, in the second in which No data is due: it rings once, and the followers are told once. */
    @Test fun noInputTakesADueNoDataAway() {
        val inputs =
            listOf(
                AlertInput.Tick,
                AlertInput.Reading(AlertReading(t0, 120)),
                AlertInput.Reading(AlertReading(t0 - 60, 60)),
                AlertInput.Treatments(Doses()),
                AlertInput.Settings(AlertSettings()),
                AlertInput.Sensor(null),
                AlertInput.Source(null),
                AlertInput.Mute(AlertKind.LOW, 0),
                AlertInput.Mute(AlertKind.LOW, 30),
                AlertInput.RemindLess(AlertKind.LOW),
                AlertInput.RemindAsUsual(AlertKind.LOW),
                AlertInput.Unmute(AlertKind.LOW),
                AlertInput.MuteAll(due),
                AlertInput.UnmuteAll,
                AlertInput.Acknowledge(AlertKind.LOW),
                theirs(AlertKind.LOW, due, AlertEvent.State.CLEAR),
                theirs(AlertKind.LOW, due - AlertEvent.MAX_AGE_S - 1),
            )
        // not a sleep: No data waits after it until the source was asked, as it should (SleepProposalsTest)
        val all =
            AlertInput::class.java.declaredClasses.filter { AlertInput::class.java.isAssignableFrom(it) } - AlertInput.Slept::class.java
        assertEquals("an input that is new belongs here too", all.toSet(), inputs.map { it.javaClass }.toSet())
        for (role in AlertRole.entries) {
            for (input in inputs) {
                val m = read(role)
                val did = m.handle(input, due)
                assertEquals("$role, $input", listOf(AlertKind.NO_DATA), did.rang())
                assertEquals("$role, $input", if (role == AlertRole.WEARER) listOf(AlertKind.NO_DATA) else emptyList(), did.sent())
                assertEquals("$role, $input: nothing is left", listOf(did.last()), m.handle(AlertInput.Tick, due))
            }
        }
    }

    /** What the wearer does on her own phone never costs her followers their alert: a repeat due in that second goes out. */
    @Test fun theWearersMuteInTheSecondOfARepeatStillTellsTheFollowers() {
        for (input in listOf(AlertInput.Mute(AlertKind.LOW, 30), AlertInput.MuteAll(t0 + 7200), AlertInput.Acknowledge(AlertKind.LOW))) {
            val m = read(AlertRole.WEARER, 60)
            val did = m.handle(input, t0 + 300)
            assertEquals("$input", listOf(AlertKind.LOW), did.sent())
            assertEquals("$input", if (input is AlertInput.Acknowledge) listOf(AlertKind.LOW) else emptyList(), did.rang())
        }
    }

    /** #39: a tap in the second in which nobody would have answered is the answer: the repeat goes out as any other. */
    @Test fun anAnswerInTheSecondOfTheEscalationHoldsIt() {
        val m = read(AlertRole.WEARER, 50)
        val did = m.handle(AlertInput.Acknowledge(AlertKind.VERY_LOW), t0 + 300)
        assertEquals(listOf(AlertKind.VERY_LOW), did.sent())
        assertTrue(did.filterIsInstance<AlertEffect.Mirror>().all { it.event.esc == null })
        assertTrue(did.none { it is AlertEffect.Escalated })
        assertTrue(m.snapshot().escalation.answered)
    }

    /** A start looks at everything too: it sets the next look, and whoever started it may have nothing to tell the rules. */
    @Test fun aStartLeavesNothingDue() {
        // the follower's Mute all ended while the app wasn't running: the wearer's alert that is still up shows
        val f = read(AlertRole.FOLLOWER_MIRROR)
        f.handle(AlertInput.MuteAll(t0 + 600), t0)
        f.handle(theirs(AlertKind.HIGH, t0 + 60), t0 + 60)
        val again = machine(AlertRole.FOLLOWER_MIRROR)
        val shown = again.start(f.snapshot(), null, null, t0 + 600)
        assertEquals(listOf(AlertKind.HIGH), shown.rang())
        assertEquals(listOf(shown.last()), again.handle(AlertInput.Tick, t0 + 600))
        // nobody answered the very low while it wasn't running: the followers are told
        val w = read(AlertRole.WEARER, 50, AlertSettings().withRule(AlertKind.VERY_LOW, KindRule(true, 55.0, 15, alarm = true)))
        val back = machine(AlertRole.WEARER, w.settings)
        val told = back.start(w.snapshot(), null, null, t0 + 300)
        assertEquals(listOf(5), told.filterIsInstance<AlertEffect.Mirror>().map { it.event.esc })
        assertEquals(listOf(told.last()), back.handle(AlertInput.Tick, t0 + 300))
    }

    /**
     * Inputs often come together, and each looks: one more look at the reading that has just rung a very low, its first during a rise,
     * leaves it up. The next reading takes it away (#193, scenarios `trend.txt`).
     */
    @Test fun anotherLookLeavesAFirstVeryLowUp() {
        val m = machine(AlertRole.WEARER)

        fun reads(minute: Int) = m.handle(AlertInput.Reading(AlertReading(t0 + minute * 60, 44 + minute * 2)), t0 + minute * 60)
        m.start(null, null, null, t0)
        m.handle(AlertInput.MuteAll(t0 + 300), t0)
        assertEquals(listOf(AlertKind.VERY_LOW), (0..5).map(::reads).last().rang())
        val same = listOf(AlertInput.Tick, AlertInput.Sensor(null), AlertInput.Settings(m.settings), AlertInput.Acknowledge(AlertKind.LOW))
        for (later in listOf(0L, 1L, 30L)) {
            for (input in same) {
                val did = m.handle(input, t0 + 300 + later)
                assertTrue("$input, $later s later: $did", did.none { it is AlertEffect.Clear || it is AlertEffect.Fire })
            }
        }
        assertEquals(listOf(AlertKind.VERY_LOW), reads(6).filterIsInstance<AlertEffect.Clear>().map { it.kind })
    }

    /** Its repeats wait for the rise, also one of a minute that is due before the next reading: only its first alert never does. */
    @Test fun aVeryLowsRepeatBeforeTheNextReadingWaitsForTheRise() {
        val s = AlertSettings().withRule(AlertKind.VERY_LOW, KindRule(true, 55.0, 1, alarm = true))
        val m = machine(AlertRole.WEARER, s)
        m.start(null, null, null, t0)
        m.handle(AlertInput.MuteAll(t0 + 300), t0)
        val first = (0..5).map { m.handle(AlertInput.Reading(AlertReading(t0 + it * 60, 44 + it * 2)), t0 + it * 60) }.last()
        assertEquals(listOf(AlertKind.VERY_LOW), first.rang())
        assertEquals("its repeat", t0 + 360, first.next())
        assertEquals(emptyList<AlertKind>(), m.handle(AlertInput.Tick, t0 + 360).rang())
        assertEquals(emptyList<AlertKind>(), m.handle(AlertInput.Reading(AlertReading(t0 + 370, 56)), t0 + 370).rang())
    }

    /** Every role wakes when the night starts and ends: a No data that is off until then rings at that moment. */
    @Test fun theNightsStartAndEndAreLookedAt() {
        val rule = AlertSettings.DEFAULT_RULES.getValue(AlertKind.NO_DATA)
        // t0 is 8:54: the night starts an hour later, and lasts an hour
        val from = 9 * 60 + 54
        for (atNight in listOf(true, false)) {
            val night = NightProfile(on = true, fromMin = if (atNight) from else from - 120, toMin = if (atNight) from + 60 else from)
            val s =
                AlertSettings(night = night.withRule(AlertKind.NO_DATA, rule.copy(on = atNight)))
                    .withRule(AlertKind.NO_DATA, rule.copy(on = !atNight))
            for (role in AlertRole.entries) {
                val m = read(role, s = s)
                var now = t0
                var did = emptyList<AlertEffect>()
                while (did.rang().isEmpty() && now < t0 + 3600) {
                    now = m.handle(AlertInput.Tick, now).next() ?: break
                    did = m.handle(AlertInput.Tick, now)
                }
                assertEquals("$role, on ${if (atNight) "at night" else "by day"}", listOf(AlertKind.NO_DATA), did.rang())
                assertEquals("$role", t0 + 3600, now)
            }
        }
    }

    private val timelines = AlertScenarios.load()

    @Test fun everyTimelineLeavesNothingDue() = timelines.forEach { ScenarioWays.nothingLeft(it, ::MachineDevice) }

    /** Whatever comes in as the timer is due does all of the timer's work. */
    @Test fun everyTimelineWithoutItsTimer() {
        for (idle in ScenarioWays.IDLE) {
            for (sc in timelines) {
                assertEquals("$idle, ${sc.file}: ${sc.title}", emptyList<String>(), ScenarioWays.withoutTheTimer(sc, idle, ::MachineDevice))
            }
        }
    }

    @Test fun everyTimelineWithARestartAfterEveryInput() {
        val wrong =
            timelines.mapNotNull { sc ->
                val whole = ScenarioWays.rings(sc, dies = false, ::MachineDevice)
                val dying = ScenarioWays.rings(sc, dies = true, ::MachineDevice)
                if (whole == dying) null else "${sc.file}, ${sc.title}: rang $whole, but $dying"
            }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    /** What a phone of [role] hears of [sc]: everything but its own timer, and the times. */
    private fun heardBy(role: AlertRole, sc: AlertScenarios.Scenario): Pair<AlertSettings, List<Pair<Long, AlertInput>>> {
        lateinit var settings: AlertSettings
        val heard = mutableListOf<Pair<Long, AlertInput>>()
        AlertScenarios.run(sc) { s, start ->
            settings = s
            heard += start to AlertInput.Tick
            val wearer = MachineDevice(s, start)
            object : ScenarioDevice by wearer {
                override fun handle(input: AlertInput, t: Long, elapsed: Long) =
                    wearer.handle(input, t, elapsed).also { did ->
                        if (role != AlertRole.WEARER) {
                            did.filterIsInstance<AlertEffect.Mirror>().forEach { heard += t to AlertInput.Remote(it.event) }
                        }
                        val hers = input is AlertInput.Acknowledge || input is AlertInput.Mute || input is AlertInput.MuteAll
                        if (input !is AlertInput.Tick && (role == AlertRole.WEARER || !hers)) heard += t to input
                    }
            }
        }
        return settings to heard
    }

    /** What rings on a phone of [role] that hears [heard], and for 3 hours after. [often]: it also looks every minute. */
    private fun rings(role: AlertRole, s: AlertSettings, heard: List<Pair<Long, AlertInput>>, often: Boolean): List<String> {
        val start = heard.first().first
        val rang = mutableListOf<String>()
        val m = machine(role, s)
        var next = m.start(null, null, null, start).next()
        var minute = if (often) start + 60 else Long.MAX_VALUE

        fun hears(input: AlertInput, t: Long) {
            val did = m.handle(input, t)
            next = did.next()
            rang += did.heard().map { "${(t - start) / 60.0} $it" }
        }

        fun until(end: Long) {
            while (true) {
                val t = minOf(next ?: Long.MAX_VALUE, minute).takeIf { it < end } ?: return
                if (t == minute) minute += 60
                hears(AlertInput.Tick, t)
            }
        }
        for ((t, input) in heard) {
            until(t)
            hears(input, t)
        }
        until(heard.last().first + 3 * 3600)
        return rang
    }

    /**
     * The timer alone is enough: a phone that also looks every minute rings nothing else, and nothing earlier. With a night that starts
     * and ends on the way too, and No data on only in it or only out of it. A clock set back has times of its own (`ClockAndSideTest`).
     */
    @Test fun everyTimelineRingsTheSameWithALookEveryMinute() {
        val wrong = mutableListOf<String>()
        for (sc in timelines.filter { l -> l.lines.none { line -> line.events.any { it.startsWith("clock") } } }) {
            for (role in AlertRole.entries) {
                val (own, heard) = heardBy(role, sc)
                val day = own.rule(AlertKind.NO_DATA)
                val from = ((heard.first().first + 25 * 60) % 86_400 / 60).toInt()

                fun night(s: AlertSettings, on: Boolean): AlertSettings {
                    val night = NightProfile(true, from, (from + 30) % (24 * 60), s.rules).withRule(AlertKind.NO_DATA, day.copy(on = on))
                    return s.copy(night = night).withRule(AlertKind.NO_DATA, day.copy(on = !on))
                }
                for (change in listOf<(AlertSettings) -> AlertSettings>({ it }, { night(it, on = true) }, { night(it, on = false) })) {
                    val s = change(own)
                    val inputs = heard.map { (t, i) -> t to if (i is AlertInput.Settings) AlertInput.Settings(change(i.settings)) else i }
                    val timed = rings(role, s, inputs, often = false)
                    val often = rings(role, s, inputs, often = true)
                    if (timed != often) wrong += "${sc.file}, ${sc.title}, $role, night ${s.night.on}: $timed, but each minute $often"
                }
            }
        }
        assertEquals(wrong.take(20).joinToString("\n"), 0, wrong.size)
    }

    /** The phones that follow, with their own No data: after everything they hear nothing is due. */
    @Test fun everyTimelineLeavesNothingDueOnAFollowersPhone() {
        for (sc in timelines) {
            for (role in followers) {
                AlertScenarios.run(sc) { s, start ->
                    val wearer = MachineDevice(s, start)
                    val f = machine(role, s).also { it.start(null, null, null, start, start) }

                    fun hears(input: AlertInput, t: Long) {
                        val did = f.handle(input, t, t)
                        assertTrue("${sc.title}, $role: $input", did.next().let { it == null || it > t })
                        assertEquals("${sc.title}, $role: $input", listOf(did.last()), f.handle(AlertInput.Tick, t, t))
                    }
                    object : ScenarioDevice by wearer {
                        override fun handle(input: AlertInput, t: Long, elapsed: Long) =
                            wearer.handle(input, t, elapsed).also { did ->
                                did.filterIsInstance<AlertEffect.Mirror>().forEach { hears(AlertInput.Remote(it.event), elapsed) }
                                when (input) {
                                    is AlertInput.Reading -> hears(AlertInput.Reading(input.reading.notAfter(elapsed)), elapsed)
                                    is AlertInput.Settings, is AlertInput.Sensor, AlertInput.Tick -> hears(input, elapsed)
                                    else -> Unit
                                }
                            }
                    }
                }
            }
        }
    }
}
