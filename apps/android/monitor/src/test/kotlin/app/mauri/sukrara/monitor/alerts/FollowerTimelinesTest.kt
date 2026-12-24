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
            // past the sensor's end, or as it warms up: up and away in one second, as the app starts
            for (x in b.toList()) {
                val gone = x.second == NO_DATA && (x.first to "clear no_data") in phone.said
                if (gone && phone.started.any { it == x.first } && b.remove(x)) out += Why.SENSOR_NOT_SAID to "the phone rings and takes back ${say(x)}"
            }
            for (x in a.toList()) {
                val late = b.firstOrNull { it.second == x.second && x.second == "Sensor ended" && it.first - x.first in 1..LATE_S } ?: continue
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

        fun ringsByMinute(): List<Pair<Int, String>> = rings(phone.said).map { ((it.first - t0) / 60).toInt() to it.second }

        fun differs(rings: Boolean): List<String> = if (rings) rings().map { it.second } else others()
    }

    /** Why a follower's phone rings otherwise than the bare rules. */
    private enum class Why {
        /**
         * A fault of today: as the app starts, the hub says "no sensor" until its source is attached, and the runtime believes it: past the
         * end of a sensor, or while one warms up, No data rings and goes again (AlertRuntime.feed; SensorEndNotifier waits, #300).
         */
        SENSOR_NOT_SAID,

        /** SPEC §10: "After a start of the app or the source the readings get those 15 min to come first." */
        AFTER_A_START,

        /** SPEC §1 "A warm-up without its end": "Only the Android phone that reads MiniMed Mobile has this message." The driver gives it to both. */
        WARMUP_NOT_TOLD,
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
        println("$name: ${all.size} timelines, ${all.sumOf { (_, t) -> t.rules.size }} things said, ${rings.size} differ in a ring, ${rest.size} in the rest")
        for ((title, t) in all) {
            t.differs(rings = true).take(4).forEach { println("$name RING $title | $it") }
            if (!iPhone) t.differs(rings = false).take(4).forEach { println("$name REST $title | $it") }
            t.phone.faults.distinct().take(3).forEach { println("$name FAULT $title | $it") }
        }
        val why = all.flatMap { (title, t) -> t.rings().map { (why, _) -> title to (Why.WARMUP_NOT_TOLD.takeIf { "MiniMed" in title } ?: why) } }
        println("$name: why: " + why.groupBy { it.second }.map { (w, l) -> "$w ${l.size} rings in ${l.map { it.first }.distinct().size} timelines" })
        assertEquals("$name: rings nobody can explain", emptyList<String>(), why.filter { it.second == null }.map { it.first }.distinct())
        // an iPhone's entry keeps the sensor it knew
        assertEquals("$name: No data as it starts", life == Life.RESTARTS || life == Life.ALARM_ONLY || life == Life.STAYS, why.any { it.second == Why.SENSOR_NOT_SAID })
        assertEquals("$name: faults", emptyList<String>(), all.filter { (_, t) -> t.phone.faults.isNotEmpty() }.map { it.first })
    }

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

    /**
     * contracts/alerts/proposals/followers.txt. [AT_FAULT]: what Android does wrong today; when one of them is right, take it out.
     */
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
        assertEquals(AT_FAULT, wrong.toSet())
    }

    /**
     * At fault on Android today: the wearer's alert that comes in the second this phone's own No data is due, before its alarm is
     * through, takes the alarm away, and No data never rings (AlertMachine.handle, `Remote`). When this fails, it is cured.
     */
    @Test fun theWearersNoDataFirst() {
        val sc = AlertScenarios.load().first { it.title.startsWith("No data after 20 min without a reading, every 60") }
        val wrong = Life.entries.filter { told(sc, mirror = true, it, alarmLate = true).differs(rings = true).isNotEmpty() }
        println("FOLLOWER the wearer's No data first: wrong in $wrong")
        // a process that starts for the event looks at everything
        assertEquals(listOf(Life.STAYS), wrong)
    }

    private companion object {
        const val OFF_AT_NIGHT = "No data off at night on this phone: the app starts again in the night"
        const val NIGHT_BEGINS = "No data only at night on this phone: the night begins with the readings gone"
        val AT_FAULT = setOf("STAYS: $OFF_AT_NIGHT", "RESTARTS: $OFF_AT_NIGHT", "ALARM_ONLY: $OFF_AT_NIGHT") + Life.entries.map { "$it: $NIGHT_BEGINS" }

        const val NO_DATA = "No glucose data"
        const val LATE_S = 15 * 60L + 1

        /** What is no ring. */
        val QUIET = listOf("clear ", "show ", "resume ", "answered ", "back ", "wrist ")
    }
}
