// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.LifeFrom
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.SaidSensor
import app.mauri.sukrara.core.model.SensorLives
import app.mauri.sukrara.core.model.SensorPhase
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.integrations.nightscout.site.NsTreatmentSync.time
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.Instant

/**
 * A sensor an online source says started (a Nightscout site's *Sensor Start*, LibreLinkUp's serial and start), or the
 * one the person set on the Sensor page ([manual]): its [id] (a new id = a new sensor), [start] and wear length
 * ([wearMin]: the source's setting; the source doesn't say it). [NsSensorLife.effective] makes the one every surface uses.
 */
data class NsSensor(
    val id: String,
    val start: Instant,
    val wearMin: Int = SensorTiming.DEFAULT_WEAR_MIN,
    val manual: Boolean = false,
) {
    /** The warm-up's end: the source doesn't say, so the default (contracts/sensor/life.json). */
    val warmupEnd: Instant get() = start.plusSeconds(SensorTiming.DEFAULT_WARMUP_MIN * 60L)

    /** The end: the start plus the source's wear length. */
    val end: Instant get() = start.plusSeconds(wearMin * 60L)

    /** The hub's state of this sensor at [now], the newest reading taken at [latest] ([SensorTiming.phase]). */
    fun state(
        latest: Instant?,
        now: Instant,
    ): SensorState =
        when (SensorTiming.phase(start.epochSecond, warmupEnd.epochSecond, end.epochSecond, latest?.epochSecond, now.epochSecond)) {
            SensorPhase.WARMING -> SensorState.WarmingUp(warmupEnd, id)
            SensorPhase.ACTIVE -> SensorState.Active(end, id)
            SensorPhase.PAST_END -> SensorState.PastEnd(end, id)
            SensorPhase.ENDED -> SensorState.Ended
        }

    /**
     * What a source says of this sensor: [state], but never that it ended. The newest reading it knows ([latest]) is gone at
     * each start, and a site or an account doesn't say when a sensor ends: the hub decides, from the stored readings.
     */
    fun said(
        latest: Instant?,
        now: Instant,
    ): SensorState = state(latest, now).let { if (it == SensorState.Ended) SensorState.PastEnd(end, id) else it }
}

/**
 * The sensor's life from a Nightscout source (contracts/sources/nightscout/sensor-life.json, docs/44: Nightscout's
 * sensor life = its *Sensor Start*): the newest *Sensor Start* or *Sensor Change* that isn't deleted or ahead of now.
 */
object NsSensorLife {
    /**
     * THE sensor of [kind] at [now] (contracts/sources/sensor-life.json, [SensorLives]): what the source [said] or the
     * manual start, whichever is newer, with the person's wear length ([life]); null = not known.
     */
    fun effective(
        kind: SourceKind,
        said: NsSensor?,
        life: LifeSettings,
        now: Instant,
    ): NsSensor? = effective(kind, said?.let { SaidSensor(it.id, it.start.epochSecond) }, life, now)

    /** The same for a source that says the sensor as [SaidSensor] (MiniMed's CareLink: its end, `maybeEnd`). */
    fun effective(
        kind: SourceKind,
        said: SaidSensor?,
        life: LifeSettings,
        now: Instant,
    ): NsSensor? =
        SensorLives.of(kind, life, said, now.epochSecond)?.let {
            NsSensor(it.id, it.start, it.wearMin, manual = it.from == LifeFrom.Manual)
        }

    private val EVENTS = setOf("Sensor Start", "Sensor Change")

    fun of(
        docs: List<JsonObject>,
        now: Instant,
    ): NsSensor? =
        docs
            .asSequence()
            .filter { it.text("eventType") in EVENTS && it.bool("isValid") != false }
            .mapNotNull { d -> d.time()?.takeIf { !it.isAfter(now) }?.let { t -> Triple(d, t, d.text("eventType") == "Sensor Start") } }
            .maxWithOrNull(compareBy({ it.second }, { it.third }))
            ?.let { (d, t, _) -> (d.text("identifier") ?: d.text("_id"))?.let { NsSensor(it, t) } }

    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }?.contentOrNull

    private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }?.booleanOrNull
}
