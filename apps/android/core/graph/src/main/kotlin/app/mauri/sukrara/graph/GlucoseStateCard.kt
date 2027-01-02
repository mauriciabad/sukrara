// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SensorPhase
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.core.model.startS
import app.mauri.sukrara.graph.stats.MetricsCache
import app.mauri.sukrara.graph.stats.toPoint
import java.time.Instant

/**
 * The card's model from the one glucose state ([GlucoseState]) at [now]: what a card surface outside the app panel
 * (the widgets, the notification, the lock screen) draws. The badge is the alert runtime's answer
 * ([AlertUiState.status]), the mute lines and last-treatment ring its quiet windows ([muteRuleOf]). The chart draws the live
 * window; the slots take their numbers from [slots] (a surface that has the stored days hands in a [MetricsCache] over
 * them, built once per frame: the 7–30-day rings need more than the live window); null = the live window's. [pump] = a
 * pump card's input at [now] ([PumpCard.forCard]); null = no pump.
 */
fun cardModelOf(
    state: GlucoseState,
    treatments: List<Treatment>,
    now: Instant,
    words: CardWords,
    slots: MetricsCache? = null,
    pump: PumpCard? = null,
): CardModel =
    CardModel(
        readings = state.recent.map { it.toPoint() },
        treatments = treatments,
        nowS = now.epochSecond,
        words = words,
        status = state.alerts.status,
        muteRule = muteRuleOf(state.alerts),
        sensor = state.sensor.cardSensor(now, SensorRenew.of(state.spec)),
        metricsOf = slots,
        pause = state.cardPause(),
        pump = pump,
    )

/** LibreView's maintenance as the card draws it (the source's [SourceStatus.maintenance]), null = no pause. */
fun GlucoseState.cardPause(): CardPause? = source.maintenance?.let { CardPause(it.until?.epochSecond) }

/**
 * THE card's [MuteRule] on Android, for every surface (this file's [cardModelOf] and the app panel): the alert runtime's
 * quiet windows ([AlertUiState.treatmentQuiet], from the rules its engine runs), so a mute line or ring never says
 * alerts are quiet when they aren't, or the reverse; null when no treatment quiets anything (no engine, both rules off).
 */
fun muteRuleOf(alerts: AlertUiState): MuteRule? = muteRuleOf(alerts.treatmentQuiet)

/** [quiet] as the renderer's [MuteRule]; null when no treatment quiets anything. */
internal fun muteRuleOf(quiet: TreatmentQuiet): MuteRule? = quiet.takeUnless { it.none }?.let(::QuietRule)

/** A [TreatmentQuiet] as the renderer's [MuteRule]; a data class, so equal windows make equal models. */
private data class QuietRule(
    val quiet: TreatmentQuiet,
) : MuteRule {
    override fun muteUntil(t: Treatment): Long? = quiet.until(t)
}

/**
 * The sensor's dates as the card needs them; null when nothing is known (the card then shows no sensor badge). The hub
 * knows only the end (active) or the warm-up's end: the rest comes from [SensorTiming]'s defaults, as in the alerts. A
 * warm-up whose end the source doesn't know has no dates.
 */
fun SensorState.cardInfo(renew: SensorRenew = SensorRenew.HERE): SensorInfo? =
    when (this) {
        is SensorState.Active -> {
            endsAt?.let { SensorInfo(startS = it.epochSecond - WEAR_S, endS = it.epochSecond, renew = renew) }
        }

        is SensorState.PastEnd -> {
            SensorInfo(
                startS = endedAt.epochSecond - WEAR_S,
                endS = endedAt.epochSecond,
                renew = renew,
                sourceStartS = sourceStart?.epochSecond,
            )
        }

        is SensorState.WarmingUp -> {
            readyAt?.epochSecond?.let { ready ->
                val end = ready - SensorTiming.DEFAULT_WARMUP_MIN * 60L + WEAR_S
                SensorInfo(startS = startS(ready), endS = end, warmupEndS = ready, renew = renew)
            }
        }

        else -> {
            null
        }
    }

/**
 * The next moment a card of this state changes by itself after [nowS] without a new input: the newest reading's
 * freshness step or the sensor's ([sensorNextChangeAt]: the warm-up's minutes, *Almost ready*, the badge, the
 * end). The surfaces that draw the card once and keep the picture (the widgets, the notification) redraw then; null =
 * nothing will change.
 */
fun GlucoseState.nextCardChangeAt(nowS: Long): Long? {
    val l = latest?.toPoint()
    return listOfNotNull(Freshness.nextChangeAt(l, nowS), sensorNextChangeAt(sensor.cardInfo(), l?.t, nowS)).minOrNull()
}

/** Refresh the treatment age and ring even when the next sensor reading is several minutes away. */
fun GlucoseState.nextTreatmentChangeAt(
    nowS: Long,
    treatments: List<Treatment>,
    config: GraphConfig,
    pump: PumpCard?,
): Long? {
    if (!config.lastOn || treatments.isEmpty()) return null
    val last = LastTreatment.of(treatments, muteRuleOf(alerts), alerts.status, nowS, config.lastShown) ?: return null
    val shown = if (pump == null) last else GlucoseCard.pumpLast(last) ?: return null

    fun step(info: LastTreatment.Info): Long {
        val at = info.tr.t
        val minute = nowS + 60 - (nowS - at) % 60
        val expires = LastTreatment.keepS(info.tr, config.lastShown)?.let { at + it }
        return listOfNotNull(minute, expires, info.until).filter { it > nowS }.min()
    }
    return minOf(step(shown), shown.carbs?.let(::step) ?: Long.MAX_VALUE)
}

/**
 * The second from which on every surface strikes the newest reading's value through (5 min, or its source's own step); null = there is
 * none, or it is struck already. For a surface whose picture may stay where nobody can replace it (the car's, docs/58).
 */
fun GlucoseState.valueOldAt(nowS: Long): Long? = latest?.toPoint()?.let(Freshness::oldAt)?.takeIf { nowS < it }

/**
 * The sensor as a card draws it at [now]: [cardInfo], and an ended sensor whose dates the source didn't send
 * ([SensorState.Ended]) as ending at [now], so every card says *Sensor ended* with *Replace sensor* in the value's
 * place (as the app panel and the text surfaces do) instead of the last reading's age; a warm-up without a known end as
 * one without a time ([SensorInfo.warmupEndS] null).
 */
fun SensorState.cardSensor(
    now: Instant,
    renew: SensorRenew = SensorRenew.HERE,
): SensorInfo? =
    cardInfo(renew)
        ?: when (this) {
            SensorState.Ended -> {
                SensorInfo(startS = now.epochSecond - WEAR_S, endS = now.epochSecond, renew = renew, endedAtS = now.epochSecond)
            }

            is SensorState.WarmingUp -> {
                SensorInfo(startS = now.epochSecond, endS = now.epochSecond + WEAR_S, warmupEndS = null, renew = renew)
            }

            else -> {
                null
            }
        }

private const val WEAR_S = SensorTiming.DEFAULT_WEAR_MIN * 60L

/**
 * The next moment the sensor's part of a card changes by itself after [now] (#226: a widget kept "Warming up · 1h"
 * for 40 minutes, nothing redrew it): while warming up, each whole minute of its figure (rounded up), *Almost
 * ready* at its end and the give-up [SensorTiming.WARMUP_GRACE_S] later; the badge's figure (days, hours, then
 * minutes left, rounded down) and the end; past it the time since (rounded down too) and the moment its readings have
 * stopped ([SensorTiming.STOPPED_AFTER_S], from the source's start when nothing came since). null = nothing more (no
 * sensor, or it has ended).
 */
fun sensorNextChangeAt(
    info: SensorInfo?,
    latestT: Long?,
    now: Long,
): Long? {
    info ?: return null
    val times = mutableListOf<Long>()
    if (now < info.endS) {
        val left = info.endS - now
        val unit =
            when {
                left >= 86_400 -> 86_400L
                left >= 3600 -> 3600L
                else -> 60L
            }
        // the figure is left / unit, rounded down: it drops once the time left goes under its multiple
        times += info.endS - (left / unit) * unit + 1
        times += info.endS
    }
    if (SensorLife.phase(info, latestT, now) == SensorPhase.PAST_END) {
        val since = now - info.endS
        val unit =
            when {
                since >= 86_400 -> 86_400L
                since >= 3600 -> 3600L
                else -> 60L
            }
        times += info.endS + (since / unit + 1) * unit
        listOfNotNull(latestT, info.sourceStartS).maxOrNull()?.let { times += it + SensorTiming.STOPPED_AFTER_S + 1 }
    }
    val ready = info.warmupEndS
    if (ready != null && SensorLife.warming(info, latestT, now)) {
        val left = ready - now
        // rounded up: "42m" until 41 minutes are left
        times += if (left > 0) ready - ((left + 59) / 60 - 1) * 60 else ready + SensorTiming.WARMUP_GRACE_S
    }
    return times.filter { it > now }.minOrNull()
}
