// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.Composable
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.core.model.minimed.AccessReader
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewChoice
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.CoverLook
import app.mauri.sukrara.graph.stats.GlucosePoint
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Settings › Android Auto in the states a person can be in (made-up data). */
internal object CarScenes {
    /** On, with the access, no car. */
    val ON = CarUi(CarChoices(on = true), CarState(access = true, everConnected = true))
    val OFF = CarUi()
    val NO_ACCESS = CarUi(CarChoices(on = true))
    val IN_CAR = ON.copy(car = ON.car.copy(connected = true, onMusicOf = "Spotify"))

    /** In the car, and nothing plays yet. */
    val PARKED = ON.copy(car = ON.car.copy(connected = true))

    /** *Sukrara's card* on and not standing yet: which app the headphones' play button starts isn't known. */
    val CARD_WAITS =
        ON.copy(choices = ON.choices.copy(ownCard = true), car = ON.car.copy(connected = true, ownCardWaits = true))
    val CARD = CARD_WAITS.copy(car = CARD_WAITS.car.copy(ownCardWaits = false, ownCard = true))
    val NOT_HERE = CarUi(car = CarState(installed = false))

    /** *Lower half* chosen, then *Fits wide screens*. */
    val WAITS = ON.copy(choices = ON.choices.copy(look = CoverLook.HALF.key))
    val WHOLE = ON.copy(choices = ON.choices.copy(size = CoverSize.WHOLE, axisLabels = true, ownCard = true))
    val HALF = WAITS.copy(choices = WAITS.choices.copy(size = CoverSize.WHOLE))
    val CORNER = ON.copy(choices = ON.choices.copy(look = CoverLook.CORNER.key, size = CoverSize.WHOLE))
    val GRAPH = ON.copy(choices = ON.choices.copy(look = CoverLook.GRAPH.key, size = CoverSize.WHOLE, metrics = 1))

    @Composable
    fun Page(
        ui: CarUi,
        pump: Boolean = false,
        access: CarAccess = if (ui.car.access) CarAccess.Allowed else CarAccess.Off,
        own: Boolean = false,
        actions: CarActions = CarActions(),
        launcher: Boolean = true,
        supportsFullArea: Boolean = true,
    ) = CarContent(
        ui,
        actions,
        {},
        access = access,
        launcher = launcher,
        supportsFullArea = supportsFullArea,
        pump = pump,
        preview = OwnPreview(choice = PreviewChoice().apply { yours = own }),
        ownCard = { MINE },
    )

    /**
     * A phone where Android lists Sukrara's notification access as [name], as `:integrations`' manifest declares it: this module has no
     * listener of its own, and the question names it.
     */
    fun nameAccess(name: String) {
        val app = RuntimeEnvironment.getApplication()
        val listener =
            ServiceInfo().apply {
                packageName = app.packageName
                this.name = "app.mauri.sukrara.Listener"
                nonLocalizedLabel = name
                applicationInfo = app.applicationInfo
                exported = true
            }
        shadowOf(app.packageManager).apply {
            addOrUpdateService(listener)
            addIntentFilterForService(
                ComponentName(listener.packageName, listener.name),
                IntentFilter(NotificationListenerService.SERVICE_INTERFACE),
            )
        }
    }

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
            "screen-off" to { Page(ON.copy(choices = ON.choices.copy(screen = false))) },
            "large" to { Page(ON.copy(choices = ON.choices.copy(large = true))) },
            "compact" to { Page(OFF.copy(choices = CarChoices(fullArea = false))) },
            "play" to { Page(OFF, supportsFullArea = false) },
            "no-launcher" to { Page(ON, launcher = false) },
            "no-access" to { Page(NO_ACCESS) },
            "refused" to { Page(NO_ACCESS, access = CarAccess.RefusedOnce) },
            "maybe-refused" to { Page(NO_ACCESS, access = CarAccess.MaybeRefused) },
            "minimed" to { Page(ON.copy(reader = AccessReader.MiniMed)) },
            "on" to { Page(ON) },
            "on-pump" to { Page(ON, pump = true) },
            "in-car" to { Page(IN_CAR, own = true) },
            "parked" to { Page(PARKED) },
            "waits" to { Page(WAITS) },
            "card-waits" to { Page(CARD_WAITS) },
            "card" to { Page(CARD) },
            "whole" to { Page(WHOLE, pump = true) },
            "half" to { Page(HALF) },
            "corner" to { Page(CORNER) },
            "graph" to { Page(GRAPH) },
            "not-here" to { Page(NOT_HERE) },
        )
}
