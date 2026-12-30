// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.AlertNote
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.StatusBadge
import app.mauri.sukrara.graph.WatchDisplay
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.integrations.CurrentSensor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/** What every watch gets, from one snapshot of the phone, rebuilt on every change of it: Garmin's link and Pebble's send the same. */
class WatchPayloadSource(
    private val settings: SettingsRepository,
    private val glucose: Flow<GlucoseState>,
    private val treatments: TreatmentsRepository,
    private val readings: ReadingsRepository,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val sensor: Flow<CurrentSensor?>,
    private val entries: WatchEntries,
    private val watchDisplays: Flow<Map<Long, WatchDisplay>>,
    private val pump: Flow<PumpState>,
    private val words: () -> CardWords?,
    /** A watch has the app, which alone gets the report's numbers. */
    private val hasApp: Flow<Boolean>,
) {
    /** What the person did to the alerts on this phone lately: a mute that a watch kept is held against it ([WatchWrites]). */
    suspend fun lately(): List<AlertNote> = glucose.first().alerts.lately

    @OptIn(ExperimentalCoroutinesApi::class)
    fun payloads(): Flow<Payloads> {
        val unit = settings.flow(GraphSettings.GlucoseUnitSetting).map(GlucoseUnit::of)
        val bands =
            combine(
                GraphSettings.Bands.map(settings::flow),
            ) { v -> v.map(Double::toInt).let { Bands(it[0], it[1], it[2], it[3], it[4], it[5]) } }
        val hours = settings.flow(SurfaceSettings.CountdownHours).map { it.toInt() }
        val graph = GraphSettings.config(settings).distinctUntilChanged()
        val own = watchDisplays.distinctUntilChanged()
        // today's readings (for time in range) and the last month's treatments (the app's usual amounts), the windows
        // moving on every 10 min
        val since = ticks(TEN_MIN)
        val today = since.flatMapLatest { readings.window(startOfDay(it)) }
        val entries = since.flatMapLatest { treatments.since(it - Duration.ofDays(WatchPayload.LOG_DAYS + 1)) }
        // the app's report numbers: only while a watch has the app, every 10 min (they move slowly; a month of readings)
        val metrics =
            combine(hasApp, graph, own) { a, g, w -> Triple(a, g, w) }.flatMapLatest { (a, g, w) ->
                if (!a) flowOf(emptyMap()) else ticks(TEN_MIN).map { withContext(io) { metrics(g, w.values, it) } }
            }
        return combine(
            combine(glucose, entries, sensor) { g, t, life -> Triple(g, t, life) },
            combine(unit, bands, hours) { u, b, h -> Triple(u, b, h) },
            today,
            combine(graph, own, metrics, this.entries.open, pump) { g, w, m, o, ps -> Display(g, w, m, o, ps) },
        ) { (g, t, life), (u, b, h), day, d ->
            // THE kinds' order from the phone's own facts at this moment (a reading, a ring, a pen read's entry rebuild it)
            val kinds = if (d.open) runCatching { this.entries.facts() }.getOrDefault(KindFacts.NONE) else KindFacts.NONE
            val quiet = if (d.open) runCatching { this.entries.quiet() }.getOrDefault(WatchQuiet.NONE) else WatchQuiet.NONE
            build(g, t, u, b, h, day.map { it.toPoint() }, life, d, kinds, quiet)
        }.distinctUntilChanged(GarminLink::same)
    }

    private fun ticks(every: Duration): Flow<Instant> =
        flow {
            while (true) {
                emit(clock.now())
                delay(every.toMillis())
            }
        }

    /** The settings the app's payloads are built from: the app's [graph], each watch's [own], the [metrics], [open]. */
    private data class Display(
        val graph: GraphConfig,
        val own: Map<Long, WatchDisplay>,
        val metrics: Map<Long, GlucoseMetrics>,
        val open: Boolean,
        val pump: PumpState = PumpState(),
    )

    private suspend fun metrics(
        g: GraphConfig,
        watches: Collection<WatchDisplay>,
        at: Instant,
    ): Map<Long, GlucoseMetrics> {
        val windows = WatchPayload.windows(g, watches)
        val nowS = at.epochSecond
        val points = readings.range(at - Duration.ofSeconds(windows.max()), at.plusSeconds(1)).map { it.toPoint() }
        return windows.associateWith { w -> GlucoseMetrics.of(points, nowS - w, nowS, g.bands.sane()) }
    }

    private fun build(
        g: GlucoseState,
        t: List<Treatment>,
        unit: GlucoseUnit,
        bands: Bands,
        hours: Int,
        day: List<app.mauri.sukrara.graph.stats.GlucosePoint>,
        life: CurrentSensor?,
        d: Display,
        kinds: KindFacts,
        quiet: WatchQuiet,
    ): Payloads {
        val now = clock.now()
        val from = startOfDay(now)
        val end = from.atZone(clock.zone).plusDays(1).toInstant()
        val tir = GlucoseMetrics.of(day, from.epochSecond, now.epochSecond, bands.sane()).tir
        val share = tir.inRange.takeIf { tir.coverage >= GarminLink.TIR_COVERAGE }
        // the pump as the card has it: its active insulin, its age and its state in the card's words
        val nowS = now.epochSecond
        val card = PumpCard.forCard(d.pump, nowS, t, d.graph.pumpParams())
        val pump = words()?.let { w -> WatchPump.of(card, nowS, unit, w, d.graph.pump.modeNames) }
        // the wrist's *Insulin* pill goes as the card's does: the pump corrects the high itself, or may, or insulin is stopped
        val replaced = g.alerts.status is CardStatus.Needed && StatusBadge.shown(g.alerts.status, card, nowS) == CardStatus.None
        val shown = if (replaced) g.copy(alerts = g.alerts.copy(status = CardStatus.None)) else g
        val i =
            PayloadInputs(
                shown,
                t,
                now,
                unit,
                bands,
                hours,
                share,
                end,
                life,
                d.graph,
                d.metrics,
                d.open,
                kinds,
                quiet = quiet,
                pump = pump,
            )
        return Payloads(
            WatchProfile.entries.associateWith { WatchPayload.of(it, i) },
            d.own.mapValues { (_, own) -> WatchPayload.of(WatchProfile.App, i.copy(watch = own)) },
            g.alerts.wristAgain,
        )
    }

    private fun startOfDay(at: Instant): Instant =
        at
            .atZone(clock.zone)
            .toLocalDate()
            .atStartOfDay(clock.zone)
            .toInstant()

    private companion object {
        val TEN_MIN: Duration = Duration.ofMinutes(10)
    }
}
