// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.designsystem.dialog.LocalGlucoseUnit
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SplitSwitchRow
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.numberLabeler
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.GraphText
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.SlotKind
import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.Goal
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.SettingsSpec
import app.mauri.sukrara.core.designsystem.R as DsR

/*
 * Settings › Metrics (docs/39): what sits beside the value on every card. The page lists the things beside the value
 * in the card's order of importance, each a two-target row (the switch shows or hides it, the row opens its page: the
 * stock pattern of a feature with its own options, as each alert), then the time-in-range rings' look on a page of
 * its own. Every page has the live card on top.
 */

/** The metrics, each with a page of its own: always three (*Metrics shown* says how many of them show). */
enum class MetricSlot(
    @param:StringRes val title: Int,
    @param:StringRes val footer: Int,
    /** Its row's icon: where it sits among the three (the main at the right end). */
    @param:DrawableRes val icon: Int,
    /** What choosing active insulin on another metric's page says while this one has it. */
    @param:StringRes val swap: Int,
) {
    Main(R.string.st_metric_main, R.string.st_metric_main_footer, DsR.drawable.ds_ic_metric_main, R.string.st_metric_swap_main),
    Second(R.string.st_metric_second, R.string.st_metric_other_footer, DsR.drawable.ds_ic_metric_second, R.string.st_metric_swap_second),
    Third(R.string.st_metric_third, R.string.st_metric_other_footer, DsR.drawable.ds_ic_metric_third, R.string.st_metric_swap_third),
    ;

    /** This metric's settings in [c] ([sendsIob] = a pump sends active insulin: the metrics not chosen start with it). */
    fun of(
        c: GraphConfig,
        sendsIob: Boolean,
    ): RingSpec = c.metrics(sendsIob)[ordinal]

    /** The main metric is never dimmed: it's the one at full strength. */
    val dims: Boolean get() = this != Main
}

/**
 * [all] three with the one at [i] replaced by [spec]. Active insulin is one of them once: choosing it where another has
 * it swaps the two.
 */
fun withMetric(
    all: List<RingSpec>,
    i: Int,
    spec: RingSpec,
): List<RingSpec> {
    val had = if (spec.kind == SlotKind.IOB) all.indexOfFirst { it.kind == SlotKind.IOB } else -1
    return all.mapIndexed { j, s ->
        when (j) {
            i -> spec
            had -> all[i]
            else -> s
        }
    }
}

/** [this] showing [kind]: a period that kind can't have becomes its default (a GMI needs a week at least). */
fun RingSpec.withKind(kind: SlotKind): RingSpec {
    if (kind == SlotKind.IOB) return RingSpec.INSULIN
    val spec = GraphText.windowSpec(kind)
    return copy(kind = kind, windowS = if (spec.valid(windowS.toDouble())) windowS else spec.default.toLong())
}

/** A kind's icon, each its own: a ring, the lab's A1c, a glucose line over time, a trace between a low and a high; active insulin the drop. */
@DrawableRes
fun metricKindIcon(kind: SlotKind): Int =
    when (kind) {
        SlotKind.IOB -> DsR.drawable.ds_ic_water_drop
        SlotKind.TIR -> DsR.drawable.ds_ic_donut_large
        SlotKind.GMI -> DsR.drawable.ds_ic_science
        SlotKind.AVERAGE -> DsR.drawable.ds_ic_monitoring
        SlotKind.CV -> DsR.drawable.ds_ic_dia_range
    }

@Composable
fun metricKindName(kind: SlotKind): String =
    stringResource(
        when (kind) {
            SlotKind.IOB -> R.string.st_metric_kind_iob
            SlotKind.TIR -> R.string.st_metric_kind_tir
            SlotKind.GMI -> R.string.st_metric_kind_gmi
            SlotKind.AVERAGE -> R.string.st_metric_kind_average
            SlotKind.CV -> R.string.st_metric_kind_cv
        },
    )

/** One line on what a kind is, with its goal (the gauge's tick): "Estimated A1c · goal under 7 %". */
@Composable
private fun metricKindSummary(kind: SlotKind): String =
    when (kind) {
        SlotKind.IOB -> {
            stringResource(R.string.st_metric_kind_iob_summary)
        }

        SlotKind.TIR -> {
            stringResource(R.string.st_metric_kind_tir_summary)
        }

        SlotKind.GMI -> {
            stringResource(R.string.st_metric_kind_gmi_summary)
        }

        SlotKind.AVERAGE -> {
            val unit = LocalGlucoseUnit.current
            val goal = "${unit.text(Goal.AVERAGE_MGDL, LocalConfiguration.current.locales[0])} ${unit.symbol}"
            stringResource(R.string.st_metric_kind_average_summary, goal)
        }

        SlotKind.CV -> {
            stringResource(R.string.st_metric_kind_cv_summary)
        }
    }

/** "Time in range · 1 day"; active insulin is always now: its name alone. */
@Composable
internal fun metricSummary(spec: RingSpec): String =
    if (spec.kind == SlotKind.IOB) {
        metricKindName(spec.kind)
    } else {
        stringResource(R.string.st_metric_summary, metricKindName(spec.kind), periodLabeler()(spec.windowS.toDouble()))
    }

/** "70–179 mg/dL": the values a time-in-range ring's number counts. */
@Composable
internal fun tirSpan(
    r: TirRange,
    c: GraphConfig,
): String {
    val unit = LocalGlucoseUnit.current
    val locale = LocalConfiguration.current.locales[0]
    val top = if (r == TirRange.TIGHT) c.bands.tight else c.bands.high - 1
    return stringResource(R.string.st_tir_span, unit.text(c.bands.low, locale), unit.text(top, locale), unit.symbol)
}

@Composable
internal fun tirName(r: TirRange): String = stringResource(if (r == TirRange.TIGHT) R.string.st_tir_tight else R.string.st_tir_in_range)

/**
 * Settings › Metrics: the live card on top; the main, second and third metric; the last treatment; the time-in-range
 * rings' page; Reset metrics. [readOnly] = a follower not in Custom (*Settings from*): every switch shows the value in
 * use and can't be flipped; the pages open and show it. [sendsIob] = a pump sends active insulin. A metric the card
 * doesn't draw for want of readings says why in its summary ([coverage]: window seconds → how much of it the readings
 * cover; [MetricNeed]).
 */
@Composable
fun MetricsContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    coverage: Map<Long, Double> = emptyMap(),
    sendsIob: Boolean = false,
    preview: @Composable () -> Unit = {},
) {
    @Composable
    fun summaryOf(spec: RingSpec): String {
        val need = MetricNeed.of(coverage[spec.windowS], spec.windowS) ?: return metricSummary(spec)
        return "${metricSummary(spec)}\n${metricNeedText(need)}"
    }
    SettingsPage(stringResource(R.string.st_metrics_title), onBack, modifier) {
        PreviewCard(preview)
        SettingsGroup {
            for (slot in MetricSlot.entries) {
                NavigationRow(
                    stringResource(slot.title),
                    { actions.openMetric(slot) },
                    summary = summaryOf(slot.of(c, sendsIob)),
                    icon = slot.icon,
                )
            }
        }
        SettingsGroup {
            SplitSwitchRow(
                stringResource(R.string.st_last),
                c.lastOn,
                actions.lastOn,
                actions.openLast,
                summary = stringResource(R.string.st_last_summary),
                icon = DsR.drawable.ds_ic_history,
                switchGreyed = greyedReadOnly(readOnly),
            )
        }
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_tir_title),
                actions.openRings,
                summary =
                    stringResource(
                        if (c.ringMarks) R.string.st_tir_summary_rewards else R.string.st_tir_summary,
                        tirName(c.ringRange),
                        tirSpan(c.ringRange, c),
                    ),
                icon = DsR.drawable.ds_ic_palette,
            )
        }
        if (GraphSection.Metrics.changed(c) && !readOnly) {
            SettingsGroup {
                DangerRow(
                    stringResource(R.string.st_metrics_reset_all),
                    stringResource(R.string.st_metrics_reset_all_title),
                    stringResource(R.string.st_metrics_reset_all_text),
                    stringResource(R.string.st_reset),
                    { actions.reset(GraphSection.Metrics) },
                    icon = DsR.drawable.ds_ic_restart_alt,
                )
            }
        }
        FooterText(stringResource(R.string.st_metrics_footer))
    }
}

/**
 * A metric's page (Metrics › Main metric, …): the live card; what it shows, one tap each, with what each is and its goal
 * (active insulin needs a pump that sends it, [sendsIob]; where another metric has it, choosing it swaps the two); its
 * period (the kind's own choices: a GMI from a week; active insulin is always now); dimmed (never the main one).
 */
@Composable
fun MetricContent(
    slot: MetricSlot,
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    sendsIob: Boolean = false,
    /** Why active insulin can't be chosen; null = it can. */
    insulinNeeds: String? = if (sendsIob) null else stringResource(R.string.st_needs_pump),
    preview: @Composable () -> Unit = {},
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val all = c.metrics(sendsIob)
    val spec = slot.of(c, sendsIob)
    val period = periodLabeler()
    val set: (RingSpec) -> Unit = { actions.slots(withMetric(all, slot.ordinal, it)) }
    val insulin = spec.kind == SlotKind.IOB
    val swap = MetricSlot.entries.firstOrNull { it != slot && it.of(c, sendsIob).kind == SlotKind.IOB }?.let { stringResource(it.swap) }
    SettingsPage(stringResource(slot.title), onBack, modifier) {
        PreviewCard(preview)
        SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_metric_shows), greyedAbove = greyedReadOnly(readOnly)) {
            for (kind in SlotKind.entries) {
                val iob = kind == SlotKind.IOB
                RadioRow(
                    metricKindName(kind),
                    spec.kind == kind,
                    { set(spec.withKind(kind)) },
                    summary = if (iob) listOfNotNull(metricKindSummary(kind), swap).joinToString("\n") else metricKindSummary(kind),
                    greyed = insulinNeeds?.takeIf { iob }?.let { Greyed(it) },
                    icon = metricKindIcon(kind),
                )
            }
        }
        SettingsGroup {
            ValueRow(
                stringResource(R.string.st_metric_period),
                if (insulin) stringResource(R.string.st_metric_period_iob) else period(spec.windowS.toDouble()),
                { choosing = true },
                icon = DsR.drawable.ds_ic_schedule,
                greyed = greyedUnless(!insulin, stringResource(R.string.st_metric_period_iob)),
                readOnly = readOnly,
            )
            if (slot.dims) {
                SwitchRow(
                    stringResource(R.string.st_metric_dimmed),
                    spec.faded,
                    { on -> set(spec.copy(faded = on)) },
                    summary = stringResource(R.string.st_metric_dimmed_summary),
                    icon = DsR.drawable.ds_ic_opacity,
                    greyed = greyedUnless(!insulin, stringResource(R.string.st_metric_period_iob)),
                    readOnly = readOnly,
                )
            }
        }
        FooterText(stringResource(slot.footer))
    }
    if (choosing) {
        NumberDialog(
            stringResource(R.string.st_metric_period),
            NumberInput(GraphText.windowSpec(spec.kind)),
            spec.windowS.toDouble(),
            period,
            { choosing = false },
        ) { w -> set(spec.copy(windowS = w.toLong())) }
    }
}

/**
 * Metrics › Last treatment: the live card; its main switch; how long rapid insulin and carbs show (greyed while it's
 * off); what it shows.
 */
@Composable
fun LastTreatmentContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    preview: @Composable () -> Unit = {},
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val label = numberLabeler()
    SettingsPage(stringResource(R.string.st_last), onBack, modifier) {
        PreviewCard(preview)
        MainSwitchRow(stringResource(R.string.st_last_show), c.lastOn, actions.lastOn, readOnly = readOnly)
        SettingsGroup(title = stringResource(R.string.st_last_long), greyedAbove = greyedBySwitch(c.lastOn)) {
            for ((setting, title) in LAST_HOURS) {
                ValueRow(
                    stringResource(title),
                    label(setting.second, hours(setting.first, c)),
                    { open = setting.first.id },
                    readOnly = readOnly,
                )
            }
        }
        FooterText(stringResource(R.string.st_last_footer))
    }
    LAST_HOURS.firstOrNull { it.first.first.id == open }?.let { (setting, title) ->
        val (s, spec) = setting
        NumberDialog(stringResource(title), NumberInput(spec), hours(s, c), { v -> label(spec, v) }, { open = null }) { v ->
            actions.number(s, v)
        }
    }
}

/** How long each kind shows: its setting with its format, and its row. */
private val LAST_HOURS =
    listOf(
        (GraphSettings.LastRapidHours to SettingsSpec.RAPID_HOURS) to R.string.st_last_rapid,
        (GraphSettings.LastCarbsHours to SettingsSpec.CARBS_HOURS) to R.string.st_last_carbs,
    )

private fun hours(
    s: Setting<Double>,
    c: GraphConfig,
): Double = (if (s == GraphSettings.LastRapidHours) c.lastShown.rapidS else c.lastShown.carbsS) / 3600.0

/**
 * Metrics › Time-in-range rings: how every time-in-range ring looks : the live card; what its number counts (in range or very good, with the values each counts); the rewards;
 * the colour order (drag; its own Reset); *See also* Readings, where the ranges are set.
 */
@Composable
fun TirRingsContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    preview: @Composable () -> Unit = {},
) {
    SettingsPage(stringResource(R.string.st_tir_title), onBack, modifier) {
        PreviewCard(preview)
        SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_tir_number), greyedAbove = greyedReadOnly(readOnly)) {
            for (r in TirRange.entries) {
                RadioRow(tirName(r), c.ringRange == r, { actions.ringRange(r) }, summary = tirSpan(r, c))
            }
        }
        SettingsGroup {
            SwitchRow(
                stringResource(R.string.st_tir_rewards),
                c.ringMarks,
                { actions.bool(GraphSettings.RingMarks, it) },
                summary = stringResource(R.string.st_tir_rewards_summary),
                icon = DsR.drawable.ds_ic_crown,
                readOnly = readOnly,
            )
        }
        val orderTitle = stringResource(R.string.st_tir_order)
        SettingsGroup(
            title = orderTitle,
            titleAction = { if (!readOnly) ResetIcon(GraphSection.RingOrder, c, orderTitle, actions.reset) },
        ) {
            CardRow { RingOrderList(c, actions.ringOrder, !readOnly) }
        }
        if (!readOnly) FooterText(stringResource(R.string.st_tir_order_footer))
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_readings_title),
                    stringResource(R.string.st_overview_readings),
                    Section.Readings,
                    actions.openReadings,
                ),
            ),
        )
    }
}

/** The ring's segments clockwise from 12 o'clock, each with its colour and range. */
@Composable
internal fun RingOrderList(
    c: GraphConfig,
    onOrder: (List<Band>) -> Unit,
    editable: Boolean,
) {
    val palette = GraphPalette.of(isSystemInDarkTheme())
    val row: @Composable (Band) -> Unit = { band ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            val color = Color(palette.of(band))
            Canvas(Modifier.padding(end = 12.dp).size(14.dp)) { drawCircle(color) }
            Text(bandName(band, c), style = MaterialTheme.typography.bodyLarge)
        }
    }
    if (editable) {
        ReorderList(c.ringOrder, onOrder, rowContent = row)
    } else {
        // the order in use, nothing to drag
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { c.ringOrder.forEach { row(it) } }
    }
}
