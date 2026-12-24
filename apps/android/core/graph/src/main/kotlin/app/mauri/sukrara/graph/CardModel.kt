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
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlin.math.abs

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
    /**
     * The source still shows the latest reading's number and can't tell its age (contracts/alerts SPEC §1 "The same number"):
     * *Same number since* instead of *No reading since*.
     */
    val sameNumber: Boolean = false,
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
    /** Until when the source's app is believed to show the last reading's number, which puts off *Sensor ended*; null = it doesn't. */
    val shownUntilS: Long? = null,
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
 * THE trend arrow (contracts/trend `bands.json`, #204): the drawn arrow turns with the trend's rate, continuously
 * ([deg]: flat at 0, vertical from ±3 mg/dL/min), so 0.4 and 0.9 look different; its text band (`ReadingTrend.band`:
 * Nightscout's ±1 / 2 / 3 with hysteresis, doubled only once held) decides the text arrow, the words, the Nightscout
 * direction and whether the drawn arrow is doubled. The drawn arrow stays within 30° of the text arrow beside it.
 * Places that can't rotate (system icons) draw the band ([bandDeg]). No place maps a rate to an arrow itself.
 */
object TrendAngle {
    /** mg/dL/min from which the arrow is vertical and can double (⇈ / ⇊). */
    const val FULL_SCALE = TrendRate.FULL_SCALE

    /** The plain band of a rate with nothing before it (no hysteresis, no hold): -3 (⇊) … 0 (→) … 3 (⇈). */
    fun step(rate: Double): Int = TrendRate.plainBand(rate)

    /** The drawn arrow's rotation in degrees, y-down (negative = up): linear in the rate, ±90 from ±3. */
    fun deg(rate: Double): Float = TrendRate.deg(rate).toFloat()

    /**
     * The band's own angle (0, ±45, ±90; contracts/trend `bands.json` `step`), for places that can only draw pre-made
     * arrows and for [ArrowStyle.STEPPED].
     */
    fun bandDeg(band: Int): Float = DEGREES[band.coerceIn(-3, 3) + 3]

    /**
     * The drawn arrow's angle in [style]: [ArrowStyle.STEPPED] its [band]'s ([bandDeg]), else the [rate]'s ([deg]); the
     * angle a turning mark animates to.
     */
    fun markDeg(
        rate: Double,
        band: Int,
        style: ArrowStyle,
    ): Float = if (style == ArrowStyle.STEPPED) bandDeg(band) else deg(rate)

    fun isDouble(band: Int) = abs(band) == 3

    /**
     * The stacked arrows of a band ([ArrowStyle.STACKED], contracts/trend `bands.json` `stack`): how many (0–3), signed
     * up (+) or down (−).
     */
    fun stack(band: Int): Int = band.coerceIn(-3, 3)

    /**
     * What the layout report writes for the drawn mark of [band] in [style] ("arrow single", "stacked 2 up", "stepped
     * -45", "stepped 90 double").
     */
    fun layoutInfo(
        band: Int,
        style: ArrowStyle,
    ): String =
        when (style) {
            ArrowStyle.TURNING -> {
                if (isDouble(band)) "arrow double" else "arrow single"
            }

            ArrowStyle.STACKED -> {
                val n = stack(band)
                if (n == 0) "stacked 0" else "stacked ${abs(n)} ${if (n > 0) "up" else "down"}"
            }

            ArrowStyle.STEPPED -> {
                "stepped ${bandDeg(band).toInt()}" + if (isDouble(band)) " double" else ""
            }
        }

    /**
     * THE text arrow for a band, for places that can only write text (notification title, alert text), as the Mac menu
     * bar writes them.
     */
    fun symbol(band: Int): String = SYMBOLS[band.coerceIn(-3, 3) + 3]

    /** [symbol] for a band that may be missing: no trend = the "no trend" ring ([TrendMark.RING]), as the card draws it. */
    fun text(band: Int?): String = band?.let(::symbol) ?: TrendMark.RING

    /**
     * The band's Nightscout direction ("FortyFiveUp"; "NONE" without a trend), for the Nightscout upload and the local
     * Nightscout / xDrip web endpoints. The xDrip+ broadcast keeps xDrip+'s own rule (BroadcastPayloads.trendName).
     */
    fun nightscout(band: Int?): String = band?.let { NIGHTSCOUT[it.coerceIn(-3, 3) + 3] } ?: "NONE"

    /** The band's Nightscout trend number (1 = DoubleUp … 4 = Flat … 7 = DoubleDown; 0 without a trend). */
    fun nightscoutTrend(band: Int?): Int = band?.let { 4 - it.coerceIn(-3, 3) } ?: 0

    private val DEGREES = listOf(90f, 90f, 45f, 0f, -45f, -90f, -90f)
    private val SYMBOLS = listOf("⇊", "↓", "↘", "→", "↗", "↑", "⇈")
    private val NIGHTSCOUT = listOf("DoubleDown", "SingleDown", "FortyFiveDown", "Flat", "FortyFiveUp", "SingleUp", "DoubleUp")
}

/**
 * How the drawn trend arrow looks (schema `graph.arrowStyle`, #295): only the look, on every surface that draws the
 * arrow ([ValueGlyphs.trend]); the trend, its band, the words and the text arrows ([TrendAngle.symbol]) are the same.
 * While *Same as your pump* / *Same as your sensor's app* is on, every surface draws [same] ([GraphSettings.arrows]).
 */
enum class ArrowStyle(
    val key: String,
) {
    /** *Precise angle* (the default): one arrow turning with the rate ([TrendAngle.deg]), doubled at ±3. */
    TURNING("turning"),

    /**
     * *45° steps* (FreeStyle Libre's look): the arrow at its band's angle ([TrendAngle.bandDeg]: flat, ±45°, ±90°),
     * doubled at ±3 like the turning arrow (the Libre has no such level; it keeps "very fast" in the picture).
     */
    STEPPED("stepped"),

    /**
     * *Number of arrows* (MiniMed's look): as many straight arrows as the band ([TrendAngle.stack]: 0–3), up when rising,
     * down when falling, nothing when steady.
     */
    STACKED("stacked"),
    ;

    companion object {
        /** A stored value; anything else reads as the default. */
        fun of(key: String?): ArrowStyle = entries.firstOrNull { it.key == key } ?: TURNING

        /** The look of the trend's own device: a [pump]'s arrows (MiniMed's), else a sensor's app's (FreeStyle Libre's). */
        fun same(pump: Boolean): ArrowStyle = if (pump) STACKED else STEPPED
    }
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
