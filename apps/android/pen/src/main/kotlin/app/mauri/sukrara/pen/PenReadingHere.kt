// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull

/**
 * *Reading your pen…* over a page of Sukrara while that page's activity reads the pen itself (#234): the read's own
 * screen, on its solid surface (a window can't blur itself). It stays as it was when the read ends: the result opens in
 * its window.
 */
@Composable
fun PenReadingHere(
    module: PensModule,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val text = remember(context) { PenCardText(context) }
    val st by remember(module) {
        module.pens.read
            .filterNotNull()
            .filter { it.stage == PenReadState.Stage.Reading }
    }.collectAsState(PenReadState(PenReadState.Stage.Reading))
    val progress by module.pens.progress.collectAsState()
    PenMomentScreen(
        m = PenMoment.of(st, text.card(st), text, canUndo = false),
        text = text,
        nowS = 0,
        onAction = {},
        onDone = {},
        modifier = modifier,
        penName = st.serial?.let { Pens.displayName(it, st.ledger.pens) },
        look = st.look,
        glass = false,
        progress = progress,
    )
}
