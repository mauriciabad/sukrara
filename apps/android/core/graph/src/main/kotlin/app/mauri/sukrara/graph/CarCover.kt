// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize

/** What the car shows for the person's choices ([cover]): what [GlucoseCover.image] takes. */
data class CarCover(
    val options: CoverOptions,
    val shape: CoverShape,
)

/** The form of the cover for *Fits wide screens*. [CoverShape.TALL] once it is known that the older card takes it (docs/58). */
private val WIDE = CoverShape.CROPPED

/** Needs the *Whole cover*: on the older card it would lie where that cuts the cover or writes over it. */
val CoverLook.wholeOnly: Boolean get() = this == CoverLook.HALF || this == CoverLook.CORNER

/**
 * THE one reading of Settings › Android Auto's choices: the car and the page's preview both draw this, so they can't differ.
 * A choice that the others leave no room for waits: with *Fits wide screens*, a [wholeOnly] look shows as the default one
 * and the axis labels stay off, as they do on every look but the mini graph.
 */
fun CarChoices.cover(config: GraphConfig): CarCover {
    val whole = size == CoverSize.WHOLE
    val chosen = CoverLook.of(look)
    val shown = if (whole || !chosen.wholeOnly) chosen else CoverLook.of(CarChoices.LOOK)
    return CarCover(
        CoverOptions(
            look = shown,
            metrics = (metrics ?: config.appMetrics).coerceIn(0, shown.metrics),
            // the other looks' mini graph is too low for them, and the page says so
            labels = axisLabels && whole && shown == CoverLook.MINI,
        ),
        if (whole) CoverShape.WHOLE else WIDE,
    )
}

/** What fits in the IoT template's square image slot. Also the source of the settings preview. */
fun CarChoices.autoCover(config: GraphConfig) =
    CarCover(
        if (large) {
            CoverOptions(CoverLook.NUMBER, metrics = 0, labels = true)
        } else {
            CoverOptions(CoverLook.GRAPH, metrics = config.appMetrics.coerceIn(0, 2))
        },
        CoverShape.WHOLE,
    )

/** Always includes the reading time. Keep comfortably under the Android Auto binder transaction limit. */
fun CarChoices.autoImage(model: CardModel, config: GraphConfig) =
    GlucoseCover.image(
        art = null,
        model = model,
        config = config,
        options = autoCover(config).options,
        width = 400,
        surface = CardSurface.ANDROID_AUTO,
    )
