// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.pump.CatalogSet
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.SetStatus
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.showUndo
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.graph.setPainter
import app.mauri.sukrara.core.designsystem.R as DsR

/** The opacity of what can't be used now, as the rows'. */
internal const val GREYED = 0.38f

/** The set drawn where none is known yet. */
internal const val PICTURED = "minimed-extended"

/** The sets drawn together for *any of them*: round, with its inserter, a pod. */
private val TOGETHER = listOf("minimed-quick-set", PICTURED, "omnipod-5")

/** The set [id]'s drawing, [size] wide: decorative, its name is beside it. */
@Composable
internal fun SetPicture(
    id: String,
    size: Dp,
    mine: List<MySet>,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
) = Image(setPainter(id, mine), contentDescription = null, modifier.size(size), alpha = alpha)

/** A few sets one over the other, each [step] further: "sets", not one of them. */
@Composable
internal fun SetPictures(
    ids: List<String>,
    size: Dp,
    step: Dp,
    mine: List<MySet> = emptyList(),
) = Box(Modifier.size(size + step * (ids.size - 1), size)) {
    ids.forEachIndexed { i, id -> SetPicture(id, size, mine, Modifier.padding(start = step * i)) }
}

/** No set added yet: what adding one is good for, and the way to it. */
@Composable
internal fun NoSetsYet(
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) = Column(
    modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("set-none"),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    SetPictures(TOGETHER, 88.dp, 62.dp)
    Text(stringResource(R.string.st_set_empty), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Text(
        stringResource(R.string.st_set_empty_why),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    Button(onAdd, Modifier.padding(top = 4.dp).testTag("set-add-first")) { Text(stringResource(R.string.st_set_add)) }
}

/** Why a button can't be used, under it (docs/SETTINGS.md §2). */
@Composable
internal fun Reason(text: String) =
    Text(
        text,
        Modifier.fillMaxWidth().padding(top = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )

/** "Set removed" with *Undo*, on whichever of the sets' pages is open then. */
@Composable
internal fun RemovedSnackbar(
    removed: List<MySet>?,
    snackbar: SnackbarHostState,
    onUndo: () -> Unit,
    onEnd: () -> Unit,
) {
    val text = stringResource(R.string.st_set_removed)
    val undo = stringResource(R.string.st_set_undo)
    val back by rememberUpdatedState(onUndo)
    val end by rememberUpdatedState(onEnd)
    LaunchedEffect(removed) {
        if (removed != null) {
            if (snackbar.showUndo(text, undo)) {
                back()
            } else {
                end()
            }
        }
    }
}

/**
 * A set of the catalogue in a list: a tap adds it ([added] shows *Added*), another takes it out. [brand]: the maker's name
 * goes with it, as the [title] here or in the line under it.
 */
@Composable
internal fun AddRow(
    set: CatalogSet,
    added: Boolean,
    onTap: () -> Unit,
    title: String = set.name,
    brand: Boolean = false,
) {
    val res = LocalContext.current.resources
    val kind = if (set.status == SetStatus.Ended) stringResource(R.string.st_set_ended) else SetText.kind(res, set.kind)
    AddedRow(title, listOfNotNull(set.brand.takeIf { brand }, SetText.days(res, set.days), kind).joinToString(" · "), set.id, added, onTap)
}

/** One of her custom sets in a list of sets to add: there already, until a tap takes it out. */
@Composable
internal fun CustomRow(
    set: MySet,
    onTap: () -> Unit,
) = AddedRow(set.name.orEmpty(), SetText.days(LocalContext.current.resources, set.days), set.id, true, onTap, listOf(set))

@Composable
private fun AddedRow(
    title: String,
    summary: String,
    id: String,
    added: Boolean,
    onTap: () -> Unit,
    mine: List<MySet> = emptyList(),
) {
    val haptics = rememberHaptics()
    val state = stringResource(R.string.st_set_added)
    NavigationRow(
        title,
        {
            if (added) haptics.tick() else haptics.confirm()
            onTap()
        },
        Modifier.testTag("set-$id"),
        summary = summary,
        leading = { SetPicture(id, 56.dp, mine) },
        summaryDescription = if (added) "$state. $summary" else summary,
        onClickLabel = stringResource(if (added) R.string.st_set_take_out else R.string.st_set_add_verb),
        trailing = {
            if (added) {
                Row(
                    Modifier.padding(start = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(painterResource(DsR.drawable.ds_ic_check), contentDescription = null, Modifier.size(18.dp))
                    Text(state, style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Icon(painterResource(DsR.drawable.ds_ic_add), contentDescription = null, Modifier.padding(start = 8.dp))
            }
        },
    )
}

/** A brand's one set as its row is called: "Medtrum TouchCare Nano", but "Kaleido", not twice. */
internal fun CatalogSet.withBrand(): String = if (name.startsWith(brand)) name else "$brand $name"

/** A set as it comes onto her list: its maker's days. */
internal fun CatalogSet.asMine() = MySet(id, days)

/** What to call the pump in *For your MiniMed 780G*; null = not known: the brands come at once. */
internal fun pumpName(model: String?): String? =
    model?.takeIf { PumpSets.forPump(it).isNotEmpty() }?.let {
        app.mauri.sukrara.core.model.pump.SetCatalog.PUMPS[it]
    }
