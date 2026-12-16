// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup

/**
 * The pump in use that can't say whose it is (`PumpPerson`): source [id] of [system], which follows [follows] (an account's
 * name for them; null = it gives none, or it is this phone's own app), beside the glucose of [shown] ([shownName], null =
 * not known). [said]: theirs (true), someone else's (false), null = nothing for the person shown; [asks]: Sukrara asks now.
 */
data class WhosePumpState(
    val id: String,
    val system: PumpSystem,
    val shown: Person,
    val shownName: String? = null,
    val follows: String? = null,
    val said: Boolean? = null,
    val asks: Boolean = false,
) {
    /** An app on this phone: its person's until somebody says otherwise. */
    val device: Boolean get() = system != PumpSystem.Medtrum

    /** On the card: said to be theirs, or this phone's own beside your own glucose with nothing said. */
    val shows: Boolean get() = said ?: (device && shown == Person.Yours && !asks)
}

/** *Is this Lucía's pump?*: the one question about a pump (docs/44 "Whose pump"), by the name of the person shown. */
@Composable
fun WhosePumpDialog(
    pump: WhosePumpState,
    onAnswer: (same: Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val yours = pump.shown == Person.Yours
    val name = pump.shownName?.takeIf { it.isNotBlank() }
    val title =
        when {
            yours -> stringResource(R.string.ds_whose_pump_title_yours)
            name != null -> stringResource(R.string.ds_whose_pump_title, name)
            else -> stringResource(R.string.ds_whose_pump_title_theirs)
        }
    val what =
        when {
            pump.device -> stringResource(R.string.ds_whose_pump_device, stringResource(pump.system.nameRes))
            pump.follows.isNullOrBlank() -> stringResource(R.string.ds_whose_pump_account_unnamed)
            else -> stringResource(R.string.ds_whose_pump_account, pump.follows)
        }
    val rule =
        when {
            yours -> stringResource(R.string.ds_whose_pump_rule_yours)
            name != null -> stringResource(R.string.ds_whose_pump_rule, name)
            else -> stringResource(R.string.ds_whose_pump_rule_theirs)
        }
    val same =
        when {
            yours -> stringResource(R.string.ds_whose_pump_mine)
            name != null -> stringResource(R.string.ds_whose_pump_named, name)
            else -> stringResource(R.string.ds_whose_pump_same)
        }
    // this phone's own pump app beside someone else's glucose: yours is what it is until somebody says otherwise
    val another = stringResource(if (pump.device && !yours) R.string.ds_whose_pump_mine else R.string.ds_whose_pump_else)
    SamePersonDialog(title, "$what $rule", same, another, { onAnswer(true) }, { onAnswer(false) }, onCancel)
}

/** The *Whose pump* row's summary: *Yours*, *Ana's*, or someone else's and so not on the card; not said yet. */
@Composable
fun whosePumpText(pump: WhosePumpState): String {
    val name = pump.shownName?.takeIf { it.isNotBlank() }
    return when {
        pump.asks || (pump.said == null && !pump.device) -> stringResource(R.string.ds_whose_pump_not_said)
        pump.shows && pump.shown == Person.Yours -> stringResource(R.string.ds_person_yours)
        pump.shows -> name?.let { stringResource(R.string.ds_whose_pump_of, it) } ?: stringResource(R.string.ds_whose_pump_same)
        pump.device && pump.shown == Person.Theirs -> stringResource(R.string.ds_whose_pump_yours_off)
        else -> stringResource(R.string.ds_whose_pump_else_off)
    }
}

/**
 * Asks by itself once while the pump's page or Settings › Source is open ([WhosePumpState.asks]): again for another person or
 * account, not after *Cancel* (the row *Whose pump* keeps the way back; the pump stays hidden).
 */
@Composable
fun WhosePumpAsk(
    pump: WhosePumpState,
    onAnswer: (pump: String, same: Boolean) -> Unit,
) {
    // the person shown has no name everywhere: whose glucose and the pump's id say it is another question
    var closed by rememberSaveable(pump.id, pump.shown, pump.shownName) { mutableStateOf(false) }
    if (!pump.asks || closed) return
    WhosePumpDialog(pump, { onAnswer(pump.id, it) }) { closed = true }
}

/**
 * On the pump's own page: *Not on the card* with the whole reason while it isn't, then *Whose pump*, which opens the question
 * any time, and the question by itself while nobody has said it.
 */
@Composable
fun WhosePumpGroup(
    pump: WhosePumpState,
    onAnswer: (pump: String, same: Boolean) -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    SettingsGroup {
        if (!pump.shows) {
            InfoRow(
                stringResource(R.string.ds_not_on_card),
                summary =
                    stringResource(
                        when {
                            pump.said == false -> R.string.ds_not_on_card_else
                            pump.device && !pump.asks -> R.string.ds_not_on_card_glucose
                            pump.device -> R.string.ds_not_on_card_person
                            else -> R.string.ds_not_on_card_account
                        },
                    ),
                icon = R.drawable.ds_ic_visibility_off,
            )
        }
        NavigationRow(
            stringResource(R.string.ds_whose_pump),
            { asking = true },
            summary = whosePumpText(pump),
            icon = R.drawable.ds_ic_person,
        )
    }
    if (asking) {
        WhosePumpDialog(pump, {
            asking = false
            onAnswer(pump.id, it)
        }) { asking = false }
    } else {
        WhosePumpAsk(pump, onAnswer)
    }
}
