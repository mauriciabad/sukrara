// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.time.ZoneOffset
import kotlin.random.Random

/**
 * Not for the repo: dumps everything the alert machine says (each effect, each scheduled check, the UI state, the badge) for every
 * shared scenario but dexcomapp.txt and for random timelines of other sources, so that two engines can be diffed (android.sh).
 * [SbsSide] is what differs: SideOld.kt for an engine that knows nothing of the same number, SideNew.kt for one that does.
 */
class SideBySideDump {
    private val out = StringBuilder()
    private var alerts = 0L
    private var checks = 0L

    private fun f(x: Firing) = "${x.kind}|${x.id}|${x.n}|${x.reading}|${x.threshold}|${x.at}|${x.treated}|${x.escalated}${SbsSide.extra(x)}"

    private fun f(e: AlertEvent) = "${e.v}|${e.id}|${e.k}|${e.state}|${e.at}|${e.t}|${e.sgv}|${e.r}|${e.th}|${e.n}|${e.tr}|${e.esc}|${AlertEvent.encode(e)}"

    private fun f(e: AlertEffect): String {
        if (e is AlertEffect.Schedule) checks++ else alerts++
        return when (e) {
            is AlertEffect.Fire -> "FIRE ${f(e.firing)} ${e.silent} ${e.quiet}"
            is AlertEffect.Show -> "SHOW ${f(e.firing)}"
            is AlertEffect.Mirror -> "SEND ${f(e.event)}"
            is AlertEffect.Answered -> "ANSWERED ${f(e.firing)}"
            else -> e.toString()
        }
    }

    private inner class Logged(val role: AlertRole, settings: AlertSettings, t0: Long, val say: (String) -> Unit) : ScenarioDevice {
        private var ids = 0
        private val id = { "id${++ids}" }
        private var m = AlertMachine(role, settings, newId = id, zone = { ZoneOffset.UTC })
        var next: Long? = null

        init {
            done(m.start(null, null, null, t0, t0), t0)
        }

        private fun done(l: List<AlertEffect>, t: Long): List<AlertEffect> {
            say("$role $t ${l.joinToString(" ; ") { f(it) }} ui=${m.uiState(t)} badge=${m.status(t)}")
            next = (l.last() as AlertEffect.Schedule).at
            return l
        }

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> {
            SbsSide.sensorIs(m, elapsed)
            return done(m.handle(input, t, elapsed), t)
        }

        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> {
            val saved = AlertStateCodec.decode(AlertStateCodec.encode(m.snapshot()))
            val last = m.engine.last
            m = AlertMachine(role, settings, doses, newId = id, zone = { ZoneOffset.UTC })
            return done(m.start(saved, last, sensor, t, elapsed), t)
        }
    }

    private fun settings(r: Random): AlertSettings {
        var s = AlertSettings()
        for (k in AlertKind.entries) {
            val d = s.rule(k)
            val th =
                when (k) {
                    AlertKind.NO_DATA -> listOf(5, 10, 20, 20, 20, 30, 45, 60).random(r).toDouble()
                    AlertKind.FALLING_FAST, AlertKind.RISING_FAST -> listOf(1.0, 2.0, 3.0).random(r)
                    else -> d.threshold + listOf(0, 0, 0, -10, 5, 10).random(r)
                }
            val rule = KindRule(r.nextInt(8) != 0, th, listOf(0, 1, 5, 10, 15, 30, 60).random(r), r.nextBoolean())
            s = s.withRule(k, rule)
            if (r.nextInt(3) == 0) s = s.copy(night = s.night.withRule(k, rule.copy(threshold = th + 5)))
        }
        return s.copy(
            on = r.nextInt(25) != 0,
            night = s.night.copy(on = r.nextInt(3) == 0),
            persistence = if (r.nextInt(3) == 0) Persistence(r.nextInt(16), r.nextInt(40), r.nextInt(21)) else Persistence(),
            escalation = s.escalation.copy(on = r.nextBoolean(), min = 5 + r.nextInt(10), follow = r.nextBoolean()),
            rings = AlertRinger.entries.filter { r.nextInt(4) == 0 }.toSet(),
        )
    }

    /** 10 h of a source that isn't the Dexcom app's notification, on a wearer and a follower of each kind. */
    private fun random(seed: Int): String {
        val r = Random(seed)
        val lines = StringBuilder()
        val t0 = 1_760_000_000L + r.nextInt(86_400)
        var set = settings(r)
        val say = { l: String -> lines.append(l).append('\n').let {} }
        val wearer = Logged(AlertRole.WEARER, set, t0, say)
        val mirror = Logged(AlertRole.FOLLOWER_MIRROR, set, t0, say)
        val own = Logged(AlertRole.FOLLOWER_OWN, set, t0, say)
        val all = listOf(wearer, mirror, own)
        var t = t0
        var back = 0L
        var doses = Doses()
        var sensor: SensorWindow? = null
        val every = listOf(60, 60, 300, 300, 300).random(r)
        var due = t0 + r.nextInt(900)
        var event = t0 + r.nextInt(2400)
        var g = 60 + r.nextInt(180)
        val sent = mutableListOf<AlertReading>()

        fun give(d: Logged, input: AlertInput, wall: Long) {
            val l = d.handle(input, wall, t)
            if (d !== wearer) return
            for (e in l) if (e is AlertEffect.Mirror) for (o in all) if (o !== wearer) o.handle(AlertInput.Remote(e.event), t, t)
        }

        fun every(input: AlertInput) = all.forEach { give(it, input, if (it === wearer) t + back else t) }
        while (t < t0 + 36_000) {
            val wall = t + back
            if (t >= due) {
                g = (g + r.nextInt(-9, 10) + (if (r.nextInt(12) == 0) r.nextInt(-60, 60) else 0)).coerceIn(39, 401)
                val rate = if (g == 39 || g == 401 || r.nextInt(8) == 0) null else r.nextInt(-40, 41) / 10.0
                val new = AlertReading(t - listOf(0, 0, 0, 20, 90, 400).random(r), g, rate, rate?.takeIf { r.nextInt(4) != 0 })
                sent += new
                // now and then one the source before it left (#354)
                every(AlertInput.Reading(new, delivered = r.nextInt(6) != 0))
                if (r.nextInt(25) == 0) every(AlertInput.Reading(new.copy(mgdl = (new.mgdl + r.nextInt(-40, 40)).coerceIn(39, 401)))) // corrected
                if (r.nextInt(25) == 0) every(AlertInput.Reading(sent.random(r))) // late, or again
                // gaps: some of many minutes, some of hours
                due = t + (if (r.nextInt(9) == 0) r.nextInt(300, 9000) else every + r.nextInt(-5, 20))
            }
            if (t >= event) {
                event = t + r.nextInt(30, 2400)
                val kind = AlertKind.entries.random(r)
                val who = all.random(r)
                val at = if (who === wearer) wall else t
                when (r.nextInt(20)) {
                    0, 1 -> give(who, AlertInput.Mute(kind, listOf(1, 10, 30, 60, 120).random(r)), at)
                    2 -> give(who, AlertInput.Mute(AlertKind.NO_DATA, listOf(5, 15, 60).random(r)), at)
                    3 -> give(who, AlertInput.RemindLess(kind), at)
                    4 -> give(who, AlertInput.RemindAsUsual(kind), at)
                    5 -> give(who, AlertInput.Unmute(kind), at)
                    6 -> give(who, AlertInput.MuteAll(if (r.nextInt(4) == 0) Rules.NEVER else at + r.nextInt(300, 9000)), at)
                    7, 8 -> give(who, AlertInput.UnmuteAll, at)
                    9 -> give(wearer, AlertInput.Acknowledge(kind), wall)
                    10 -> {
                        doses = if (r.nextBoolean()) doses.copy(carbs = doses.carbs + t) else doses.copy(rapid = doses.rapid + t)
                        every(AlertInput.Treatments(doses))
                    }
                    11 -> {
                        sensor =
                            when (r.nextInt(8)) {
                                0 -> null
                                1, 2 -> SensorWindow(t - 900_000, t + r.nextInt(0, 7200), t - 896_400) // ends soon, or now
                                3 -> SensorWindow.said(t) // MiniMed's word that it warms up (#344)
                                4 -> SensorWindow(t - 900_000, t - r.nextInt(0, 7200), t - 896_400, disproved = r.nextBoolean())
                                5 -> SensorWindow(t - 900_000, t - 86_400 - r.nextInt(-3600, 3600), t - 896_400) // outlived or nearly (#343)
                                else -> SensorWindow.started(t - r.nextInt(0, 3000), 14 * 1440) // warming up
                            }
                        every(AlertInput.Sensor(sensor))
                    }
                    12 -> every(AlertInput.Source(if (r.nextInt(5) == 0) null else t))
                    13 -> {
                        set = settings(r)
                        every(AlertInput.Settings(set))
                    }
                    // what the runtime could say for a source that dates its glucose: must be as good as nothing
                    // (not to the mirror: a Tick also re-reads its margins, the others don't)
                    17, 18 -> give(if (who === mirror) own else who, SbsSide.nothing(r), at)
                    14, 15 -> who.restart(set, doses, sensor, at, t)
                    16 -> {
                        back -= r.nextInt(30, 4000)
                        give(wearer, AlertInput.Tick, t + back)
                    }
                    19 -> { // put forward (#359)
                        back += r.nextInt(30, 4000)
                        give(wearer, AlertInput.Tick, t + back)
                    }
                }
            }
            for (d in all) {
                val now = if (d === wearer) t + back else t
                if (d.next.let { it != null && it <= now }) give(d, AlertInput.Tick, now)
            }
            // the next thing to happen, but never more than an hour on: a check nobody asked for must say nothing new either
            t = (all.mapNotNull { d -> d.next?.let { if (d === wearer) it - back else it } } + due + event + (t + 3600)).filter { it > t }.min()
        }
        return lines.toString()
    }

    private fun sum(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    @Test fun dump() {
        val files = AlertScenarios.dir().listFiles { f -> f.name.endsWith(".txt") && f.name != "dexcomapp.txt" }!!.sortedBy { it.name }
        var n = 0
        for (file in files) {
            for (sc in AlertScenarios.parse(file.name, file.readText())) {
                val l = StringBuilder()
                val errors = AlertScenarios.run(sc) { s, t -> Logged(AlertRole.WEARER, s, t) { l.append(it).append('\n') } }
                out.append("${sum(l.toString())} ${errors.size} ${sc.file}: ${sc.title}\n")
                n++
            }
        }
        out.append("scenarios $n alerts $alerts checks $checks\n")
        val only = File("${System.getenv("SBS_OUT")}/sbs-seed").takeIf { it.exists() }?.readText()?.trim()?.toInt()
        if (only != null) File("${System.getenv("SBS_OUT")}/sbs-timeline.txt").writeText(random(only))
        val seeds = (System.getenv("SBS_SEEDS") ?: "20000").toInt()
        val from = (System.getenv("SBS_FROM") ?: "1").toInt()
        for (seed in from until from + seeds) out.append("${sum(random(seed))} seed $seed\n")
        out.append("random $seeds alerts $alerts checks $checks\n")
        File("${System.getenv("SBS_OUT")}/sbs-out.txt").writeText(out.toString())
    }
}
