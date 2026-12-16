// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.feature.settings.graph.pumpNeeds
import app.mauri.sukrara.feature.settings.numberLabeler
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.search.SectionIcon
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the Insulin pump page changes and opens. */
class InsulinPumpActions(
    val clockPrompt: (Boolean) -> Unit = {},
    val clockApart: (Double) -> Unit = {},
    /** Her name for the modes of a kind, "" = the pump's own. */
    val modeName: (OverrideKind, String) -> Unit = { _, _ -> },
    /** Settings › Source: where the pump's data comes from. */
    val openSource: () -> Unit = {},
    /** Settings › Source's *Choose pump*. */
    val choosePump: () -> Unit = {},
    val openSet: () -> Unit = {},
    /** The same pages as Graph › Time left has. */
    val openReservoir: () -> Unit = {},
    val openBattery: () -> Unit = {},
    val openModes: () -> Unit = {},
    val openMetrics: () -> Unit = {},
    val openGraph: () -> Unit = {},
    val openStatusBar: () -> Unit = {},
    val openAlerts: () -> Unit = {},
)

/**
 * Settings › Insulin pump (#315): the pump she wears on top ([PumpHeader]: its drawing, what it does now, its data's age),
 * what she looks after (infusion set, reservoir, battery), the pump's clock, her names for its modes, and where else Sukrara
 * shows the pump. Without a pump, or while its data doesn't come, the header says so with
 * the way on, and the rest is greyed below it. [note]: a follower's *Settings from*.
 */
@Composable
fun InsulinPumpContent(
    ui: InsulinPumpUi,
    actions: InsulinPumpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    note: @Composable () -> Unit = {},
) {
    val here = ui.here
    val needs = pumpNeeds(here, actions.choosePump)
    SettingsPage(stringResource(R.string.st_pump_title), onBack, modifier) {
        note()
        // the parts under the pump, in its group; greyed, in one of their own
        val parts: @Composable () -> Unit = { PartRows(ui, actions, here, needs) }
        PumpHeader(ui, actions.openSource, actions.choosePump) { if (needs == null) parts() }
        if (needs != null) SettingsGroup { parts() }
        GreyedBelow(needs) {
            ClockRows(ui, actions)
            SettingsGroup {
                NavigationRow(
                    stringResource(R.string.st_modes_title),
                    actions.openModes,
                    summary = modesSummary(ui),
                    icon = DsR.drawable.ds_ic_label,
                )
            }
        }
        ShownOn(actions)
    }
}

/**
 * The set, the reservoir and the battery, each with what is left. The set also works while the pump's data doesn't come;
 * without a pump its row is the one that doesn't open (the owner, #315).
 */
@Composable
private fun PartRows(
    ui: InsulinPumpUi,
    actions: InsulinPumpActions,
    here: PumpHere,
    needs: Greyed?,
) {
    val none = needs.takeIf { !here.any }
    GreyedBelow(none) {
        NavigationRow(
            stringResource(R.string.st_set_title),
            actions.openSet,
            summary = setSummary(ui).takeIf { none == null } ?: stringResource(R.string.st_ipump_set),
            opensGreyed = false,
            icon = DsR.drawable.ds_ic_dia_set,
        )
    }
    GreyedBelow(needs) {
        PartRow(
            ui,
            PartKind.Insulin,
            R.string.st_left_reservoir,
            R.string.st_ipump_reservoir,
            DsR.drawable.ds_ic_dia_reservoir,
            actions.openReservoir,
        )
        PartRow(
            ui,
            PartKind.Battery,
            R.string.st_left_battery,
            R.string.st_ipump_battery,
            DsR.drawable.ds_ic_dia_battery,
            actions.openBattery,
        )
    }
}

@Composable
private fun PartRow(
    ui: InsulinPumpUi,
    kind: PartKind,
    title: Int,
    what: Int,
    icon: Int,
    open: () -> Unit,
) = NavigationRow(
    stringResource(title),
    open,
    summary = leftText(ui, kind) ?: stringResource(what),
    icon = icon,
    // a pump that never sends it; one that does and didn't now keeps what the row is
    greyed =
        greyedUnless(
            ui.pump.source?.let { kind in PumpModes.parts(it.id) } ?: true,
            stringResource(R.string.st_pump_not_sent),
        ),
)

/** "Extended · 5 days left", or only its name; null = no set known. */
@Composable
private fun setSummary(ui: InsulinPumpUi): String? {
    val worn = ui.worn ?: return null
    val res = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val left = worn.lifeDays?.let { PumpDays.left(worn.start, it, ui.now.epochSecond, ui.params.dayStartMin, ui.zone) }
    // a set nobody can name is "Infusion set", which the row says already
    val name = SetText.name(res, worn.type, ui.params.sets.sets).takeIf { it != stringResource(R.string.st_set_title) }
    return listOfNotNull(
        name,
        left?.let {
            SetText.left(res, it)
        },
    ).joinToString(" · ").ifEmpty { null }?.replaceFirstChar { it.titlecase(locale) }
}

/** "112u · about 2 days left", "80 % · about 4 days left"; null = not known now. */
@Composable
private fun leftText(
    ui: InsulinPumpUi,
    kind: PartKind,
): String? {
    val res = LocalResources.current
    val part =
        ui.card
            ?.takeIf { PumpSays.of(ui) !is PumpSays.Old }
            ?.parts
            ?.firstOrNull { it.kind == kind } ?: return null
    val amount =
        if (kind == PartKind.Insulin) {
            part.units?.let { "${floor(maxOf(0.0, it)).toInt()}u" } ?: part.atLeast?.let { ">${it.toInt()}u" }
        } else {
            part.pct?.let { stringResource(R.string.st_ipump_percent, floor(maxOf(0.0, it)).toInt()) }
        } ?: return null
    if (part.charging) return stringResource(R.string.st_ipump_charging, amount)
    val hours = (part.leftS ?: return amount).div(3_600).toInt()
    return when {
        // ">50u" alone: no time is known beside it
        hours < 1 || (kind == PartKind.Insulin && part.units == null) -> amount

        hours < 24 -> res.getQuantityString(R.plurals.st_ipump_hours_left, hours, amount, hours)

        else -> res.getQuantityString(R.plurals.st_ipump_days_left, hours / 24, amount, hours / 24)
    }
}

/** *Pump's clock* and from how far apart it reminds her: only CareLink tells a pump's clock. */
@Composable
private fun ClockRows(
    ui: InsulinPumpUi,
    actions: InsulinPumpActions,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val label = numberLabeler()
    val source = ui.pump.source
    val grey =
        greyedReadOnly(ui.whose != null || source?.rank == PumpRank.Sukrara)
            ?: greyedUnless(source == null || source.id == CARELINK, stringResource(R.string.st_pump_not_sent))
    SettingsGroup {
        SwitchRow(
            stringResource(R.string.st_pump_clock),
            ui.clockPrompt,
            actions.clockPrompt,
            summary = stringResource(R.string.st_pump_clock_summary),
            icon = DsR.drawable.ds_ic_schedule,
            greyed = grey,
            modifier = Modifier.testTag("pump-clock-prompt"),
        )
        ValueRow(
            stringResource(R.string.st_pump_apart),
            label(SettingsSpec.CLOCK_APART, ui.clockApartMin),
            { asking = true },
            icon = DsR.drawable.ds_ic_timer,
            // the switch above is its reason, or the same one that greys the switch (written there)
            greyed = grey?.copy(written = false) ?: greyedUnless(ui.clockPrompt, stringResource(R.string.st_pump_apart_needs)),
            description = stringResource(R.string.st_pump_apart_summary),
        )
    }
    if (asking) {
        NumberDialog(
            stringResource(R.string.st_pump_apart),
            NumberInput(SettingsSpec.CLOCK_APART),
            ui.clockApartMin,
            { label(SettingsSpec.CLOCK_APART, it) },
            { asking = false },
        ) { actions.clockApart(it) }
    }
}

private const val CARELINK = "minimed"

/** *Where Sukrara shows it*: every place that shows something of the pump, by its page's own name and icon. */
@Composable
private fun ShownOn(actions: InsulinPumpActions) =
    SettingsGroup(title = stringResource(R.string.st_ipump_shown)) {
        for ((section, words, open) in listOf(
            Triple(Section.Metrics, R.string.st_metrics_title to R.string.st_ipump_metrics, actions.openMetrics),
            Triple(Section.Graph, R.string.st_graph_title to R.string.st_ipump_graph, actions.openGraph),
            Triple(Section.StatusBar, R.string.st_statusbar_title to R.string.st_ipump_statusbar, actions.openStatusBar),
            Triple(Section.Alerts, R.string.st_alerts_title to R.string.st_ipump_alerts, actions.openAlerts),
        )) {
            NavigationRow(
                stringResource(words.first),
                open,
                summary = stringResource(words.second),
                leading = { SectionIcon(section) },
            )
        }
    }
