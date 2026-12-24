// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.Headlines
import app.mauri.sukrara.monitor.alerts.AlertWakeTimelinesTest.Asleep
import app.mauri.sukrara.monitor.alerts.AlertWakeTimelinesTest.Awake
import app.mauri.sukrara.monitor.alerts.AlertWakeTimelinesTest.Chaos
import app.mauri.sukrara.monitor.alerts.AlertWakeTimelinesTest.Rang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Made-up days, the same for both phones: one never sleeps, the other only wakes, also for nothing at any moment, with two processes in
 * each other's way, and with looks that end half way. What is lost and what is more is counted, a crash's second rings apart.
 */
class AlertWakeChaosTest {
    /** A day of [seed]: glucose that wanders, gaps, treatments, everything the person can do, the night, and the clock put wrong. */
    private fun day(
        seed: Int,
        clock: Boolean,
    ): AlertScenarios.Scenario {
        val r = Random(seed)
        val settings = mutableListOf<String>()
        if (r.nextInt(3) == 0) settings += listOf("night=on", "night.low=${60 + r.nextInt(30)}", "night.high=${180 + r.nextInt(80)}")
        if (r.nextInt(4) == 0) settings += "night.no_data=off"
        if (r.nextInt(3) == 0) settings += listOf("falling_fast=on", "rising_fast=on")
        if (r.nextInt(3) == 0) settings += "low.repeat=${listOf(0, 5, 15, 30).random(r)}"
        if (r.nextInt(4) == 0) settings += listOf("persist.low=10", "persist.high=20", "persist.margin=5")
        val lines = mutableListOf<AlertScenarios.Line>()
        var m = 0
        var glucose = 120
        var off = false
        while (m < 11 * 60) {
            val gap = 3 + r.nextInt(38)
            val to = (glucose + r.nextInt(-130, 131)).coerceIn(42, 380)
            val kind = listOf("very_low", "low", "high", "very_high", "falling_fast", "no_data").random(r)
            val event =
                when (r.nextInt(20)) {
                    in 0..9 -> "glucose $glucose moving ${(to - glucose) * 10 / gap / 10.0}".also { glucose = to }
                    10 -> "carbs 15"
                    11 -> "insulin 3"
                    12 -> "mute $kind ${10 + r.nextInt(80)}"
                    13 -> "relax $kind"
                    14 -> "unmute $kind"
                    15 -> "unrelax $kind"
                    16 -> if (r.nextBoolean()) "mute all ${10 + r.nextInt(200)}" else "unmute all"
                    17, 18 -> (if (off) "sensor on" else "sensor off").also { off = !off }
                    else -> if (clock && r.nextInt(3) == 0) "clock ${listOf("back", "forward").random(r)} 1h" else "set low.repeat=${listOf(5, 10).random(r)}"
                }
            val all = if (m == 0) listOf("readings every ${listOf(1, 1, 5).random(r)}", "glucose $glucose") else listOf(event)
            lines += AlertScenarios.Line(m, m * 60, all, emptyList())
            m += gap
        }
        return AlertScenarios.Scenario("random", "day $seed", settings, lines, m + 90, mirror = false, at = listOf(8 * 60, 21 * 60).random(r))
    }

    private class Count(
        val rings: Int,
        val lost: List<Rang>,
        val more: List<Rang>,
        /** More too, but planned for the very second in which something came that would have ended or changed it: a plan's known limit. */
        val tied: Int,
        val looks: Int,
        val crashes: Int,
        /** What came around the first ring that differs. */
        val around: String,
    )

    private fun run(
        name: String,
        clock: Boolean = false,
        chaos: (Int) -> Chaos,
    ): List<Pair<Int, Count>> {
        val all =
            (1..DAYS)
                .toList()
                .parallelStream()
                .map { seed ->
                    val sc = day(seed, clock)
                    lateinit var awake: Awake
                    lateinit var asleep: Asleep
                    AlertScenarios.run(sc) { s, t0 -> Asleep(s, t0, chaos(seed)).also { asleep = it } }
                    asleep.ends((sc.end + 1) * 60L)
                    AlertScenarios.run(sc) { s, t0 -> Awake(s, t0, asleep.forNothing).also { awake = it } }
                    awake.ends((sc.end + 1) * 60L - 1)
                    val a = awake.rang.toMutableList()
                    val b = asleep.rang().toMutableList()
                    // two that wait for each other can need more than the rest of the second
                    val slack = if (asleep.crashes > 0) SLACK_S else if (asleep.two) 2L else 0L
                    // each ring of the one with the nearest of the other that it can be
                    for (x in awake.rang) {
                        val same = b.filter { it.what.substringBefore(" ·") == x.what.substringBefore(" ·") && it.s in x.s..x.s + slack }
                        val y = same.minByOrNull { it.s } ?: continue
                        a -= x
                        b -= y
                    }
                    val tied = b.filter { x -> asleep.two && (x.s in asleep.came || x.s - 1 in asleep.came) }
                    b -= tied.toSet()
                    // after a crash the ring that is late and the next repeat can be one, and the repeats count from it: heard all the same
                    if (asleep.crashes > 0) a.removeAll { x -> asleep.rang().any { place(it) == place(x) && it.s in x.s - REPEAT_S..x.s + slack } }
                    seed to Count(awake.rang.size, a, b, tied.size, asleep.count, asleep.crashes, around(sc, (a + b).minOfOrNull { it.s }, awake.rang, asleep.rang()))
                }.toList()
        println(
            "WAKE $name: $DAYS days, ${all.sumOf { it.second.looks }} looks, ${all.sumOf { it.second.crashes }} crashes, " +
                "${all.sumOf { it.second.rings }} rings, ${all.sumOf { it.second.lost.size }} lost, ${all.sumOf { it.second.more.size }} more, ${all.sumOf { it.second.tied }} tied",
        )
        all.filter { it.second.lost.isNotEmpty() || it.second.more.isNotEmpty() }.take(12).forEach { (seed, c) ->
            println("WAKE $name day $seed | lost ${c.lost.take(2)} more ${c.more.take(2)} | ${c.around}")
        }
        return all
    }

    private fun around(sc: AlertScenarios.Scenario, s: Long?, a: List<Rang>, b: List<Rang>): String {
        val near = (s ?: return "").let { it - 3000..it + 400 }

        fun of(l: List<Rang>) = l.filter { it.s in near }.joinToString { "${it.s / 60.0} ${it.what.substringBefore(" glucose")}" }
        val came = sc.lines.filter { it.at in near || it.minute == 0 }.joinToString { "${it.minute} ${it.events}" }
        return "${sc.settings} $came | awake ${of(a)} | asleep ${of(b)}"
    }

    private fun place(r: Rang) = AlertKind.entries.firstOrNull { r.what.startsWith(Headlines.english(it, 0)) }?.group

    private fun nothingWrong(all: List<Pair<Int, Count>>) {
        assertEquals("lost", emptyList<Int>(), all.filter { it.second.lost.isNotEmpty() }.map { it.first })
        assertEquals("more", emptyList<Int>(), all.filter { it.second.more.isNotEmpty() }.map { it.first })
    }

    @Test fun wokenByWhatComes() = nothingWrong(run("random") { Chaos(it) })

    /**
     * A clock put wrong tells an app that is awake at once; one that sleeps learns of it with the next thing that comes, and until then
     * the plan goes on by the time that passes (SPEC §1 "The clock": a jump ahead makes what is due by it ring at once). Only counted.
     */
    @Test fun withTheClockPutWrong() {
        run("random, the clock put wrong", clock = true) { Chaos(it) }
    }

    @Test fun wokenForNothing() = nothingWrong(run("random moments") { Chaos(it, moments = true) })

    @Test fun twoAtOnce() = nothingWrong(run("two writers") { Chaos(it, moments = true, two = true) })

    /** Nothing is ever lost; what rings twice is a crash's, and no more than the crashes. */
    @Test fun looksThatEnd() {
        val all = run("crashes") { Chaos(it, moments = true, two = true, crashes = true) }
        assertEquals("lost", emptyList<Int>(), all.filter { it.second.lost.isNotEmpty() }.map { it.first })
        assertTrue("more than the crashes", all.all { (_, c) -> c.more.size <= c.crashes })
    }

    private companion object {
        const val DAYS = 400

        /** After a crash the next look rings, and that comes with the next reading (5 min) or by the plan's retry. */
        const val REPEAT_S = 5 * 60L
        const val SLACK_S = 6 * 60L
    }
}
