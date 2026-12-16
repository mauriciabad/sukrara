// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.feature.settings.sets.InfusionSetViewModel
import app.mauri.sukrara.feature.settings.sets.SetChoices
import app.mauri.sukrara.feature.settings.sets.mySetsActions

/**
 * Setup's *Which infusion sets do you use?* (#315): the list of Settings › Add infusion set, for the pump setup connected;
 * a brand and *Custom set* open Settings' own pages over it ([navigate]).
 */
@Composable
fun SetupSets(
    graph: AppGraph,
    navigate: (SettingsRoute) -> Unit,
) {
    val vm = viewModel { InfusionSetViewModel(graph.infusionSet) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val removed by vm.removed.collectAsStateWithLifecycle()
    // a second tap here is its own way back: no *Undo* waits for the next settings page
    LaunchedEffect(removed) { if (removed != null) vm.removedGone() }
    ui?.let { SetChoices(it.model, it.mine, mySetsActions(vm, navigate)) }
}
