// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.flow.FlowList
import app.mauri.sukrara.core.model.flow.FlowMap
import app.mauri.sukrara.core.model.flow.FlowSource
import app.mauri.sukrara.core.model.flow.FlowState
import app.mauri.sukrara.core.model.pump.PumpPicture
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.LookImage
import app.mauri.sukrara.designsystem.rows.PickRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.source.flow.FlowRow
import app.mauri.sukrara.designsystem.source.nameRes
import app.mauri.sukrara.designsystem.source.service
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.graph.drawable
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *Do you use an insulin pump?* (your own glucose, before the source: the pump decides how the glucose can arrive): the same
 * list as Settings › Source › *Choose pump*, *No* first. Nothing is taken back later: that page changes it any time.
 */
@Composable
internal fun ColumnScope.PumpStep(
    u: SetupUi,
    actions: SetupActions,
) {
    StepCircle(DsR.drawable.ds_ic_dia_pump)
    StepHeader(stringResource(R.string.sh_setup_pump_title), stringResource(R.string.sh_pump_intro))
    WideList { PumpList(u, actions) }
}

/** Settings › Source › *Choose pump*: the list as a settings page. */
@Composable
internal fun ChoosePumpPage(
    u: SetupUi,
    actions: SetupActions,
) = SettingsScaffoldPage(stringResource(DsR.string.ds_choose_pump), actions.back) {
    SettingsIntro(stringResource(R.string.sh_pump_intro))
    PumpList(u, actions)
}

/** The drawing of the pump a row is about; null = an app or a site for many pumps, which keeps its own icon. */
internal val PumpSystem.picture: PumpPicture?
    get() =
        when (this) {
            PumpSystem.MiniMed -> PumpPicture.Minimed
            PumpSystem.Omnipod5 -> PumpPicture.Pod
            PumpSystem.Medtrum -> PumpPicture.PatchSmall
            PumpSystem.Tandem -> PumpPicture.Tslim
            PumpSystem.TandemMobi -> PumpPicture.Mobi
            PumpSystem.Other -> PumpPicture.Other
            PumpSystem.Nightscout, PumpSystem.Aaps, PumpSystem.Sukrara -> null
        }

/**
 * The pumps, by what each does to the glucose (contracts/sources/sources.json `pumpSystems`), each group with its map; *No
 * pump* first. A tap goes on at once. Beside someone else's glucose only a pump of this phone or an account can be theirs
 * (Sukrara asks whose it is); the rest comes with their glucose or not at all, and says so.
 */
@Composable
internal fun PumpList(
    u: SetupUi,
    actions: SetupActions,
) {
    val theirs = (u.facts.spec ?: u.facts.running)?.person == Person.Theirs && u.visit
    val used = u.facts.pumpSystem
    val greyed = if (theirs) Greyed(stringResource(DsR.string.ds_only_your_glucose)) else null
    val untested = stringResource(DsR.string.ds_tag_untested)
    // the glucose's own way is today's source's
    val state =
        FlowState(
            source =
                u.facts.spec
                    ?.kind
                    ?.let(FlowSource::of),
        )

    @Composable
    fun row(
        system: PumpSystem,
        summary: Int,
        tag: String? = null,
        title: Int = system.nameRes,
        ticked: Boolean? = null,
    ) = PickRow(
        stringResource(title),
        { if (!u.busy) actions.pickPump(system) },
        summary = stringResource(summary),
        tag = tag,
        // one that isn't on the card never looks in use
        inUse = used == system && !u.facts.pumpHeld && u.visit && ticked == null,
        selected = ticked,
    ) { system.picture?.let { LookImage(it.drawable, 40.dp) } ?: system.service?.let { ServiceIcon(it) } }

    // the one an earlier version read here: ticked, and taken only by the button
    val suggested = u.facts.pumpSuggested?.takeIf { u.visit && !u.facts.pumpAnswered && !theirs }
    if (suggested != null) {
        SettingsGroup {
            when (suggested) {
                PumpSystem.MiniMed -> row(suggested, R.string.sh_pump_minimed, ticked = true)
                PumpSystem.Medtrum -> row(suggested, R.string.sh_pump_medtrum, ticked = true)
                else -> row(suggested, R.string.sh_pump_omnipod5, untested, ticked = true)
            }
        }
        Button(
            { if (!u.busy) actions.pickPump(suggested) },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.sh_pump_use, stringResource(suggested.nameRes))) }
    }
    SettingsGroup {
        PickRow(
            stringResource(if (u.visit) R.string.sh_pump_none else R.string.sh_setup_pump_no),
            { if (!u.busy) actions.pickPump(null) },
            summary = stringResource(R.string.sh_pump_none_means),
            inUse = used == null && u.visit && u.facts.pumpAnswered && !theirs,
        ) { RowGlyph(DsR.drawable.ds_ic_dia_pen) }
    }
    SettingsGroup(title = stringResource(R.string.sh_pump_group_together), greyed = greyed) {
        FlowRow(FlowMap.list(FlowList.PumpTogether, state))
        row(PumpSystem.MiniMed, R.string.sh_pump_minimed)
        row(PumpSystem.Nightscout, R.string.sh_pump_loop)
    }
    SettingsGroup(title = stringResource(R.string.sh_pump_group_apart)) {
        FlowRow(FlowMap.list(FlowList.PumpApart, state))
        row(PumpSystem.Omnipod5, R.string.sh_pump_omnipod5, untested)
        row(PumpSystem.Aaps, R.string.sh_pump_aaps)
        row(PumpSystem.Medtrum, R.string.sh_pump_medtrum)
    }
    SettingsGroup(title = stringResource(R.string.sh_pump_group_nothing), greyed = greyed) {
        FlowRow(FlowMap.list(FlowList.PumpNothing, state))
        row(PumpSystem.Tandem, R.string.sh_pump_tandem)
        row(PumpSystem.TandemMobi, R.string.sh_pump_tandem)
        row(PumpSystem.Other, R.string.sh_pump_other, title = R.string.sh_pump_not_listed)
    }
}
