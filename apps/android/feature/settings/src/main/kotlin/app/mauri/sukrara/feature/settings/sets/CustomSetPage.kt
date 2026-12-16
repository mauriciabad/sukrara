// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.SetCatalog
import app.mauri.sukrara.designsystem.field.SukraraTextField
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.graph.SetLook
import app.mauri.sukrara.settings.SettingsSpec
import java.time.ZoneId
import java.util.UUID

/**
 * *Custom set* (#315): a set the list doesn't have, by its name, how many days it lasts and the drawing most like it. One
 * she added before ([set]) opens here too, to change or remove it.
 */
@Composable
fun CustomSetContent(
    set: MySet?,
    ui: InfusionSetUi,
    actions: MySetsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    var name by rememberSaveable { mutableStateOf(set?.name.orEmpty()) }
    var days by rememberSaveable { mutableIntStateOf(set?.days ?: SettingsSpec.SET_DAYS.default.toInt()) }
    var look by rememberSaveable { mutableStateOf(set?.look ?: SetCatalog.CUSTOM_LOOKS.first()) }
    val haptics = rememberHaptics()
    SettingsPage(stringResource(R.string.st_set_custom), onBack, modifier) {
        SukraraTextField(
            name,
            { name = it.take(MySetsSetting.NAME_MAX) },
            label = { Text(stringResource(R.string.st_set_name)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("set-name"),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        )
        SettingsGroup {
            DaysRow(
                days,
                stringResource(R.string.st_set_custom_lasts),
                maker = null,
                // while the days shown are the saved ones: what is typed here counts with *Save*
                due = set?.takeIf { it.days == days }?.let { dueWhileWorn(it, ui, zone) },
            ) { days = it }
        }
        SettingsGroup(title = stringResource(R.string.st_set_look)) { CardRow { Looks(look) { look = it } } }
        // a set nobody can name is nothing to pick from
        Greyable(
            greyedUnless(name.isNotBlank(), stringResource(R.string.st_needs_name)),
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) { usable ->
            Button(
                onClick = {
                    haptics.confirm()
                    actions.put(MySet(set?.id ?: newId(), days, name.trim(), look))
                    onBack()
                },
                enabled = usable,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("set-save"),
            ) { Text(stringResource(R.string.st_set_save)) }
        }
        if (set != null) {
            RemoveRow {
                actions.remove(set.id)
                onBack()
            }
        }
    }
}

/** Her own set's id (contracts/treatments SPEC `st`): it says nothing of the set, and no two are the same. */
private fun newId() = "${PumpSets.OWN}-${UUID.randomUUID().toString().take(ID_DIGITS)}"

private const val ID_DIGITS = 8

/** The drawings a custom set can have, the [chosen] one outlined. */
@Composable
private fun Looks(
    chosen: String,
    onChoose: (String) -> Unit,
) = Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    for (row in SetCatalog.CUSTOM_LOOKS.chunked(IN_A_ROW)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (l in row) {
                val on = l == chosen
                val says = stringResource(lookName(l))
                Surface(
                    selected = on,
                    onClick = {
                        if (!on) haptics.tick()
                        onChoose(l)
                    },
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("set-look-$l")
                            .semantics {
                                contentDescription = says
                                role = Role.RadioButton
                            },
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent,
                    border = BorderStroke(if (on) 2.5.dp else 1.dp, if (on) colors.primary else colors.outlineVariant),
                ) {
                    Box(Modifier.heightIn(min = 84.dp).padding(8.dp), contentAlignment = Alignment.Center) {
                        SetLook.drawable(l)?.let { Image(painterResource(it), contentDescription = null, Modifier.size(64.dp)) }
                    }
                }
            }
        }
    }
}

private const val IN_A_ROW = 4

/** What TalkBack calls a drawing. */
private fun lookName(look: String): Int =
    when (look) {
        "wings" -> R.string.st_set_look_wings
        "grip" -> R.string.st_set_look_grip
        "spin" -> R.string.st_set_look_spin
        "bell-clear" -> R.string.st_set_look_bell_clear
        "bell-blue" -> R.string.st_set_look_bell_blue
        "tower" -> R.string.st_set_look_tower
        "angled" -> R.string.st_set_look_angled
        "steel" -> R.string.st_set_look_steel
        "pod" -> R.string.st_set_look_pod
        "patch-small" -> R.string.st_set_look_patch_small
        "patch-tube" -> R.string.st_set_look_patch_tube
        else -> R.string.st_set_look_round
    }
