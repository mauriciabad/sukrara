// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.AmountText
import app.mauri.sukrara.core.model.pump.BolusLook
import app.mauri.sukrara.core.model.pump.BolusText
import app.mauri.sukrara.designsystem.sheet.SheetActions
import app.mauri.sukrara.designsystem.sheet.SheetButton
import app.mauri.sukrara.designsystem.sheet.SukraraSheet
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.TreatmentMarks
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * A pump row's sheet (docs/50 "Treatments"; a tap on any row the pump gave, the way a pen row opens its doses): what
 * the pump says of it, read-only. A bolus: delivered, programmed when it stopped short, an extended bolus's two parts;
 * an unconfirmed bolus: that the pump didn't confirm it; an automatic run: each dose. Every one ends with the lock and
 * *From your pump: Sukrara can't change or delete it*, and *Done*: never an edit, never a delete (they are the pump's
 * records; she changes nothing of them here).
 */
@Composable
internal fun PumpEntrySheet(
    row: ListRow,
    onDismiss: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    SukraraSheet(onDismiss, Modifier.testTag("pump-entry-sheet")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (row) {
                is ListRow.Entry -> {
                    val r = row.row
                    Title(treatmentLabel(r.treatment, r.pump, r.meal), ClockText.time(r.treatment.at.epochSecond))
                    r.pump?.let { b -> BolusFacts(b) }
                }

                is ListRow.Pile -> {
                    Title(bolusText(BolusText(BolusLook.Unconfirmed, row.pile.units)), ClockText.time(row.pile.t))
                    Text(stringResource(R.string.pump_sheet_unconfirmed), style = MaterialTheme.typography.bodyMedium)
                }

                is ListRow.Run -> {
                    val run = row.run
                    Title(
                        pluralStringResource(
                            R.plurals.home_automatic,
                            run.count,
                            run.count,
                            AmountText.units(run.units, locale),
                        ),
                        runTime(run),
                    )
                    Text(stringResource(R.string.pump_sheet_automatic), style = MaterialTheme.typography.bodyMedium)
                    Column(Modifier.testTag("pump-run-doses")) {
                        // newest first, as the list
                        for (d in run.doses.asReversed()) Fact(ClockText.time(d.t), AmountText.units(d.units, locale))
                    }
                }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(DsR.drawable.ds_ic_lock),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    stringResource(R.string.pump_sheet_read_only),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            SheetActions(
                end = {
                    SheetButton(stringResource(R.string.pump_sheet_done), DsR.drawable.ds_ic_check, onDismiss, primary = true)
                },
            )
        }
    }
}

@Composable
private fun Title(
    title: String,
    time: String,
) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(
            stringResource(R.string.pump_sheet_time, time),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Delivered, programmed when it stopped short or is still going in, and an extended bolus's two parts. */
@Composable
private fun BolusFacts(b: BolusText) {
    val locale = LocalConfiguration.current.locales[0]
    val words = CardWords.of(LocalContext.current.resources)
    Column {
        if (b.look == BolusLook.Extended) {
            Fact(stringResource(R.string.pump_sheet_now), AmountText.units(b.now ?: 0.0, locale))
            Fact(
                stringResource(R.string.pump_sheet_over, TreatmentMarks.duration((b.minutes ?: 0) * 60L, words)),
                AmountText.units(b.ext ?: 0.0, locale),
            )
        }
        Fact(stringResource(R.string.pump_sheet_delivered), AmountText.units(b.units, locale))
        b.of?.let { Fact(stringResource(R.string.pump_sheet_programmed), AmountText.units(it, locale)) }
    }
}

/** One line of facts: the name at the start, the value at the end; TalkBack reads it as one. */
@Composable
private fun Fact(
    name: String,
    value: String,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clearAndSetSemantics { contentDescription = "$name, $value" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}
