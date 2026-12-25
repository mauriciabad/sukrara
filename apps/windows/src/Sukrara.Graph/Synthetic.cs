// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>A believable history (meals with bolus, dawn rise, an afternoon dip, noise), seeded: the same picture every
/// run. Port of the Android gallery's Synthetic (GraphGallery.kt), for widget previews and evidence renders.
/// Debug builds only (snapshots, previews in tests): never a value the release app shows.</summary>
public static class RealisticSynthetic
{
    public static ValueList<GraphReading> Readings(double until, int days)
    {
        var rng = new JavaRandom(16);
        var start = until - days * 86400.0;
        double Offset(double t) => TimeZoneInfo.Local.SecondsFromGMT(DateTimeOffset.FromTimeIntervalSince1970(t));
        var meals = new List<(double T, double Size, double Peak)>();
        var dips = new List<(double T, double Depth)>();
        for (var day = start - (start + Offset(start)) % 86400; day < until + 86400; day += 86400)
        {
            var off = Offset(day);
            double At(double h) => day + (long)(h * 3600) - off;
            meals.Add((At(8.0 + rng.Gauss() * 0.4), 45 + rng.Next() * 50, 45 + rng.Next() * 20));
            meals.Add((At(13.8 + rng.Gauss() * 0.5), 55 + rng.Next() * 75, 55 + rng.Next() * 25));
            meals.Add((At(20.6 + rng.Gauss() * 0.4), 50 + rng.Next() * 115, 60 + rng.Next() * 25));
            if (rng.Next() < 0.6) dips.Add((At(17.0 + rng.Gauss() * 0.6), 25 + rng.Next() * 45));
        }
        var walk = 0.0;
        var made = new List<GraphReading>();
        for (var t = Math.Floor(start / 60) * 60; t <= until; t += 60)
        {
            var hour = (t + Offset(t)) % 86400 / 3600;
            var v = 104 + 18 * Math.Exp(-((hour - 6.5) * (hour - 6.5)) / 2);
            foreach (var m in meals)
            {
                var k = (t - m.T) / 60;
                if (k is > 0 and < 900)
                    v += m.Size * (k / m.Peak) * Math.Exp(1 - k / m.Peak)
                        - 8 * Math.Exp(-((k - 160) * (k - 160)) / 1800);
            }
            foreach (var (at, depth) in dips)
            {
                var k = (t - at) / 60;
                if (k is > -60 and < 120) v -= depth * Math.Exp(-(k * k) / 1600);
            }
            walk = walk * 0.995 + rng.Gauss() * 0.6;
            v += walk + 3 * Math.Sin(t / 1300);
            made.Add(new GraphReading(t, Math.Max(40, Num.Rounded(v))));
        }
        return [.. made.Select((r, i) => i < 5 ? r : r with { Rate = (r.V - made[i - 5].V) / 5 })];
    }

    /// <summary>java.util.Random (48-bit LCG, polar Gaussian), so the days match the Android gallery's
    /// <c>Random(16)</c> exactly.</summary>
    internal sealed class JavaRandom(long seed)
    {
        const ulong Mask = (1UL << 48) - 1;
        ulong seed = ((ulong)seed ^ 0x5DEECE66D) & Mask;
        double? nextGaussian;

        long Bits(int n)
        {
            seed = unchecked(seed * 0x5DEECE66D + 0xB) & Mask;
            return unchecked((int)(long)(seed >> (48 - n)));
        }

        public double Next() => ((Bits(26) << 27) + Bits(27)) * (1.0 / (1L << 53));

        public double Gauss()
        {
            if (nextGaussian is { } g)
            {
                nextGaussian = null;
                return g;
            }
            double v1, v2, s;
            do
            {
                v1 = 2 * Next() - 1;
                v2 = 2 * Next() - 1;
                s = v1 * v1 + v2 * v2;
            } while (s is >= 1 or 0);
            var m = Math.Sqrt(-2 * Math.Log(s) / s);
            nextGaussian = v2 * m;
            return v1 * m;
        }
    }
}
#endif
