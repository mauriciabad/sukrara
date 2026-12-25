// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>Which metrics stand beside the glucose and in what order (contracts/graph/pump/slots.json; README "The
/// metrics beside the glucose"; MetricPlaces.swift, MetricPlaces.kt the same): the one decision every card and Narrator
/// take. </summary>
static class MetricPlaces
{
    /// <summary>One thing shown: the metric at <c>I</c> of the metrics given, or the temporary one at <c>I</c> of those
    /// given.</summary>
    public readonly record struct Place(int I, bool Temporary);

    /// <summary>At most <paramref name="n"/> things from the main end outwards, and the main metric's index in them
    /// (null = no metric is left): the first <paramref name="n"/> metrics by rank (<paramref name="insulin"/>: is it
    /// active insulin?), then every temporary one by its priority (<paramref name="treatments"/>: is it the last
    /// treatment?) in a free place, else in the place of the lowest-ranked metric still there. Active insulin never
    /// gives way, and a treatment never takes the first metric's place. The main metric is the first still there; the
    /// temporary ones follow it, or go before it (<paramref name="before"/>), then the other metrics by rank.</summary>
    public static (ValueList<Place> Places, int? Main) Of(
        IReadOnlyList<bool> insulin, IReadOnlyList<bool> treatments, int n, bool before)
    {
        var room = Math.Max(0, n);
        var there = Enumerable.Range(0, Math.Min(insulin.Count, room)).ToList();
        var free = room - there.Count;
        var shown = new List<Place>();
        for (var i = 0; i < treatments.Count; i++)
        {
            if (free > 0)
            {
                free--;
            }
            else
            {
                var treatment = treatments[i];
                var given = there.FindLastIndex(m => !insulin[m] && !(treatment && m == 0));
                if (given < 0) continue;
                there.RemoveAt(given);
            }
            shown.Add(new Place(i, true));
        }
        var left = there.Select(i => new Place(i, false)).ToList();
        if (before) return ([.. shown, .. left], left.Count == 0 ? null : shown.Count);
        return ([.. left.Take(1), .. shown, .. left.Skip(1)], left.Count == 0 ? null : 0);
    }
}

/// <summary>How many metrics fit beside the glucose and at what share of their size (contracts/graph/layout/rules.json
/// <c>smaller</c>; MetricPlaces.kt <c>MetricRoom</c> the same).</summary>
static class MetricRoom
{
    /// <summary>The metrics take at most this share of the row, the glucose the rest.</summary>
    public const double Share = 0.55;
    /// <summary><i>Make them smaller</i> never goes under this share of the glucose's size: one fewer
    /// instead.</summary>
    public const double Min = 0.72;
    /// <summary>A metric is never smaller than this (pt).</summary>
    public const double MinSize = 30;

    /// <summary>Room for at most <paramref name="want"/> metrics of <paramref name="size"/>, <paramref name="gap"/>
    /// apart, in a row <paramref name="w"/> × <paramref name="h"/> (<paramref name="d"/> = px per pt) with the glucose
    /// (<paramref name="alone"/>: in a box of their own, without it), <paramref name="share"/> of it theirs.
    /// <paramref name="smaller"/> = <i>Make them smaller</i>; <paramref name="extra"/> = the laurels' room with n
    /// metrics, at full size.</summary>
    public static (int Count, double Scale) Of(
        double w, double h, double size, double gap, double d, int want, bool alone, bool smaller,
        GlucoseUnit unit = GlucoseUnit.Mgdl, double share = Share, Func<int, double>? extra = null)
    {
        if (size < MinSize * d || want < 1) return (0, 1);
        double Extra(int n) => extra?.Invoke(n) ?? 0;
        double Row(int n) => n == 0 ? 0 : n * size + (n - 1) * gap + Extra(n);
        var fit = Math.Min(Math.Max((int)((w * (alone ? 1 : share) + gap) / (size + gap)), 0), want);
        // in a box of their own every one fits whole, the laurels' room included
        if (alone) while (fit > 0 && Row(fit) > w + 0.5) fit--;
        if (!smaller || fit >= want) return (fit, 1);
        // the glucose as wide as with fewer metrics, at most the widest number at the row's height
        var glucose = alone ? 0 : Math.Min(Natural(h, unit), w - fit * (size + gap) - Extra(fit));
        for (var n = want; n > fit; n--)
        {
            var s = Math.Min(1, w / (glucose + Row(n) + (alone ? 0 : gap)));
            if (s >= Min - 1e-4 && size * s >= MinSize * d) return (n, s);
        }
        return (fit, 1);
    }

    /// <summary>The widest number with its trend's mark at the height <paramref name="h"/> (the value's text is 1.18 ×
    /// its box, the mark 0.62 of the text: <c>DrawValue</c>).</summary>
    static double Natural(double h, GlucoseUnit unit) =>
        h * 1.18 * (TextModel.Width(unit == GlucoseUnit.Mmol ? "88.8" : "888", 1) + 0.62 * 1.1);
}
