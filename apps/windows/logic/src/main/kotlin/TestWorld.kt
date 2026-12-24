// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.monitor.alerts.AlertEventSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonElement
import java.time.Instant

/**
 * `--test`: the timelines of contracts/alerts/scenarios over a real process. The messages are the clock and the world, given to THE
 * alert runtime as they are; what rings goes the same way as ever. No source, no network, no loop.
 */
class TestWorld(
    private val logic: Logic,
    private val time: ToldTime,
    private val send: (ToWindow) -> Unit,
) {
    private var device = "computer"
    private var began = 0L

    /** Between `sleeps` and `awake`: no timer runs. */
    private var asleep = false
    private val treatments = MutableStateFlow<List<Treatment>>(emptyList())
    private val events = mutableListOf<JsonElement>()

    suspend fun answer(m: Question) {
        val refused =
            runCatching { act(m) }.getOrElse {
                System.err.println("test: ${m.javaClass.simpleName}: $it")
                "error"
            }
        send(if (refused == null) Ok(m.q) else Failed(m.q, refused))
    }

    private suspend fun act(m: Question): String? {
        val inputs: List<AlertInput> =
            when (m) {
                is Time -> {
                    time.elapsed = m.elapsed ?: (time.elapsed + maxOf(0, m.t - time.t))
                    time.t = m.t
                    if (began == 0L) began = m.t
                    listOf(AlertInput.Tick).filter { m.look != false && !asleep }
                }

                is Awake -> {
                    asleep = false
                    time.told = m.slept ?: 0
                    listOf(AlertInput.Tick)
                }

                is Given -> {
                    m.device?.let { return start(it) }
                    listOfNotNull(inputOf(m))
                }

                is Again -> {
                    return start(device)
                }

                is SetSettings -> {
                    logic.given.put(m.settings)
                    listOf(AlertInput.Settings(logic.alertSettings.first()))
                }

                is Seen -> {
                    logic.seen(m.slot, m.id)
                    emptyList()
                }

                is Opened -> {
                    logic.alerts.acknowledge()
                    emptyList()
                }

                is Sleeps -> {
                    asleep = true
                    emptyList()
                }

                else -> {
                    listOf(Answers.inputOf(m, time.t) ?: return "unknown")
                }
            }
        tell(inputs.flatMap { logic.alerts.process(it) })
        return null
    }

    private fun inputOf(m: Given): AlertInput? =
        when {
            m.reading != null -> m.reading.run { AlertInput.Reading(AlertReading(t, mgdl, rate, held)) }
            m.sensor != null -> m.sensor.run { AlertInput.Sensor(SensorWindow(start, end, warmupEnd, saidAt = said)) }
            m.source != null -> AlertInput.Source(m.source)
            m.event != null -> AlertEvent.decode(m.event.toString())?.let(AlertInput::Remote)
            m.doses != null -> Doses(m.doses.carbs, m.doses.rapid).let { d -> AlertInput.Treatments(d).also { treatments.value = treatmentsOf(d) } }
            else -> null
        }

    /** The rules start over what is saved, as [device]. */
    private suspend fun start(device: String): String? {
        val spec =
            when (device) {
                "computer" -> SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
                "mirror" -> SourceSpec(Person.Theirs, SourceKind.Sukrara)
                "phone" -> SourceSpec(Person.Yours, SourceKind.Sensor)
                else -> return "unknown"
            }
        val first = device != this.device || began == time.t
        this.device = device
        logic.startAgain(computer = device != "phone", treatments, AlertEventSink { events += Wire.parseToJsonElement(AlertEvent.encode(it)) })
        val back = logic.alerts.start()
        // after a restart the saved record knows that it was monitoring, as in Android's own timelines
        if (first) logic.alerts.onState(GlucoseState.Initial.copy(spec = spec, monitoringStartedAt = Instant.ofEpochSecond(began)))
        tell(back)
        return null
    }

    private suspend fun tell(effects: List<AlertEffect>) {
        send(Did(effects.filterIsInstance<AlertEffect.Back>().map { it.side.wire }, events.toList(), logic.loop.at))
        send(Plan(logic.alerts.noDataRingsAt()))
        events.clear()
    }

    private fun treatmentsOf(d: Doses): List<Treatment> =
        d.carbs.mapIndexed { i, t -> treatment("c$i", TreatmentKind.Carbs, t) } +
            d.rapid.mapIndexed { i, t -> treatment("r$i", TreatmentKind.RapidInsulin, t) }

    private fun treatment(
        id: String,
        kind: TreatmentKind,
        t: Long,
    ) = Treatment(id, kind, 1.0, Instant.ofEpochSecond(t), modifiedAt = Instant.ofEpochSecond(t), origin = TreatmentOrigin.Phone)
}
