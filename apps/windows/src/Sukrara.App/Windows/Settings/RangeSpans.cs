// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The whole mg/dL values a limit makes count, as a range or alert row says them under its number ("Low: 56–69
/// mg/dL", "In range: 70–179 mg/dL"; the Mac's and Android's RangeSpans are the same). The low limit is the first value in
/// range (low is strictly below it), every other limit the first value of the range it names (very low at or below it, the
/// highs at or above it; SPEC §1, contracts/graph/range/bands.json), so the number alone decides: nothing to choose.
/// </summary>
static class RangeSpans
{
    public enum Name { VeryLow, Low, Tight, InRange, High, VeryHigh, ExtremelyHigh }

    /// <summary>One range: its name and its lowest and highest values (null = open-ended).</summary>
    public sealed record Span(Name Name, int? Lo, int? Hi);

    /// <summary>The ranges the Ranges limit <paramref name="index"/> sets (very low, low, very good, high, very high,
    /// extremely high): its own range, and in range for the low and high limits that bound it.</summary>
    public static ValueList<Span> OfBand(Bands b, int index)
    {
        var inRange = new Span(Name.InRange, b.Low, b.High - 1);
        return index switch
        {
            0 => [new Span(Name.VeryLow, null, b.VeryLow)],
            1 => [new Span(Name.Low, b.VeryLow + 1, b.Low - 1), inRange],
            2 => [new Span(Name.Tight, b.Low, Math.Min(b.Tight, b.High - 1))],
            3 => [new Span(Name.High, b.High, b.VeryHigh - 1), inRange],
            4 => [new Span(Name.VeryHigh, b.VeryHigh, b.ExtremelyHigh - 1)],
            _ => [new Span(Name.ExtremelyHigh, b.ExtremelyHigh, null)],
        };
    }

    /// <summary><paramref name="b"/> with its limit <paramref name="index"/> set to <paramref name="v"/>: what the row being
    /// changed would make.</summary>
    public static Bands Replacing(Bands b, int index, double v)
    {
        var x = Num.Int(v);
        return index switch
        {
            0 => b with { VeryLow = x },
            1 => b with { Low = x },
            2 => b with { Tight = x },
            3 => b with { High = x },
            4 => b with { VeryHigh = x },
            _ => b with { ExtremelyHigh = x },
        };
    }

    /// <summary>The values <paramref name="kind"/> alerts at under <paramref name="rule"/> (the kinds turned on bound each
    /// other; <paramref name="kind"/> counts as on, it is the one being set) and, for low and high, the values no level alert
    /// matches. Empty for a kind without a glucose range.</summary>
    public static ValueList<Span> OfAlert(AlertKind kind, Func<AlertKind, AlertRule> rule)
    {
        bool On(AlertKind k) => k == kind || rule(k).On;
        int Th(AlertKind k) => (int)rule(k).Threshold;
        // the first value no low matches: low's own limit (70), one above very low's (56) when low is off
        int InFrom(AlertKind k) => k == AlertKind.Low ? Th(k) : Th(k) + 1;
        int? lo = Highest(new[] { AlertKind.VeryLow, AlertKind.Low }.Where(On).Select(InFrom));
        var inRange = new Span(
            Name.InRange, lo, Below(AlertKind.High, AlertKind.VeryHigh, AlertKind.ExtremelyHigh));
        // the next kind on the way out bounds this one: low above very low, high under very high …
        int? Below(params AlertKind[] kinds) => Lowest(kinds.Where(On).Select(Th)) - 1;
        return kind switch
        {
            AlertKind.VeryLow => [new Span(Name.VeryLow, null, Th(kind))],
            AlertKind.Low =>
                [new Span(Name.Low, On(AlertKind.VeryLow) ? Th(AlertKind.VeryLow) + 1 : null, Th(kind) - 1), inRange],
            AlertKind.High =>
                [new Span(Name.High, Th(kind), Below(AlertKind.VeryHigh, AlertKind.ExtremelyHigh)), inRange],
            AlertKind.VeryHigh => [new Span(Name.VeryHigh, Th(kind), Below(AlertKind.ExtremelyHigh))],
            AlertKind.ExtremelyHigh => [new Span(Name.ExtremelyHigh, Th(kind), null)],
            _ => [],
        };
    }

    static int? Highest(IEnumerable<int> values) => values.Select(v => (int?)v).Max();
    static int? Lowest(IEnumerable<int> values) => values.Select(v => (int?)v).Min();

    /// <summary>One line per span that isn't empty, in <paramref name="unit"/>: "Low: 56–69 mg/dL", "Very low: up to 55
    /// mg/dL", "Extremely high: from 300 mg/dL"; null when there's nothing to say.</summary>
    public static string? Text(ValueList<Span> spans, GlucoseUnit unit)
    {
        string[] lines = [.. spans.Select(s => Line(s, unit)).OfType<string>()];
        return lines.Length == 0 ? null : string.Join("\n", lines);
    }

    static string? Line(Span s, GlucoseUnit unit)
    {
        var (name, symbol) = (Text(s.Name), unit.Symbol);
        return (s.Lo, s.Hi) switch
        {
            (null, null) => null,
            (null, { } hi) => L10n.F($"{name}: up to {unit.Format(hi)} {symbol}"),
            ({ } lo, null) => L10n.F($"{name}: from {unit.Format(lo)} {symbol}"),
            ({ } lo, { } hi) when lo > hi => null,
            ({ } lo, { } hi) when lo == hi => L10n.F($"{name}: {unit.Format(lo)} {symbol}"),
            ({ } lo, { } hi) => L10n.F($"{name}: {unit.Format(lo)}–{unit.Format(hi)} {symbol}"),
        };
    }

    static string Text(Name n) => n switch
    {
        Name.VeryLow => L10n.T("Very low"),
        Name.Low => L10n.T("Low"),
        Name.Tight => L10n.T("Very good"),
        Name.InRange => L10n.T("In range"),
        Name.High => L10n.T("High"),
        Name.VeryHigh => L10n.T("Very high"),
        _ => L10n.T("Extremely high"),
    };
}
