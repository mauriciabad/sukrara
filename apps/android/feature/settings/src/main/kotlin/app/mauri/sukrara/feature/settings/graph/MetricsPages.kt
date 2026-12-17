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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.designsystem.dialog.LocalGlucoseUnit
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedFix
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
import app.mauri.sukrara.feature.settings.MetricPicture
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewNote
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.SettingsPreview
import app.mauri.sukrara.feature.settings.guide.RewardExamples
import app.mauri.sukrara.feature.settings.numberLabeler
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.GraphText
import app.mauri.sukrara.graph.PumpShapeKind
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.SlotKind
import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.Goal
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.NumberSpec
import app.mauri.sukrara.settings.SettingsSpec
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/*
 * Settings › Metrics (docs/39, #315): what stands beside the glucose on every card, in three groups: the person's three
 * metrics, the temporary ones, and how many show in which order. Each row has the thing's own picture and opens its
 * page; every page has the preview on top ([SettingsPreview]: an example or the person's own card).
 */

/** The metrics, each with a page of its own: always three (*Metrics shown* says how many of them show). */
enum class MetricSlot(
    @param:StringRes val title: Int,
    /** Its row's icon on a watch's page: where it sits among the three. */
    @param:DrawableRes val icon: Int,
    /** What choosing active insulin on another metric's page says while this one has it. */
    @param:StringRes val swap: Int,
    /** What another metric's *Period* says of the one this metric shows. */
    @param:StringRes val taken: Int,
) {
    Main(R.string.st_metric_main, DsR.drawable.ds_ic_metric_main, R.string.st_metric_swap_main, R.string.st_metric_taken_main),
    Second(
        R.string.st_metric_second,
        DsR.drawable.ds_ic_metric_second,
        R.string.st_metric_swap_second,
        R.string.st_metric_taken_second,
    ),
    Third(R.string.st_metric_third, DsR.drawable.ds_ic_metric_third, R.string.st_metric_swap_third, R.string.st_metric_taken_third),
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

/**
 * Metric [i] of [all] showing [kind]. A period the kind can't have becomes its default (a GMI needs a week at least), and
 * one another metric shows already becomes the first of the usual ones that is free: a metric is never there twice.
 */
fun ofKind(
    all: List<RingSpec>,
    i: Int,
    kind: SlotKind,
): RingSpec {
    if (kind == SlotKind.IOB) return RingSpec.INSULIN
    val now = all[i]
    val spec = GraphText.windowSpec(kind)
    val kept = now.windowS.takeIf { spec.valid(it.toDouble()) }
    val usual = GraphConfig.DEFAULT_SLOTS.map { it.windowS }.filter { spec.valid(it.toDouble()) }
    val window =
        (listOfNotNull(kept, spec.default.toLong()) + usual + spec.presets.map { it.toLong() })
            .first { w -> all.withIndex().none { (j, s) -> j != i && s.kind == kind && s.windowS == w } }
    return now.copy(kind = kind, windowS = window)
}

/** The metric of [all] other than the [i]-th that shows [kind] over [windowS]: the period can't be chosen twice. */
fun shownBy(
    all: List<RingSpec>,
    i: Int,
    windowS: Long,
): MetricSlot? =
    MetricSlot.entries.firstOrNull {
        it.ordinal != i &&
            all[it.ordinal].let { s -> s.kind == all[i].kind && s.windowS == windowS }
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

/** One line on what a kind is, with its goal (the gauge's tick): "The A1c your average points to · goal: under 7%". */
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
 * The person's pump as the metrics' pages need it: [user] = they chose one, [source] = where its data comes from, [now] =
 * what Settings › Source says of it, [at] that moment.
 */
data class PumpHere(
    val user: Boolean = false,
    val source: PumpSourceInfo? = null,
    val now: SourceNow? = null,
    val at: Instant = Instant.EPOCH,
    /** What its shape says now; null = nothing yet. */
    val shape: ShapeData? = null,
) {
    /** They have a pump, whether or not its data comes. */
    val any: Boolean get() = user || source != null

    /** Its active insulin comes: the metrics not chosen start with it. */
    val sendsIob: Boolean get() = source?.caps?.sendsIob == true
}

/** Why what needs a pump's data is greyed: no pump (the way to choose one), or one whose data doesn't come. */
@Composable
internal fun pumpNeeds(
    pump: PumpHere,
    openChoosePump: () -> Unit,
): Greyed? =
    when {
        pump.source != null -> null
        pump.user -> Greyed(stringResource(R.string.st_pump_not_here))
        else -> Greyed(stringResource(R.string.st_needs_pump), GreyedFix(stringResource(DsR.string.ds_choose_pump), openChoosePump))
    }

/** Why active insulin can't be a metric now: [pumpNeeds], or a pump that doesn't send it. */
@Composable
internal fun insulinNeeds(
    pump: PumpHere,
    openChoosePump: () -> Unit,
): Greyed? = pumpNeeds(pump, openChoosePump) ?: greyedUnless(pump.sendsIob, stringResource(R.string.st_pump_not_sent))

/** *Metrics shown* as its choices say it: "Up to 3". */
@Composable
internal fun shownName(n: Int): String = stringResource(SHOWN[n.coerceIn(SHOWN.indices)].first)

/** The choices of *Metrics shown*, by their number, with what each leaves. */
internal val SHOWN =
    listOf(
        R.string.st_shown_0 to R.string.st_shown_0_sub,
        R.string.st_shown_1 to R.string.st_shown_1_sub,
        R.string.st_shown_2 to R.string.st_shown_2_sub,
        R.string.st_shown_3 to R.string.st_shown_3_sub,
    )

/** *Metrics shown*'s row: "Up to 3, as many as fit". */
@Composable
private fun shownSummary(c: GraphConfig): String =
    when {
        c.appMetrics < 1 -> stringResource(R.string.st_shown_0_sub)
        c.appMetrics == 1 -> shownName(1)
        c.metricsSmaller -> stringResource(R.string.st_shown_row_smaller, shownName(c.appMetrics))
        else -> stringResource(R.string.st_shown_row_fewer, shownName(c.appMetrics))
    }

/** *Metrics order*'s row: "Main on the right, temporary ones after it". */
@Composable
private fun orderSummary(c: GraphConfig): String =
    stringResource(
        when {
            c.mainLeft && c.temporaryBefore -> R.string.st_order_left_before
            c.mainLeft -> R.string.st_order_left_after
            c.temporaryBefore -> R.string.st_order_right_before
            else -> R.string.st_order_right_after
        },
    )

/** The *See also* row to *Metrics order* of the temporary metrics' pages: where they stand. */
@Composable
internal fun OrderRow(
    c: GraphConfig,
    onClick: () -> Unit,
) = NavigationRow(
    stringResource(R.string.st_order),
    onClick,
    summary = stringResource(if (c.temporaryBefore) R.string.st_order_before else R.string.st_order_after),
    icon = DsR.drawable.ds_ic_swap_horiz,
)

/**
 * Settings › Metrics: *Your metrics* (the main, second and third), *Temporary metrics* (the pump's status, the last
 * treatment), *All metrics* (how many show, in which order), Reset metrics once something differs. [readOnly] = a
 * follower not in Custom (*Settings from*): every switch shows the value in use and can't be flipped; the pages open and
 * show it. A metric the card doesn't draw for want of readings says why in its summary ([coverage]: window seconds → how
 * much of it the readings cover; [MetricNeed]).
 */
@Composable
fun MetricsContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    coverage: Map<Long, Double> = emptyMap(),
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    @Composable
    fun summaryOf(spec: RingSpec): String {
        val need = MetricNeed.of(coverage[spec.windowS], spec.windowS) ?: return metricSummary(spec)
        return "${metricSummary(spec)}\n${metricNeedText(need)}"
    }
    SettingsPage(stringResource(R.string.st_metrics_title), onBack, modifier) {
        SettingsPreview(ExampleCard.Card(pump.sendsIob), c, preview)
        SettingsGroup(title = stringResource(R.string.st_metrics_yours)) {
            for (slot in MetricSlot.entries) {
                val spec = slot.of(c, pump.sendsIob)
                NavigationRow(
                    stringResource(slot.title),
                    { actions.openMetric(slot) },
                    summary = summaryOf(spec),
                    leading = { MetricPicture(ExampleCard.Metric(spec, slot.ordinal), c) },
                )
            }
        }
        SettingsGroup(title = stringResource(R.string.st_metrics_temporary)) {
            NavigationRow(
                stringResource(R.string.st_pstatus),
                actions.openPumpStatus,
                summary = stringResource(R.string.st_pstatus_summary),
                greyed = pumpNeeds(pump, actions.openChoosePump),
                leading = { MetricPicture(ExampleCard.Status(OverrideKind.Paused), c) },
            )
            SplitSwitchRow(
                stringResource(R.string.st_last),
                c.lastOn,
                actions.lastOn,
                actions.openLast,
                summary = stringResource(if (pump.sendsIob) R.string.st_last_summary_pump else R.string.st_last_summary),
                switchGreyed = greyedReadOnly(readOnly),
                leading = { MetricPicture(ExampleCard.LastLogged(pump.sendsIob), c) },
            )
        }
        SettingsGroup(title = stringResource(R.string.st_metrics_all)) {
            NavigationRow(
                stringResource(R.string.st_shown),
                actions.openShown,
                summary = shownSummary(c),
                icon = DsR.drawable.ds_ic_visibility,
            )
            NavigationRow(
                stringResource(R.string.st_order),
                actions.openOrder,
                summary = orderSummary(c),
                icon = DsR.drawable.ds_ic_swap_horiz,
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
    }
}

/** How many of the three metrics home's card shows on this phone as it is now (its width, the display size). */
@Composable
internal fun phoneFits(
    c: GraphConfig,
    pump: Boolean,
): Int {
    val width = LocalConfiguration.current.screenWidthDp - 32f
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    return remember(c, width, pump, words) { ExampleCard.fits(width, c, words, pump) }
}

/**
 * A metric's page (Metrics › Main metric, …): *What it shows*, one tap each, with its picture and what it is (active
 * insulin needs a pump that sends it; where another metric has it, choosing it swaps the two); *Only this metric*: its
 * period (the kind's own choices: a GMI from a week; never one another metric of its kind has; active insulin is always
 * now) and dimmed (never the main one); *How it looks*: the door to the active insulin's shape or the time in range
 * ring, which all metrics share. [watch] = a watch's own metric: its *Same as the app* switch in the preview's place, and
 * nothing about the phone.
 */
@Composable
fun MetricContent(
    slot: MetricSlot,
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
    watch: (@Composable () -> Unit)? = null,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val all = c.metrics(pump.sendsIob)
    val spec = all[slot.ordinal]
    val set: (RingSpec) -> Unit = { actions.slots(withMetric(all, slot.ordinal, it)) }
    val insulin = spec.kind == SlotKind.IOB
    // why each thing on the page can't be used
    val needs = if (watch != null) Greyed(stringResource(R.string.st_watch_insulin)) else insulinNeeds(pump, actions.openChoosePump)
    val noPeriod = greyedUnless(!insulin, stringResource(R.string.st_metric_period_iob))
    val noDim =
        greyedUnless(slot.dims, stringResource(R.string.st_metric_dimmed_main))
            ?: greyedUnless(!insulin, stringResource(R.string.st_metric_dimmed_iob))
    val swap = MetricSlot.entries.firstOrNull { it != slot && all[it.ordinal].kind == SlotKind.IOB }?.let { stringResource(it.swap) }
    val period = periodLabeler()
    SettingsPage(stringResource(slot.title), onBack, modifier) {
        if (watch != null) {
            PreviewCard(watch)
        } else {
            // enough of them to see this one, the third smaller than the phone would
            val shown =
                c.copy(
                    appMetrics = maxOf(c.appMetrics, slot.ordinal + 1),
                    metricsSmaller =
                        c.metricsSmaller || slot == MetricSlot.Third,
                )
            SettingsPreview(ExampleCard.Card(pump.sendsIob), shown, preview)
            val fits = phoneFits(c, pump.sendsIob)
            when {
                slot.ordinal >= c.appMetrics -> {
                    PreviewNote(stringResource(R.string.st_metric_not_shown, shownName(c.appMetrics)))
                }

                slot == MetricSlot.Third && fits < MetricSlot.entries.size -> {
                    PreviewNote(stringResource(R.string.st_metric_third_room, fits))
                }
            }
        }
        SettingsGroup(
            Modifier.selectableGroup(),
            title = stringResource(R.string.st_metric_shows),
            greyedAbove = greyedReadOnly(readOnly),
        ) {
            for (kind in SlotKind.entries) {
                val iob = kind == SlotKind.IOB
                RadioRow(
                    metricKindName(kind),
                    spec.kind == kind,
                    { set(ofKind(all, slot.ordinal, kind)) },
                    summary = swap?.takeIf { iob && needs == null } ?: metricKindSummary(kind),
                    greyed = needs.takeIf { iob },
                    leading = { MetricPicture(ExampleCard.Metric(if (spec.kind == kind) spec else ofKind(all, slot.ordinal, kind)), c) },
                )
            }
        }
        SettingsGroup(
            title = stringResource(R.string.st_metric_only),
            greyedAbove = if (watch != null) greyedReadOnly(readOnly) else null,
        ) {
            ValueRow(
                stringResource(R.string.st_metric_period),
                if (insulin) "" else period(spec.windowS.toDouble()),
                { choosing = true },
                icon = DsR.drawable.ds_ic_schedule,
                greyed = noPeriod,
                readOnly = readOnly && !insulin && watch == null,
                description = stringResource(R.string.st_metric_period_summary),
            )
            SwitchRow(
                stringResource(R.string.st_metric_dimmed),
                spec.faded && noDim == null,
                { on -> set(spec.copy(faded = on)) },
                summary = stringResource(R.string.st_metric_dimmed_summary),
                icon = DsR.drawable.ds_ic_opacity,
                greyed = noDim,
                readOnly = readOnly && noDim == null && watch == null,
            )
        }
        if (watch == null) LooksGroup(slot, all, c, actions)
    }
    if (choosing) {
        NumberDialog(
            stringResource(R.string.st_metric_period),
            NumberInput(GraphText.windowSpec(spec.kind)),
            spec.windowS.toDouble(),
            period,
            { choosing = false },
            refuse = takenBy(all, slot),
        ) { w -> set(spec.copy(windowS = w.toLong())) }
    }
}

/** Why a period can't be [slot]'s: another metric of its kind shows it. */
@Composable
private fun takenBy(
    all: List<RingSpec>,
    slot: MetricSlot,
): (Double) -> String? {
    val res = LocalResources.current
    return { w -> shownBy(all, slot.ordinal, w.toLong())?.let { res.getString(it.taken) } }
}

/** *How it looks*, after what the metric shows: the page its looks are on. The report's numbers have none to set. */
@Composable
private fun LooksGroup(
    slot: MetricSlot,
    all: List<RingSpec>,
    c: GraphConfig,
    actions: GraphActions,
) {
    val kind = all[slot.ordinal].kind
    if (kind != SlotKind.IOB && kind != SlotKind.TIR) return
    SettingsGroup(title = stringResource(R.string.st_metric_looks)) {
        if (kind == SlotKind.IOB) {
            NavigationRow(
                stringResource(R.string.st_iob_shape),
                actions.openShape,
                summary =
                    stringResource(
                        R.string.st_iob_shape_summary,
                        stringResource(
                            shapeName(c.pump.shape),
                        ),
                        numberLabeler()(SettingsSpec.RATE_WINDOW, c.pump.windowMin.toDouble()),
                    ),
                icon = DsR.drawable.ds_ic_dia_active_insulin,
            )
        } else {
            NavigationRow(
                stringResource(R.string.st_tir_title),
                actions.openRings,
                summary = stringResource(ringRow(slot, all)),
                icon = DsR.drawable.ds_ic_donut_large,
            )
        }
    }
}

/** The ring's row on [slot]'s page: which other metrics have the same ring. */
@StringRes
internal fun ringRow(
    slot: MetricSlot,
    all: List<RingSpec>,
): Int {
    val others = MetricSlot.entries.filter { it != slot && all[it.ordinal].kind == SlotKind.TIR }
    return when (others.singleOrNull()) {
        MetricSlot.Main -> R.string.st_ring_row_main
        MetricSlot.Second -> R.string.st_ring_row_second
        MetricSlot.Third -> R.string.st_ring_row_third
        null -> if (others.isEmpty()) R.string.st_ring_row else R.string.st_ring_row_all
    }
}

/** The ring's page, its first line: whose ring it is. */
@StringRes
internal fun ringUsers(all: List<RingSpec>): Int =
    when (MetricSlot.entries.filter { all[it.ordinal].kind == SlotKind.TIR }) {
        listOf(MetricSlot.Main, MetricSlot.Second) -> R.string.st_ring_by_main_second
        listOf(MetricSlot.Main, MetricSlot.Third) -> R.string.st_ring_by_main_third
        listOf(MetricSlot.Second, MetricSlot.Third) -> R.string.st_ring_by_second_third
        listOf(MetricSlot.Main) -> R.string.st_ring_by_main
        listOf(MetricSlot.Second) -> R.string.st_ring_by_second
        listOf(MetricSlot.Third) -> R.string.st_ring_by_third
        emptyList<MetricSlot>() -> R.string.st_ring_by_none
        else -> R.string.st_ring_by_all
    }

/**
 * Metrics › Last treatment: the preview just after one; its main switch; how long rapid insulin and carbs show (greyed
 * while it's off; rapid insulin with a pump: its boluses are in active insulin); *See also* Metrics order.
 */
@Composable
fun LastTreatmentContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    var open by rememberSaveable { mutableStateOf<LastLong?>(null) }
    val label = numberLabeler()
    val inPump = greyedUnless(!pump.sendsIob, stringResource(R.string.st_last_rapid_pump))
    SettingsPage(stringResource(R.string.st_last), onBack, modifier) {
        SettingsPreview(ExampleCard.Card(pump.sendsIob, ExampleCard.Moment.TREATED), c, preview)
        MainSwitchRow(
            stringResource(R.string.st_last_show),
            c.lastOn,
            actions.lastOn,
            readOnly = readOnly,
            note = stringResource(R.string.st_last_note),
        )
        SettingsGroup(title = stringResource(R.string.st_last_long), greyedAbove = greyedBySwitch(c.lastOn)) {
            for (k in LastLong.entries) {
                val rapid = k == LastLong.Rapid
                val hours = label(k.spec, k.hours(c))
                ValueRow(
                    stringResource(k.title),
                    if (rapid) hours else stringResource(R.string.st_last_up_to, hours),
                    { open = k },
                    icon = k.icon,
                    greyed = inPump.takeIf { rapid },
                    readOnly = readOnly && !(rapid && inPump != null),
                    description = stringResource(k.sub),
                )
            }
        }
        PreviewNote(stringResource(R.string.st_last_footer))
        SettingsGroup(title = stringResource(R.string.st_see_also)) { OrderRow(c, actions.openOrder) }
    }
    open?.let { k ->
        NumberDialog(
            stringResource(k.title),
            NumberInput(k.spec),
            k.hours(c),
            { v -> label(k.spec, v) },
            { open = null },
            message = stringResource(k.message),
        ) { v -> actions.number(k.setting, v) }
    }
}

/** How long each kind shows: its setting with its format, and its row. */
private enum class LastLong(
    val setting: Setting<Double>,
    val spec: NumberSpec,
    @param:StringRes val title: Int,
    @param:StringRes val sub: Int,
    @param:StringRes val message: Int,
    @param:DrawableRes val icon: Int,
) {
    Rapid(
        GraphSettings.LastRapidHours,
        SettingsSpec.RAPID_HOURS,
        R.string.st_last_rapid,
        R.string.st_last_rapid_sub,
        R.string.st_last_rapid_message,
        DsR.drawable.ds_ic_dia_insulin_rapid,
    ),
    Carbs(
        GraphSettings.LastCarbsHours,
        SettingsSpec.CARBS_HOURS,
        R.string.st_last_carbs,
        R.string.st_last_carbs_sub,
        R.string.st_last_carbs_message,
        DsR.drawable.ds_ic_dia_carbs,
    ),
    ;

    fun hours(c: GraphConfig): Double = (if (this == Rapid) c.lastShown.rapidS else c.lastShown.carbsS) / 3600.0
}

/**
 * Time in range ring (from a metric that shows one): how every time in range ring looks: the preview with the line that
 * says which metrics use it; what its number counts (in range or very good, with the values each counts); the rewards;
 * the colour order (drag; its own Reset); *See also* Readings, where the ranges are set.
 */
@Composable
fun TirRingsContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    SettingsPage(stringResource(R.string.st_tir_title), onBack, modifier) {
        SettingsPreview(ExampleCard.Card(pump.sendsIob), c, preview)
        PreviewNote(stringResource(ringUsers(c.metrics(pump.sendsIob))))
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
                readOnly = readOnly,
            )
            CardRow { RewardExamples(c) }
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
