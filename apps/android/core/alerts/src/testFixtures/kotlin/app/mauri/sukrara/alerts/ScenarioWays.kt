// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

/**
 * Other ways through the shared timelines, over any [ScenarioDevice]: an input leaves nothing behind that is due (#394), whichever
 * input it is and also when the process ends right after it.
 */
object ScenarioWays {
    /** Inputs that do nothing by themselves on the wearer's phone: a tapped *No data*, a Mute of no length, somebody's alert. */
    val IDLE =
        listOf(
            AlertInput.Acknowledge(AlertKind.NO_DATA),
            AlertInput.Mute(AlertKind.NO_DATA, 0),
            AlertInput.Remote(AlertEvent.clear(AlertKind.NO_DATA, "theirs", 0, null)),
        )

    /** [sc] with [idle] coming in whenever the timer is due, before it, so that the timer is never heard: what differs. */
    fun withoutTheTimer(sc: AlertScenarios.Scenario, idle: AlertInput, device: (AlertSettings, Long) -> ScenarioDevice): List<String> =
        AlertScenarios.run(sc) { s, t0 ->
            val phone = device(s, t0)
            object : ScenarioDevice by phone {
                override fun handle(input: AlertInput, t: Long, elapsed: Long) =
                    phone.handle(if (input is AlertInput.Tick) idle else input, t, elapsed)
            }
        }

    /** What of [this] rings, here or at the followers', by its kind. */
    fun List<AlertEffect>.heard(): List<String> =
        mapNotNull { e ->
            when {
                e is AlertEffect.Fire && !e.silent -> e.firing.kind.wire
                e is AlertEffect.Mirror && e.event.state == AlertEvent.State.FIRE -> "sent ${e.event.k.wire} ${e.event.esc ?: ""}"
                else -> null
            }
        }

    /** After every input the timer in the same second finds nothing to do, and the next look is after that second. */
    fun nothingLeft(sc: AlertScenarios.Scenario, device: (AlertSettings, Long) -> ScenarioDevice) {
        AlertScenarios.run(sc) { s, t0 ->
            val phone = device(s, t0)
            object : ScenarioDevice by phone {
                override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> {
                    val did = phone.handle(input, t, elapsed)
                    val next = did.last() as AlertEffect.Schedule
                    check(next.at.let { it == null || it > t }) { "${sc.title}: $input at $t looks next at ${next.at}" }
                    val due = phone.handle(AlertInput.Tick, t, elapsed)
                    check(due == listOf(next)) { "${sc.title}: $input at $t looks next at ${next.at} and leaves $due" }
                    return did
                }
            }
        }
    }

    /**
     * What rings on this phone and what goes to the followers in [sc], and when. [dies]: the process ends after every single input
     * and starts again at once from what it saved.
     */
    fun rings(sc: AlertScenarios.Scenario, dies: Boolean, device: (AlertSettings, Long) -> ScenarioDevice): List<String> {
        val rang = mutableListOf<String>()
        AlertScenarios.run(sc) { s, t0 ->
            val phone = device(s, t0)
            object : ScenarioDevice by phone {
                private var settings = s
                private var doses = Doses()
                private var sensor: SensorWindow? = null

                private fun told(effects: List<AlertEffect>, elapsed: Long) {
                    rang += effects.heard().map { "${(elapsed - t0) / 60} $it" }
                }

                override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> {
                    when (input) {
                        is AlertInput.Settings -> settings = input.settings
                        is AlertInput.Treatments -> doses = input.doses
                        is AlertInput.Sensor -> sensor = input.sensor
                        else -> Unit
                    }
                    val did = phone.handle(input, t, elapsed)
                    val again = if (dies) phone.restart(settings, doses, sensor, t, elapsed) else emptyList()
                    return (did + again).also { told(it, elapsed) }
                }

                override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long) =
                    phone.restart(settings, doses, sensor, t, elapsed).also { told(it, elapsed) }
            }
        }
        return rang
    }

    /**
     * What a phone of [role] hears of [sc], and when by its own clock: everything but its own timer. A follower's phone gets the wearer's
     * alerts and readings with the times that their phone gave the alerts, and what the person who holds it does.
     */
    fun heardBy(role: AlertRole, sc: AlertScenarios.Scenario): Pair<AlertSettings, List<Pair<Long, AlertInput>>> {
        val follows = role != AlertRole.WEARER
        lateinit var settings: AlertSettings
        val heard = mutableListOf<Pair<Long, AlertInput>>()
        AlertScenarios.run(sc) { s, start ->
            settings = s
            if (follows) heard += actions(sc, s, start)
            heard += start to AlertInput.Tick
            val wearer = MachineDevice(s, start)
            object : ScenarioDevice by wearer {
                private fun told(effects: List<AlertEffect>, at: Long) {
                    if (follows) effects.filterIsInstance<AlertEffect.Mirror>().forEach { heard += at to AlertInput.Remote(it.event) }
                }

                override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> {
                    val at = if (follows) elapsed else t
                    val did = wearer.handle(input, t, elapsed)
                    told(did, at)
                    val hers = input is AlertInput.Acknowledge || input is AlertInput.Mute || input is AlertInput.MuteAll
                    if (input is AlertInput.Reading) {
                        heard += at to input.copy(reading = input.reading.shiftedBack(t - at))
                    } else if (input !is AlertInput.Tick && !(follows && hers)) {
                        heard += at to input
                    }
                    return did
                }

                override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long) =
                    wearer.restart(settings, doses, sensor, t, elapsed).also { told(it, elapsed) }
            }
        }
        // the person's own come before the rest of their second, as in the timeline
        val away = away(sc, start = heard.first().first)
        return settings to if (follows) heard.filterNot { (t, i) -> isHers(i) && away.any { t in it } }.sortedBy { it.first } else heard
    }

    /** What comes from the wearer's phone: a follower's phone without a connection, or asleep, never hears it. */
    fun isHers(input: AlertInput): Boolean =
        input is AlertInput.Remote || input is AlertInput.Reading || input is AlertInput.Treatments || input is AlertInput.Sensor ||
            input is AlertInput.Source

    /** When nothing of the wearer's reaches the follower's phone in [sc] (`follower offline|online`, `follower asleep|awake`). */
    private fun away(sc: AlertScenarios.Scenario, start: Long): List<LongRange> =
        listOf("follower offline" to "follower online", "follower asleep" to "follower awake").flatMap { (from, to) ->
            fun at(event: String) = sc.lines.filter { event in it.events }.map { start + it.at }
            at(from).map { gone -> gone until (at(to).filter { it > gone }.minOrNull() ?: Long.MAX_VALUE) }
        }

    /** What the person who follows does about the wearer's alerts in [sc] (`follower mute low 10`), and when. Its clock stays as it is. */
    private fun actions(sc: AlertScenarios.Scenario, s: AlertSettings, start: Long): List<Pair<Long, AlertInput>> =
        sc.lines.flatMap { line ->
            val t = start + line.at
            line.events.filter { it.startsWith("follower ") }.mapNotNull { event ->
                val w = event.split(Regex("\\s+")).drop(1)
                val all = w.getOrNull(1) == "all"
                // a pump alarm's or *Sensor ended*'s name is no kind of these
                val kind = w.getOrNull(1)?.let(AlertKind::fromWire)
                val length = w.drop(2).joinToString(" ")
                when {
                    w[0] == "alerts" -> {
                        AlertInput.Settings(s.copy(on = w[1] == "on"))
                    }

                    all && w[0] == "mute" -> {
                        AlertInput.MuteAll(if (length == "never") Rules.NEVER else t + AlertScenarios.minutes(length) * 60L)
                    }

                    all && w[0] == "unmute" -> {
                        AlertInput.UnmuteAll
                    }

                    kind == null -> {
                        null
                    }

                    w[0] == "mute" -> {
                        AlertInput.Mute(kind, if (length.isEmpty()) s.actions.muteMin else AlertScenarios.minutes(length))
                    }

                    w[0] == "relax" -> {
                        AlertInput.RemindLess(kind)
                    }

                    w[0] == "unmute" -> {
                        AlertInput.Unmute(kind)
                    }

                    w[0] == "unrelax" -> {
                        AlertInput.RemindAsUsual(kind)
                    }

                    else -> {
                        null
                    }
                }?.let { t to it }
            }
        }

    /** The newest glucose in [heard] by [t], a reading's or the one of an alert of the wearer's, is over 15 minutes old then. */
    fun tooOld(heard: List<Pair<Long, AlertInput>>, t: Long): Boolean {
        val shows = listOf(AlertEvent.State.FIRE, AlertEvent.State.SHOW)
        val read =
            heard.takeWhile { it.first <= t }.mapNotNull { (_, input) ->
                when (input) {
                    is AlertInput.Reading -> input.reading.t
                    is AlertInput.Remote -> input.event.t.takeIf { input.event.state in shows }
                    else -> null
                }
            }
        return read.none { t - it <= Rules.FRESH_S }
    }

    /**
     * [heard] on a phone with a timer of its own ([next], when it is to wake): everything in its order, and the 3 hours after it.
     */
    fun play(heard: List<Pair<Long, AlertInput>>, next: () -> Long?, hears: (AlertInput, Long) -> Unit) {
        fun until(end: Long) {
            while (true) hears(AlertInput.Tick, next()?.takeIf { it < end } ?: return)
        }
        for ((t, input) in heard) {
            until(t)
            hears(input, t)
        }
        until(heard.last().first + 3 * 3600)
    }
}
