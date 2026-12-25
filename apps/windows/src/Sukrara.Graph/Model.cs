// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

// MARK: - Model (Model.swift)

/// <summary>The user's ranges, mg/dL (the owner, 2026-11-12: "the 70 is the threshold, but 70 itself is excluded from
/// the interval -> (70, 55) is low [55,-Infinity) is very low"): very low ≤ <c>VeryLow</c> &lt; low &lt; <c>Low</c> ≤
/// in range &lt; <c>High</c> ≤ high &lt; <c>VeryHigh</c> ≤ very high. The low limit is the first value in range, every
/// other limit the first value of the range beyond it; "very good" (tight) = from <c>Low</c> up to and including
/// <c>Tight</c>, inside in range. <c>ExtremelyHigh</c> (≥, like the extremely high alert) only colours the line and the
/// number; time in range counts it as very high (LibreView's five ranges). Every surface, statistic and word goes
/// through <see cref="Of"/> (contracts/graph/range/bands.json; Bands.kt on Android is the same).</summary>
public sealed record Bands(
    int VeryLow = 55, int Low = 70, int Tight = 140, int High = 180, int VeryHigh = 250, int ExtremelyHigh = 300)
{
    internal Band Of(double mgdl) =>
        mgdl <= VeryLow ? Band.VeryLow
        : mgdl < Low ? Band.Low
        : mgdl >= VeryHigh ? Band.VeryHigh
        : mgdl >= High ? Band.High
        : mgdl <= Tight ? Band.Tight
        : Band.Target;

    /// <summary>The whole mg/dL values <paramref name="band"/> holds, lowest and highest (null = open-ended), as the
    /// report writes them ("180–249", "≥ 250"); an empty band (very good reaching the high limit) gives lowest &gt;
    /// highest.</summary>
    internal (int? Lo, int? Hi) Span(Band band) => band switch
    {
        Band.VeryLow => (null, VeryLow),
        Band.Low => (VeryLow + 1, Low - 1),
        Band.Tight => (Low, Math.Min(Tight, High - 1)),
        Band.Target => (Math.Max(Tight + 1, Low), High - 1),
        Band.High => (High, VeryHigh - 1),
        _ => (VeryHigh, null),
    };

    /// <summary>Clamped so the order always holds.</summary>
    internal Bands Sane()
    {
        // as Swift's min(max(…)): the upper bound wins where the two cross
        static int Within(int x, int lo, int hi) => Math.Min(Math.Max(x, lo), hi);
        var l = Within(Low, 40, 120);
        var h = Within(High, l + 20, 300);
        var vh = Within(VeryHigh, h + 10, 400);
        return new Bands(
            VeryLow: Within(VeryLow, 30, l - 5), Low: l, Tight: Within(Tight, l + 10, h), High: h, VeryHigh: vh,
            ExtremelyHigh: Within(ExtremelyHigh, vh + 10, 450));
    }
}

/// <summary><c>Target</c> = in range but above the tight band; "in range" = tight + target; below = very low + low;
/// above = high + very high.</summary>
public enum Band { VeryLow, Low, Tight, Target, High, VeryHigh }

public enum TirRange
{
    [Raw("IN_RANGE")] InRange,
    [Raw("TIGHT")] Tight,
}

/// <summary>The bands' groups and names (Swift keeps them in the enum).</summary>
public static class BandNames
{
    static readonly string[] names = ["VERY_LOW", "LOW", "TIGHT", "TARGET", "HIGH", "VERY_HIGH"];

    /// <summary>0 = below range, 1 = in range, 2 = above.</summary>
    internal static int Group(this Band band) => band switch
    {
        Band.VeryLow or Band.Low => 0,
        Band.Tight or Band.Target => 1,
        _ => 2,
    };

    /// <summary>The Kotlin enum spelling (settings, <c>ringOrder</c>).</summary>
    internal static string Name(this Band band) => names[(int)band];

    /// <summary><c>Band(name:)</c>; null = no band's.</summary>
    internal static Band? Of(string name) => Array.IndexOf(names, name) is >= 0 and var i ? (Band)i : null;
}

public static class TirRanges
{
    public static string Raw(this TirRange r) => r.RawValue;
    public static TirRange? Of(string? raw) => TirRange.FromRawValue(raw);
}

/// <summary>The order of a ring's segments (Swift's <c>DEFAULT_RING_ORDER</c>, <c>parseRingOrder</c>,
/// <c>ringOrderText</c>).</summary>
public static class RingOrder
{
    /// <summary>The time-in-range ring's segments clockwise from 12 o'clock (the user's order): the good part first,
    /// then down through the lows and back up through the highs.</summary>
    public static readonly ValueList<Band> Default =
        [Band.Tight, Band.Target, Band.Low, Band.VeryLow, Band.High, Band.VeryHigh];

    /// <summary>"TIGHT,TARGET,…" with each of the six bands exactly once, else null.</summary>
    internal static ValueList<Band>? Parse(string text)
    {
        var o = text.Split(',').Select(s => BandNames.Of(s.Trim())).OfType<Band>().ToValueList();
        return o.Count == 6 && o.Distinct().Count() == 6 ? o : null;
    }

    internal static string Text(IEnumerable<Band> o) => string.Join(",", o.Select(b => b.Name()));
}

/// <summary>Share of time per band in a window (each reading stands for the time until the next one, capped at 15 min).
/// <c>Low</c> / <c>High</c> are the LOW / HIGH bands only; <c>Below</c> / <c>Above</c> include the very low / very high
/// ones.</summary>
internal sealed record TimeInRange(
    double VeryLow = 0, double Low = 0, double Tight = 0, double Target = 0, double High = 0, double VeryHigh = 0,
    double Coverage = 0)
{
    /// <summary>Exactly 1 when nothing is below or above (the sum of two shares can miss it; 100 % is the crown,
    /// <see cref="TirMark"/>).</summary>
    public double InRange => Below <= 0 && Above <= 0 && !Empty ? 1 : Tight + Target;
    public double Below => VeryLow + Low;
    public double Above => High + VeryHigh;
    public bool Empty => Coverage <= 0;

    public double Of(TirRange r) =>
        r == TirRange.InRange ? InRange : Below + Above + Target <= 0 && !Empty ? 1 : Tight;

    public double Share(Band b) => b switch
    {
        Band.VeryLow => VeryLow,
        Band.Low => Low,
        Band.Tight => Tight,
        Band.Target => Target,
        Band.High => High,
        _ => VeryHigh,
    };

    public static readonly TimeInRange None = new();
}

/// <summary>One reading for the graph: epoch seconds, mg/dL, and its trend (contracts/trend): the rate in mg/dL/min and
/// the text band the trend decided (hysteresis, the doubled arrow's hold).</summary>
/// <param name="Band">The trend's band (-3 … 3); null = the plain band of <c>Rate</c> (a reading with nothing before
/// it). </param>
/// <param name="Stale">The age (s) from which it is old, struck through (<c>Freshness.WithStale</c>: its source's
/// cadence and delay); null = 5 min.</param>
public sealed record GraphReading(double T, double V, double? Rate = null, int? Band = null, double? Stale = null)
{
    /// <summary>A stored reading with its trend (<c>TrendRate.Annotate</c> already ran: the app's model).</summary>
    public GraphReading(Reading r) : this(r.T.TimeIntervalSince1970, r.Mgdl, r.Trend?.Rate, r.Trend?.Band) { }

    public int Sgv => Num.Int(V);

    /// <summary>The band every arrow and word shows (null = no trend).</summary>
    public int? TrendBand => Rate is { } r ? Band ?? TrendRate.PlainBand(r) : null;

    /// <summary><c>Stale</c>, or 5 min.</summary>
    internal double StaleAge => Stale ?? Freshness.StaleS;
}

/// <summary>A treatment as the chart draws it (rapid | long | carbs | note).</summary>
/// <param name="Id">The treatment's id: the label layout's tie-break, and the key of
/// <c>CardAlerts.MuteEnds</c>.</param>
public sealed record GraphMark(double T, string K, double A, string N = "", string Id = "");
