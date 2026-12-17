// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpCatalog
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpLink
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.pump.SetCatalog
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.WORN_STATE
import app.mauri.sukrara.designsystem.rows.WornCard
import app.mauri.sukrara.designsystem.rows.WornState
import app.mauri.sukrara.designsystem.source.nameRes
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.graph.PumpWords
import app.mauri.sukrara.feature.settings.graph.StatusIcon
import app.mauri.sukrara.feature.settings.source.PumpHeld
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.FloorKind
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.graph.drawable
import java.time.Instant
import java.time.format.DateTimeFormatter
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the top of Settings › Insulin pump says of the pump under its name: what it does now, else what keeps it from saying it. */
internal sealed interface PumpSays {
    /** No pump. */
    data object None : PumpSays

    /** Chosen and not on the card: it isn't known to be the person's whose glucose shows, or its own source isn't read. */
    data class Held(
        val why: PumpHeld,
    ) : PumpSays

    /** Chosen, one Sukrara can't read: its infusion set counts. */
    data object Unread : PumpSays

    /** Chosen, or its source is there, and it hasn't said anything yet. */
    data object Waiting : PumpSays

    /** Nothing new for [ageS]: what it does now isn't known. */
    data class Old(
        val ageS: Long,
    ) : PumpSays

    /** What isn't usual, most important first: stopped, suspended, limited, manual, a mode, with its end. */
    data class Doing(
        val state: PumpCard.State,
        val ageS: Long,
    ) : PumpSays

    /** Auto mode doses by itself. */
    data class Auto(
        val ageS: Long,
    ) : PumpSays

    /** Its data arrives and says no more. */
    data class Arrives(
        val ageS: Long,
    ) : PumpSays

    companion object {
        /** A bolus comes and goes in minutes and is on the card; the page says the states that last. */
        private val PASSING = setOf(OverrideKind.Bolus, OverrideKind.Extended, OverrideKind.Treatment)

        fun of(ui: InsulinPumpUi): PumpSays {
            val now = ui.now.epochSecond
            val status = ui.pump.status
            val age = maxOf(0L, now - (status?.t ?: now))
            return when {
                ui.pump.source == null -> {
                    val held = ui.held
                    when {
                        held != null -> Held(held)
                        ui.chosen?.unread == true -> Unread
                        ui.usesPump -> Waiting
                        else -> None
                    }
                }

                status == null -> {
                    Waiting
                }

                ui.pump.link(now) != PumpLink.Fresh -> {
                    Old(age)
                }

                else -> {
                    val state = ui.card?.states?.firstOrNull { it.kind !in PASSING }
                    when {
                        state != null -> Doing(state, age)
                        status.automation?.state == Automation.Automatic -> Auto(age)
                        else -> Arrives(age)
                    }
                }
            }
        }
    }
}

/** The model the answer itself names; null = it may be any (AAPS, Loop, *Pump not listed*). */
private val PumpSystem.model: String?
    get() =
        when (this) {
            PumpSystem.MiniMed -> "minimed_780g"
            PumpSystem.Omnipod5 -> "omnipod_5"
            PumpSystem.Medtrum -> "medtrum_nano"
            PumpSystem.Tandem -> "tandem_tslim_x2"
            PumpSystem.TandemMobi -> "tandem_mobi"
            PumpSystem.Nightscout, PumpSystem.Sukrara, PumpSystem.Aaps, PumpSystem.Other -> null
        }

/** Why the pump isn't on the card, under *Not on the card*. */
@StringRes
private fun heldWhy(held: PumpHeld): Int =
    when (held) {
        PumpHeld.NotSaid -> R.string.st_head_held_unknown
        PumpHeld.SomeoneElses -> R.string.st_head_held_theirs
        PumpHeld.GlucoseElse -> R.string.st_head_held_else
        PumpHeld.OwnGlucose -> R.string.st_head_held_own
    }

/** "SmartGuard on": the connected pump's word for its auto mode. */
@StringRes
private fun autoOn(words: PumpWords): Int =
    when (words) {
        PumpWords.MiniMed -> R.string.st_head_auto_minimed
        PumpWords.Omnipod -> R.string.st_head_auto_omnipod
        PumpWords.Tandem -> R.string.st_head_auto_tandem
        PumpWords.Plain -> R.string.st_head_auto
    }

/**
 * The pump's name, whose it is when it isn't this phone's person's ("Ana's MiniMed 780G"); not known: "Your pump". One that
 * isn't on the card is only the one chosen on this phone, by its name in *Choose pump*: never said to be another person's.
 */
@Composable
internal fun pumpName(ui: InsulinPumpUi): String {
    ui.chosen?.let { return stringResource(it.nameRes) }
    val name = SetCatalog.PUMPS[ui.model] ?: PumpCatalog.of(ui.model)?.name
    return when {
        ui.whose == null -> name ?: stringResource(R.string.st_head_yours)
        ui.whose.isBlank() -> name ?: stringResource(R.string.st_head_theirs)
        else -> stringResource(R.string.st_head_named, ui.whose, name ?: stringResource(R.string.st_head_pump))
    }
}

/** What the running [state] is called: its title, and for a mode her name, else the pump's, never another pump's. */
@Composable
private fun stateName(
    state: PumpCard.State,
    ui: InsulinPumpUi,
    words: CardWords,
): String {
    // the pump's own mode in full; the card shortens it ("Obj. temporal")
    val own =
        ui.pump.source
            ?.let { PumpModes.of(it, ui.model) }
            ?.singleOrNull { it.kind == state.kind }
    val mode = ui.look.modeNames[state.kind] ?: own?.let { stringResource(it.title) } ?: words.pumpMode(state.name, state.kind)
    return when (state.kind) {
        OverrideKind.Stopped -> stringResource(R.string.st_pstatus_stopped)
        OverrideKind.PauseOver -> stringResource(R.string.st_head_still_suspended)
        OverrideKind.Paused -> stringResource(R.string.st_pstatus_paused)
        OverrideKind.Limited -> stringResource(R.string.st_pstatus_limited)
        OverrideKind.Manual -> stringResource(R.string.st_pstatus_manual)
        else -> mode
    }
}

/**
 * The top of Settings › Insulin pump (#315), the same card as Sensor's: the pump first (its drawing and its name), then,
 * smaller, what it does now and how old its data is. What isn't usual has its icon, in the colour it has over the graph's
 * line ([StatusIcon]); auto mode is only said. The card opens Settings › Source; when its data doesn't come or there is no
 * pump, the reason and the one button that helps are on it. [rows]: what she looks after, in the same group, as Sensor's
 * facts are.
 */
@Composable
internal fun PumpHeader(
    ui: InsulinPumpUi,
    openSource: () -> Unit,
    choosePump: () -> Unit,
    modifier: Modifier = Modifier,
    rows: @Composable ColumnScope.() -> Unit = {},
) {
    val says = PumpSays.of(ui)
    val model = ui.chosen?.model ?: ui.model
    val check = stringResource(R.string.st_head_check) to openSource
    val choose = stringResource(DsR.string.ds_choose_pump) to choosePump

    @Composable
    fun ago(
        ageS: Long,
        @StringRes text: Int,
    ): String = if (ageS < 60) stringResource(R.string.st_head_updated_now) else stringResource(text, ageText(ageS))
    val none = says == PumpSays.None
    SettingsGroup(modifier) {
        WornCard(
            PumpCatalog.lookOf(model).drawable,
            if (none) stringResource(R.string.st_head_none) else pumpName(ui),
            Modifier.testTag("pump-header"),
            detail =
                when (says) {
                    PumpSays.None -> stringResource(R.string.st_pump_page_needs)
                    PumpSays.Waiting -> null
                    PumpSays.Unread -> stringResource(R.string.st_head_unread_set)
                    is PumpSays.Held -> stringResource(heldWhy(says.why))
                    is PumpSays.Old -> ago(says.ageS, R.string.st_head_last)
                    is PumpSays.Doing -> ago(says.ageS, R.string.st_head_updated)
                    is PumpSays.Auto -> ago(says.ageS, R.string.st_head_updated)
                    is PumpSays.Arrives -> ago(says.ageS, R.string.st_head_updated)
                },
            action =
                when (says) {
                    PumpSays.None -> choose
                    PumpSays.Waiting, is PumpSays.Held, is PumpSays.Old -> check
                    else -> null
                },
            open = (stringResource(R.string.st_source_title) to openSource).takeUnless { none },
            state = if (none || says is PumpSays.Arrives) null else pumpState(says, ui, model),
        )
        rows()
    }
}

/** What the pump does now: a state that isn't usual with its icon; auto mode, or why nothing is known, in words. */
@Composable
private fun pumpState(
    says: PumpSays,
    ui: InsulinPumpUi,
    model: String?,
): WornState {
    val words = CardWords.of(LocalResources.current)
    if (says is PumpSays.Doing) {
        val end =
            says.state.end
                ?.takeIf { it > ui.now.epochSecond }
                ?.let { words.until(ClockText.time(it, zone = ui.zone)) }
        return WornState(listOfNotNull(stateName(says.state, ui, words), end).joinToString(" ")) {
            StatusIcon(lineOf(says.state.kind), Modifier.size(WORN_STATE))
        }
    }
    val text =
        when (says) {
            is PumpSays.Auto -> autoOn(PumpWords.of(model))
            is PumpSays.Old -> R.string.st_head_old
            is PumpSays.Held -> R.string.st_head_held
            PumpSays.Unread -> R.string.st_head_unread
            else -> R.string.st_head_waiting
        }
    return WornState(stringResource(text), quiet = says is PumpSays.Auto)
}

/** The status line's kind of a state beside the glucose: the two have the same icon. */
internal fun lineOf(kind: OverrideKind): FloorKind =
    when (kind) {
        OverrideKind.Stopped, OverrideKind.PauseOver -> FloorKind.STOPPED
        OverrideKind.Paused -> FloorKind.PAUSED
        OverrideKind.Limited -> FloorKind.LIMITED
        OverrideKind.Manual -> FloorKind.MANUAL
        OverrideKind.More -> FloorKind.MORE
        OverrideKind.Sleep -> FloorKind.SLEEP
        else -> FloorKind.LESS
    }

private const val DAY_S = 86_400L

/** "2 min", "3 h 10 min", "3 days". */
@Composable
private fun ageText(ageS: Long): String {
    val days = (ageS / DAY_S).toInt()
    if (days >= 2) return pluralStringResource(DsR.plurals.ds_days, days, days)
    return Durations.text(ageS / 60, CardWords.of(LocalResources.current).durations)
}

/** The first page's row: "MiniMed 780G · 2 min ago", "Omnipod 5 · not on the card", "None chosen yet". */
@Composable
internal fun pumpRowSummary(ui: InsulinPumpUi?): String? {
    if (ui == null) return null
    val says = PumpSays.of(ui)
    val age =
        when (says) {
            PumpSays.None -> return stringResource(R.string.st_overview_pump_none)
            is PumpSays.Held -> return stringResource(R.string.st_overview_pump_held, pumpName(ui))
            PumpSays.Unread -> return stringResource(R.string.st_source_brings, pumpName(ui), stringResource(R.string.st_head_unread))
            PumpSays.Waiting -> return pumpName(ui)
            is PumpSays.Old -> says.ageS
            is PumpSays.Doing -> says.ageS
            is PumpSays.Auto -> says.ageS
            is PumpSays.Arrives -> says.ageS
        }
    if (age < 60) return stringResource(R.string.st_overview_pump_now, pumpName(ui))
    return stringResource(R.string.st_overview_pump_ago, pumpName(ui), ageText(age))
}

/** The first page's row of the infusion set: "5 days left · reminder Sun 20:00"; null = nothing known of it. */
@Composable
internal fun setRowSummary(ui: InsulinPumpUi): String? {
    val worn = ui.worn ?: return null
    val life = worn.lifeDays ?: return null
    val locale = LocalConfiguration.current.locales[0]
    val left = PumpDays.left(worn.start, life, ui.now.epochSecond, ui.params.dayStartMin, ui.zone)
    val days = SetText.left(LocalResources.current, left).replaceFirstChar { it.titlecase(locale) }
    val reminder = ui.nextReminder ?: return days
    val day = Instant.ofEpochSecond(reminder).atZone(ui.zone)
    val time = ClockText.time(reminder, zone = ui.zone)
    val at =
        if (day.toLocalDate() ==
            ui.now.atZone(ui.zone).toLocalDate()
        ) {
            time
        } else {
            DateTimeFormatter.ofPattern("EEE", locale).format(day) + " " + time
        }
    return stringResource(R.string.st_overview_set_reminder, days, at)
}
