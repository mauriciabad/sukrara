// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>How the trend is worked out (contracts/trend, #204). <c>TrendSetting.Own</c> are a person's choices
/// (<c>glucose.trend</c>, mirrored from the wearer as <c>graph.trend</c>); <c>Pump</c>, the pump's own arrow as it
/// shows it, is never stored: it is what <i>Same as your pump</i> and <i>By your pump</i> come to
/// (<c>TrendSame.Use</c>, #289). </summary>
public enum TrendSetting
{
    /// <summary>From the readings, weighted over about 2 minutes.</summary>
    Quick,
    /// <summary>From the readings, about 3 minutes.</summary>
    Balanced,
    /// <summary>From the readings, about 5 minutes.</summary>
    Smooth,
    /// <summary>The rate that comes with each reading (<i>By your pump</i> with a pump that sends its arrow, else <i>By
    /// your sensor</i>).</summary>
    Sensor,
    /// <summary>The pump's own arrow.</summary>
    Pump,
}

/// <summary><i>Same as your pump</i> / <i>Same as your sensor's app</i> (<c>glucose.trendSame</c>, mirrored, #315): the
/// parent of how the trend is calculated and of how the arrow looks. While it is on, both are the pump's or the
/// sensor's app's; off, the person's own choices count.</summary>
public enum TrendSame
{
    /// <summary>Not chosen: on with a pump that sends its arrow (<see cref="PumpArrows"/>), else off.</summary>
    Auto,
    On,
    Off,
}

public static class TrendSettings
{
    static readonly ValueList<TrendSetting> own =
        [TrendSetting.Quick, TrendSetting.Balanced, TrendSetting.Smooth, TrendSetting.Sensor];

    extension(TrendSetting setting)
    {
        /// <summary>The weighting τ of a trend from the readings (s); null = the reading's own rate.</summary>
        public double? Tau => setting switch
        {
            TrendSetting.Quick => 120,
            TrendSetting.Balanced => 180,
            TrendSetting.Smooth => 300,
            _ => null,
        };

        /// <summary><i>How the trend is calculated</i>, in the page's order: the stored values.</summary>
        public static ValueList<TrendSetting> Own => own;

        /// <summary>The choice until the person makes one, the recommended one; and what stands in for a rate that
        /// doesn't arrive.</summary>
        public static TrendSetting OwnStandard => TrendSetting.Balanced;

        /// <summary>A stored or received choice; anything else is the one to start with.</summary>
        public static TrendSetting FromStored(string? stored) =>
            TrendSetting.FromRawValue(stored) is { } s && own.Contains(s) ? s : TrendSetting.OwnStandard;
    }
}

public static class TrendSames
{
    extension(TrendSame same)
    {
        public static TrendSame FromStored(string? stored) => TrendSame.FromRawValue(stored) ?? TrendSame.Auto;

        /// <summary>Whether it is on; <paramref name="pump"/>: the readings come from a pump that sends its own arrow.
        /// </summary>
        public bool IsOn(bool pump) => same == TrendSame.On || same == TrendSame.Auto && pump;

        /// <summary>What every arrow is worked out with, <paramref name="own"/> being the person's choice. While it is
        /// on, a reading without a rate of its own takes the person's own calculation (never no trend because the
        /// source sends none: the arrow and the fast alerts need one).</summary>
        public TrendUse Use(TrendSetting own, bool pump)
        {
            if (same.IsOn(pump))
                return new TrendUse(
                    pump ? TrendSetting.Pump : TrendSetting.Sensor, own.Tau == null ? TrendSetting.OwnStandard : own);
            return own == TrendSetting.Sensor && pump
                ? new TrendUse(TrendSetting.Pump, TrendSetting.OwnStandard) : new TrendUse(own);
        }
    }
}

/// <summary>The trend in use (<c>TrendSame.Use</c>): <paramref name="Setting"/>, and for a reading without a rate of
/// its own
/// <paramref name="Otherwise"/>, the calculation from the readings that stands in (null = none does: <i>By your
/// sensor</i> chosen by itself says no trend then).</summary>
public sealed record TrendUse(TrendSetting Setting, TrendSetting? Otherwise = null);

/// <summary>Where a reading's trend came from: the readings, the sensor's own rate, or the pump's own arrow (#289).
/// </summary>
public enum TrendFrom { Readings, Sensor, Pump }

/// <summary>Whether the readings come from a pump that sends its own arrow as their sensor rate (#289, docs/51 D3):
/// this PC reads a MiniMed (CareLink), or follows a Sukrara whose wearer's source says it does (the source status's
/// <c>src</c>). What <i>Same as your pump</i> and <i>By your pump</i> go by.</summary>
public static class PumpArrows
{
    /// <summary>The status <c>src</c> of a MiniMed wearer (contracts/sources/sources.json).</summary>
    public const string MiniMedSource = "miniMed";

    /// <summary><paramref name="miniMed"/>: this PC reads a MiniMed; <paramref name="wearer"/>: the followed wearer's
    /// source status <c>src</c> (null: not following).</summary>
    public static bool Of(bool miniMed, string? wearer) => miniMed || wearer == MiniMedSource;
}

/// <summary>A reading's trend (contracts/trend): the rate (mg/dL/min) every arrow and word shows, its text band (-3 …
/// 3, with hysteresis; ±3 only once held), where it came from, and <paramref name="Held"/>: what the falling / rising
/// fast alerts judge (the rate past their threshold for 5 min, null when it can't be told).</summary>
public sealed record ReadingTrend(double Rate, int Band, TrendFrom From, double? Held);

/// <summary>A reading the #193 quiets judge (<c>TrendRate.Clear</c>): when and mg/dL.</summary>
public interface TrendSample
{
    DateTimeOffset At { get; }
    double Mgdl { get; }
}

/// <summary>THE trend (contracts/trend, docs/34-trend.md, #204): the one place that works out where glucose is heading,
/// for every reading at its own time from the readings at or before it, the same number for number in every app (all
/// run contracts/trend). <c>Annotate</c> is called at one place (the app's model); every arrow, word, alert and output
/// reads the reading's <c>Trend</c>. The sensor's own rate (<c>Reading.SensorRate</c>) is only the fallback.</summary>
public static class TrendRate
{
    /// <summary><paramref name="r"/> with the trend the logic worked out for it by this same rule, in its own process
    /// (docs/67): it is never worked out twice.</summary>
    public static Reading WithTrend(
        this Reading r, double? rate, int? band, TrendFrom from, double? held = null) =>
        r with { Trend = rate is { } known ? new(known, band ?? PlainBand(known), from, held) : null };

    /// <summary>The window: the readings of the last 5 τ.</summary>
    public const double WindowTaus = 5.0;
    /// <summary>At least two readings ...</summary>
    public const int MinReadings = 2;
    /// <summary>... spanning at least 3 min.</summary>
    public const double MinSpan = 180;
    /// <summary>A longer step between two readings starts over (2.5 readings of a 5-min sensor).</summary>
    public const double MaxStep = 750;
    /// <summary>A text band is left only once the rate is this far past its edge.</summary>
    public const double Hysteresis = 0.2;
    /// <summary>The drawn arrow is vertical from here, and doubles (band ±3).</summary>
    public const double FullScale = 3.0;
    /// <summary>The doubled arrow: the rate at least 3 at every reading of the last 2 min.</summary>
    public const double DoubleHold = 120;
    /// <summary>The fast alerts: the rate past their threshold at every reading of the last 5 min.</summary>
    public const double AlertHold = 300;

    /// <summary>One reading without a rate says nothing of its source: the last 3 h' do.</summary>
    public const double ArrivesWithin = 3 * 3600;

    /// <summary>Whether <paramref name="readings"/> come with a rate of their own (the sensor's, the pump's); none
    /// lately: nothing says they don't.</summary>
    public static bool Arrives(IEnumerable<Reading> readings, DateTimeOffset now)
    {
        var from = now.AddingTimeInterval(-ArrivesWithin);
        var any = false;
        foreach (var r in readings)
        {
            if (r.T < from) continue;
            if (r.SensorRate != null) return true;
            any = true;
        }
        return !any;
    }

    /// <summary><c>Annotate</c> with one way alone and nothing standing in for it.</summary>
    public static ValueList<Reading> Annotate(IReadOnlyList<Reading> readings, TrendSetting setting) =>
        Annotate(readings, new TrendUse(setting));

    /// <summary><paramref name="readings"/> sorted by time (stable), each with the trend of its own time as
    /// <paramref name="use"/> says; a reading of the same time as another: the last one given counts for the
    /// computation. <c>Pump</c>: a reading's sensor rate is the arrow its pump sent (<see cref="PumpArrows"/>), its
    /// trend at the band the pump shows (no hysteresis, no hold) and judged by the fast alerts as it is (#289). A
    /// reading without a rate of its own is worked out as <c>use.Otherwise</c>.</summary>
    public static ValueList<Reading> Annotate(IReadOnlyList<Reading> readings, TrendUse use)
    {
        if (readings.Count == 0) return [];
        var byTime = new Dictionary<double, Reading>();
        foreach (var r in readings) byTime[r.T.TimeIntervalSince1970] = r;
        double[] ts = [.. byTime.Keys.Order()];
        static double? Value(Reading r) => GlucoseRange.IsLo(r.Mgdl) || GlucoseRange.IsHi(r.Mgdl) ? null : r.Mgdl;
        var trends = Trends(ts, [.. ts.Select(t => Value(byTime[t]))], [.. ts.Select(t => byTime[t].SensorRate)], use);
        var at = new Dictionary<double, ReadingTrend?>(ts.Length);
        for (var i = 0; i < ts.Length; i++) at[ts[i]] = trends[i];
        return [.. readings.OrderBy(r => r.T).Select(r => r with { Trend = at[r.T.TimeIntervalSince1970] })];
    }

    /// <summary>The trend at each time of <paramref name="ts"/> (ascending, one per time): <paramref name="values"/>
    /// mg/dL (null = LO / HI), <paramref name="sensor"/> the readings' own rates. <c>Sensor</c> and <c>Pump</c> take
    /// that rate first, else the readings with <c>use.Otherwise</c>'s τ; the others the readings with their own τ, else
    /// that rate; else none; a LO / HI: none.</summary>
    public static ReadingTrend?[] Trends(
        IReadOnlyList<double> ts, IReadOnlyList<double?> values, IReadOnlyList<double?> sensor, TrendUse use)
    {
        TrendFrom? theirs = use.Setting switch
        {
            TrendSetting.Pump => TrendFrom.Pump,
            TrendSetting.Sensor => TrendFrom.Sensor,
            _ => null,
        };
        var tau = use.Setting.Tau ?? use.Otherwise?.Tau;
        var rates = new double?[ts.Count];
        var from = new TrendFrom[ts.Count];
        for (var i = 0; i < ts.Count; i++)
        {
            if (values[i] == null) continue;
            if (theirs is { } own && sensor[i] is { } s) (rates[i], from[i]) = (s, own);
            else if (tau is { } t && FromReadings(ts, values, i, t) is { } r) (rates[i], from[i]) = (r, TrendFrom.Readings);
            else if (sensor[i] is { } rate) (rates[i], from[i]) = (rate, TrendFrom.Sensor);
        }
        var bands = Bands(ts, rates, [.. from.Select((f, i) => rates[i] != null && f == TrendFrom.Pump)]);
        var trends = new ReadingTrend?[ts.Count];
        for (var i = 0; i < ts.Count; i++)
        {
            if (rates[i] is not { } r || bands[i] is not { } b) continue;
            // a rate that is the setting's own is judged as it is; one worked out, or standing in, is held
            trends[i] = new ReadingTrend(r, b, from[i], from[i] == theirs ? r : Held(ts, rates, i));
        }
        return trends;
    }

    /// <summary>The rate at <paramref name="i"/> from the readings at or before it, or null: walk back while readings
    /// are less than 5 τ older, stopping at a LO / HI or a step over 12.5 min; at least two readings spanning at least
    /// 3 min. </summary>
    internal static double? FromReadings(IReadOnlyList<double> ts, IReadOnlyList<double?> values, int i, double tau)
    {
        if (values[i] == null) return null;
        var t0 = ts[i];
        var j = i - 1;
        while (j >= 0)
        {
            if (t0 - ts[j] >= WindowTaus * tau || values[j] == null || ts[j + 1] - ts[j] > MaxStep) break;
            j--;
        }
        var first = j + 1;
        if (i - first + 1 < MinReadings || t0 - ts[first] < MinSpan) return null;
        var n = i - first + 1;
        return WeightedSlope(
            [.. Enumerable.Range(first, n).Select(k => ts[k])], [.. Enumerable.Range(first, n).Select(k => values[k]!.Value)],
            tau);
    }

    /// <summary>Least squares weighted <c>exp(−age / τ)</c>, mg/dL/min: time in s from the newest reading, sums oldest
    /// first, <c>Σw·(dt − t̄)·(v − v̄) × 60 / Σw·(dt − t̄)²</c>, t̄ and v̄ the weighted means (every app sums in the
    /// same order).</summary>
    public static double WeightedSlope(IReadOnlyList<double> ts, IReadOnlyList<double> values, double tau)
    {
        if (ts.Count == 0) return 0;
        var t0 = ts[^1];
        var ws = new double[ts.Count];
        double sw = 0, st = 0, sv = 0;
        for (var k = 0; k < ts.Count; k++)
        {
            ws[k] = Math.Exp(-(t0 - ts[k]) / tau);
            sw += ws[k];
            st += ws[k] * (ts[k] - t0);
            sv += ws[k] * values[k];
        }
        double mt = st / sw, mv = sv / sw, num = 0, den = 0;
        for (var k = 0; k < ts.Count; k++)
        {
            var dt = ts[k] - t0 - mt;
            num += ws[k] * dt * (values[k] - mv);
            den += ws[k] * dt * dt;
        }
        return den == 0 ? 0 : num * 60 / den;
    }

    /// <summary>Nightscout's direction bands ±1 / 2 / 3 (a boundary belongs to the steeper band): -3 … 3, with nothing
    /// before.</summary>
    public static int PlainBand(double rate)
    {
        var s = Math.Abs(rate) switch { >= 3 => 3, >= 2 => 2, >= 1 => 1, _ => 0 };
        return rate >= 0 ? s : -s;
    }

    /// <summary>The band with hysteresis: the previous band is left only once the rate is <see cref="Hysteresis"/> past
    /// its edge.</summary>
    internal static int BandH(double rate, int? prev)
    {
        var b = PlainBand(rate);
        if (prev is not { } p || b == p) return b;
        return b > p ? Math.Max(p, PlainBand(rate - Hysteresis)) : Math.Min(p, PlainBand(rate + Hysteresis));
    }

    /// <summary>The first index of the run from <paramref name="i"/> back to the first reading at or before <c>ts[i] −
    /// hold</c>, none more than 12.5 min after the one before it; null when the readings don't reach that far.
    /// </summary>
    internal static int? Back(IReadOnlyList<double> ts, int i, double hold)
    {
        var j = i;
        while (ts[i] - ts[j] < hold)
        {
            if (j == 0 || ts[j] - ts[j - 1] > MaxStep) return null;
            j--;
        }
        return j;
    }

    /// <summary>The text band at each time (ascending, one per time; null without a rate). The band before is
    /// remembered while readings follow within 12.5 min with a rate (else it starts fresh: the plain band); a band is
    /// left only once the rate is 0.2 past its edge. Band ±3 (the doubled arrow) is entered when the rate was at least
    /// 3 that way at every reading of the last 2 min (that hold is its way in, instead of the 0.2), and left with the
    /// 0.2.
    /// <paramref name="pumps"/>[i]: a pump's own arrow, its plain band as the pump shows it.</summary>
    public static int?[] Bands(IReadOnlyList<double> ts, IReadOnlyList<double?> rates, IReadOnlyList<bool>? pumps = null)
    {
        var bands = new int?[ts.Count];
        for (var i = 0; i < ts.Count; i++)
        {
            if (rates[i] is not { } r) continue;
            if (i < pumps?.Count && pumps[i])
            {
                bands[i] = PlainBand(r);
                continue;
            }
            var prev = i > 0 && ts[i] - ts[i - 1] <= MaxStep ? bands[i - 1] : null;
            var b = BandH(r, prev);
            if (prev is not { } p || Math.Abs(p) != 3 || p > 0 != r > 0)
            {
                var sign = r > 0 ? 1 : -1;
                var doubled = Back(ts, i, DoubleHold) is { } first
                    && Enumerable.Range(first, i - first + 1).All(k => rates[k] is { } x && sign * x >= FullScale);
                b = doubled ? 3 * sign : Math.Clamp(b, -2, 2);
            }
            bands[i] = b;
        }
        return bands;
    }

    /// <summary>What the fast alerts judge at <paramref name="i"/>: over the readings back to the first at or before 5
    /// min earlier (none more than 12.5 min after the one before), all with a rate, the one nearest zero when they
    /// agree in sign, 0 when they don't; null when they don't reach back 5 min or one has no rate.</summary>
    internal static double? Held(IReadOnlyList<double> ts, IReadOnlyList<double?> rates, int i)
    {
        if (Back(ts, i, AlertHold) is not { } first) return null;
        double min = double.PositiveInfinity, max = double.NegativeInfinity;
        for (var k = first; k <= i; k++)
        {
            if (rates[k] is not { } r) return null;
            min = Math.Min(min, r);
            max = Math.Max(max, r);
        }
        return min >= 0 ? min : max <= 0 ? max : 0;
    }

    /// <summary>What the sensor itself says at <paramref name="r"/> (its own rate, mg/dL/min): only for the Trend arrow
    /// page's preview, which shows it beside the trend in use.</summary>
    public static double? SensorSays(Reading r) => r.SensorRate;

    /// <summary>The drawn arrow's rotation in degrees: linear, 0° flat, ±90° from ±3 mg/dL/min (y-down: negative = up).
    /// </summary>
    public static double Deg(double rate) => -Math.Max(-1, Math.Min(1, rate / FullScale)) * 90 + 0;

    // the #193 quiets' clear move (contracts/alerts/SPEC.md §2 "Clear move in the readings")

    /// <summary>The window: the readings taken in the 5 minutes up to the newest one.</summary>
    public const double ClearWindow = 5 * 60;
    /// <summary>The newest reading may be this old: a held alert fires at most this long after the readings
    /// stop.</summary>
    public const double ClearMaxAge = 150;
    /// <summary>At least this many readings in the window ...</summary>
    public const int ClearMinReadings = 4;
    /// <summary>... spanning at least this long ...</summary>
    public const double ClearMinSpan = 3 * 60;
    /// <summary>... and none further than this after the one before (one missed reading of a 1-minute sensor, not two).
    /// </summary>
    public const double ClearMaxGap = 150;
    /// <summary>A step against the direction this big is still a Libre's reading noise; a bigger one is no
    /// trend.</summary>
    public const double ClearNoise = 1.0;
    /// <summary>The newest two readings each beyond every reading taken more than this before them: still
    /// moving.</summary>
    public const double ClearMoving = 90;
    /// <summary>The least-squares slope must be at least this steep (mg/dL/min).</summary>
    public const double ClearMinSlope = 0.5;

    /// <summary><paramref name="recent"/> (ascending by time) with <paramref name="r"/> in it, keeping only what a
    /// window can use: the readings taken within <see cref="ClearWindow"/> of the newest one; a reading of the same
    /// time replaces the one there.</summary>
    public static ValueList<S> Keep<S>(IEnumerable<S> recent, S r) where S : TrendSample
    {
        S[] all = [.. recent.Where(x => x.At != r.At).Append(r).OrderBy(x => x.At)];
        var newest = all[^1].At;
        return [.. all.Where(x => newest.TimeIntervalSince(x.At) < ClearWindow)];
    }

    /// <summary>The least-squares slope (mg/dL/min) of <paramref name="readings"/> (ascending by time, as <c>Keep</c>
    /// leaves them) when they show a clear move up (<paramref name="up"/>) or down at <paramref name="now"/>, else
    /// null: the window of the newest reading (at most <see cref="ClearMaxAge"/> old) has
    /// <see cref="ClearMinReadings"/> spanning <see cref="ClearMinSpan"/> without a gap over <see cref="ClearMaxGap"/>
    /// or a LO / HI, no step against the direction over <see cref="ClearNoise"/>, its newest two readings each beyond
    /// every reading <see cref="ClearMoving"/> older, and a slope of at least <see cref="ClearMinSlope"/> that
    /// way.</summary>
    public static double? Clear<S>(IReadOnlyList<S> readings, DateTimeOffset now, bool up) where S : TrendSample
    {
        if (readings.Count == 0) return null;
        var newest = readings[^1].At;
        if (now.TimeIntervalSince(newest) > ClearMaxAge) return null;
        S[] w = [.. readings.Where(r => newest.TimeIntervalSince(r.At) < ClearWindow && r.At <= newest)];
        if (w.Length < ClearMinReadings || newest.TimeIntervalSince(w[0].At) < ClearMinSpan) return null;
        if (w.Any(r => GlucoseRange.IsLo(r.Mgdl) || GlucoseRange.IsHi(r.Mgdl))) return null;
        var dir = up ? 1 : -1;
        for (var i = 1; i < w.Length; i++)
        {
            if (w[i].At.TimeIntervalSince(w[i - 1].At) > ClearMaxGap) return null;
            if (dir * (w[i].Mgdl - w[i - 1].Mgdl) < -ClearNoise) return null;
        }
        var stalled = w[^2..].Any(
            r => w.Any(x => r.At.TimeIntervalSince(x.At) > ClearMoving && dir * (r.Mgdl - x.Mgdl) <= 0));
        if (stalled) return null;
        var s = Slope(w);
        return dir * s >= ClearMinSlope ? s : null;
    }

    /// <summary>The least-squares slope of <paramref name="w"/> in mg/dL/min: time in seconds from the newest reading,
    /// summed oldest first, then <c>Σ(dt·dv) × 60 / Σdt²</c> (every app sums in the same order, so all get the same
    /// double). </summary>
    public static double Slope<S>(IReadOnlyList<S> w) where S : TrendSample
    {
        if (w.Count == 0) return 0;
        var t0 = w[^1].At;
        double st = 0, sv = 0;
        foreach (var r in w)
        {
            st += r.At.TimeIntervalSince(t0);
            sv += r.Mgdl;
        }
        double mt = st / w.Count, mv = sv / w.Count, num = 0, den = 0;
        foreach (var r in w)
        {
            var dt = r.At.TimeIntervalSince(t0) - mt;
            num += dt * (r.Mgdl - mv);
            den += dt * dt;
        }
        return den == 0 ? 0 : num * 60 / den;
    }
}
