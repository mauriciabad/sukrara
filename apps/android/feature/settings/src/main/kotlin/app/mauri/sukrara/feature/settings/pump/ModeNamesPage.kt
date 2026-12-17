// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.SetCatalog
import app.mauri.sukrara.designsystem.dialog.DialogButtons
import app.mauri.sukrara.designsystem.field.SukraraTextField
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.MetricPicture
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.graph.ChoosePumpRow
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.feature.settings.graph.pumpNeeds
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.PumpLook
import com.android.settingslib.spa.widget.dialog.SettingsDialog

/**
 * The modes of the pumps Sukrara reads, by the pump's own name (contracts/pump/words.json `modes`). A name the person
 * gives belongs to the [kind] (`pump.modeNames`), so it stays when another pump comes. [on]: the models (or their family's
 * start) and sources that have it; [where]: the same in words.
 */
internal enum class PumpModes(
    val id: String,
    val kind: OverrideKind,
    @param:StringRes val title: Int,
    val on: List<String>,
    @param:StringRes val where: Int,
) {
    TempTarget("temp_target", OverrideKind.Less, R.string.st_mode_temp_target, listOf("minimed_780g"), R.string.st_modes_on_minimed),
    Activity(
        "activity",
        OverrideKind.Less,
        R.string.st_mode_activity,
        listOf("omnipod_5", AapsSystem.ID),
        R.string.st_modes_on_omnipod_aaps,
    ),
    Exercise("exercise", OverrideKind.Less, R.string.st_mode_exercise, listOf("tandem"), R.string.st_modes_on_tandem),
    Hypo("hypo", OverrideKind.Less, R.string.st_mode_hypo, listOf(AapsSystem.ID), R.string.st_modes_on_aaps),
    EatingSoon("eating_soon", OverrideKind.More, R.string.st_mode_eating_soon, listOf(AapsSystem.ID), R.string.st_modes_on_aaps),
    Sleep("sleep", OverrideKind.Sleep, R.string.st_mode_sleep, listOf("tandem"), R.string.st_modes_on_tandem),
    ;

    companion object {
        /** The modes of the pump [source] reads, a [model] when it says it; empty = not known (its modes' names arrive). */
        fun of(
            source: PumpSourceInfo,
            model: String?,
        ): List<PumpModes> =
            // AAPS's modes are AAPS's, whatever pump it drives
            entries.filter { m -> if (source.id == AapsSystem.ID) source.id in m.on else m.on.any { model?.startsWith(it) == true } }

        /** What source [id] can say is left of; every part when its table doesn't say (`sources[].parts`). */
        fun parts(id: String): Set<PartKind> = PARTS[id] ?: PartKind.entries.toSet()

        val PARTS: Map<String, Set<PartKind>> = mapOf("omnipod5" to emptySet())

        /** The kinds a name can be given to, in the page's order. */
        val KINDS = listOf(OverrideKind.Less, OverrideKind.More, OverrideKind.Sleep)
    }
}

/** One row a person can name: the modes of one kind, as the pump calls them ("Activity, Hypo"); not known, the kind's title. */
@Composable
private fun kindTitle(
    kind: OverrideKind,
    modes: List<PumpModes>,
): String {
    val own = modes.filter { it.kind == kind }.map { stringResource(it.title) }
    if (own.isNotEmpty()) return own.joinToString(", ")
    return stringResource(
        when (kind) {
            OverrideKind.More -> R.string.st_pstatus_more
            OverrideKind.Sleep -> R.string.st_pstatus_sleep
            else -> R.string.st_pstatus_less
        },
    )
}

@Composable
private fun kindMeans(kind: OverrideKind): String =
    stringResource(
        when (kind) {
            OverrideKind.More -> R.string.st_modes_more
            OverrideKind.Sleep -> R.string.st_modes_sleep
            else -> R.string.st_pstatus_less_named
        },
    )

/** The row *Mode names* on Insulin pump: "Temp Target shows as Gym", else what can be named. */
@Composable
internal fun modesSummary(ui: InsulinPumpUi): String {
    val source = ui.pump.source ?: return stringResource(R.string.st_modes_summary)
    val modes = PumpModes.of(source, ui.model)
    val kinds = if (modes.isEmpty()) PumpModes.KINDS else modes.map { it.kind }.distinct()
    val named = kinds.firstOrNull { it in ui.look.modeNames }
    return when {
        named != null -> stringResource(R.string.st_modes_shows_as, kindTitle(named, modes), ui.look.modeNames.getValue(named))
        modes.isEmpty() -> stringResource(R.string.st_modes_summary)
        else -> stringResource(R.string.st_modes_yours, modes.map { stringResource(it.title) }.joinToString(", "))
    }
}

/**
 * Settings › Insulin pump › Mode names: what she calls the modes of her pump, one row per kind the pump has; below, greyed,
 * the modes of the other pumps Sukrara reads, each saying which pump has it. Without a pump, one list, all greyed.
 */
@Composable
fun ModeNamesContent(
    ui: InsulinPumpUi,
    actions: InsulinPumpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var naming by rememberSaveable { mutableStateOf<OverrideKind?>(null) }
    val here = ui.here
    val needs = pumpNeeds(here, actions.choosePump)
    val modes =
        ui.pump.source
            ?.let { PumpModes.of(it, ui.model) }
            .orEmpty()
    val kinds = if (modes.isEmpty()) PumpModes.KINDS else modes.map { it.kind }.distinct()
    val name = pumpName(ui)
    SettingsPage(stringResource(R.string.st_modes_title), onBack, modifier) {
        ChoosePumpRow(here, actions.choosePump, actions.openSource)
        if (needs == null) {
            SettingsGroup {
                for (kind in kinds) {
                    ValueRow(
                        kindTitle(kind, modes),
                        ui.look.modeNames[kind] ?: stringResource(R.string.st_modes_own),
                        { naming = kind },
                        readOnly = ui.readOnly,
                        description =
                            if (modes.size == 1 &&
                                ui.whose == null
                            ) {
                                stringResource(R.string.st_modes_only, name)
                            } else {
                                kindMeans(kind)
                            },
                        leading = { ModePicture(ui, kind, modes.firstOrNull { it.kind == kind }) },
                    )
                }
            }
        }
        val others = PumpModes.entries - modes.toSet()
        // a pump whose modes aren't known may have any of them: nothing is "another pump's"
        if (needs != null || modes.isNotEmpty()) {
            GreyedBelow(needs) {
                SettingsGroup(
                    title = if (needs == null) stringResource(R.string.st_pstatus_others) else null,
                    greyed = if (needs == null) Greyed(notHere(ui, name)) else null,
                ) {
                    for (m in others) {
                        ValueRow(
                            stringResource(m.title),
                            stringResource(m.where),
                            {},
                            leading = { ModePicture(ui, m.kind, m, own = false) },
                        )
                    }
                }
            }
        }
        val loop = stringResource(R.string.st_modes_footer_loop)
        FooterText(if (needs == null) stringResource(R.string.st_modes_footer) + " " + loop else loop)
    }
    naming?.let { kind ->
        ModeNameDialog(
            kindTitle(kind, modes),
            ui.look.modeNames[kind].orEmpty(),
            { actions.modeName(kind, it) },
            { naming = null },
        )
    }
}

/** "Your MiniMed 780G doesn't have these"; AAPS's modes are its own, whatever pump it drives. */
@Composable
private fun notHere(
    ui: InsulinPumpUi,
    name: String,
): String =
    if (ui.whose != null || ui.pump.source?.id == AapsSystem.ID || SetCatalog.PUMPS[ui.model] == null) {
        stringResource(R.string.st_modes_not_here_pump)
    } else {
        stringResource(R.string.st_modes_not_here, name)
    }

/** The mode beside the glucose as the card writes it: her name once she gave one ([own]), else the pump's. */
@Composable
private fun ModePicture(
    ui: InsulinPumpUi,
    kind: OverrideKind,
    mode: PumpModes?,
    own: Boolean = true,
) {
    val names = if (own) ui.look.modeNames else emptyMap()
    MetricPicture(ExampleCard.Status(kind, mode?.let { stringResource(it.title) }), ui.config.copy(pump = ui.look.copy(modeNames = names)))
}

/** Her name for a mode, typed; empty keeps the pump's, and one without a letter is refused ([PumpLook.isModeName]). */
@Composable
private fun ModeNameDialog(
    title: String,
    current: String,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(current) }
    val needs = stringResource(R.string.st_modes_letter)
    val refused = typed.isNotBlank() && !PumpLook.isModeName(typed)
    val save = {
        onSave(typed)
        onClose()
    }
    SettingsDialog(title = title, onDismissRequest = onClose) {
        Column {
            SukraraTextField(
                typed,
                { typed = it.take(MAX_NAME) },
                label = { Text(stringResource(R.string.st_modes_name)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("mode-name"),
                isError = refused,
                supportingText = { Text(if (refused) needs else stringResource(R.string.st_modes_empty)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (!refused) save() }),
            )
            DialogButtons(
                dismiss = stringResource(R.string.st_cancel),
                onDismiss = onClose,
                confirm = stringResource(R.string.st_modes_save),
                confirmGreyed = greyedUnless(!refused, needs),
                onConfirm = save,
            )
        }
    }
}

/** A slot is narrow: her names stay short (docs/50: "the system's word, short"). */
private const val MAX_NAME = 16
