// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.time.Instant

/** What the Pump page reads (`:app` builds it over the pump hub, the treatments area and the settings). */
interface PumpDeps {
    val clock: Clock

    /** THE pump hub's state. */
    val pump: Flow<PumpState>

    /** The entries of the last month (the set's changes, her boluses for insulin's time left). */
    val treatments: Flow<List<Treatment>>

    /** The pump logic's settings (Settings › Pump, the day's start, her sets). */
    val params: Flow<PumpParams>

    /** How far the pump's clock is behind this phone's (s; negative: ahead) while they don't match, else null. */
    val clockOff: Flow<Long?>
}

/** What the Pump page shows now. */
data class PumpPageState(
    val now: Instant = Instant.EPOCH,
    val pump: PumpState = PumpState(),
    val treatments: List<Treatment> = emptyList(),
    val params: PumpParams = PumpParams(),
    val clockOff: Long? = null,
)

/** The Pump page (docs/50 "Badges and parts"): the parts with their times, the source, what active insulin counts. */
class PumpViewModel(
    private val deps: PumpDeps,
) : ViewModel() {
    private val ticks =
        flow {
            while (true) {
                emit(Unit)
                delay(TICK_MS)
            }
        }

    val state: StateFlow<PumpPageState> =
        combine(ticks, deps.pump, deps.treatments, deps.params, deps.clockOff) { _, pump, treatments, params, clockOff ->
            PumpPageState(deps.clock.now(), pump, treatments, params, clockOff)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PumpPageState(deps.clock.now()))

    companion object {
        /** The page's times ("2 min ago", the set's days) move on their own. */
        const val TICK_MS = 30_000L

        fun factory(deps: PumpDeps): ViewModelProvider.Factory = viewModelFactory { initializer { PumpViewModel(deps) } }
    }
}
