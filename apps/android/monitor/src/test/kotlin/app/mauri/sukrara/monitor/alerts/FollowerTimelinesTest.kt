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

        /** The moments (in minutes) where the two do something else, of the rings or of the rest. */
        fun differs(rings: Boolean): List<String> {
            fun byTime(l: List<Pair<Long, String>>) =
                l.filter { (_, what) -> QUIET.none(what::startsWith) == rings }.groupBy({ it.first }, { it.second }).mapValues { it.value.sorted() }
            val a = byTime(rules)
            val b = byTime(phone.said)
            return (a.keys + b.keys).sorted().filter { a[it] != b[it] }.map { t ->
                "%.1f: the rules %s, the phone %s".format((t - t0) / 60.0, a[t].orEmpty(), b[t].orEmpty())
            }
        }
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
        assertEquals("$name: rings", emptyList<String>(), rings.map { it.first })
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
                Life.entries.map { it to told(sc, mirror = !sc.own, it).differs(rings = true) }.filter { it.second.isNotEmpty() }.map { (life, how) ->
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
        assertEquals(listOf(Life.STAYS, Life.ALARM_ONLY), wrong)
    }

    private companion object {
        const val OFF_AT_NIGHT = "No data off at night on this phone: the app starts again in the night"
        const val ONLY_AT_NIGHT = "No data only at night on this phone: its alarm finds the service gone"
        val AT_FAULT = setOf("STAYS: $OFF_AT_NIGHT", "RESTARTS: $OFF_AT_NIGHT", "ALARM_ONLY: $OFF_AT_NIGHT", "ALARM_ONLY: $ONLY_AT_NIGHT")

        /** What is no ring. */
        val QUIET = listOf("clear ", "show ", "resume ", "answered ", "back ", "wrist ")
    }
}
