// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import android.content.Context
import android.content.Intent
import android.util.Log
import app.mauri.sukrara.car.AwayCard
import app.mauri.sukrara.car.CarFacts
import app.mauri.sukrara.car.PictureWay
import app.mauri.sukrara.car.WheelCheck
import app.mauri.sukrara.core.data.settings.CarSettings
import app.mauri.sukrara.graph
import app.mauri.sukrara.graph.CoverShape
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The `CAR` command (#366, docs/58 "Before it ships"): what a release build takes as unknown about Android Auto and the car, tried on
 * the bench without a new build. Kept over a restart of the app, because one of the checks ends it while music plays.
 */
object DebugCar {
    private const val PREFS = "debug_car"
    private const val WAY = "way"
    private const val WHEEL = "wheel"
    private const val SHAPE = "shape"
    private const val AWAY = "away"

    private var now: MutableStateFlow<CarFacts>? = null

    @Synchronized
    fun facts(context: Context): Flow<CarFacts> = state(context)

    @Synchronized
    private fun state(context: Context) = now ?: MutableStateFlow(read(context)).also { now = it }

    /**
     * `CAR [--ez on true|false] [--es way apart|together] [--es wheel unchecked|works|stays|nocover]
     * [--es shape any|cropped|tall|whole] [--es away stays|gone|waits] [--es letter A|off]`: `on` = the *Glucose in the car* switch;
     * `way` = whether the card's picture and the car's own go apart; `wheel` = the parked check's answer; `shape` = the form of the
     * card's picture (`any` = by *Size on the cover*); `away` = what happens to a card that was swiped away and holds an old number:
     * nothing, none until the music starts, or a new one that waits behind (what a release does); `letter` = the parked check's letter
     * on both pictures. Logs what counts now and what the car shows.
     */
    fun set(
        context: Context,
        intent: Intent,
    ) {
        val state = state(context)
        val was = state.value
        val next =
            CarFacts(
                way = named(PictureWay.entries, intent.getStringExtra("way")) ?: was.way,
                wheel = named(WheelCheck.entries, intent.getStringExtra("wheel")) ?: was.wheel,
                shape = intent.getStringExtra("shape").let { if (it == null) was.shape else named(CoverShape.entries, it) },
                away = named(AwayCard.entries, intent.getStringExtra("away")) ?: was.away,
            )
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(WAY, next.way.name)
            .putString(WHEEL, next.wheel.name)
            .putString(SHAPE, next.shape?.name)
            .putString(AWAY, next.away.name)
            .commit()
        state.value = next
        val graph = context.graph
        graph.scope.launch {
            graph.ready.await()
            if (intent.hasExtra("on")) graph.data.settings.set(CarSettings.On, intent.getBooleanExtra("on", true))
            intent.getStringExtra("letter")?.let { l -> graph.car.port.showLetter(l.singleOrNull()) }
            graph.car.port.refresh()
            kotlinx.coroutines.delay(1_000)
            Log.i("SukraraDebug", "CAR: $next, faces ${next.faces}; ${graph.car.port.state.value}")
        }
    }

    private fun read(context: Context): CarFacts {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val d = CarFacts()
        return CarFacts(
            named(PictureWay.entries, p.getString(WAY, null)) ?: d.way,
            named(WheelCheck.entries, p.getString(WHEEL, null)) ?: d.wheel,
            named(CoverShape.entries, p.getString(SHAPE, null)),
            named(AwayCard.entries, p.getString(AWAY, null)) ?: d.away,
        )
    }

    private fun <E : Enum<E>> named(
        all: List<E>,
        name: String?,
    ): E? = all.firstOrNull { it.name.equals(name, ignoreCase = true) }
}
