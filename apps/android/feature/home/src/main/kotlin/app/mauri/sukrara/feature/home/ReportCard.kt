// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.designsystem.banner.LocalNoticeContainer
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.dialog.LocalGlucoseUnit
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.CoverageNote
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.Goal
import app.mauri.sukrara.graph.stats.Report
import app.mauri.sukrara.graph.stats.ShareText
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The report card: the period chosen ([days], at once) and the numbers last counted ([metrics] over [counted] days, off
 * the main thread by [HomeViewModel.report]; null before the first count).
 */
data class HomeReport(
    val days: Int = Report.OPENS,
    val metrics: GlucoseMetrics? = null,
    val counted: Int = days,
)

/**
 * The doctor's report on home, in the layout of the clinic's glucose report: time in the five ranges as one stacked
 * bar with each share and its consensus goal, then average glucose, GMI and glucose variability with theirs. A met
 * goal is green with a check, a missed one orange. Over 1 to 90 days ([Report]).
 */
@Composable
internal fun ReportCard(
    report: HomeReport,
    onDays: (Int) -> Unit,
    bands: Bands,
    modifier: Modifier = Modifier,
) = ReportCardContent(report.metrics, report.days, onDays, bands, modifier, counted = report.counted)

/**
 * The card for given numbers (the gallery renders it with synthetic data): [metrics] counted over [counted] days, faded
 * while the [days] just chosen are being counted; null = not counted yet (the title and the periods only).
 */
@Composable
internal fun ReportCardContent(
    metrics: GlucoseMetrics?,
    days: Int,
    onDays: (Int) -> Unit,
    bands: Bands,
    modifier: Modifier = Modifier,
    counted: Int = days,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val palette = GraphPalette.of(dark)
    val tone = GoalTone(good = Color(palette.tight), bad = Color(palette.high))
    val haptics = rememberHaptics()
    Card(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(
            Modifier.padding(16.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.report_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            PeriodPicker(days) {
                haptics.tick()
                onDays(it)
            }
            if (metrics == null) return@Column
            // the period just chosen is being counted: the last numbers stay, faded, until its own arrive
            val reduced = LocalReducedMotion.current
            val fade by animateFloatAsState(
                if (counted == days) 1f else 0.4f,
                if (reduced) snap() else tween(150),
                label = "counting",
            )
            ReportNumbers(metrics, counted, bands, palette, tone, Modifier.graphicsLayer { alpha = fade })
        }
    }
}

/** The report's numbers over [counted] days (or why there are none). */
@Composable
private fun ReportNumbers(
    metrics: GlucoseMetrics,
    counted: Int,
    bands: Bands,
    palette: GraphPalette,
    tone: GoalTone,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val unit = LocalGlucoseUnit.current

    fun glucose(mgdl: Int) = "${unit.text(mgdl, locale)} ${unit.symbol}"
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (metrics.empty) {
            Text(
                pluralStringResource(R.plurals.report_empty, counted, counted),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        val note = Report.note(metrics)
        CoverageNoteText(note, ShareText.coverage(metrics.tir.coverage))
        // under a quarter of the period the goals get no verdict (no check, no colour): too little to judge
        val judged = note != CoverageNote.STRONG
        Ranges(metrics, bands, palette, tone, judged)
        HorizontalDivider()
        MetricRow(
            stringResource(R.string.report_average),
            glucose(Math.round(metrics.mean).toInt()),
            listOf(if (unit == GlucoseUnit.MGDL) Goal.AVERAGE.text else "< ${glucose(Goal.AVERAGE_MGDL)}"),
            Goal.AVERAGE.met(metrics).takeIf { judged },
            tone,
        )
        MetricRow(
            stringResource(R.string.report_gmi),
            String.format(locale, "%.1f %% · %d mmol/mol", metrics.gmi, Math.round(metrics.gmiMmolMol)),
            listOf(Goal.GMI.text, "< 53 mmol/mol"),
            Goal.GMI.met(metrics).takeIf { judged },
            tone,
            caption = stringResource(R.string.report_gmi_caption),
        )
        MetricRow(
            stringResource(R.string.report_cv),
            String.format(locale, "%.1f %%", metrics.cv),
            listOf(Goal.CV.text),
            Goal.CV.met(metrics).takeIf { judged },
            tone,
        )
        Text(
            stringResource(R.string.report_footer, ShareText.coverage(metrics.tir.coverage)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

/**
 * The coverage note, louder the less of the period has data (contracts/graph/report `notes`), one short line each (the
 * owner, 2026-12-13: "the warnings have too much text!"): [CoverageNote.QUIET] small and grey, [CoverageNote.CLEAR]
 * in the text's own colour and size with its mark, [CoverageNote.STRONG] *Too little data* as the app's notice on its
 * own background ("the too little data should have a background color"). Marks take the text's colour.
 */
@Composable
private fun CoverageNoteText(
    note: CoverageNote,
    coverage: String,
) {
    when (note) {
        CoverageNote.NONE -> {
            Unit
        }

        CoverageNote.QUIET -> {
            Text(
                stringResource(R.string.report_low_coverage, coverage),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        CoverageNote.CLEAR -> {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(DsR.drawable.ds_ic_warning),
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp).size(18.dp),
                )
                Text(stringResource(R.string.report_low_coverage_clear, coverage), style = MaterialTheme.typography.bodyMedium)
            }
        }

        CoverageNote.STRONG -> {
            // on the card the notice stands on the page's surface, one step off it (as on a settings page)
            CompositionLocalProvider(LocalNoticeContainer provides MaterialTheme.colorScheme.surface) {
                NoticeCard(
                    text = stringResource(R.string.report_too_little, coverage),
                    title = stringResource(R.string.report_too_little_title),
                    tone = NoticeTone.Note,
                )
            }
        }
    }
}

private data class GoalTone(
    val good: Color,
    val bad: Color,
)

@Composable
private fun PeriodPicker(
    days: Int,
    onDays: (Int) -> Unit,
) {
    // the card's compact lengths ("7d"; Spanish "7 d"), like every row of lengths side by side (#181); spoken in words
    val resources = LocalContext.current.resources
    val words = remember(resources) { CardWords.of(resources).durations }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Report.DAYS.forEachIndexed { i, d ->
            val spoken = pluralStringResource(R.plurals.report_days, d, d)
            SegmentedButton(
                selected = d == days,
                onClick = { if (d != days) onDays(d) },
                shape = SegmentedButtonDefaults.itemShape(i, Report.DAYS.size),
                modifier = Modifier.semantics { contentDescription = spoken },
                icon = {},
            ) { Text(Durations.whole(d * 1440L, words), maxLines = 1) }
        }
    }
}

/** Time in ranges: a stacked bar (high on top, like the clinic report) beside each range's share and goal. */
@Composable
private fun Ranges(
    m: GlucoseMetrics,
    b: Bands,
    palette: GraphPalette,
    tone: GoalTone,
    judged: Boolean,
) {
    val reduced = LocalReducedMotion.current
    val order = listOf(Band.VERY_HIGH, Band.HIGH, Band.TARGET, Band.TIGHT, Band.LOW, Band.VERY_LOW)
    val shares =
        order.map { band ->
            val target = m.tir.share(band).toFloat()
            animateFloatAsState(target, if (reduced) snap() else spring(stiffness = 300f), label = "share").value
        }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(Modifier.width(24.dp).fillMaxHeight()) {
            val gap = 2.dp.toPx()
            val total = shares.sum().coerceAtLeast(1e-6f)
            val usable = size.height - gap * (shares.count { it > 0.001f } - 1).coerceAtLeast(0)
            var y = 0f
            order.forEachIndexed { i, band ->
                val h = shares[i] / total * usable
                if (h <= 0.5f) return@forEachIndexed
                drawRect(Color(palette.of(band)), Offset(0f, y), Size(size.width, h))
                y += h + gap
            }
        }
        // the ranges in the person's unit, a limit in the range beyond it ("180–249 mg/dL", "10,0–13,8 mmol/L")
        val unit = LocalGlucoseUnit.current
        val locale = LocalConfiguration.current.locales[0]

        fun n(mgdl: Int) = unit.text(mgdl, locale)

        fun span(band: Band) =
            b.span(band).let { (lo, hi) ->
                when {
                    lo == null -> "≤ ${n(hi!!)}"
                    hi == null -> "≥ ${n(lo)}"
                    else -> "${n(lo)}–${n(hi)}"
                }
            }
        val sym = unit.symbol
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RangeRow(
                stringResource(R.string.report_very_high),
                "${span(Band.VERY_HIGH)} $sym",
                m.tir.veryHigh,
                Goal.VERY_HIGH,
                tone,
                judged = judged,
            )
            RangeRow(stringResource(R.string.report_high), "${span(Band.HIGH)} $sym", m.tir.high, null, tone, judged = judged)
            RangeRow(
                stringResource(R.string.report_above),
                stringResource(R.string.report_above_detail),
                m.tir.above,
                Goal.ABOVE,
                tone,
                strong = true,
                judged = judged,
            )
            HorizontalDivider()
            RangeRow(
                stringResource(R.string.report_in_range),
                "${n(b.low)}–${n(b.high - 1)} $sym",
                m.tir.inRange,
                Goal.IN_RANGE,
                tone,
                strong = true,
                judged = judged,
            )
            RangeRow(
                stringResource(R.string.report_very_good),
                stringResource(R.string.report_very_good_detail, span(Band.TIGHT), sym),
                m.tir.tight,
                null,
                tone,
                judged = judged,
            )
            HorizontalDivider()
            RangeRow(stringResource(R.string.report_low), "${span(Band.LOW)} $sym", m.tir.low, null, tone, judged = judged)
            RangeRow(
                stringResource(R.string.report_very_low),
                "${span(Band.VERY_LOW)} $sym",
                m.tir.veryLow,
                Goal.VERY_LOW,
                tone,
                judged = judged,
            )
            RangeRow(
                stringResource(R.string.report_below),
                stringResource(R.string.report_below_detail),
                m.tir.below,
                Goal.BELOW,
                tone,
                strong = true,
                judged = judged,
            )
        }
    }
}

@Composable
private fun goalWords(met: Boolean) = stringResource(if (met) R.string.report_goal_met else R.string.report_goal_missed)

/** One range (or a group's total): name and mg/dL, its share and its goal when it has one; TalkBack reads it as one line. */
@Composable
private fun RangeRow(
    name: String,
    detail: String,
    share: Double,
    goal: Goal?,
    tone: GoalTone,
    strong: Boolean = false,
    judged: Boolean = true,
) {
    val number = "${ShareText.of(share, goal)} %"
    val met = goal?.metShare(share)?.takeIf { judged }
    val goalText = goal?.let { stringResource(R.string.report_goal, it.text) }
    val spoken = listOfNotNull(name, detail, number, goalText, met?.let { goalWords(it) }).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (goalText != null) GoalChip(goalText, met, tone, Modifier.padding(top = 2.dp))
        }
        Text(
            number,
            style = if (strong) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
            fontWeight = if (strong) FontWeight.Bold else FontWeight.SemiBold,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.widthIn(min = 64.dp),
        )
    }
}

@Composable
private fun MetricRow(
    name: String,
    value: String,
    goals: List<String>,
    met: Boolean?,
    tone: GoalTone,
    caption: String? = null,
) {
    val goalTexts = goals.map { stringResource(R.string.report_goal, it) }
    val spoken = (listOfNotNull(name, value) + goalTexts + listOfNotNull(met?.let { goalWords(it) })).joinToString(", ")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // the gap keeps a two-line caption (GMI) off the value
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(name)
                caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { goalTexts.forEach { GoalChip(it, met, tone) } }
    }
}

@Composable
private fun GoalChip(
    text: String,
    met: Boolean?,
    tone: GoalTone,
    modifier: Modifier = Modifier,
) {
    // no verdict (too little data): the goal alone, in the secondary text's colour
    val c =
        when (met) {
            true -> tone.good
            false -> tone.bad
            null -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Row(
        modifier.background(c.copy(alpha = 0.16f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (met == true) {
            Icon(
                painterResource(R.drawable.home_ic_check),
                contentDescription = null,
                tint = c,
                modifier = Modifier.padding(end = 2.dp).size(12.dp),
            )
        }
        Text(text, style = MaterialTheme.typography.labelSmall, color = c)
    }
}
