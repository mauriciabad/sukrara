// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.pump.CatalogSet
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.SetCatalog
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.form.DayWords
import app.mauri.sukrara.designsystem.rows.ChoiceRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SectionButton
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.settings.SettingsSpec
import java.time.LocalDate
import java.time.ZoneId
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the pages of her sets can ask for. */
data class MySetsActions(
    /** Puts a set on her list, or a changed one in its place. */
    val put: (MySet) -> Unit = {},
    val remove: (String) -> Unit = {},
    /** *Undo* after a set was taken out, and its time running out. */
    val undoRemove: () -> Unit = {},
    val removedGone: () -> Unit = {},
    val openSet: (String) -> Unit = {},
    val openAdd: () -> Unit = {},
    val openBrands: () -> Unit = {},
    val openBrand: (String) -> Unit = {},
    val openCustom: () -> Unit = {},
)

/** *My infusion sets* (#315): the ones she uses, the one she wears marked *In use*; a tap opens it, + adds another. */
@Composable
fun MySetsContent(
    ui: InfusionSetUi,
    removed: List<MySet>?,
    actions: MySetsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    RemovedSnackbar(removed, snackbar, actions.undoRemove, actions.removedGone)
    SettingsPage(stringResource(R.string.st_set_mine), onBack, modifier, snackbar = snackbar) {
        if (ui.mine.isEmpty()) {
            NoSetsYet(actions.openAdd, Modifier.padding(horizontal = 24.dp))
            return@SettingsPage
        }
        val res = LocalContext.current.resources
        val worn = ui.worn?.type
        SettingsGroup {
            for (s in ui.mine) {
                val by = PumpSets.set(s.id)?.brand ?: stringResource(R.string.st_set_custom)
                ChoiceRow(
                    SetText.name(res, s.id, ui.mine),
                    { actions.openSet(s.id) },
                    summary = "$by · ${SetText.days(res, s.days)}",
                    inUse = s.id == worn,
                    leading = { SetPicture(s.id, 56.dp, ui.mine) },
                )
            }
        }
        SectionButton(
            DsR.drawable.ds_ic_add,
            stringResource(R.string.st_set_title),
            actions.openAdd,
            spoken = stringResource(R.string.st_set_add),
        )
        FooterText(stringResource(R.string.st_set_mine_footer))
    }
}

/**
 * A set of the catalogue she uses: its drawing, how many days it lasts her (its maker's, or her own), what kind it is and
 * the pumps it fits. Its days count at once, also for the one she wears: the line under them says the day it is due then.
 */
@Composable
fun SetContent(
    set: MySet,
    known: CatalogSet,
    ui: InfusionSetUi,
    actions: MySetsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val res = LocalContext.current.resources
    SettingsPage(known.name, onBack, modifier) {
        Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            SetPicture(set.id, 168.dp, emptyList())
            Text(known.brand, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsGroup {
            DaysRow(
                set.days,
                if (set.days == known.days) {
                    stringResource(R.string.st_set_lasts_maker)
                } else {
                    stringResource(R.string.st_set_lasts_hers, SetText.days(res, known.days))
                },
                maker = known.days,
                due = dueWhileWorn(set, ui, zone),
            ) { actions.put(set.copy(days = it)) }
            InfoRow(stringResource(R.string.st_set_type), summary = SetText.type(res, known.kind), icon = DsR.drawable.ds_ic_dia_set)
            InfoRow(stringResource(R.string.st_set_fits), summary = pumpNames(known.pumps), icon = DsR.drawable.ds_ic_dia_pump)
        }
        RemoveRow {
            actions.remove(set.id)
            onBack()
        }
    }
}

/** "It's the one you wear: change it on Mon 21 Dec"; null = she wears another. */
@Composable
internal fun dueWhileWorn(
    set: MySet,
    ui: InfusionSetUi,
    zone: ZoneId,
): String? {
    val worn = ui.worn?.takeIf { it.type == set.id } ?: return null
    val life = worn.lifeDays ?: return null
    val due = LocalDate.ofEpochDay(PumpDays.due(worn.start, life, ui.params.dayStartMin, zone))
    return stringResource(R.string.st_set_worn_due, DayWords.of(due, LocalConfiguration.current.locales[0]).full)
}

/** *Remove from my sets*: the page closes and the list says it, with *Undo*. */
@Composable
internal fun RemoveRow(onRemove: () -> Unit) =
    SettingsGroup {
        NavigationRow(
            stringResource(R.string.st_set_remove),
            onRemove,
            summary = stringResource(R.string.st_set_remove_summary),
        )
    }

/** *Days it lasts*: the number, [under] it what it is or does, and when that makes the one she wears [due]. */
@Composable
internal fun DaysRow(
    days: Int,
    under: String,
    maker: Int?,
    due: String?,
    onDays: (Int) -> Unit,
) {
    val res = LocalContext.current.resources
    var open by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.st_set_lasts)
    val value = MaterialTheme.colorScheme.onSurface
    NavigationRow(
        title,
        { open = true },
        summary =
            buildAnnotatedString {
                withStyle(SpanStyle(color = value)) { append(SetText.days(res, days)) }
                append("\n" + listOfNotNull(under, due).joinToString("\n"))
            },
        icon = DsR.drawable.ds_ic_calendar_month,
    )
    if (!open) return
    val makers = stringResource(R.string.st_set_lasts_says)
    NumberDialog(
        title = title,
        input = NumberInput(SettingsSpec.SET_DAYS),
        selected = days.toDouble(),
        label = { SetText.days(res, it.toInt()) },
        onClose = { open = false },
        focusField = false,
        sub = { d -> makers.takeIf { d.toInt() == maker } },
    ) { onDays(it.toInt()) }
}

/** "MiniMed 780G, Flex, 770G": a maker's name once. */
internal fun pumpNames(models: List<String>): String {
    var maker = ""
    return models.mapNotNull { SetCatalog.PUMPS[it] }.joinToString(", ") { name ->
        val first = name.substringBefore(' ')
        if (first == maker) name.substringAfter(' ') else name.also { maker = first }
    }
}
