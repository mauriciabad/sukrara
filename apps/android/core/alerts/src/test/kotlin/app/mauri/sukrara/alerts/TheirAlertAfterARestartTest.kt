// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.util.TreeMap

/**
 * #399: a follower with *Their settings* starts again with an alert of the wearer's up. It is there again without sound, as this
 * phone's own are; one whose glucose is too old goes, and nothing brings it back but the wearer's next alert.
 */
class TheirAlertAfterARestartTest {
    private val t0 = 1_760_000_040L
    private val tooOld = Rules.FRESH_S + 1

    /** A phone that follows. [slots]: what is on its screen, by what the machine asks for; a new process has to ask for all of it. */
    private inner class Phone(private var settings: AlertSettings = AlertSettings(), start: Long = t0) {
        private var ids = 0
        private var machine = make()
        val slots = sortedMapOf<AlertGroup, Firing>()
        val rang = mutableListOf<Pair<Long, AlertKind>>()
        var next: Long? = null
            private set

        init {
            did(machine.start(null, null, null, start, start), start)
        }

        private fun make() = AlertMachine(AlertRole.FOLLOWER_MIRROR, settings, newId = { "own${ids++}" }, zone = { ZoneOffset.UTC })

        private fun did(effects: List<AlertEffect>, t: Long): List<AlertEffect> {
            val posted = mutableListOf<AlertGroup>()
            for (e in effects) {
                when (e) {
                    is AlertEffect.Fire -> {
                        if (!e.silent) rang += t to e.firing.kind
                        slots[e.firing.kind.group] = e.firing
                        posted += e.firing.kind.group
                    }

                    is AlertEffect.Show -> {
                        slots[e.firing.kind.group] = e.firing
                        posted += e.firing.kind.group
                    }

                    is AlertEffect.Answered -> {
                        slots.computeIfPresent(e.firing.kind.group) { _, up -> if (up.id == e.firing.id) e.firing else up }
                    }

                    is AlertEffect.Clear -> {
                        if (slots[e.kind.group]?.id == e.id) slots.remove(e.kind.group)
                    }

                    else -> {
                        Unit
                    }
                }
            }
            // the wearer's; this phone's own No data may ring again as it is shown
            val theirs = posted.filter { it != AlertGroup.NO_DATA }
            assertEquals("nothing is posted twice: $effects", theirs.distinct(), theirs)
            next = (effects.last() as AlertEffect.Schedule).at
            return effects
        }

        fun hears(input: AlertInput, t: Long): List<AlertEffect> {
            if (input is AlertInput.Settings) settings = input.settings
            return did(machine.handle(input, t, t), t)
        }

        /** The process ends, and another one starts at [t] over what was saved. */
        fun restarts(t: Long, with: AlertSettings = settings): List<AlertEffect> {
            settings = with
            val saved = AlertStateCodec.decode(AlertStateCodec.encode(machine.snapshot()))
            val last = machine.engine.last
            machine = make()
            slots.clear()
            return did(machine.start(saved, last, null, t, t), t)
        }
    }

    private fun theirs(
        k: AlertKind,
        at: Long,
        id: String = "a",
        state: AlertEvent.State = AlertEvent.State.FIRE,
        esc: Int? = null,
    ) = AlertInput.Remote(AlertEvent(id = id, k = k, state = state, at = at, t = at, sgv = 60, th = 70.0, n = 1, esc = esc))

    private fun reading(mgdl: Int, at: Long) = AlertInput.Reading(AlertReading(at, mgdl))

    /** Hers that are posted, and whether without sound; never this phone's own No data. */
    private fun silent(effects: List<AlertEffect>) =
        effects.filterIsInstance<AlertEffect.Fire>().filter { it.firing.kind != AlertKind.NO_DATA }.map { it.firing.id to it.silent }

    /** Her low at [t0], up here. */
    private fun low(s: AlertSettings = AlertSettings()) =
        Phone(s).apply {
            hears(reading(60, t0), t0)
            hears(theirs(AlertKind.LOW, t0), t0)
        }

    @Test fun itIsUpAgainWithoutSoundOnce() {
        val phone = low()
        phone.hears(reading(62, t0 + 60), t0 + 60)
        val did = phone.restarts(t0 + 90)
        assertEquals(listOf("a" to true), silent(did))
        assertTrue(did.none { it is AlertEffect.Clear })
        assertEquals("nothing is left", listOf(did.last()), phone.hears(AlertInput.Tick, t0 + 90))
        assertEquals(1, phone.rang.size)
        // the same one over another relay, then its end
        phone.hears(theirs(AlertKind.LOW, t0), t0 + 95)
        assertEquals(1, phone.rang.size)
        phone.hears(theirs(AlertKind.LOW, t0 + 100, state = AlertEvent.State.CLEAR), t0 + 100)
        assertEquals(emptyMap<AlertGroup, Firing>(), phone.slots)
        assertEquals(emptyList<Pair<String, Boolean>>(), silent(phone.restarts(t0 + 110)))
    }

    /** The newest glucose counts, whichever it is: the last reading, or the alert's own when that came first. */
    @Test fun itGoesOnceItsGlucoseIsTooOldToAlert() {
        for (later in listOf(0L, 600L)) {
            val read = low()
            if (later > 0) read.hears(reading(62, t0 + later), t0 + later)
            assertEquals(listOf("a" to true), silent(read.restarts(t0 + later + Rules.FRESH_S)))
            val did = read.restarts(t0 + later + tooOld)
            assertEquals(emptyList<Pair<String, Boolean>>(), silent(did))
            assertEquals(listOf(AlertEffect.Clear(AlertKind.LOW, "a")), did.filterIsInstance<AlertEffect.Clear>())
        }
        val alone = Phone().apply { hears(theirs(AlertKind.LOW, t0), t0) }
        assertEquals(listOf("a" to true), silent(alone.restarts(t0 + Rules.FRESH_S)))
        assertEquals(emptyList<Pair<String, Boolean>>(), silent(alone.restarts(t0 + tooOld)))
    }

    /** #395's neighbour: what went counts as over, so the end of a Mute never rings it, hours later and with the glucose in range. */
    @Test fun nothingBringsOneBackThatWent() {
        val later = t0 + 2 * 3600

        fun way(name: String, back: Phone.() -> Unit) {
            val phone = low()
            phone.restarts(t0 + tooOld)
            phone.hears(reading(118, later - 900), later - 900)
            phone.back()
            assertEquals(name, listOf(AlertKind.LOW), phone.rang.map { it.second }.filter { it != AlertKind.NO_DATA })
            // while it lasts, the wearer's phone says so
            phone.hears(theirs(AlertKind.LOW, later + 60, id = "b"), later + 60)
            assertEquals(name, "b", phone.slots[AlertGroup.LEVEL]?.id)
        }
        way("Mute all ends") {
            hears(AlertInput.MuteAll(later), later - 600)
            hears(AlertInput.Tick, later)
        }
        way("Unmute all") {
            hears(AlertInput.MuteAll(later + 600), later - 600)
            hears(AlertInput.UnmuteAll, later)
        }
        way("Unmute") {
            hears(AlertInput.Mute(AlertKind.LOW, 60), later - 600)
            hears(AlertInput.Unmute(AlertKind.LOW), later)
        }
        way("Remind as usual") {
            hears(AlertInput.RemindLess(AlertKind.LOW), later - 600)
            hears(AlertInput.RemindAsUsual(AlertKind.LOW), later)
        }
    }

    /** An escalation that was missed to its end leaves the way free for the next one, through this phone's Mute (#39). */
    @Test fun theNextVeryLowStillBreaksThrough() {
        val phone = Phone()
        phone.hears(theirs(AlertKind.VERY_LOW, t0, esc = 5), t0)
        assertTrue(phone.slots.getValue(AlertGroup.LEVEL).escalated)
        phone.restarts(t0 + tooOld)
        phone.hears(AlertInput.MuteAll(Rules.NEVER), t0 + 3600)
        phone.hears(theirs(AlertKind.VERY_LOW, t0 + 7200, id = "b", esc = 5), t0 + 7200)
        assertEquals(listOf(t0, t0 + 7200), phone.rang.filter { it.second == AlertKind.VERY_LOW }.map { it.first })
    }

    @Test fun oneThatIsMutedOrTurnedOffStaysAway() {
        for (mute in listOf(AlertInput.Mute(AlertKind.LOW, 30), AlertInput.MuteAll(t0 + 1800), AlertInput.MuteAll(Rules.NEVER))) {
            val phone = low()
            phone.hears(mute, t0 + 60)
            assertEquals("$mute", emptyList<Pair<String, Boolean>>(), silent(phone.restarts(t0 + 120)))
        }
        // turned off just before the process ended, which nobody told the rules
        val off = low().restarts(t0 + 60, with = AlertSettings(on = false))
        assertEquals(emptyList<Pair<String, Boolean>>(), silent(off))
        assertEquals(listOf(AlertEffect.Clear(AlertKind.LOW, "a")), off.filterIsInstance<AlertEffect.Clear>())
    }

    /** A Mute all that ended while the app wasn't running: what it held back rings, and isn't shown without sound as well. */
    @Test fun whatRingsAsAMuteAllEndsIsPostedOnce() {
        val phone = Phone()
        phone.hears(AlertInput.MuteAll(t0 + 600), t0)
        // nobody answered it there, so it came through once; its repeat didn't
        phone.hears(theirs(AlertKind.VERY_LOW, t0 + 60, esc = 5), t0 + 60)
        phone.hears(theirs(AlertKind.VERY_LOW, t0 + 360, id = "b", esc = 10), t0 + 360)
        assertEquals("a", phone.slots[AlertGroup.LEVEL]?.id)
        assertEquals(listOf("b" to false), silent(phone.restarts(t0 + 660)))
    }

    /** With *Remind less* the alert up is an earlier one than the wearer's newest: that one is shown, and goes with the newest's end. */
    @Test fun oneWhoseRepeatWasSkippedIsUpAgain() {
        val phone = low()
        phone.hears(AlertInput.RemindLess(AlertKind.LOW), t0 + 60)
        phone.hears(theirs(AlertKind.LOW, t0 + 300, id = "b"), t0 + 300)
        assertEquals(listOf("a" to true), silent(phone.restarts(t0 + 310)))
        phone.hears(theirs(AlertKind.LOW, t0 + 320, id = "b", state = AlertEvent.State.CLEAR), t0 + 320)
        assertEquals(emptyMap<AlertGroup, Firing>(), phone.slots)
        // the skipped one's glucose is news of it too, when no reading comes
        val unread = low()
        unread.hears(AlertInput.RemindLess(AlertKind.LOW), t0 + 60)
        unread.hears(theirs(AlertKind.LOW, t0 + 600, id = "b"), t0 + 600)
        assertEquals(listOf("a" to true), silent(unread.restarts(t0 + tooOld)))
        assertEquals(emptyList<Pair<String, Boolean>>(), silent(unread.restarts(t0 + 600 + tooOld)))
    }

    /** This phone's clock was set back while the app wasn't running: its glucose is as old as it was. */
    @Test fun aClockSetBackLeavesItsAge() {
        val phone = low()
        phone.hears(AlertInput.Tick, t0 + 600)
        val back = 3600L
        assertEquals(listOf("a" to true), silent(phone.restarts(t0 + 600 - back)))
        assertEquals(t0 - back, phone.slots[AlertGroup.LEVEL]?.reading?.t)
    }

    /** When the process of a timeline's phone ends: never, right after everything that comes in, or it only starts for each. */
    private enum class Life { STAYS, RESTARTS, STARTS_FOR_EACH }

    /**
     * Every shared timeline on a phone that follows: the same rings, and the same alerts of hers up, whatever its process does. Only one
     * whose glucose is too old is gone after a start.
     */
    @Test fun everyTimelineHasTheSameAlertsUp() {
        val wrong = mutableListOf<String>()
        var seen = 0
        for (sc in AlertScenarios.load()) {
            val (settings, heard) = ScenarioWays.heardBy(AlertRole.FOLLOWER_MIRROR, sc)
            val start = heard.first().first

            fun lived(life: Life): Pair<Phone, TreeMap<Long, String>> {
                val phone = Phone(settings, start)
                val up = TreeMap<Long, String>()
                ScenarioWays.play(heard, { phone.next }) { input, t ->
                    if (life == Life.STARTS_FOR_EACH) phone.restarts(t)
                    phone.hears(input, t)
                    if (life == Life.RESTARTS) phone.restarts(t)
                    val hers = phone.slots.values.filter { it.kind != AlertKind.NO_DATA }
                    up[t] = hers.joinToString { "${it.kind.wire} ${it.id} ${it.escalated}" }
                }
                return phone to up
            }
            val (whole, stood) = lived(Life.STAYS)
            seen += stood.values.count { it.isNotEmpty() }
            for (life in listOf(Life.RESTARTS, Life.STARTS_FOR_EACH)) {
                val (dying, stands) = lived(life)

                // a process that starts for something looks first: this phone's own No data of that second may ring before the reading
                fun Phone.hers() = rang.filter { it.second != AlertKind.NO_DATA }
                if (whole.hers() != dying.hers()) wrong += "${sc.file}, ${sc.title}, $life: rang ${whole.hers()}, but ${dying.hers()}"

                fun expected(t: Long) = if (ScenarioWays.tooOld(heard, stands.floorKey(t))) "" else stood.floorEntry(t).value
                (stood.keys + stands.keys).sorted().find { expected(it) != stands.floorEntry(it).value }?.let {
                    val minute = (it - start) / 60.0
                    wrong += "${sc.file}, ${sc.title}, $life, minute $minute: ${expected(it)}, but ${stands.floorEntry(it).value}"
                }
            }
        }
        assertEquals(wrong.take(20).joinToString("\n"), 0, wrong.size)
        assertTrue("alerts of hers were up: $seen", seen > 1000)
    }
}
