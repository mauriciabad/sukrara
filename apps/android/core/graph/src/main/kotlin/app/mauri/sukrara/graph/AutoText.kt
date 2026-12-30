// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

/** The compact Android Auto pane and its preview. Only a current reading gets a picture alongside the text. */
data class AutoText(val text: String, val current: Boolean)

/** A host can drop the picture or its styling, so the text carries the time and never shows a stale value. */
fun CardModel.autoText(
    config: GraphConfig,
    surface: CardSurface = CardSurface.ANDROID_AUTO,
): AutoText {
    val reading = latest
    val badge = SensorBadge.look(sensor, nowS, reading?.t, words)
    val face = GlucoseCard.face(reading, nowS, badge, surface, config.unit, words.locale)
    if (face.state == GlucoseLook.State.WARMING_UP) return AutoText(words.warmingUp, current = false)
    if (face.state == GlucoseLook.State.ENDED || face.ended) return AutoText(words.sensorEnded, current = false)
    if (reading == null || reading.t > nowS) return AutoText(words.noReadingsYet, current = false)
    val time = Freshness.timeText(reading.t, nowS)
    val value = face.text
    if (face.strike || !face.shown || value == null) return AutoText(words.autoLast(time), current = false)
    return AutoText(words.autoReading(value, config.unit.symbol, face.arrowText.orEmpty(), time), current = true)
}
