// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.FollowerWitness
import app.mauri.sukrara.alerts.SensorEndNow
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.monitor.alerts.FollowerPhone.Life
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every shared timeline from the side of who follows: the driver's own follower (the bare rules, which the timelines hold to their
 * expectations) beside a whole [FollowerPhone], the hub and [AlertRuntime] as the app runs them. With *Their settings* and with this
 * phone's own rules, each also with the process ending after everything that happens, and with only the alarm between two of them.
 */
class FollowerTimelinesTest {
    private class Told(
        val phone: FollowerPhone,
        val t0: Long,
    ) : FollowerWitness by phone {
        val rules = mutableListOf<Pair<Long, String>>()

        override fun says(what: String, t: Long) {
            rules += t to what
        }

        private fun rings(l: List<Pair<Long, String>>) = l.filter { (_, what) -> FollowerPhone.QUIET.none(what::startsWith) }

        /** The rings that differ, each with why, as far as it is known ([Why]); the rest of what was said is compared by [others]. */
        fun rings(): List<Pair<Why?, String>> {
            val a = rings(rules).toMutableList()
            val b = phone.rings().toMutableList()
            for (x in a.toList()) if (b.remove(x)) a.remove(x)
            val out = mutableListOf<Pair<Why?, String>>()

            fun say(x: Pair<Long, String>) = "%.1f %s".format((x.first - t0) / 60.0, x.second)
            for (x in a.toList()) {
                val late =
                    b.firstOrNull { it.second == x.second && x.second == "Sensor ended" && it.first - x.first in 1..LATE_S } ?: continue
                a.remove(x)
                b.remove(late)
                out += Why.AFTER_A_START to "${say(x)}, on the phone ${say(late)}"
            }
            return out + a.map { null to "the rules alone: ${say(it)}" } + b.map { null to "the phone alone: ${say(it)}" }
        }

        fun others(): List<String> {
            fun byTime(l: List<Pair<Long, String>>) =
                l
                    .filter { (_, what) ->
                        FollowerPhone.QUIET.any(what::startsWith)
                    }.groupBy({ it.first }, { it.second })
                    .mapValues { it.value.sorted() }
            val a = byTime(rules)
            val b = byTime(phone.said)
            return (a.keys + b.keys).sorted().filter { a[it] != b[it] }.map { t ->
                "%.1f: the rules %s, the phone %s".format((t - t0) / 60.0, a[t].orEmpty(), b[t].orEmpty())
            }
        }

        /** When the two first ring otherwise. */
        fun firstOther(): Long? {
            val a = rings(rules).toMutableList()
            val b = phone.rings().toMutableList()
            for (x in a.toList()) if (b.remove(x)) a.remove(x)
            return (a + b).minOfOrNull { it.first }
        }

        fun ringsByMinute(): List<Pair<Int, String>> = phone.rings().map { ((it.first - t0) / 60).toInt() to it.second }

        fun differs(rings: Boolean): List<String> = if (rings) rings().map { it.second } else others()
    }

    /** Why a follower's phone rings otherwise than the bare rules. None of these is new: each is written down, or the driver's own way. */
    private enum class Why {
        /** SPEC §10: "After a start of the app or the source the readings get those 15 min to come first." */
        AFTER_A_START,

        /** SPEC §1 "A warm-up without its end": only the phone that reads MiniMed Mobile has this message. The driver gives it to both. */
        WARMUP_NOT_TOLD,

        /** The driver's: readings, then the sensor's end, all in the hour a new sensor warms up in; the follower's app says *warming up*. */
        ENDED_IN_ITS_WARMUP,

        /**
         * Its clock an hour behind, the hub drops the wearer's readings as from the future, and No data and home say so (#50). After a
         * start of the app No data doesn't: it waits for the source's start, which the clock of before dated in the hour to come.
         */
        CLOCK_BEHIND,

        /**
         * A repeat due in the very second of a reading that ends or changes it rings before it, where something else comes first: here
         * the driver's own follower gets the wearer's alert before its reading; a process that starts for a reading looks first.
         */
        SAME_SECOND,

        /** The driver's `follower restart` is a start of the source; an extension has none, and doesn't wait 15 min for its readings. */
        NO_SOURCE_TO_START,

        /**
         * A fault of today, small: with the service gone and refused, the alarm's process doesn't know the sensor's end any more
         * (AlertRuntime.resume restores `lastEnd`, not `sensorEnd`), so *Sensor ended*, and No data once the end is disproved, never ring.
         */
        SERVICE_GONE,

        /**
         * A fault of today (proposals/restart.txt): a Mute all that ends while the process is gone is forgotten as the next one starts
         * (AlertEngine.restore), so a low that lasts rings at its repeat, not at the Mute's end.
         */
        MUTE_ENDED_MEANWHILE,

        /** The timeline's device sleeps, a computer; an iPhone's system rings the plan's No data on time also with everything asleep. */
        NEVER_ASLEEP,

        /** The same ring in other words: after more than 5 min off, nobody knows how old the carbs are (SPEC §1 "Insulin and carbs"). */
        CARBS_AGE_UNKNOWN,
    }

    /** What isn't seen from one ring alone, by its timeline and the phone's [life]. */
    private fun why(title: String, life: Life, t: Told, how: String): Why? =
        when {
            life.sleeps && t.phone.slept && how.endsWith("No glucose data") -> Why.NEVER_ASLEEP
            "MiniMed" in title -> Why.WARMUP_NOT_TOLD
            "A sensor that fails before its end, said by" in title -> Why.ENDED_IN_ITS_WARMUP
            "The follower's clock set back an hour" in title -> Why.CLOCK_BEHIND
            life == Life.LOOKS && "Turned off on this device it says nothing" in title -> Why.AFTER_A_START
            life == Life.PUSHES && t.phone.restarted -> Why.NO_SOURCE_TO_START
            life == Life.ALARM_ONLY && title.startsWith("treatments.txt: The carbs' window ends") -> Why.CARBS_AGE_UNKNOWN
            life == Life.ALARM_ONLY && title.startsWith("missed.txt: A gap shorter than their repeats") -> Why.MUTE_ENDED_MEANWHILE
            life == Life.ALARM_ONLY && ("sensor-ended.txt" in title || t.phone.sensorEnds) -> Why.SERVICE_GONE
            t.firstOther()?.let { it in t.phone.heardAt } == true -> Why.SAME_SECOND
            else -> null
        }

    private fun told(sc: AlertScenarios.Scenario, mirror: Boolean, life: Life, alarmLate: Boolean = false): Told {
        lateinit var told: Told
        val all = sc.copy(mirror = true, own = !mirror, ended = true, shows = true, wrist = false)
        AlertScenarios.run(all, { s, t0 -> Told(FollowerPhone(mirror, s, t0, life, alarmLate), t0).also { told = it } })
        return told
    }

    private fun compare(mirror: Boolean, life: Life) {
        // an iPhone's system only rings: what stands is right again with the next look
        val iPhone = life.sleeps

        class Compared(
            val title: String,
            val said: Int,
            val rings: List<Pair<Why?, String>>,
            val rest: List<String>,
            val faults: List<String>,
        )
        val all =
            AlertScenarios
                .load()
                .parallelStream()
                .map { sc ->
                    val title = "${sc.file}: ${sc.title}"
                    val t = told(sc, mirror, life)
                    val rings = t.rings().map { (why, how) -> (why ?: why(title, life, t, how)) to how }
                    Compared(title, t.rules.size, rings, if (iPhone) emptyList() else t.others(), t.phone.faults.distinct())
                }.toList()
        val name = "FOLLOWER ${if (mirror) "mirror" else "own"} $life"
        println(
            "$name: ${all.size} timelines, ${all.sumOf { it.said }} things said, " +
                "${all.count { it.rings.isNotEmpty() }} differ in a ring, ${all.count { it.rest.isNotEmpty() }} in the rest",
        )
        for (t in all) {
            t.rings.take(4).forEach { println("$name RING ${t.title} | ${it.second}") }
            t.rest.take(4).forEach { println("$name REST ${t.title} | $it") }
            t.faults.take(3).forEach { println("$name FAULT ${t.title} | $it") }
        }
        val why = all.flatMap { t -> t.rings.map { t.title to it.first } }
        println(
            "$name: why: " +
                why.groupBy { it.second }.map { (w, l) -> "$w ${l.size} rings in ${l.map { it.first }.distinct().size} timelines" },
        )
        assertEquals("$name: rings nobody can explain", emptyList<String>(), why.filter { it.second == null }.map { it.first }.distinct())
        assertEquals("$name: faults", emptyList<String>(), all.filter { it.faults.isNotEmpty() }.map { it.title })
    }

    /** After each thing that comes the same stands on the screen as on a phone whose app never ends, with the same glucose. */
    private fun stands(mirror: Boolean, life: Life) {
        val name = "FOLLOWER ${if (mirror) "mirror" else "own"} $life"
        val wrong =
            AlertScenarios
                .load()
                .parallelStream()
                .map { sc ->
                    val a = told(sc, mirror, Life.STAYS)
                    val b = told(sc, mirror, life)
                    val at =
                        a.phone.stands.keys.filter {
                            it in b.phone.stands && a.phone.stands[it] != b.phone.stands[it] &&
                                !explained(sc.title, life, a.phone, b.phone, it)
                        }
                    "${sc.file}: ${sc.title}" to
                        at.map { "%.1f: awake %s, here %s".format((it - a.t0) / 60.0, a.phone.stands[it], b.phone.stands[it]) }
                }.filter { it.second.isNotEmpty() }
                .toList()
        println("$name: what stands differs in ${wrong.size} timelines, ${wrong.sumOf { it.second.size }} times")
        wrong.forEach { (title, how) -> how.take(3).forEach { println("$name STANDS $title | $it") } }
        assertEquals("$name: what stands", emptyList<String>(), wrong.map { it.first })
    }

    /**
     * What stands follows from what rang. *Sensor ended* comes up to 15 min later after a start of the app ([Why.AFTER_A_START]). And with
     * the clock an hour behind, a source that started by the clock of before starts in an hour: after any start of the app no data waits
     * for it, on Android too ([Why.CLOCK_BEHIND]).
     */
    private fun explained(title: String, life: Life, awake: FollowerPhone, here: FollowerPhone, t: Long): Boolean {
        val missing = awake.stands.getValue(t) - here.stands.getValue(t).toSet()
        val more = here.stands.getValue(t) - awake.stands.getValue(t).toSet()
        if (life.sleeps && here.slept) return (missing + more).all { it.startsWith("No glucose data") }
        // with No data up the awake phone has no low there
        if (title.startsWith("The follower's clock set back an hour")) {
            return missing.isNotEmpty() &&
                missing.all { it.startsWith("No glucose data") }
        }
        // a fault of today (proposals/restart.txt): the awake phone's rules forgot its own low as it started, and nobody takes it away;
        // an iPhone's screen is told whole at every look
        if (!awake.mirror && title == "Sukrara starts again here with a glucose over 15 minutes old: their low goes") {
            return more.isEmpty() && missing.all { it == "Low glucose at 65" }
        }
        val rings = here.rings().any { (s, what) -> what == "Sensor ended" && s - t in 0..LATE_S }
        return more.isEmpty() && missing.all { it in FollowerPhone.ENDED } && (rings || here.stands.lastKey() - t < LATE_S)
    }

    @Test fun whatStandsRestarted() = stands(mirror = true, Life.RESTARTS)

    @Test fun whatStandsOwnRestarted() = stands(mirror = false, Life.RESTARTS)

    @Test fun whatStandsOnAnIPhone() = stands(mirror = true, Life.LOOKS)

    @Test fun whatStandsOwnOnAnIPhone() = stands(mirror = false, Life.LOOKS)

    @Test fun whatStandsByPushesOnAnIPhone() = stands(mirror = true, Life.PUSHES)

    @Test fun whatStandsOwnByPushesOnAnIPhone() = stands(mirror = false, Life.PUSHES)

    /**
     * The wearer's phone is gone from [from] on, right after an alert of theirs: no reading and no word comes any more. This phone is
     * looked at, mutes everything for a while, and is looked at again. [starts]: it also starts again.
     */
    private class Gone(
        val phone: FollowerPhone,
        private val from: Long,
        private val starts: Boolean,
    ) : FollowerWitness by phone {
        override fun gets(input: AlertInput, t: Long) = if (t < from) phone.gets(input, t) else Unit

        override fun pump(feed: PumpAlarmsNow, t: Long) = if (t < from) phone.pump(feed, t) else Unit

        override fun sensor(end: SensorEndNow?, t: Long) = if (t < from) phone.sensor(end, t) else Unit

        override fun restarts(t: Long) = if (t < from) phone.restarts(t) else Unit

        override fun swipes(what: String, t: Long) = if (t < from) phone.swipes(what, t) else Unit

        override fun lock(locked: Boolean, t: Long) = if (t < from) phone.lock(locked, t) else Unit

        override fun asleep(on: Boolean, t: Long) = if (t < from) phone.asleep(on, t) else Unit

        override fun clock(offset: Long, t: Long) = if (t < from) phone.clock(offset, t) else Unit

        override fun ends(t: Long) {
            fun min(m: Int) = from + m * 60L
            listOf(16, 18).forEach { phone.looks(min(it)) }
            if (starts) phone.startsAgain(from + STARTS_S)
            phone.gets(AlertInput.MuteAll(min(45) + phone.offset), min(21))
            phone.looks(min(30))
            phone.looks(min(50))
            phone.ends(min(70))
        }
    }

    /** Every timeline with an alert of the wearer's up, whose readings then stop: the same rings and the same on the screen. */
    private fun theirAlertStays(life: Life, starts: Boolean) {
        val name = "FOLLOWER gone ${if (starts) "and started again " else ""}$life"

        fun phone(sc: AlertScenarios.Scenario, life: Life, from: Long): FollowerPhone {
            lateinit var gone: Gone
            val all = sc.copy(mirror = true, own = false, ended = true, shows = true, wrist = false)
            AlertScenarios.run(all, { s, t0 -> Gone(FollowerPhone(true, s, t0, life), from, starts).also { gone = it } })
            return gone.phone
        }
        val all =
            AlertScenarios
                .load()
                .parallelStream()
                .map { sc ->
                    val first = told(sc, mirror = true, Life.STAYS).phone.theirsAt ?: return@map null
                    val a = phone(sc, Life.STAYS, first + 1)
                    val b = phone(sc, life, first + 1)
                    val t0 = AlertScenarios.startOf(sc)
                    // the plan rang it since the last look, and after another start of the phone nobody can say so: once more
                    val twice =
                        b.rings().filter { (t, what) ->
                            starts && t == first + 1 + STARTS_S && b.rings().any { it.second == what && it.first in t - 60 until t }
                        }
                    val rings =
                        (a.rings() - b.rings().toSet()).map { "not here $it" } +
                            (b.rings() - a.rings().toSet() - twice.toSet()).map { "only here $it" }
                    val stands =
                        a.stands.keys.filter { a.stands[it] != b.stands[it] }.map {
                            "awake ${a.stands[it]}, here ${b.stands[it]}" to
                                it
                        }
                    "${sc.file}: ${sc.title}" to (rings + stands.map { "%.1f %s".format((it.second - t0) / 60.0, it.first) })
                }.toList()
                .filterNotNull()
        val wrong = all.filter { it.second.isNotEmpty() }
        println("$name: ${all.size} timelines, ${wrong.size} differ")
        wrong.forEach { (title, how) -> how.take(3).forEach { println("$name GONE $title | $it") } }
        assertEquals(name, emptyList<String>(), wrong.map { it.first })
        assertTrue("$name: only ${all.size}", all.size > 100)
    }

    @Test fun theirAlertStaysOnAnIPhone() = theirAlertStays(Life.LOOKS, starts = false)

    @Test fun theirAlertStaysByPushesOnAnIPhone() = theirAlertStays(Life.PUSHES, starts = false)

    /** After a start of the phone it is Android's after a start: what is too old goes, and what came of it nobody knows. */
    @Test fun theirAlertAfterAStartOfAnIPhone() = theirAlertStays(Life.LOOKS, starts = true)

    @Test fun theirAlertAfterAStartByPushesOnAnIPhone() = theirAlertStays(Life.PUSHES, starts = true)

    @Test fun trace() {
        val all = AlertScenarios.load()
        for ((title, life) in listOf(
            "No data after 20 min without a reading, every 60" to Life.STAYS,
            "The alert goes when the reading gets old, then no data" to Life.STAYS,
            "A mute covers very low too" to Life.RESTARTS,
        )) {
            val sc = all.first { it.title.startsWith(title) }
            val lines = mutableListOf<String>()
            AlertScenarios.run(sc.copy(mirror = true, own = true, ended = true, shows = true), { s, t0 ->
                Told(FollowerPhone(false, s, t0, life).also { it.trace = lines }, t0)
            })
            println("FOLLOWER TRACE $title $life: " + lines.takeLast(40).joinToString(" | "))
        }
    }

    @Test fun theirSettings() = compare(mirror = true, Life.STAYS)

    @Test fun ownRules() = compare(mirror = false, Life.STAYS)

    @Test fun theirSettingsRestarted() = compare(mirror = true, Life.RESTARTS)

    @Test fun ownRulesRestarted() = compare(mirror = false, Life.RESTARTS)

    @Test fun theirSettingsWithoutTheService() = compare(mirror = true, Life.ALARM_ONLY)

    @Test fun ownRulesWithoutTheService() = compare(mirror = false, Life.ALARM_ONLY)

    @Test fun theirSettingsOnAnIPhone() = compare(mirror = true, Life.LOOKS)

    @Test fun ownRulesOnAnIPhone() = compare(mirror = false, Life.LOOKS)

    @Test fun theirSettingsByPushesOnAnIPhone() = compare(mirror = true, Life.PUSHES)

    @Test fun ownRulesByPushesOnAnIPhone() = compare(mirror = false, Life.PUSHES)

    /** contracts/alerts/proposals/followers.txt. */
    @Test fun proposals() {
        val file = AlertScenarios.dir().resolveSibling("proposals/followers.txt")
        val wrong =
            AlertScenarios.parse(file.name, file.readText()).flatMap { sc ->
                // by what the file expects: the bare rules can be at fault too
                val want = sc.lines.flatMap { l -> l.expect.map { l.minute to it.removePrefix("follower ") } }
                Life.entries.map { it to told(sc, mirror = !sc.own, it).ringsByMinute() }.filter { it.second != want }.map { (life, how) ->
                    println("FOLLOWER proposal $life: ${sc.title} | $how")
                    "$life: ${sc.title}"
                }
            }
        assertEquals(emptySet<String>(), wrong.toSet())
    }

    /** contracts/alerts/proposals/restart.txt, each still wrong. A cured one goes into `scenarios`, and its exception here goes. */
    @Test fun faultsOfToday() {
        val file = AlertScenarios.dir().resolveSibling("proposals/restart.txt")
        val all = AlertScenarios.parse(file.name, file.readText()).associate { it.title to AlertScenarios.run(it) }
        all.forEach { (title, wrong) -> println("FOLLOWER fault of today: $title | $wrong") }
        assertEquals("faults", 2, all.size)
        assertEquals("cured", emptySet<String>(), all.filterValues { it.isEmpty() }.keys)
    }

    /** The wearer's own No data comes in the second this phone's is due, before its alarm is through: No data rings all the same (#394). */
    @Test fun theWearersNoDataFirst() {
        val sc = AlertScenarios.load().first { it.title.startsWith("No data after 20 min without a reading, every 60") }
        val wrong = Life.entries.filter { told(sc, mirror = true, it, alarmLate = true).differs(rings = true).isNotEmpty() }
        println("FOLLOWER the wearer's No data first: wrong in $wrong")
        assertEquals(emptyList<Life>(), wrong)
    }

    private companion object {
        const val LATE_S = 15 * 60L + 1

        /** When [Gone]'s phone starts again, a minute after a look (s). */
        const val STARTS_S = 19 * 60L
    }
}
