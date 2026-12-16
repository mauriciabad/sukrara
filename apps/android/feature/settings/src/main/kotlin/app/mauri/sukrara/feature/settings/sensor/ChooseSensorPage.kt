// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.core.model.CatalogSensor
import app.mauri.sukrara.core.model.SensorCatalog
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SensorSale
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.LookRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import java.text.Normalizer
import app.mauri.sukrara.core.designsystem.R as DsR

/** Settings › Sensor › Choose sensor, with the Sensor page's ViewModel. A tap keeps the choice and goes back. */
@Composable
fun ChooseSensorScreen(
    viewModel: SensorSettingsViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ChooseSensorContent(
        source = state?.spec?.kind?.id ?: return,
        picked = state?.worn?.picked,
        onChoose = {
            viewModel.setSensor(it)
            onBack()
        },
        onBack = onBack,
    )
}

/**
 * The sensors a person reading through [source] can wear, by brand, each with its drawing and how long it lasts; *Another
 * sensor* leaves it unsaid. A search on top, which also finds the ones no longer made (people still wear their last
 * boxes); none where the source has only a few.
 */
@Composable
fun ChooseSensorContent(
    source: String,
    picked: String?,
    onChoose: (String?) -> Unit,
    onBack: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = SensorCatalog.choices(source)
    val shown = SensorSearch.find(all, query)
    SettingsPage(stringResource(R.string.st_sensor_choose), onBack) {
        if (all.size > FEW || all.any { it.sale == SensorSale.Ended }) SearchField(query) { query = it }
        for ((brand, name) in SensorCatalog.BRANDS) {
            SettingsGroup(title = name) {
                for (s in shown.filter { it.brand == brand }) SensorOption(s, s.id == picked) { onChoose(s.id) }
            }
        }
        if (shown.isEmpty()) FooterText(stringResource(R.string.st_sensor_choose_nothing))
        SettingsGroup {
            LookRow(
                SensorLook.Other.drawable,
                stringResource(R.string.st_sensor_choose_other),
                { onChoose(null) },
                summary = stringResource(R.string.st_sensor_choose_other_summary),
            )
        }
    }
}

@Composable
private fun SensorOption(
    sensor: CatalogSensor,
    inUse: Boolean,
    onClick: () -> Unit,
) {
    val res = LocalContext.current.resources
    LookRow(
        sensor.look.drawable,
        sensor.name,
        onClick,
        summary = sensor.days?.let { res.getQuantityString(R.plurals.st_sensor_days, it, it) },
        tag = stringResource(R.string.st_sensor_choose_ended).takeIf { sensor.sale == SensorSale.Ended },
        inUse = inUse,
    )
}

@Composable
private fun SearchField(
    query: String,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    query,
    onChange,
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    label = { Text(stringResource(R.string.st_sensor_choose_search)) },
    leadingIcon = { Icon(painterResource(DsR.drawable.ds_ic_search), contentDescription = null) },
    trailingIcon =
        if (query.isEmpty()) {
            null
        } else {
            {
                IconButton({ onChange("") }) {
                    Icon(painterResource(DsR.drawable.ds_ic_close), stringResource(R.string.st_search_clear))
                }
            }
        },
    singleLine = true,
)

/** The list without a search holds what is sold; every word typed must be in the name or the brand, accents aside. */
internal object SensorSearch {
    fun find(
        sensors: List<CatalogSensor>,
        query: String,
    ): List<CatalogSensor> {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return sensors.filter { it.sale == SensorSale.Current }
        val brands = SensorCatalog.BRANDS.toMap()
        return sensors.filter { s -> plain("${s.name} ${brands[s.brand]}").let { text -> words.all { it in text } } }
    }

    private fun plain(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "")
}

/** Up to here a list needs no search. */
private const val FEW = 8
