// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.GlucosePoint

/**
 * Everything a card shows, decided by the caller from the one glucose state: the renderer never reads app singletons
 * (alerts, sensor, settings). [readings] oldest or newest first (the renderer sorts nothing it doesn't need);
 * [status] = the alert answer behind the badge (precomputed from `:core:alerts`); [muteRule] = how long each treatment
 * mutes alerts (the chart's mute lines and the last-treatment ring; null = none); [sensor] = the wearer's sensor
 * (null = nothing known); [words] = the phone's language.
 */
data class CardModel(
    val readings: List<GlucosePoint>,
    val treatments: List<Treatment>,
    val nowS: Long,
    val words: CardWords,
    val status: CardStatus = CardStatus.None,
    val muteRule: MuteRule? = null,
    val sensor: SensorInfo? = null,
    /** The report numbers of a slot's window; the default computes them from [readings]. */
    val metricsOf: ((RingSpec, Bands) -> GlucoseMetrics)? = null,
    /** The source waits for LibreView's maintenance to end (contracts/graph/layout/scenes.json `pause`); null = it doesn't. */
    val pause: CardPause? = null,
    /** A pump card's active insulin and state ([PumpCard.of]): the shape takes the main slot; null = no pump. */
    val pump: PumpCard? = null,
) {
    val latest: GlucosePoint? by lazy { readings.maxByOrNull { it.t } }

    /** The entries the card draws and names: a *Set changed* entry is the site badge's, never a mark or the last treatment. */
    val marks: List<Treatment> by lazy { treatments.filter { it.kind != TreatmentKind.SiteChange } }

    fun metrics(
        spec: RingSpec,
        bands: Bands,
    ): GlucoseMetrics = metricsOf?.invoke(spec, bands) ?: GlucoseMetrics.of(readings, nowS - spec.windowS, nowS, bands)
}

/**
 * The source waits for LibreView's maintenance (docs/45, contracts/sources/health.json `maintenance`) until [untilS]
 * (epoch s; null = no end known): once the value's place has no value it says *LibreView maintenance* / *until 23:00*
 * instead of *No reading since*, in the same soft ink (an expected wait, never an error).
 */
data class CardPause(
    val untilS: Long?,
)

/** When a treatment's alert mute ends (epoch s), or null when its kind mutes nothing (the user's alert settings). */
fun interface MuteRule {
    fun muteUntil(t: Treatment): Long?
}

/**
 * The sensor as the card needs it: start, end and warm-up end (epoch s), and [renew]: where a new one is started, so
 * an ended sensor's pill says where to replace it (contracts/graph/sensor `renew`). [warmupEndS] null: it warms up and
 * the source doesn't say until when, so the card says that alone (its other dates are never shown).
 */
data class SensorInfo(
    val startS: Long,
    val endS: Long,
    val warmupEndS: Long? = startS + 60L * SensorTiming.DEFAULT_WARMUP_MIN,
    val renew: SensorRenew = SensorRenew.HERE,
    /** When the source said it ended (epoch s; true until a newer reading): null = it doesn't say, its readings decide. */
    val endedAtS: Long? = null,
    /** When the source started, while no reading has come since: too soon to say that the readings stopped; null = known. */
    val sourceStartS: Long? = null,
) {
    val lengthS: Long get() = (endS - startS).coerceAtLeast(1)
}

/** Treatment fields in the card's units: epoch seconds and the kind's contract id. */
internal val Treatment.t: Long get() = at.epochSecond

internal val Treatment.k: String get() = kind.id

/** The contract id of a treatment kind (marks, badges, settings `graph.marks`). */
val TreatmentKind.id: String
    get() =
        when (this) {
            TreatmentKind.RapidInsulin -> "rapid"
            TreatmentKind.LongInsulin -> "long"
            TreatmentKind.Carbs -> "carbs"
            TreatmentKind.Note -> "note"
            TreatmentKind.SiteChange -> "site"
        }

/**
 * Where a new sensor is started once this one ends (contracts/graph/sensor `renew`): [HERE] in Sukrara (it reads the
 * sensor, or the other Sukrara does: *Replace sensor*); else in the app that reads it for this source, which the ended
 * sensor's pill names (*Replace in Libre app*): the Libre app behind LibreLinkUp, the Dexcom app, Juggluco, or a Nightscout site's
 * uploader (*its app*: the site doesn't say which).
 */
enum class SensorRenew(
    val id: String,
) {
    HERE("here"),
    LIBRE_APP("libreApp"),

    /** A Dexcom read through its app's notification or Dexcom Share (one read over Bluetooth is replaced in Sukrara). */
    DEXCOM_APP("dexcomApp"),
    JUGGLUCO("juggluco"),
    ITS_APP("itsApp"),

    /** MiniMed: the pump reads the sensor, a new one is started on the pump (docs/51). */
    PUMP("pump"),
    ;

    companion object {
        fun of(id: String?): SensorRenew = entries.firstOrNull { it.id == id } ?: HERE

        /** Where the source [spec] starts a new sensor (null: none yet, Sukrara). */
        fun of(spec: SourceSpec?): SensorRenew =
            when (spec?.kind) {
                SourceKind.PhoneApp -> JUGGLUCO
                SourceKind.LibreLinkUp -> LIBRE_APP
                SourceKind.DexcomApp, SourceKind.DexcomShare -> DEXCOM_APP
                SourceKind.Nightscout -> ITS_APP
                SourceKind.MiniMed -> PUMP
                SourceKind.Sensor, SourceKind.Sukrara, null -> HERE
            }
    }
}
