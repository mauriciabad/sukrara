// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.Headlines
import app.mauri.sukrara.monitor.alerts.AlertWakeTimelinesTest.Asleep
import app.mauri.sukrara.monitor.alerts.AlertWakeTimelinesTest.Awake
import app.mauri.sukrara.monitor.alerts.AlertWakeTimelinesTest.Rang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Made-up days, the same for both phones: one never sleeps, the other only wakes, also for nothing at any moment, with two processes in
 * each other's way, and with looks that end or are suspended half way. Every difference is lost, more, or has its name ([Why]).
 */
class AlertWakeChaosTest {
    /** A day of [seed]: glucose that wanders, gaps, treatments, everything the person can do, the night, and the clock put wrong. */
    private fun day(
        seed: Int,
        clock: Boolean,
        /** Who mutes and answers. */
        who: String = "",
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
                    in 0..9 -> {
                        "glucose $glucose moving ${(to - glucose) * 10 / gap / 10.0}".also { glucose = to }
                    }

                    10 -> {
                        "carbs 15"
                    }

                    11 -> {
                        "insulin 3"
                    }

                    12 -> {
                        "${who}mute $kind ${10 + r.nextInt(80)}"
                    }

                    13 -> {
                        "${who}relax $kind"
                    }

                    14 -> {
                        "${who}unmute $kind"
                    }

                    15 -> {
                        "${who}unrelax $kind"
                    }

                    16 -> {
                        if (r.nextBoolean()) "${who}mute all ${10 + r.nextInt(200)}" else "${who}unmute all"
                    }

                    17, 18 -> {
                        (if (off) "sensor on" else "sensor off").also { off = !off }
                    }

                    else -> {
                        val jumps = clock && r.nextInt(3) == 0
                        if (jumps) "clock ${listOf("back", "forward").random(r)} 1h" else "set low.repeat=${listOf(5, 10).random(r)}"
                    }
                }
            val all = if (m == 0) listOf("readings every ${listOf(1, 1, 5).random(r)}", "glucose $glucose") else listOf(event)
            lines += AlertScenarios.Line(m, m * 60, all, emptyList())
            m += gap
        }
        return AlertScenarios.Scenario(
            "random",
            "day $seed",
            settings,
            lines,
            m + 90,
            mirror = false,
            at = listOf(8 * 60, 21 * 60).random(r),
        )
    }

    /** Why a phone that mostly sleeps rings what one that is always awake, told the same at the same moments, doesn't. */
    private enum class Why {
        /** The plan's, in the very second in which something came that ended or changed it: the system can't know. */
        SAME_SECOND,

        /** A look rang it and ended before it could say so: the next one rings again, rather twice than never. */
        BEFORE_IT_ENDED,

        /** A look ended half way, and until the next one the system rings the plan it has. */
        OLD_PLAN,
    }

    private class Day(
        val seed: Int,
        val rings: Int,
        val looks: Int,
        val ended: Int,
        val whys: List<Why>,
        /** What nobody can explain, against a phone that hears the same at the same moments ([Awake.hears]). */
        val wrong: List<String>,
        /** Against one that is never off and hears all at once: what isn't heard at all, though not from a look that ended to the next. */
        val lost: List<Rang>,
        /** The same, but between a look that ended half way and the next one, or while one was suspended before it took what came. */
        val off: List<Rang>,
        val more: List<Rang>,
        val latest: Long,
        val around: String,
    )

    /** From each look that ended half way to the next one (s). */
    private fun offs(log: List<Looked>): List<LongRange> =
        log.indices.filter { !log[it].done }.map {
            log[it].moment.elapsed..(log.getOrNull(it + 1)?.moment?.elapsed ?: Long.MAX_VALUE)
        }

    /** What was [heard] against what a phone rang that was told the same ([same]): what nobody can explain, and why the rest is more. */
    private fun explained(
        log: List<Looked>,
        heard: List<WakePhone.Heard>,
        same: List<Rang>,
    ): Pair<List<String>, List<Pair<WakePhone.Heard, Why>>> {
        val off = offs(log)
        val missing = same.toMutableList()
        // a look's own rings first: with the plan's of the same words in that second, the plan's is the one too many
        val extra = heard.sortedBy { it.planned }.filterNot { missing.remove(Rang(it.ring.elapsed, it.what)) }

        fun why(h: WakePhone.Heard): Why? {
            val s = h.ring.elapsed
            return when {
                log.any { !it.done && h.ring.id in it.rang } -> Why.BEFORE_IT_ENDED
                h.planned && off.any { s in it } -> Why.OLD_PLAN
                h.planned && log.any { it.moment.elapsed == s } -> Why.SAME_SECOND
                else -> null
            }
        }
        val more = extra.filter { why(it) == null }.map { "more ${it.ring.elapsed} ${it.what}, planned ${it.planned}" }
        return missing.map { "lost $it" } + more to extra.mapNotNull { h -> why(h)?.let { h to it } }
    }

    /** A made-up day on both phones. */
    private fun compare(seed: Int, clock: Boolean, chaos: Chaos): Day {
        val sc = day(seed, clock)
        lateinit var asleep: Asleep
        lateinit var twin: Awake
        lateinit var awake: Awake
        AlertScenarios.run(sc) { s, t0 -> Asleep(s, t0, chaos).also { asleep = it }.also { twin = Awake(s, t0) } }
        asleep.ends((sc.end + 1) * 60L)
        AlertScenarios.run(sc) { s, t0 -> Awake(s, t0, asleep.forNothing).also { awake = it } }
        awake.ends((sc.end + 1) * 60L - 1)

        // the same news at the same moments: every ring to the second
        val log = asleep.log
        log.forEach(twin::hears)
        twin.ends((sc.end + 1) * 60L - 1)
        val off = offs(log)
        val (wrong, whys) = explained(log, asleep.heard, twin.rang)
        val tied = asleep.heard.filter { h -> whys.any { it.first == h && it.second == Why.SAME_SECOND } }

        // everything heard at once, and never off
        val a = awake.rang.toMutableList()
        val b = asleep.rang().toMutableList()
        if (off.isEmpty()) {
            // two that wait for each other can need more than the rest of the second
            val slack = if (asleep.two) 2L else 0L
            for (x in awake.rang) {
                val same = b.filter { it.what.substringBefore(" ·") == x.what.substringBefore(" ·") && it.s in x.s..x.s + slack }
                val y = same.minByOrNull { it.s } ?: continue
                a -= x
                b -= y
            }
            tied.forEach { b -= Rang(it.s, it.what) }
        } else {
            // a ring that comes with the next look moves the repeats after it, so: from each ring of the phone that is never off to its
            // next one, one more is heard here too, by its place on the screen
            a.removeAll { b.remove(it) }
            for (x in a.toList()) {
                val before = awake.rang.lastOrNull { kind(it).group == kind(x).group && it.s < x.s }?.s ?: (x.s - REPEAT_S)
                val y = b.filter { kind(it).group == kind(x).group && it.s in before + 1..x.s + REPEAT_S }.minByOrNull { it.s } ?: continue
                a -= x
                b -= y
            }
            b.clear()
        }
        // what came is news only once its look has its turn: suspended before that, it is as if the push came late
        val late =
            log.filter { it.moment.elapsed > it.asked }.map { it.asked..it.moment.elapsed } + asleep.waiting.map { it..Long.MAX_VALUE }
        val (between, lost) = a.partition { x -> off.isNotEmpty() && (off + late).any { x.s in it } }
        val first = (wrong.mapNotNull { Regex("\\d+").find(it)?.value?.toLong() } + lost.map { it.s } + b.map { it.s }).minOrNull()
        return Day(
            seed,
            awake.rang.size,
            log.size,
            off.size,
            whys.map { it.second },
            wrong,
            lost,
            between,
            b,
            asleep.heard.maxOfOrNull { it.s - it.ring.elapsed } ?: 0,
            around(sc, first, awake.rang, asleep, twin.rang),
        )
    }

    private fun run(
        name: String,
        clock: Boolean = false,
        chaos: (Int) -> Chaos,
    ): List<Day> {
        val all =
            (1..DAYS)
                .toList()
                .parallelStream()
                .map { compare(it, clock, chaos(it)) }
                .toList()
        println(
            "WAKE $name: $DAYS days, ${all.sumOf { it.looks }} looks, ${all.sumOf { it.ended }} of them not to their end, " +
                "${all.sumOf { it.rings }} rings; like an awake phone told the same: ${all.sumOf { it.wrong.size }} unexplained, " +
                "${all.flatMap { it.whys }.groupingBy { it }.eachCount()}; " +
                "like one that is never off: ${all.sumOf { it.lost.size }} lost, ${all.sumOf { it.more.size }} more, " +
                "${all.sumOf { it.off.size }} not heard while a look had ended or was suspended, at most ${all.maxOf { it.latest }} s late",
        )
        val otherwise = all.filter { it.wrong.isNotEmpty() || it.lost.isNotEmpty() || it.more.isNotEmpty() }
        otherwise.sortedBy { it.wrong.isEmpty() }.take(12).forEach { d ->
            println("WAKE $name day ${d.seed} | ${d.wrong.take(3)} lost ${d.lost.take(2)} more ${d.more.take(2)}")
            println("DETAIL $name day ${d.seed} | ${d.wrong} | lost ${d.lost} | more ${d.more} | ${d.around}")
        }
        all.filter { it.off.isNotEmpty() }.take(8).forEach { println("WAKE $name day ${it.seed} | not heard while off ${it.off.take(4)}") }
        assertEquals("$name: unlike an awake phone told the same", emptyList<Int>(), all.filter { it.wrong.isNotEmpty() }.map { it.seed })
        assertTrue("$name: late", all.all { it.latest <= AlertWakes.CRASHED_AFTER_S })
        return all
    }

    private fun around(sc: AlertScenarios.Scenario, s: Long?, a: List<Rang>, asleep: Asleep, twin: List<Rang>): String {
        val near = (s ?: return "").let { it - 6000..it + 900 }

        fun of(l: List<Rang>) = l.filter { it.s in near }.joinToString { "${it.s} ${it.what.substringBefore(" glucose")}" }
        val came = sc.lines.filter { it.at in near || it.minute == 0 }.joinToString { "${it.at} ${it.events}" }
        val rang = asleep.heard.filter { it.s in near }
        val heard = rang.joinToString { "${it.s} ${it.what.substringBefore(" glucose")}${if (it.planned) " (plan)" else ""}" }
        return "${sc.settings} $came | awake ${of(a)} | told the same ${of(twin)} | asleep $heard | looks ${told(asleep.log, near)}"
    }

    private fun around(wrong: List<String>, same: List<Rang>, heard: List<WakePhone.Heard>, log: List<Looked>): String {
        val near =
            Regex("\\d+")
                .find(wrong.first())!!
                .value
                .toLong()
                .let { it - 6000..it + 900 }
        val rang = heard.filter { it.s in near }.joinToString { "${it.s} ${it.what}${if (it.planned) " (plan)" else ""}" }
        val awake = same.filter { it.s in near }.joinToString { "${it.s} ${it.what}" }
        return "told the same $awake | asleep $rang | looks ${told(log, near)}"
    }

    private fun told(log: List<Looked>, near: LongRange): String =
        log.filter { it.moment.elapsed in near }.joinToString { l ->
            "${l.moment.elapsed}${if (l.done) "" else "!"} " +
                l.events.joinToString("+") { e -> ((e as? WakeEvent.Given)?.input ?: e).toString().take(60) }
        }

    private fun kind(r: Rang) = AlertKind.entries.first { r.what.startsWith(Headlines.english(it, 0)) }

    private fun nothingWrong(all: List<Day>) {
        assertEquals("lost", emptyList<Int>(), all.filter { it.lost.isNotEmpty() }.map { it.seed })
        assertEquals("more", emptyList<Int>(), all.filter { it.more.isNotEmpty() }.map { it.seed })
    }

    @Test fun wokenByWhatComes() = nothingWrong(run("random") { Chaos(it) })

    /**
     * A clock put wrong tells an app that is awake at once; one that sleeps learns of it with the next thing that comes, and until then
     * the plan goes on by the time that passes (SPEC §1 "The clock": a jump ahead makes what is due by it ring at once). So it is held
     * to a phone that is told then.
     */
    @Test fun withTheClockPutWrong() {
        run("random, the clock put wrong", clock = true) { Chaos(it) }
    }

    @Test fun wokenForNothing() = nothingWrong(run("random moments") { Chaos(it, moments = true) })

    @Test fun twoAtOnce() = nothingWrong(run("two writers") { Chaos(it, moments = true, two = true) })

    /** Looks that end half way: like a phone that nobody hears ring then and that is off until the next look. Nothing else is lost. */
    @Test fun looksThatEnd() = nothingWrong(run("crashes") { Chaos(it, moments = true, two = true, crashes = true) })

    @Test fun looksThatEndWithNobodyBeside() = nothingWrong(run("crashes, one process") { Chaos(it, crashes = true) })

    /** Looks suspended anywhere, for up to an hour, with others meanwhile or none. */
    @Test fun looksThatAreSuspended() = nothingWrong(run("suspended") { Chaos(it, moments = true, freezes = true) })

    /** Who follows, by pushes: the same days, their alerts and readings, and what the person does here. */
    private fun follow(name: String, mirror: Boolean, chaos: (Int) -> Chaos) {
        class Followed(
            val seed: Int,
            val wrong: List<String>,
            val whys: List<Why>,
            val rings: Int,
            val done: List<Boolean>,
            val faults: List<String>,
            val how: String,
        )
        val all =
            (1..DAYS)
                .toList()
                .parallelStream()
                .map { seed ->
                    val sc = day(seed, clock = false, who = "follower ").copy(mirror = true, own = !mirror)
                    lateinit var phone: FollowerPhone
                    lateinit var twin: FollowerPhone
                    AlertScenarios.run(sc, { s, t0 ->
                        twin = FollowerPhone(mirror, s, t0, FollowerPhone.Life.STAYS)
                        FollowerPhone(mirror, s, t0, FollowerPhone.Life.PUSHES, chaos = chaos(seed)).also { phone = it }
                    })
                    val t0 = AlertScenarios.startOf(sc)
                    phone.wakes.log.forEach(twin::hears)
                    twin.ends(phone.over)
                    val log = phone.wakes.log
                    val heard = phone.iPhone.heard
                    val same = twin.rings().map { (t, what) -> Rang(t - t0, what) }
                    val (wrong, whys) = explained(log, heard, same)
                    val how = if (wrong.isEmpty()) "" else around(wrong, same, heard, log)
                    val faults = phone.faults + twin.faults
                    Followed(seed, wrong, whys.map { it.second }, twin.rings().size, log.map { it.done }, faults.distinct(), how)
                }.toList()
        println(
            "WAKE $name: $DAYS days, ${all.sumOf { it.done.size }} looks, " +
                "${all.sumOf { d -> d.done.count { !it } }} of them not to their end, " +
                "${all.sumOf { it.rings }} rings; like an awake phone told the same: ${all.sumOf { it.wrong.size }} unexplained, " +
                "${all.flatMap { it.whys }.groupingBy { it }.eachCount()}",
        )
        all.filter { it.wrong.isNotEmpty() }.take(12).forEach { d ->
            println("WAKE $name day ${d.seed} | ${d.wrong.take(3)}")
            println("DETAIL $name day ${d.seed} | ${d.wrong} | ${d.how}")
        }
        assertEquals("$name: unlike an awake phone told the same", emptyList<Int>(), all.filter { it.wrong.isNotEmpty() }.map { it.seed })
        assertEquals("$name: faults", emptyList<String>(), all.flatMap { it.faults }.distinct())
    }

    @Test fun whoFollowsWithLooksThatEnd() =
        follow("follower, crashes", mirror = true) { Chaos(it, moments = true, two = true, crashes = true) }

    @Test fun whoFollowsWithLooksThatAreSuspended() =
        follow("follower, suspended", mirror = true) { Chaos(it, moments = true, freezes = true) }

    @Test fun whoFollowsByOwnRulesWithLooksThatEnd() =
        follow("follower by own rules, crashes", mirror = false) { Chaos(it, moments = true, two = true, crashes = true) }

    @Test fun whoFollowsByOwnRulesWithLooksThatAreSuspended() =
        follow("follower by own rules, suspended", mirror = false) { Chaos(it, moments = true, freezes = true) }

    private companion object {
        /** How many days of each; more on demand, they are new ones. */
        val DAYS = System.getenv("SUKRARA_DAYS")?.toInt() ?: 40

        /** The shortest repeat (s), and the longest between two readings: the next look comes no later. */
        const val REPEAT_S = 5 * 60L
    }
}
