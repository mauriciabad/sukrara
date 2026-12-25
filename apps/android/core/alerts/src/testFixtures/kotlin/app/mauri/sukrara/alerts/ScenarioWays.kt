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
}
