// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.FollowerWitness
import app.mauri.sukrara.monitor.alerts.FollowerPhone.Life
import org.junit.Assert.assertEquals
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

        private fun rings(l: List<Pair<Long, String>>) = l.filter { (_, what) -> QUIET.none(what::startsWith) }

        /** The rings that differ, each with why, as far as it is known ([Why]); the rest of what was said is compared by [others]. */
        fun rings(): List<Pair<Why?, String>> {
            val a = rings(rules).toMutableList()
            val b = rings(phone.said).toMutableList()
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
                l.filter { (_, what) -> QUIET.any(what::startsWith) }.groupBy({ it.first }, { it.second }).mapValues { it.value.sorted() }
            val a = byTime(rules)
            val b = byTime(phone.said)
            return (a.keys + b.keys).sorted().filter { a[it] != b[it] }.map { t ->
                "%.1f: the rules %s, the phone %s".format((t - t0) / 60.0, a[t].orEmpty(), b[t].orEmpty())
            }
        }

        /** When the two first ring otherwise. */
        fun firstOther(): Long? {
            val a = rings(rules).toMutableList()
            val b = rings(phone.said).toMutableList()
            for (x in a.toList()) if (b.remove(x)) a.remove(x)
            return (a + b).minOfOrNull { it.first }
        }

        fun ringsByMinute(): List<Pair<Int, String>> = rings(phone.said).map { ((it.first - t0) / 60).toInt() to it.second }

        fun differs(rings: Boolean): List<String> = if (rings) rings().map { it.second } else others()
    }

    /** Why a follower's phone rings otherwise than the bare rules. None of these is new: each is written down, or the driver's own way. */
    private enum class Why {
        /** SPEC §10: "After a start of the app or the source the readings get those 15 min to come first." */
        AFTER_A_START,

        /** SPEC §1 "A warm-up without its end": "Only the Android phone that reads MiniMed Mobile has this message." The driver gives it to both. */
        WARMUP_NOT_TOLD,

        /** The driver's: readings, then the sensor's end, all inside the hour a new sensor warms up in; the follower's app says *warming up*. */
        ENDED_IN_ITS_WARMUP,

        /** Its clock an hour behind, the hub drops the wearer's readings as from the future, and No data and home say so (#50). */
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

        /** The same ring in other words: after more than 5 min off, nobody knows how old the carbs are (SPEC §1 "Insulin and carbs"). */
        CARBS_AGE_UNKNOWN,
    }

    /** What isn't seen from one ring alone, by its timeline and the phone's [life]. */
    private fun why(title: String, life: Life, t: Told): Why? =
        when {
            "MiniMed" in title -> Why.WARMUP_NOT_TOLD
            "A sensor that fails before its end, said by" in title -> Why.ENDED_IN_ITS_WARMUP
            "The follower's clock set back an hour" in title -> Why.CLOCK_BEHIND
            life == Life.LOOKS && "Turned off on this device it says nothing" in title -> Why.AFTER_A_START
            life == Life.PUSHES && t.phone.restarted -> Why.NO_SOURCE_TO_START
            life == Life.ALARM_ONLY && title.startsWith("treatments.txt: The carbs' window ends") -> Why.CARBS_AGE_UNKNOWN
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
        val all =
            AlertScenarios
                .load()
                .parallelStream()
                .map { "${it.file}: ${it.title}" to told(it, mirror, life) }
                .toList()
        val name = "FOLLOWER ${if (mirror) "mirror" else "own"} $life"
        val rings = all.filter { (_, t) -> t.differs(rings = true).isNotEmpty() }
        // an iPhone's system only rings: what stands is right again with the next look
        val iPhone = life == Life.LOOKS || life == Life.PUSHES
        val rest = all.filter { (_, t) -> !iPhone && t.differs(rings = false).isNotEmpty() }
        println(
            "$name: ${all.size} timelines, ${all.sumOf { (_, t) -> t.rules.size }} things said, " +
                "${rings.size} differ in a ring, ${rest.size} in the rest",
        )
        for ((title, t) in all) {
            t.differs(rings = true).take(4).forEach { println("$name RING $title | $it") }
            if (!iPhone) t.differs(rings = false).take(4).forEach { println("$name REST $title | $it") }
            t.phone.faults
                .distinct()
                .take(3)
                .forEach { println("$name FAULT $title | $it") }
        }
        val why = all.flatMap { (title, t) -> t.rings().map { (why, _) -> title to (why ?: why(title, life, t)) } }
        println(
            "$name: why: " +
                why.groupBy { it.second }.map { (w, l) -> "$w ${l.size} rings in ${l.map { it.first }.distinct().size} timelines" },
        )
        assertEquals("$name: rings nobody can explain", emptyList<String>(), why.filter { it.second == null }.map { it.first }.distinct())
        assertEquals("$name: faults", emptyList<String>(), all.filter { (_, t) -> t.phone.faults.isNotEmpty() }.map { it.first })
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
                        a.phone.stands.keys
                            .filter { it in b.phone.stands && a.phone.stands[it] != b.phone.stands[it] }
                    "${sc.file}: ${sc.title}" to
                        at.map { "%.1f: awake %s, here %s".format((it - a.t0) / 60.0, a.phone.stands[it], b.phone.stands[it]) }
                }.filter { it.second.isNotEmpty() }
                .toList()
        println("$name: what stands differs in ${wrong.size} timelines, ${wrong.sumOf { it.second.size }} times")
        wrong.forEach { (title, how) -> how.take(3).forEach { println("$name STANDS $title | $it") } }
        assertEquals("$name: what stands", emptyList<String>(), wrong.map { it.first })
    }

    @Test fun whatStandsRestarted() = stands(mirror = true, Life.RESTARTS)

    @Test fun whatStandsOwnRestarted() = stands(mirror = false, Life.RESTARTS)

    @Test fun whatStandsOnAnIPhone() = stands(mirror = true, Life.LOOKS)

    @Test fun whatStandsOwnOnAnIPhone() = stands(mirror = false, Life.LOOKS)

    @Test fun whatStandsByPushesOnAnIPhone() = stands(mirror = true, Life.PUSHES)

    @Test fun whatStandsOwnByPushesOnAnIPhone() = stands(mirror = false, Life.PUSHES)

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

    /** The wearer's own No data comes in the second this phone's is due, before its alarm is through: No data rings all the same (#394). */
    @Test fun theWearersNoDataFirst() {
        val sc = AlertScenarios.load().first { it.title.startsWith("No data after 20 min without a reading, every 60") }
        val wrong = Life.entries.filter { told(sc, mirror = true, it, alarmLate = true).differs(rings = true).isNotEmpty() }
        println("FOLLOWER the wearer's No data first: wrong in $wrong")
        assertEquals(emptyList<Life>(), wrong)
    }

    private companion object {
        const val LATE_S = 15 * 60L + 1

        /** What is no ring. */
        val QUIET = listOf("clear ", "show ", "resume ", "answered ", "back ", "wrist ")
    }
}
