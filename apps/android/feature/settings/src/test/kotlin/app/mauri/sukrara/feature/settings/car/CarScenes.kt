// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import androidx.compose.runtime.Composable
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewChoice
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.CoverLook
import app.mauri.sukrara.graph.stats.GlucosePoint
import org.robolectric.RuntimeEnvironment

/** Settings › Android Auto in the states a person can be in (made-up data). */
internal object CarScenes {
    /** On, with the access, no car. */
    val ON = CarUi(CarChoices(on = true), CarState(access = true, everConnected = true))
    val OFF = CarUi()
    val NO_ACCESS = CarUi(CarChoices(on = true))
    val IN_CAR = ON.copy(car = ON.car.copy(connected = true, onMusicOf = "Spotify"))

    /** *Sukrara's card* on and not standing yet: which app the headphones' play button starts isn't known. */
    val CARD_WAITS =
        ON.copy(choices = ON.choices.copy(ownCard = true), car = ON.car.copy(connected = true, ownCardWaits = true))
    val NOT_HERE = CarUi(car = CarState(installed = false))

    /** *Lower half* chosen, then *Fits any car*. */
    val WAITS = ON.copy(choices = ON.choices.copy(look = CoverLook.HALF.key))
    val WHOLE = ON.copy(choices = ON.choices.copy(size = CoverSize.WHOLE, axisLabels = true, ownCard = true))
    val CORNER = ON.copy(choices = ON.choices.copy(look = CoverLook.CORNER.key, size = CoverSize.WHOLE))
    val GRAPH = ON.copy(choices = ON.choices.copy(look = CoverLook.GRAPH.key, size = CoverSize.WHOLE, metrics = 1))

    @Composable
    fun Page(
        ui: CarUi,
        pump: Boolean = false,
        access: CarAccess = if (ui.car.access) CarAccess.Allowed else CarAccess.Off,
        own: Boolean = false,
        actions: CarActions = CarActions(),
    ) = CarContent(
        ui,
        actions,
        {},
        access = access,
        pump = pump,
        preview = OwnPreview(choice = PreviewChoice().apply { yours = own }),
        ownCard = { MINE },
    )

    private const val NOW = 1_766_580_000L

    /** The person's own: 163 and falling, unlike the example. */
    val MINE by lazy {
        CardModel(
            readings = (0L..36).map { GlucosePoint(NOW - 60 - it * 300, 163 + (it * 2).toInt(), -1.2) },
            treatments = emptyList(),
            nowS = NOW,
            words = CardWords.of(RuntimeEnvironment.getApplication().resources),
        )
    }

    val PAGES: Map<String, @Composable () -> Unit> =
        mapOf(
            "off" to { Page(OFF) },
            "no-access" to { Page(NO_ACCESS) },
            "refused" to { Page(NO_ACCESS, access = CarAccess.RefusedOnce) },
            "blocked" to { Page(NO_ACCESS, access = CarAccess.Blocked) },
            "on" to { Page(ON) },
            "on-pump" to { Page(ON, pump = true) },
            "in-car" to { Page(IN_CAR, own = true) },
            "waits" to { Page(WAITS) },
            "card-waits" to { Page(CARD_WAITS) },
            "whole" to { Page(WHOLE, pump = true) },
            "corner" to { Page(CORNER) },
            "graph" to { Page(GRAPH) },
            "not-here" to { Page(NOT_HERE) },
        )
}
