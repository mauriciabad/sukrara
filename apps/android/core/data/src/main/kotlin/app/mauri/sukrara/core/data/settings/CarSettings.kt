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
    val Screen = SchemaSettings.bool("car.screen", default = true)
    val FullArea = SchemaSettings.bool("car.fullArea", default = true)
    val UseHeaderSpace = SchemaSettings.bool("car.useHeaderSpace", default = true)
    val Large = SchemaSettings.bool("car.large", default = false)
    val On = SchemaSettings.bool("car.on", default = false)

    /** What of the glucose stands on the cover (`:core:graph`'s `CoverLook`). */
    val Look = SchemaSettings.text("car.look", CarChoices.LOOK, setOf("number", "mini", "graph", "half", "corner"))

    val Size = SchemaSettings.text("car.size", CoverSize.DEFAULT.key, CoverSize.entries.map { it.key }.toSet())

    val AxisLabels = SchemaSettings.bool("car.axisLabels", default = false)

    /** Same as the app, or the cover's own number: it has room for two at most. */
    val Metrics = SchemaSettings.text("car.metrics", CarChoices.SAME_AS_APP, setOf(CarChoices.SAME_AS_APP, "0", "1", "2"))

    val OwnCard = SchemaSettings.bool("car.ownCard", default = false)

    /**
     * What a settings file may bring ([SettingsTransfer]): never *Whole cover*, which on Android Auto's older design cuts the
     * glucose's first digit off (docs/58). The page asks before it turns that on, and a file can't ask: this phone keeps its size.
     */
    internal val FROM_FILE: Map<String, (String) -> String?> =
        mapOf("${Size.store}:${Size.key}" to { size -> size.takeIf { it != CoverSize.WHOLE.key } })

    fun choices(settings: SettingsRepository): Flow<CarChoices> =
        combine(
            combine(
                settings.flow(On),
                settings.flow(OwnCard),
                settings.flow(Screen),
                settings.flow(Large),
                combine(settings.flow(FullArea), settings.flow(UseHeaderSpace), ::Pair),
            ) { on, own, screen, large, (fullArea, useHeaderSpace) ->
                CarChoices(on = on, ownCard = own, screen = screen, large = large, fullArea = fullArea, useHeaderSpace = useHeaderSpace)
            },
            settings.flow(Look),
            settings.flow(Size),
            settings.flow(AxisLabels),
            settings.flow(Metrics),
        ) { base, look, size, labels, metrics ->
            base.copy(look = look, size = CoverSize.of(size), axisLabels = labels, metrics = metrics.toIntOrNull())
        }.distinctUntilChanged()
}
