// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Her usual and the average daily dose (contracts/pump/README.md "Her usual, the daily dose";
/// cases/usual.json). </summary>
public static class PumpUsual
{
    public const int WeekDays = 7;
    const long DayS = 86_400;
    public const long WeekS = WeekDays * DayS;
    /// <summary>Under this much data there is no usual and no daily dose yet.</summary>
    public const long MinS = 86_400;

    /// <summary>Her usual in u/h: the automatic insulin of the last <paramref name="days"/> ÷ the hours it covers;
    /// counts what the rate counts.</summary>
    public static double? Uh(
        long now, IEnumerable<AutoSlot> slots, IEnumerable<DeliveryInterval> intervals, bool corrections,
        int days = WeekDays) =>
        Automatic(now, slots, intervals, corrections, days * DayS) is { } a ? a.Units * 3600 / a.Span : null;

    /// <summary>The average daily dose: her boluses (time, units) and all automatic insulin, per covered day.</summary>
    public static double? Daily(
        long now, IEnumerable<AutoSlot> slots, IEnumerable<DeliveryInterval> intervals,
        IEnumerable<(long T, double Units)> boluses)
    {
        if (Automatic(now, slots, intervals, true, WeekS) is not { } a) return null;
        var given = boluses.Where(b => b.T > now - WeekS && b.T <= now).Sum(b => b.Units);
        return (a.Units + given) * 86_400 / a.Span;
    }

    /// <summary>The automatic insulin of the last <paramref name="length"/> s and the seconds it covers (null under
    /// <see cref="MinS"/>).</summary>
    static (double Units, long Span)? Automatic(
        long now, IEnumerable<AutoSlot> slots, IEnumerable<DeliveryInterval> intervals, bool corrections, long length)
    {
        var from = now - length;
        var ss = slots.Where(s => s.Start > from && s.Start <= now).ToList();
        var ivs = intervals.Where(i => i.Start < now && (i.End ?? now) > from).ToList();
        var units = ss.Sum(s => s.Basal + (corrections ? s.Bolus : 0));
        foreach (var iv in ivs.Where(i => i.Kind is not (DeliveryKind.Suspended or DeliveryKind.Unknown)))
        {
            long a = Math.Max(iv.Start, from), b = Math.Min(iv.End ?? now, now);
            if (b <= a) continue;
            var whole = (iv.End ?? now) - iv.Start;
            if (iv.Units is { } u) units += whole > 0 ? u * (b - a) / whole : 0;
            else units += (iv.Rate ?? 0) * (b - a) / 3600;
        }
        var span = Math.Min(
            length,
            Math.Max(
                ss.Select(s => now - s.Start + PumpRate.SlotS).DefaultIfEmpty().Max(),
                ivs.Select(i => now - Math.Max(i.Start, from)).DefaultIfEmpty().Max()));
        return span >= MinS ? (units, span) : null;
    }
}

/// <summary>Her typical peak (contracts/pump/README.md "Her typical peak"; cases/peak.json).</summary>
public static class PumpPeak
{
    public const double UntilWeek = 5;
    public const double AtLeast = 2;
    public const int Days = 7;
    public const long LookbackDays = 14;

    /// <summary>The median of the highest active insulin of her last <paramref name="days"/> whole days with data, at
    /// least 2 u; 5 u until there are that many, or a week of them.</summary>
    public static double Typical(
        IEnumerable<IobPoint> iob, long now, int dayStartMin, TimeZoneInfo zone, int days = Days)
    {
        var today = PumpDays.DayOf(now, dayStartMin, zone);
        var highs = iob.GroupBy(p => PumpDays.DayOf(p.T, dayStartMin, zone))
            .Where(g => g.Key < today && g.Key >= today - LookbackDays)
            .OrderByDescending(g => g.Key).Take(days).Select(g => g.Max(p => p.Units)).Order().ToList();
        var n = highs.Count;
        if (n == 0 || n < Math.Min(days, Days)) return UntilWeek;
        return Math.Max(AtLeast, n % 2 == 1 ? highs[n / 2] : (highs[n / 2 - 1] + highs[n / 2]) / 2);
    }
}

/// <summary>The scale of the active insulin shape (contracts/pump/README.md "The scale"; cases/scale.json): the active
/// insulin of the darkest colour and the rate of the longest tip (the cookie's deepest waves), each a multiplier of
/// what is typical for her over some days plus an extra. <paramref name="Auto"/>: the values below as they
/// start.</summary>
public sealed record PumpScale(
    bool Auto = true, double ColourTimes = 2.5, int ColourDays = PumpPeak.Days, double ColourExtra = 0, double TipTimes = 2,
    int TipDays = PumpUsual.WeekDays, double TipExtra = 0)
{
    /// <summary>The least the two highest values can be.</summary>
    public const double ColourLeast = 0.5, TipLeast = 0.05;
    const double PeakTimes = 2.5;

    /// <summary>The values that count now.</summary>
    public PumpScale Used => Auto ? new PumpScale() : this;

    /// <summary>The active insulin of the darkest colour, u, for her <paramref name="typical"/> daily peak
    /// (<see cref="PumpPeak.Typical"/>).</summary>
    public double Colour(double typical) => Math.Max(ColourLeast, Used.ColourTimes * typical + Used.ColourExtra);

    /// <summary>The peak the fill works from (2.5 of it is the darkest colour).</summary>
    public double Peak(double typical) => Colour(typical) / PeakTimes;

    /// <summary>The rate of the longest tip, u/h, for her <paramref name="usual"/> (<see cref="PumpUsual.Uh"/>); null =
    /// no scale yet.</summary>
    public double? Tip(double? usual)
    {
        var u = Used;
        if (u.TipTimes <= 0) return u.TipExtra > 0 ? Math.Max(TipLeast, u.TipExtra) : null;
        return usual is { } x ? Math.Max(TipLeast, u.TipTimes * x + u.TipExtra) : null;
    }
}
