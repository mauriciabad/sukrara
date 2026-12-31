// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.PartShow

/** Settings › Infusion set and the pages of her sets, over [port]; nothing until her sets are read. */
@Composable
fun InfusionSetPages(
    port: InfusionSetPort,
    route: SettingsRoute,
    navigate: (SettingsRoute) -> Unit,
    onBack: () -> Unit,
    openSensorEnd: () -> Unit,
    openChoosePump: () -> Unit,
    /** The set's time left beside the graph, its switch and its page ([InfusionSetContent]). */
    time: PartShow = PartShow(),
    setTime: (Boolean) -> Unit = {},
) {
    val vm = viewModel { InfusionSetViewModel(port) }
    val state by vm.ui.collectAsStateWithLifecycle()
    val removed by vm.removed.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val ui = state ?: return
    val back by rememberUpdatedState(onBack)
    val sets = remember(vm, navigate) { mySetsActions(vm, navigate) }
    when (route) {
        SettingsRoute.MySets -> {
            MySetsContent(ui, removed, sets, onBack)
        }

        SettingsRoute.AddSet -> {
            AddSetContent(ui, removed, sets, onBack)
        }

        is SettingsRoute.SetBrand -> {
            SetBrandContent(route.brand, ui, removed, sets, onBack)
        }

        is SettingsRoute.OneSet -> {
            // the set as it was while the page of one just removed slides away
            val set = remember(route.id, ui.mine) { ui.mine.firstOrNull { it.id == route.id } }
            val known = PumpSets.set(route.id)
            when {
                set == null -> LaunchedEffect(Unit) { if (removed == null) back() }
                known != null -> SetContent(set, known, ui, sets, onBack)
                else -> CustomSetContent(set, ui, sets, onBack)
            }
        }

        SettingsRoute.CustomSet -> {
            CustomSetContent(null, ui, sets, onBack)
        }

        else -> {
            InfusionSetContent(
                ui,
                done,
                InfusionSetActions(
                    save = vm::save,
                    delete = vm::delete,
                    undo = vm::undo,
                    doneGone = vm::doneGone,
                    reminders = vm::setReminders,
                    autoSet = vm::setAutoSet,
                    refill = vm::answerRefill,
                    closeSameDay = vm::closeSameDay,
                    setTime = setTime,
                    openTime = { navigate(SettingsRoute.PartPage(GraphPart.SET)) },
                    openMySets = { navigate(SettingsRoute.MySets) },
                    openAddSet = { navigate(SettingsRoute.AddSet) },
                    openPump = { navigate(SettingsRoute.Pump) },
                    openChoosePump = openChoosePump,
                    openSensorEnd = openSensorEnd,
                ),
                onBack,
                time = time,
            )
        }
    }
}

/** [MySetsActions] over [vm], each page opened by [navigate] (setup shows the list too). */
fun mySetsActions(
    vm: InfusionSetViewModel,
    navigate: (SettingsRoute) -> Unit,
) = MySetsActions(
    put = vm::put,
    remove = vm::remove,
    undoRemove = vm::undoRemove,
    removedGone = vm::removedGone,
    openSet = { navigate(SettingsRoute.OneSet(it)) },
    openAdd = { navigate(SettingsRoute.AddSet) },
    openBrands = { navigate(SettingsRoute.SetBrand()) },
    openBrand = { navigate(SettingsRoute.SetBrand(it)) },
    openCustom = { navigate(SettingsRoute.CustomSet) },
)
