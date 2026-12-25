// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.integrations.nightscout.site.FakeSite.Companion.number
import app.mauri.sukrara.integrations.nightscout.site.FakeSite.Companion.text
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.FIRST
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.NEXT
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.THIRD
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import kotlin.random.Random

/**
 * Random days with two addresses of the person's and another person's (#356): doses logged, changed and deleted here and there,
 * *Same person* and a wrong clock at any time, each by itself, a site copied to the other, one that doesn't answer, and Android
 * ending the app anywhere. No dose that was given is lost or there twice, and none that was deleted on the phone is back on it.
 * (One that was deleted on a site can come back: FEATURES.md.)
 */
class SamePersonDaysTest {
    @Test
    fun noDoseIsLostOrThereTwice() {
        // SAME_PERSON_DAYS=20000 for a long look after a change of the rule
        val days = System.getenv("SAME_PERSON_DAYS")?.toInt() ?: 1000
        val wrong = (0 until days).mapNotNull { Day(it).play() }
        assertEquals("${wrong.size} of $days days: ${wrong.firstOrNull()}", 0, wrong.size)
    }

    /** What became of a dose: its whole units are its name (a correction adds hundredths). */
    private class Dose(
        val own: Boolean,
        /** Logged with a wrong clock: its time is wrong, and may be another day's. */
        val wrongTime: Boolean = false,
    ) {
        var deleted = false

        /** Deleted on this phone since the last update of the app: from then on it knows who did. */
        var deletedHere = false
        var seen = own
    }

    private class Day(private val seed: Int) {
        private val r = Random(seed)
        private val said = ArrayList<String>()
        private val doses = LinkedHashMap<Int, Dose>()
        private var updated = false

        private fun name(units: Double) = (units + 1e-6).toInt()

        /** null = all is well; else what is wrong, and the day. */
        fun play(): String? {
            var wrong: String? = null
            runTest {
                val w = NightscoutWorld(this, FakeSite(), FakeSite(), FakeSite())
                w.connect()
                var at = FIRST
                repeat(4 + r.nextInt(17)) { at = step(w, at) }
                if (at == THIRD) {
                    w.clock.advance(Duration.ofMinutes(1))
                    w.move(to = FIRST, from = THIRD)
                    at = FIRST
                }
                w.ahead = Duration.ZERO
                repeat(3) { w.later(60) }
                wrong = verdict(w, w.site(at))
                w.close()
            }
            return wrong?.let { "seed $seed: $it\n" + said.joinToString("\n") }
        }

        private suspend fun step(
            w: NightscoutWorld,
            at: String,
        ): String {
            w.clock.advance(Duration.ofSeconds(listOf(20L, 60, 130, 400, 1500, 5000).random(r)))
            if (r.nextInt(4) == 0) w.end.left = r.nextInt(10)
            var next = at
            val what =
                try {
                    act(w, at) { next = it }
                } catch (e: AppEnds) {
                    // while the address was typed: not saved, so the one before is still read
                    "ended while typing"
                }
            if (w.ended || what == "ended while typing") w.reopened() else w.end.left = null
            w.here().forEach { doses.getValue(name(it.amount)).seen = true }
            val there = listOf(w.old, w.new, w.third).map { it.units() }
            val clock = if (w.ahead.isZero) "" else ", the clock ${w.ahead.toHours()} h ahead"
            said += "$what on $next$clock: phone ${w.amounts()} | $there${if (w.state.moved) " moved" else ""}"
            return next
        }

        @Suppress("CyclomaticComplexMethod")
        private suspend fun act(
            w: NightscoutWorld,
            at: String,
            moved: (String) -> Unit,
        ): String {
            val mine = w.here().filter { w.log.get(it.id)?.fromSite == false }
            val sites = listOf(w.old, w.new, w.third)
            when (r.nextInt(15)) {
                0, 1 -> {
                    val k = doses.size + 1
                    doses[k] = Dose(own = true, wrongTime = !w.ahead.isZero)
                    w.log(w.treatment(k.toDouble(), at = w.now.minusSeconds(listOf(0L, 0, 0, 15, 60).random(r))))
                    return "$k U logged"
                }

                2 -> {
                    val t = mine.randomOrNull(r) ?: return "-"
                    w.change(t) { it.copy(amount = it.amount + 0.01) }
                    return "${t.amount} U changed"
                }

                3 -> {
                    val t = mine.randomOrNull(r) ?: return "-"
                    doses.getValue(name(t.amount)).let {
                        it.deleted = true
                        it.deletedHere = true
                    }
                    w.delete(t)
                    return "${t.amount} U deleted"
                }

                4 -> {
                    val k = doses.size + 1
                    val site = r.nextInt(2)
                    doses[k] = Dose(own = false)
                    sites[site].add(k.toDouble(), at = w.real.minusSeconds(listOf(0L, 30, 90).random(r)), arrived = w.real)
                    return "$k U of another app at $site"
                }

                5, 6 -> {
                    val site = r.nextInt(3)
                    val doc = sites[site].treatments.randomOrNull(r) ?: return "-"
                    val units = doc.number("insulin")!!
                    if (r.nextBoolean()) {
                        if (site == 2) return "-"
                        sites[site].correct(doc.text("_id")!!, "insulin" to units + 0.01)
                        return "$units U corrected at $site"
                    }
                    sites[site].treatments = sites[site].treatments.filter { name(it.number("insulin")!!) != name(units) }
                    if (site != 2) doses.getValue(name(units)).deleted = true
                    return "$units U deleted at $site"
                }

                7, 8 -> {
                    val to = (listOf(FIRST, NEXT, THIRD) - at).random(r)
                    val silent = r.nextInt(3) == 0
                    if (silent) w.silent += to
                    try {
                        w.move(to, at)
                    } finally {
                        w.silent -= to
                    }
                    moved(to)
                    return "moved${if (silent) ", no answer yet" else ""}"
                }

                9 -> {
                    w.silent += at
                    w.later(20)
                    w.silent -= at
                    return "no answer"
                }

                10 -> {
                    val (from, to) = listOf(0 to 1, 1 to 0).random(r)
                    // the site that is read isn't put back to an earlier copy (#381)
                    if (sites[to] === w.site(at) && !w.state.moved) return "-"
                    sites[to].copy(sites[from])
                    return "$from copied to $to"
                }

                11, 12, 13 -> {
                    val wrong = listOf(-960L, -200, -30, -12, -3, -1, 1, 3, 12, 20, 30, 200, 960).random(r)
                    w.ahead = if (w.ahead.isZero) Duration.ofHours(wrong) else Duration.ZERO
                    if (r.nextBoolean()) w.later(20)
                    return "the clock"
                }

                else -> {
                    // the version before left nothing unsettled, so what this one still has to settle isn't taken from it
                    if (r.nextInt(4) == 0 && !updated && w.state.unsettled.isEmpty()) {
                        updated = true
                        doses.values.forEach { it.deletedHere = false }
                        w.end.left = null
                        w.updated()
                        return "updated"
                    }
                    w.later(20)
                    return "read"
                }
            }
        }

        private fun verdict(
            w: NightscoutWorld,
            site: FakeSite,
        ): String? {
            val here = w.amounts().groupingBy(::name).eachCount()
            val there = site.units().groupingBy(::name).eachCount()
            for ((k, d) in doses) {
                if ((here[k] ?: 0) > 1 || (there[k] ?: 0) > 1) return "$k U twice"
                if (d.deletedHere && k in here) return "$k U, deleted on the phone, is back on it"
                if (d.deleted || d.wrongTime || (!d.seen && k !in there)) continue
                if (k !in here) return "$k U lost on the phone"
                if (d.own && k !in there) return "$k U lost on the site"
            }
            return null
        }
    }
}
