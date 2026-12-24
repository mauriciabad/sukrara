// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import app.mauri.sukrara.core.model.support.ReportPlace
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.rows.OnOffPlaceDialog
import app.mauri.sukrara.designsystem.rows.PlaceDialog
import app.mauri.sukrara.designsystem.rows.SettingsChrome
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.onOffText
import app.mauri.sukrara.designsystem.support.ReportProblemGroup
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPlace
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * One placed widget's own settings: shown when it's placed (optional: back keeps the Widgets place's settings) and
 * from the launcher's Reconfigure. Every row is this widget's own value or *Same as in Settings* (the Widgets place's
 * value; each dialog's first choice says it in brackets): THE place pattern (docs/38). Save stores and redraws, Cancel
 * (or back) leaves the widget as it was.
 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId =
            intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // OK from the start: the app's settings are valid, so leaving without saving keeps a just-placed widget (a
        // launcher that ignores configuration_optional would remove it on CANCELED)
        setResult(RESULT_OK, result(appWidgetId))
        val kind = kindOf(appWidgetId)
        if (kind == null) {
            finish()
            return
        }
        val host = widgetsHost
        setContent {
            // a settings page and its dialogs: SPA's SettingsTheme, inside the app's (reduced motion, haptics)
            SukraraTheme {
                SettingsChrome {
                    val initial by produceState<Pair<WidgetOverrides, GraphConfig>?>(null) {
                        host.awaitReady()
                        value = host.widgets.settings.get(appWidgetId) to
                            host.widgets.updater
                                .current()
                                .config
                    }
                    initial?.let { (start, config) ->
                        WidgetSettingsScreen(
                            kind = kind,
                            initial = start,
                            inherited = config,
                            preview = { o -> previewOf(kind, o) },
                            describe = { o -> describeCard(this, kind, host.widgets.updater.current(), o) },
                            onCancel = { finish() },
                            onSave = { o -> save(appWidgetId, kind, o) },
                        )
                    }
                }
            }
        }
    }

    private fun result(appWidgetId: Int) = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)

    private fun kindOf(appWidgetId: Int): WidgetKind? {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val provider =
            AppWidgetManager
                .getInstance(this)
                .getAppWidgetInfo(appWidgetId)
                ?.provider
                ?.className ?: return null
        return when (provider) {
            ValueWidgetReceiver::class.java.name -> WidgetKind.VALUE
            GraphWidgetReceiver::class.java.name -> WidgetKind.GRAPH
            CombinedWidgetReceiver::class.java.name -> WidgetKind.COMBINED
            else -> null
        }
    }

    private suspend fun previewOf(
        kind: WidgetKind,
        overrides: WidgetOverrides,
    ) = widgetsHost.widgets.updater
        .current()
        .let { frame -> renderWidget(this, kind, PREVIEW_W_DP, PREVIEW_H_DP, frame, overrides) }

    private fun save(
        appWidgetId: Int,
        kind: WidgetKind,
        overrides: WidgetOverrides,
    ) {
        lifecycleScope.launch {
            val widgets = widgetsHost.widgets
            widgets.saveOverrides(appWidgetId, overrides)
            // the updater redraws on the settings change; this placement now, in case the screen is off
            kind.widget().update(this@WidgetConfigActivity, GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(appWidgetId))
            setResult(RESULT_OK, result(appWidgetId))
            finish()
        }
    }

    companion object {
        const val PREVIEW_W_DP = 320f
        const val PREVIEW_H_DP = 170f
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WidgetSettingsScreen(
    kind: WidgetKind,
    initial: WidgetOverrides,
    inherited: GraphConfig,
    preview: suspend (WidgetOverrides) -> android.graphics.Bitmap,
    describe: suspend (WidgetOverrides) -> String,
    onCancel: () -> Unit,
    onSave: (WidgetOverrides) -> Unit,
) {
    var o by rememberSaveable(stateSaver = OverridesSaver) { mutableStateOf(initial) }
    val render by rememberUpdatedState(preview)
    val words by rememberUpdatedState(describe)
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // what this widget follows: the Widgets place's values in Settings
    val hoursSettings = hoursLabel(inherited.hours(GraphPlace.WIDGETS))
    val sideSettings = inherited.side
    val metricsSettings = metricsLabel(inherited.metricsShown(GraphPlace.WIDGETS))
    val rangeSettings = rangeLabel(inherited.ringRange)
    val sensorSettings = inherited.sensorTime(GraphPlace.WIDGETS)
    val same = stringResource(R.string.widget_config_same)

    @Composable
    fun follow(value: String) = stringResource(R.string.widget_config_same_value, value)
    val hasGraph = kind != WidgetKind.VALUE
    val hasSlots = kind != WidgetKind.GRAPH
    // a settings page like the app's (SPA's SettingsScaffold): back = Cancel
    SettingsScaffoldPage(stringResource(R.string.widget_config_title), onCancel) {
        val bitmap by produceState<android.graphics.Bitmap?>(null, o) { value = render(o) }
        val spoken by produceState("", o) { value = words(o) }
        bitmap?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = stringResource(R.string.widget_config_preview, spoken),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            16.dp,
                        ).aspectRatio(WidgetConfigActivity.PREVIEW_W_DP / WidgetConfigActivity.PREVIEW_H_DP),
            )
        }
        // each row: this widget's own value, or Same as in Settings (the preview above shows what that means)
        SettingsGroup {
            val noGraph = greyedUnless(hasGraph, stringResource(R.string.widget_config_no_graph))
            val noMetrics = greyedUnless(hasSlots, stringResource(R.string.widget_config_no_metrics))
            ValueRow(
                stringResource(R.string.widget_config_hours),
                o.hours?.let { hoursLabel(it) } ?: same,
                { open = "hours" },
                description = stringResource(R.string.widget_config_hours_what),
                greyed = noGraph,
            )
            ValueRow(
                stringResource(R.string.widget_config_side),
                o.side?.let { onOffText(it) } ?: same,
                { open = "side" },
                description = stringResource(R.string.widget_config_side_what),
                greyed = noGraph,
            )
            ValueRow(
                stringResource(R.string.widget_config_metrics),
                o.slots?.let { metricsLabel(it) } ?: same,
                { open = "slots" },
                description = stringResource(R.string.widget_config_metrics_what),
                greyed = noMetrics,
            )
            ValueRow(
                stringResource(R.string.widget_config_ring_number),
                o.ringRange?.let { rangeLabel(it) } ?: same,
                { open = "range" },
                description = stringResource(R.string.widget_config_ring_what),
                greyed = noMetrics,
            )
            ValueRow(
                stringResource(R.string.widget_config_sensor),
                o.sensorTime?.let { onOffText(it) } ?: same,
                { open = "sensor" },
                description = stringResource(R.string.widget_config_sensor_what),
            )
        }
        ReportProblemGroup(ReportPlace.Widget)
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
        ) {
            TextButton(onClick = { o = WidgetOverrides() }) { Text(stringResource(R.string.widget_config_reset)) }
            TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
            Button(onClick = { onSave(o) }) { Text(stringResource(R.string.widget_config_save)) }
        }
    }
    when (open) {
        // the one number input (schema placeHours: what it follows first, 3 / 6 / 12 / 24 h or Custom… 1–48 h; 0 = follow)
        "hours" -> {
            val first = follow(hoursSettings)
            val unit = stringResource(DsR.string.ds_unit_h)
            NumberDialog(
                stringResource(R.string.widget_config_hours),
                NumberInput(SettingsSpec.PLACE_HOURS),
                (o.hours ?: 0).toDouble(),
                { v -> if (v == 0.0) first else "${v.toInt()} $unit" },
                { open = null },
            ) {
                o = o.copy(hours = it.toInt().takeIf { h -> h > 0 })
                open = null
            }
        }

        // at most this many things beside the value, in the card's order (room may show fewer): a closed list
        "slots" -> {
            PlaceDialog(
                stringResource(R.string.widget_config_metrics),
                follow(metricsSettings),
                (0..MAX_SLOTS).map { Choice(metricsLabel(it), it) },
                o.slots,
                { open = null },
            ) {
                o = o.copy(slots = it)
                open = null
            }
        }

        "range" -> {
            PlaceDialog(
                stringResource(R.string.widget_config_ring_number),
                follow(rangeSettings),
                TirRange.entries.map { Choice(rangeLabel(it), it) },
                o.ringRange,
                { open = null },
            ) {
                o = o.copy(ringRange = it)
                open = null
            }
        }

        "side" -> {
            OnOffPlaceDialog(stringResource(R.string.widget_config_side), follow(onOffText(sideSettings)), o.side, { open = null }) {
                o = o.copy(side = it)
                open = null
            }
        }

        "sensor" -> {
            OnOffPlaceDialog(stringResource(R.string.widget_config_sensor), follow(onOffText(sensorSettings)), o.sensorTime, {
                open = null
            }) {
                o = o.copy(sensorTime = it)
                open = null
            }
        }
    }
}

/** "None", "Up to 2": how many things beside the value at most. */
@Composable
private fun metricsLabel(n: Int) =
    if (n == 0) stringResource(R.string.widget_config_metrics_none) else stringResource(R.string.widget_config_metrics_up_to, n)

/** "6 h", as Settings › Graph says a time shown. */
@Composable
private fun hoursLabel(h: Int) = "$h ${stringResource(DsR.string.ds_unit_h)}"

@Composable
private fun rangeLabel(r: TirRange) =
    when (r) {
        TirRange.IN_RANGE -> stringResource(R.string.widget_config_range_in)
        TirRange.TIGHT -> stringResource(R.string.widget_config_range_tight)
    }

/** Keeps the edited overrides across rotation (a list of the five fields). */
private val OverridesSaver =
    androidx.compose.runtime.saveable.Saver<WidgetOverrides, List<Any?>>(
        save = { listOf(it.hours, it.slots, it.ringRange?.name, it.side, it.sensorTime) },
        restore = { l ->
            WidgetOverrides(l[0] as Int?, l[1] as Int?, (l[2] as String?)?.let(TirRange::valueOf), l[3] as Boolean?, l[4] as Boolean?)
        },
    )
