// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.core.model.CatalogSensor
import app.mauri.sukrara.core.model.SensorCatalog
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SensorSale
import app.mauri.sukrara.designsystem.field.ListSearchBar
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.LookRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import java.text.Normalizer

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
 * sensor* leaves it unsaid. The app's list search on top ([ListSearchBar], as *Add infusion set*), which also finds the
 * ones no longer made (people still wear their last boxes); none where the source has only a few.
 */
@Composable
fun ChooseSensorContent(
    source: String,
    picked: String?,
    onChoose: (String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Already searching it (the gallery's pictures). */
    initialQuery: String? = null,
) {
    val all = SensorCatalog.choices(source)
    SettingsPage(stringResource(R.string.st_sensor_choose), onBack, modifier) {
        if (all.size > FEW || all.any { it.sale == SensorSale.Ended }) {
            ListSearchBar(
                stringResource(R.string.st_search_name_brand),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                initialQuery = initialQuery,
            ) { query, close ->
                Sensors(all, query, picked) {
                    close()
                    onChoose(it)
                }
            }
        }
        Sensors(all, "", picked, onChoose)
    }
}

/** What [query] finds in [all] ("" = what is sold), by brand, then *Another sensor*. */
@Composable
private fun Sensors(
    all: List<CatalogSensor>,
    query: String,
    picked: String?,
    onChoose: (String?) -> Unit,
) = Column {
    val shown = remember(all, query) { SensorSearch.find(all, query) }
    if (shown.isEmpty()) {
        FooterText(stringResource(R.string.st_sensor_choose_nothing), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    for ((brand, name) in SensorCatalog.BRANDS) {
        SettingsGroup(title = name) {
            for (s in shown.filter { it.brand == brand }) SensorOption(s, s.id == picked) { onChoose(s.id) }
        }
    }
    SettingsGroup {
        LookRow(
            SensorLook.Other.drawable,
            stringResource(R.string.st_sensor_choose_other),
            { onChoose(null) },
            summary = stringResource(R.string.st_sensor_choose_other_summary),
        )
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
