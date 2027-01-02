// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.auto

import android.content.Context
import android.graphics.Bitmap
import app.mauri.sukrara.car.CarScene
import app.mauri.sukrara.core.model.ReadingHistory
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.autoImage
import app.mauri.sukrara.graph.autoText
import app.mauri.sukrara.graph.cardModelOf
import app.mauri.sukrara.graph.nextCardChangeAt
import app.mauri.sukrara.graph.nextTreatmentChangeAt
import app.mauri.sukrara.graph.stats.MetricsCache
import app.mauri.sukrara.graph.stats.toPoint
import java.time.Instant

/** The text is sufficient when a narrow host omits the image. No old number survives as ordinary text. */
internal class ReadingPane(
    val text: String,
    val image: Bitmap? = null,
    private val fromS: Long? = null,
    val untilS: Long? = null,
    val model: CardModel? = null,
) {
    fun validAt(nowS: Long) = (fromS == null || nowS >= fromS) && (untilS == null || nowS < untilS)
}

internal fun CarScene.toPane(context: Context, now: Instant): ReadingPane {
    val s = now.epochSecond

    fun message(id: Int) = ReadingPane(context.getString(id))
    if (!choices.screen) return message(R.string.auto_off)
    if (!connected || glucose.service != ServiceState.Running || glucose.notMonitoring != null) return message(R.string.auto_wait)
    // A changed source can retain history while its first reading or the follower's permission is still pending.
    val spec = glucose.spec ?: return message(R.string.auto_wait)
    if (spec.stream) {
        val link = glucose.link
        if (link == null || !link.active || link.revoked || link.update != null) return message(R.string.auto_wait)
    } else if (glucose.source is SourceStatus.NotStarted) {
        return message(R.string.auto_wait)
    }
    if (glucose.sensorOf != null && glucose.sensorOf != spec) return message(R.string.auto_wait)
    val words = CardWords.of(context.resources)
    if (glucose.sensor is SensorState.WarmingUp) return ReadingPane(words.warmingUp)
    if (glucose.sensor is SensorState.Ended) return ReadingPane(words.sensorEnded)
    val reading = glucose.latest
    if (reading != null) {
        val wrongChannel = spec.kind.channels.isNotEmpty() && reading.source !in spec.kind.readings(spec.person)
        if (glucose.lastOfSource != reading || wrongChannel) return message(R.string.auto_wait)
        if (glucose.startedAnew && reading.t.isBefore(glucose.monitoringStartedAt)) return message(R.string.auto_wait)
    }
    val model = cardModelOf(glucose, treatments, now, words)
    val latest = model.latest
    if (glucose.clockBehind != null || latest?.t != glucose.latest?.t?.epochSecond || latest?.sgv != glucose.latest?.mgdl ||
        (latest != null && latest.t > s)
    ) {
        return message(R.string.auto_wait)
    }
    val line = model.autoText(config)
    val next = glucose.nextCardChangeAt(s)
    if (!line.current || latest == null) return ReadingPane(line.text, untilS = next)
    val card =
        if (choices.large) {
            model
        } else {
            val points = ReadingHistory.join(stored, glucose.recent).map { it.toPoint() }
            model.copy(
                metricsOf = MetricsCache(points, s, older),
                pump = PumpCard.forCard(pump, s, treatments, config.pumpParams()),
            )
        }
    val image =
        runCatching { choices.autoImage(card, config) }
            .onFailure { Survived.report("Android Auto image", it) }
            .getOrNull()
    val treatment =
        if (!choices.large && config.appMetrics > 0) glucose.nextTreatmentChangeAt(s, treatments, config, card.pump) else null
    return ReadingPane(line.text, image, latest.t, listOfNotNull(next, treatment).minOrNull(), card)
}
