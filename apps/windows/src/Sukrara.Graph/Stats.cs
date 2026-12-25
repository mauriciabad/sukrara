// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Graph;

/// <summary>Time in range and time at level (Stats.swift).</summary>
static class GlucoseStats
{
    public const double MaxGap = 15 * 60;
    public const int MinMg = 20, MaxMg = 450;
    static readonly int bandCount = Enum.GetValues<Band>().Length;

    /// <summary>Readings in [from, to + 30 s), sorted, deduplicated (±30 s, the later one wins). A sorted history (the
    /// store's order) is cut by binary search, so a scrolled chart over weeks of readings only touches its window each
    /// frame.</summary>
    public static List<GraphReading> Window(IReadOnlyList<GraphReading> all, double from, double to)
    {
        var sorted = true;
        for (var i = 1; i < all.Count && sorted; i++) sorted = all[i - 1].T <= all[i].T;
        int LowerBound(double t)
        {
            int lo = 0, hi = all.Count;
            while (lo < hi)
            {
                var m = (lo + hi) / 2;
                if (all[m].T < t) lo = m + 1; else hi = m;
            }
            return lo;
        }
        var src = all;
        int first = 0, end;
        if (sorted)
        {
            (first, end) = (LowerBound(from), LowerBound(to + 30));
        }
        else
        {
            src = [.. all.Where(r => r.T >= from && r.T < to + 30).OrderBy(r => r.T)];
            end = src.Count;
        }
        var window = new List<GraphReading>(Math.Max(0, end - first));
        for (var i = first; i < end; i++)
        {
            var r = src[i];
            if (window.Count > 0 && r.T - window[^1].T < 30) window[^1] = r; else window.Add(r);
        }
        return window;
    }

    /// <summary>Seconds each reading stands for: until the next one (≤ 15 min); the last one the spacing just before it
    /// (1 s…15 min, 60 s if it's alone), at most until <paramref name="to"/>, at least 1 s.</summary>
    public static double[] Weights(IReadOnlyList<GraphReading> rs, double to)
    {
        var n = rs.Count;
        var w = new double[n];
        if (n == 0) return w;
        var before = n > 1 ? Math.Min(Math.Max(rs[n - 1].T - rs[n - 2].T, 1), MaxGap) : 60;
        for (var i = 0; i < n - 1; i++) w[i] = Math.Min(rs[i + 1].T - rs[i].T, MaxGap);
        w[n - 1] = Math.Max(1, Math.Min(before, Math.Max(0, to - rs[n - 1].T)));
        return w;
    }

    public static TimeInRange TimeInRange(IReadOnlyList<GraphReading> all, double from, double to, Bands bands)
    {
        var rs = Window(all, from, to);
        return TimeInRange(rs, Weights(rs, to), to - from, bands);
    }

    /// <summary>The same over readings already cut to their window of <paramref name="length"/> seconds, with their
    /// weights. </summary>
    public static TimeInRange TimeInRange(IReadOnlyList<GraphReading> rs, double[] w, double length, Bands bands)
    {
        var sum = new double[bandCount];
        for (var i = 0; i < rs.Count; i++) sum[(int)bands.Of(rs[i].Sgv)] += w[i];
        double total = 0;
        foreach (var s in sum) total += s;
        if (total <= 0) return new TimeInRange();
        return new TimeInRange(
            sum[0] / total, sum[1] / total, sum[2] / total, sum[3] / total, sum[4] / total, sum[5] / total,
            Coverage: Math.Min(1, total / length));
    }

    /// <summary>The distribution beside the graph ("time at level, band-exact"): between two readings ≤ 15 min apart
    /// glucose is taken to move linearly, so their time is spread over every level passed; lightly smoothed (σ 4
    /// mg/dL), then each band rescaled so its area equals its time share. Index = mg/dL − MinMg; sums to 1.</summary>
    public static double[] TimeAtLevel(
        IReadOnlyList<GraphReading> all, double from, double to, Bands bands, TimeInRange tir)
    {
        var n = MaxMg - MinMg + 1;
        var rs = Window(all, from, to);
        if (rs.Count == 0) return new double[n];
        var d = Smooth(Occupation(rs), 4);
        double s = 0;
        foreach (var x in d) s += x;
        if (s > 0) for (var i = 0; i < n; i++) d[i] /= s;
        // each band's area, then each level scaled to its band's share (no per-band lists: a scrolled chart does this
        // every frame)
        var area = new double[bandCount];
        for (var i = 0; i < n; i++) area[(int)bands.Of(MinMg + i)] += d[i];
        for (var i = 0; i < n; i++)
        {
            var band = bands.Of(MinMg + i);
            if (area[(int)band] > 0) d[i] *= tir.Share(band) / area[(int)band];
        }
        return d;
    }

    static double[] Occupation(List<GraphReading> rs)
    {
        var levels = new double[MaxMg - MinMg + 1];
        void Add(int mg, double seconds)
        {
            if (mg >= MinMg && mg <= MaxMg) levels[mg - MinMg] += seconds;
        }
        for (var i = 0; i < rs.Count - 1; i++)
        {
            GraphReading a = rs[i], c = rs[i + 1];
            var dt = c.T - a.T;
            if (dt <= 0 || dt > MaxGap)
            {
                Add(a.Sgv, 60);
                continue;
            }
            int lo = Math.Min(a.Sgv, c.Sgv), hi = Math.Max(a.Sgv, c.Sgv);
            for (var g = lo; g <= hi; g++) Add(g, dt / (hi - lo + 1));
        }
        Add(rs[^1].Sgv, 60);
        return levels;
    }

    static double[] Smooth(double[] d, double s)
    {
        var r = (int)(3 * s);
        var k = new double[2 * r + 1];
        for (var i = 0; i < k.Length; i++)
        {
            var z = (i - r) / s;
            k[i] = Math.Exp(-0.5 * z * z);
        }
        var smooth = new double[d.Length];
        for (var i = 0; i < d.Length; i++)
        {
            double acc = 0, ws = 0;
            for (var j = -r; j <= r; j++)
            {
                var ii = i + j;
                if (ii < 0 || ii >= d.Length) continue;
                acc += d[ii] * k[j + r];
                ws += k[j + r];
            }
            smooth[i] = acc / ws;
        }
        return smooth;
    }
}
