// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.core.model.storage.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Settings › Android Auto, declared once: the page and the car (`:car`) read the same objects. */
object CarSettings {
    val On = SchemaSettings.bool("car.on", default = false)

    /** What of the glucose stands on the cover (`:core:graph`'s `CoverLook`). */
    val Look = SchemaSettings.text("car.look", CarChoices.LOOK, setOf("number", "mini", "graph", "half", "corner"))

    val Size = SchemaSettings.text("car.size", CoverSize.DEFAULT.key, CoverSize.entries.map { it.key }.toSet())

    val AxisLabels = SchemaSettings.bool("car.axisLabels", default = false)

    /** Same as the app, or the cover's own number: it has room for two at most. */
    val Metrics = SchemaSettings.text("car.metrics", CarChoices.SAME_AS_APP, setOf(CarChoices.SAME_AS_APP, "0", "1", "2"))

    val OwnCard = SchemaSettings.bool("car.ownCard", default = false)

    val Wheel = SchemaSettings.bool("car.wheel", default = false)

    /**
     * What a settings file may bring ([SettingsTransfer]): neither *Whole cover*, which on Android Auto's older design cuts the glucose's
     * first digit off, nor *Glucose behind the wheel*, where a car may keep an old number (docs/58). The page asks before it turns either
     * on, and a file can't ask: this phone keeps what it has.
     */
    internal val FROM_FILE: Map<String, (String) -> String?> =
        mapOf(
            "${Size.store}:${Size.key}" to { size -> size.takeIf { it != CoverSize.WHOLE.key } },
            "${Wheel.store}:${Wheel.key}" to { on -> on.takeIf { it != "true" } },
        )

    fun choices(settings: SettingsRepository): Flow<CarChoices> =
        combine(
            combine(settings.flow(On), settings.flow(OwnCard), settings.flow(Wheel), ::Triple),
            settings.flow(Look),
            settings.flow(Size),
            settings.flow(AxisLabels),
            settings.flow(Metrics),
        ) { (on, ownCard, wheel), look, size, labels, metrics ->
            CarChoices(on, look, CoverSize.of(size), labels, metrics.toIntOrNull(), ownCard, wheel)
        }.distinctUntilChanged()
}
