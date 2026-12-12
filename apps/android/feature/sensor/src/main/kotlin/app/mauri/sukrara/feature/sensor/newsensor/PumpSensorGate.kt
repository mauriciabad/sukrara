// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor.newsensor

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.feature.sensor.R

/**
 * *Is this sensor on your pump?* before any pairing while MiniMed is the source or MiniMed Mobile is on this phone
 * (docs/51 "Sensor"): an Instinct is a Libre 3 Plus inside, and pairing or taking it over here would cut the pump's
 * SmartGuard off its CGM (docs/49). *Yes · read it from MiniMed Mobile* goes to MiniMed (the source, or its setup);
 * *No, pair it here* goes on; Back closes the flow, nothing done.
 */
@Composable
fun PumpSensorGate(
    onPump: () -> Unit,
    onPairHere: () -> Unit,
    onBack: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text(stringResource(R.string.ns_pump_gate_title)) },
        text = { Text(stringResource(R.string.ns_pump_gate_text)) },
        confirmButton = { TextButton(onPump) { Text(stringResource(R.string.ns_pump_gate_yes)) } },
        dismissButton = { TextButton(onPairHere) { Text(stringResource(R.string.ns_pump_gate_no)) } },
    )
}
