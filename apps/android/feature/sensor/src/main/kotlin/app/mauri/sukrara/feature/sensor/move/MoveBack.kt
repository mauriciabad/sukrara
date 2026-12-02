// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor.move

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.model.LibreAppHere
import app.mauri.sukrara.core.model.MoveProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * What *Move to the Libre app* shows (#272). Before the tap: what moving does here ([llu]: a LibreLinkUp account is
 * saved, so Sukrara keeps showing the glucose from it; [signIn]: Sukrara uploaded to LibreView as the Libre app, so it
 * signs in again once; [waitFirst]: a low or an alert now, so moving waits), which Libre app is here ([app],
 * [appPackage]) and whether the sensor ended ([newSensor]: the next one starts in the Libre app). After it, the
 * [progress] (its rows tick by themselves: `MoveBackRules`).
 */
data class MoveBackUi(
    val progress: MoveProgress = MoveProgress(),
    val llu: Boolean = false,
    val signIn: Boolean = false,
    val email: String = "",
    val waitFirst: Boolean = false,
    val app: LibreAppHere = LibreAppHere.Libre3,
    val appPackage: String? = null,
    val newSensor: Boolean = false,
)

/** What the page needs from the app (features never depend on each other: `AppMoveBack` implements it). */
interface MoveBackPort {
    val state: Flow<MoveBackUi>

    /**
     * The tap: Sukrara lets go of the sensor at once (its Bluetooth stops; LibreLinkUp becomes the source when its
     * account is saved, else the pairing goes and no no-data alarm is armed), stops its LibreView glucose and starts
     * watching for the Libre app. Runs to the end in the app's scope, even if the page closes.
     */
    fun move()

    /** *Done*: the page's rows end; the gave-back state stays until Sukrara reads a sensor again. */
    fun done()
}

class MoveBackViewModel(private val port: MoveBackPort) : ViewModel() {
    val state: StateFlow<MoveBackUi?> = port.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun move() = port.move()

    fun done() = port.done()

    companion object {
        fun factory(port: MoveBackPort): ViewModelProvider.Factory = viewModelFactory { initializer { MoveBackViewModel(port) } }
    }
}
