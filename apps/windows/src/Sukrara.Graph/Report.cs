// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The doctor's report for the last <c>Days</c> (LibreView's AGP page, Android's ReportCard; Report.swift):
/// time in the five ranges with each share's consensus goal, average glucose, GMI, variability (CV) and the share of
/// the window with sensor data. Every number and its text comes from here (<c>GlucoseMetrics</c>, <c>ShareText</c>,
/// <c>Goal</c>); the window only lays it out. The periods and the window: contracts/graph/report/report.json (Android's
/// <c>Report</c> the same). </summary>
public sealed record GlucoseReport
{
    /// <summary>The report's periods (days), the window's segmented control (90: the longest, what the app holds in
    /// memory). </summary>
    public static readonly ValueList<int> Periods = [1, 7, 14, 30, 90];
    public const int DefaultDays = 14;
    /// <summary>A period ends at now rounded down to this: the report is counted again every 5 minutes, not every
    /// reading. </summary>
    public const double Step = 300;

    /// <summary>Where a period counted at <paramref name="now"/> ends (epoch s).</summary>
    public static double End(double now) => Math.Floor(now / Step) * Step;

    /// <summary>The lines of the time-in-ranges table.</summary>
    public enum RowKind { VeryHigh, High, Above, Target, Tight, Low, VeryLow, Below }

    /// <summary>One line of the time-in-ranges table, high on top.</summary>
    /// <param name="Range">The range in the user's unit ("≥ 250", "180–249"); empty for the group totals.</param>
    /// <param name="Share">The share as a percentage's number ("64", "5.2"), without "%".</param>
    /// <param name="Goal">The goal ("&lt; 5%") and whether it's met; null for rows without a goal.</param>
    /// <param name="Strong">A group total (above / target / below): bold.</param>
    public sealed record Row(RowKind Kind, string Range, string Share, string? Goal, bool? Met, bool Strong);

    /// <summary>A piece of the stacked bar, very high on top: its band and share (0…1).</summary>
    public sealed record BarPiece(Band Band, double Share);

    /// <summary>A summary number with its goal: average glucose, GMI, CV; <c>Met</c> null = no verdict (too little
    /// data). </summary>
    public sealed record Metric(string Value, string Goal, bool? Met);

    public required int Days { get; init; }
    /// <summary>No reading in the window.</summary>
    public required bool Empty { get; init; }
    /// <summary>"86": the share of the window with sensor data, as a percentage's number.</summary>
    public required string Coverage { get; init; }
    /// <summary>How loudly the report says the window lacks data.</summary>
    public required CoverageNote Note { get; init; }
    /// <summary>Less than 70 % of the window has data: the numbers aren't representative.</summary>
    public bool LowCoverage => Note != CoverageNote.None;
    public required ValueList<Row> Rows { get; init; }
    public required ValueList<BarPiece> Bar { get; init; }
    public required Metric Average { get; init; }
    public required Metric Gmi { get; init; }
    public required Metric Cv { get; init; }

    /// <summary>The report over <paramref name="readings"/> for the <paramref name="days"/> before
    /// <paramref name="now"/>, with the user's ranges and unit.</summary>
    public static GlucoseReport Of(
        IReadOnlyList<GraphReading> readings, int days, double now, GraphConfig config, GlucoseUnit unit)
    {
        var b = config.Bands.Sane();
        var to = End(now);
        var m = GlucoseMetrics.Of(readings, to - days * 86400.0, to, b);
        var t = m.Tir;
        // every number in the card's language, like the values: "5,2", "6,8 %" in Spanish
        var locale = CardWords.Current.Locale;
        string U(int mg) => unit.CardText(mg);
        // a band's whole values, a limit in the range beyond it ("180–249", "≥ 250"; Android ReportCard the same)
        string Span(Band band) => b.Span(band) switch
        {
            (null, { } hi) => $"≤ {U(hi)}",
            ({ } lo, null) => $"≥ {U(lo)}",
            ({ } lo, { } hi) => $"{U(lo)}–{U(hi)}",
            _ => "",
        };
        var note = CoverageNote.Of(m);
        // under a quarter of the window the goals get no verdict (no check, no colour): too little to judge
        var judged = note != CoverageNote.Strong;
        Row Line(RowKind kind, string range, double share, Goal? goal = null, bool strong = false) => new(
            kind, range, ShareText.Of(share, goal, locale), goal?.Text(), judged ? goal?.MetShare(share) : null, strong);
        bool? Verdict(Goal goal) => judged ? goal.Met(m) : null;
        return new GlucoseReport
        {
            Days = days,
            Empty = m.Empty,
            Coverage = ShareText.Coverage(t.Coverage, locale),
            Note = note,
            Rows =
            [
                Line(RowKind.VeryHigh, Span(Band.VeryHigh), t.VeryHigh, Goal.VeryHigh),
                Line(RowKind.High, Span(Band.High), t.High),
                Line(RowKind.Above, "", t.Above, Goal.Above, strong: true),
                Line(RowKind.Target, $"{U(b.Low)}–{U(b.High - 1)}", t.InRange, Goal.InRange, strong: true),
                Line(RowKind.Tight, Span(Band.Tight), t.Tight),
                Line(RowKind.Low, Span(Band.Low), t.Low),
                Line(RowKind.VeryLow, Span(Band.VeryLow), t.VeryLow, Goal.VeryLow),
                Line(RowKind.Below, "", t.Below, Goal.Below, strong: true),
            ],
            Bar = new[] { Band.VeryHigh, Band.High, Band.Target, Band.Tight, Band.Low, Band.VeryLow }
                .Select(band => new BarPiece(band, t.Share(band))).Where(p => p.Share > 0).ToValueList(),
            Average = new Metric(
                $"{U(Num.Int(m.Mean))} {unit.Symbol}",
                unit == GlucoseUnit.Mgdl ? Goal.Average.Text() : $"< {U(154)} {unit.Symbol}", Verdict(Goal.Average)),
            Gmi = new Metric(
                $"{m.Gmi.ToString("F1", locale)} %  ·  {Num.Int(m.GmiMmolMol).ToString(CultureInfo.InvariantCulture)} mmol/mol",
                Goal.Gmi.Text() + " · < 53", Verdict(Goal.Gmi)),
            Cv = new Metric($"{m.Cv.ToString("F1", locale)} %", Goal.Cv.Text(), Verdict(Goal.Cv)),
        };
    }

    /// <summary>A band's colour on the card's palette (the bar).</summary>
    public static Color Color(Band band, bool dark) => GraphPalette.Of(dark).Of(band);
}

/// <summary>How loudly the report says its period lacks data, by the share of it with data (contracts/graph/report
/// <c>notes</c>, the reasons there): none from 70 % (the consensus), quiet from 50 %, clear from 25 %, strong under a
/// quarter (a metric beside the value isn't even drawn then: the goals get no verdict). Android's <c>CoverageNote</c>,
/// Mac <c>GlucoseReport.CoverageNote</c>.</summary>
public enum CoverageNote { None, Quiet, Clear, Strong }

public static class CoverageNotes
{
    /// <summary>The share of the period with data from which this note applies.</summary>
    public static double From(this CoverageNote note) => note switch
    {
        CoverageNote.None => Goal.MinCoverage,
        CoverageNote.Quiet => 0.5,
        CoverageNote.Clear => 0.25,
        _ => 0,
    };

    extension(CoverageNote)
    {
        internal static CoverageNote Of(GlucoseMetrics m) =>
            m.Empty ? CoverageNote.None : CoverageNote.AllCases.First(n => m.Tir.Coverage >= n.From());
    }
}
