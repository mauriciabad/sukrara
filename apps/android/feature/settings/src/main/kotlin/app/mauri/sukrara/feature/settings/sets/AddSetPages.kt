// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.pump.CatalogSet
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.designsystem.field.ListSearchBar
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.core.designsystem.R as DsR

/** *Add infusion set*: the search, and while it is empty [SetChoices]. */
@Composable
fun AddSetContent(
    ui: InfusionSetUi,
    removed: List<MySet>?,
    actions: MySetsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Already searching it (the gallery's pictures). */
    initialQuery: String? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    RemovedSnackbar(removed, snackbar, actions.undoRemove, actions.removedGone)
    SettingsPage(stringResource(R.string.st_set_add), onBack, modifier, snackbar = snackbar) {
        ListSearchBar(
            stringResource(R.string.st_search_name_brand),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            snackbar = snackbar,
            initialQuery = initialQuery,
        ) { query, _ -> Found(query, ui, actions) }
        SetChoices(ui.model, ui.mine, actions)
    }
}

/** The list for [query]: all of it while nothing is typed, else what matches, and a custom set for what isn't there. */
@Composable
private fun Found(
    query: String,
    ui: InfusionSetUi,
    actions: MySetsActions,
) = Column {
    if (query.isEmpty()) {
        SetChoices(ui.model, ui.mine, actions)
        return@Column
    }
    val found = remember(query) { PumpSets.search(query) }
    if (found.isEmpty()) {
        FooterText(stringResource(R.string.st_set_search_none, query), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    } else {
        SettingsGroup { for (s in found) Addable(s, ui.mine, actions, brand = true) }
    }
    CustomGroup(ui.mine, actions)
}

/**
 * The sets to pick from without a search, also setup's: her pump's ([model]; not known: every brand at once), then the
 * two ways on: another brand, or a set the list doesn't have.
 */
@Composable
fun SetChoices(
    model: String?,
    mine: List<MySet>,
    actions: MySetsActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val pump = pumpName(model)
    if (pump == null) {
        Brands(null, mine, actions)
        CustomGroup(mine, actions)
        return@Column
    }
    SettingsGroup(title = stringResource(R.string.st_set_for_pump, pump)) {
        for (s in PumpSets.forPump(model)) Addable(s, mine, actions)
    }
    SettingsGroup {
        val brands = remember(model) { PumpSets.brands(model).keys }
        NavigationRow(
            stringResource(R.string.st_set_brands),
            actions.openBrands,
            summary = brands.take(BRANDS_NAMED).joinToString(", ") + "…",
            leading = { SetPictures(OTHERS, 38.dp, 18.dp, emptyList()) },
        )
        CustomRows(mine, actions)
    }
}

/** *Other brands* ([brand] null), or one of them: each set, or the brand when it has several. */
@Composable
fun SetBrandContent(
    brand: String?,
    ui: InfusionSetUi,
    removed: List<MySet>?,
    actions: MySetsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) = SetsPage(brand ?: stringResource(R.string.st_set_brands), removed, actions, onBack, modifier) {
    if (brand == null) {
        Brands(ui.model, ui.mine, actions)
    } else {
        SettingsGroup { for (s in PumpSets.brands(ui.model)[brand].orEmpty()) Addable(s, ui.mine, actions) }
    }
    CustomGroup(ui.mine, actions)
}

@Composable
private fun SetsPage(
    title: String,
    removed: List<MySet>?,
    actions: MySetsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    RemovedSnackbar(removed, snackbar, actions.undoRemove, actions.removedGone)
    SettingsPage(title, onBack, modifier, snackbar = snackbar, content = content)
}

/** The brands that aren't her pump's: one with a single set has no page of its own, a tap adds it here. */
@Composable
private fun Brands(
    model: String?,
    mine: List<MySet>,
    actions: MySetsActions,
) = SettingsGroup {
    for ((brand, sets) in remember(model) { PumpSets.brands(model) }) {
        val one = sets.singleOrNull()
        if (one != null) {
            Addable(one, mine, actions, title = one.withBrand())
        } else {
            NavigationRow(
                brand,
                { actions.openBrand(brand) },
                Modifier.testTag("set-brand-$brand"),
                summary = pluralStringResource(R.plurals.st_set_count, sets.size, sets.size),
                leading = { SetPicture(sets[0].id, 56.dp, emptyList()) },
            )
        }
    }
}

@Composable
private fun Addable(
    set: CatalogSet,
    mine: List<MySet>,
    actions: MySetsActions,
    title: String = set.name,
    brand: Boolean = false,
) {
    val added = mine.any { it.id == set.id }
    AddRow(set, added, { if (added) actions.remove(set.id) else actions.put(set.asMine()) }, title, brand)
}

@Composable
private fun CustomGroup(
    mine: List<MySet>,
    actions: MySetsActions,
) = SettingsGroup { CustomRows(mine, actions) }

/** Her custom sets, there already, and the way to another one. */
@Composable
private fun CustomRows(
    mine: List<MySet>,
    actions: MySetsActions,
) {
    for (s in mine.filter { PumpSets.custom(it.id) }) CustomRow(s) { actions.remove(s.id) }
    NavigationRow(
        stringResource(R.string.st_set_custom),
        actions.openCustom,
        summary = stringResource(R.string.st_set_custom_summary),
        leading = {
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(DsR.drawable.ds_ic_edit_note), contentDescription = null)
            }
        },
    )
}

/** How many brands *Other brands* names before its "…". */
private const val BRANDS_NAMED = 4

/** Two sets of other makers, for *Other brands*. */
private val OTHERS = listOf("tandem-autosoft-xc", "omnipod-5")
