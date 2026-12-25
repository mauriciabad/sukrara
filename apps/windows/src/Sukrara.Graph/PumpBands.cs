// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>THE mode bands (docs/50 "The chart", docs/54 G4; contracts/graph/pump/bands.json): a pump state's time
/// tints the chart's background (the range areas and the hour grid), never the readings, the marks, the area or the
/// floor line. Less and more insulin shift the range areas' hue (violet, amber) with a very faint tint outside them; a
/// pause fades the range areas and the grid, with faint hatching in each area's colour (red when the pump stopped
/// itself or a pause ran past its end); automation limited and manual lay a dot screen in each area's colour; sleep a
/// faint indigo; the pump holding basal back half the pause's fade. Where states overlap, the highest-ranked band
/// switched on shows.
///
/// The blends are the W3C / PDF non-separable ones (the Mac's <c>CGBlendMode.hue</c> / <c>.saturation</c>, Skia's
/// <c>SKBlendMode.Hue</c> / <c>Saturation</c>), computed on each range area's own colour and drawn at the area's own
/// opacity: on a neutral ground that is the same picture as blending over the ground, and it needs no solid ground, so
/// it works on every surface. A tinted widget (a mask: colours are dropped) gets a plain tint instead.</summary>
public static class PumpBands
{
    /// <summary>Highest first: where states overlap, the first switched on shows.</summary>
    public static IReadOnlyList<FloorKind> Rank { get; } =
    [
        FloorKind.Stopped, FloorKind.Paused, FloorKind.Limited, FloorKind.Manual, FloorKind.More, FloorKind.Less,
        FloorKind.Sleep, FloorKind.Holding,
    ];

    /// <summary>The statuses that shade the graph as Sukrara starts (docs/50: all but sleep), each only on the line.
    /// </summary>
    public static ValueSet<FloorKind> Defaults { get; } =
        FloorKind.AllCases.Where(k => k is not (FloorKind.Flowing or FloorKind.Sleep)).ToValueSet();

    // MARK: which band shows

    /// <summary>The bands drawn, oldest first: at each moment the highest-ranked state whose band is
    /// <paramref name="on"/>.</summary>
    public static ValueList<StateSpan> Resolve(IReadOnlyList<StateSpan> states, IReadOnlySet<FloorKind> on)
    {
        var cuts = states.SelectMany(s => new[] { s.Start, s.End }).Distinct().Order().ToArray();
        var bands = new List<StateSpan>();
        for (var i = 0; i + 1 < cuts.Length; i++)
        {
            long a = cuts[i], b = cuts[i + 1];
            var here = states.Where(s => s.Start <= a && s.End >= b && on.Contains(s.Kind)).Select(s => s.Kind)
                .ToHashSet();
            if (!Rank.Any(here.Contains)) continue;
            var k = Rank.First(here.Contains);
            if (bands.Count > 0 && bands[^1] is var l && l.Kind == k && l.End == a) bands[^1] = l with { End = b };
            else bands.Add(new StateSpan(k, a, b));
        }
        return [.. bands];
    }

    /// <summary>A band on the plot: <c>A</c>…<c>B</c> pt.</summary>
    internal readonly record struct Drawn(FloorKind Kind, double A, double B);

    /// <summary>The bands of the window <paramref name="from"/>…<paramref name="end"/> on a plot
    /// <paramref name="left"/>…<paramref name="right"/>: clipped to it (an edge at the plot's edge stays there), the
    /// others on whole pixels (<paramref name="snap"/>, so the range areas' pieces meet without a seam); a band
    /// narrower than 2.5 dp widened about its middle, its neighbours trimmed to it.</summary>
    internal static IReadOnlyList<Drawn> Layout(
        IReadOnlyList<StateSpan> bands, long from, long end, double left, double right, double d,
        Func<double, double> snap)
    {
        double span = Math.Max(1, end - from);
        double X(long t) => left + (t - from) / span * (right - left);
        var placed = new List<(Drawn Band, bool Wide)>();
        foreach (var s in bands.Where(s => s.End > from && s.Start < end))
        {
            var a = s.Start <= from ? left : snap(X(s.Start));
            var b = s.End >= end ? right : snap(X(s.End));
            var wide = b - a < 2.5 * d;
            if (wide)
            {
                var m = (X(Math.Max(s.Start, from)) + X(Math.Min(s.End, end))) / 2;
                a = Math.Max(left, snap(m - 1.25 * d));
                b = Math.Min(right, snap(m + 1.25 * d));
            }
            placed.Add((new Drawn(s.Kind, a, b), wide));
        }
        for (var i = 0; i < placed.Count; i++)
        {
            if (!placed[i].Wide) continue;
            var (band, _) = placed[i];
            if (i > 0 && placed[i - 1] is var before)
                placed[i - 1] = before with { Band = before.Band with { B = Math.Min(before.Band.B, band.A) } };
            if (i + 1 < placed.Count && placed[i + 1] is var after)
                placed[i + 1] = after with { Band = after.Band with { A = Math.Max(after.Band.A, band.B) } };
        }
        return [.. placed.Select(p => p.Band).Where(p => p.B > p.A)];
    }

    // MARK: colours

    static double Lum(PumpRgb c) => 0.3 * c.R + 0.59 * c.G + 0.11 * c.B;

    static double Least(PumpRgb c) => Math.Min(Math.Min(c.R, c.G), c.B);
    static double Most(PumpRgb c) => Math.Max(Math.Max(c.R, c.G), c.B);

    static PumpRgb Clip(PumpRgb c)
    {
        double l = Lum(c), n = Least(c), x = Most(c);
        PumpRgb Each(PumpRgb v, Func<double, double> f) => new(f(v.R), f(v.G), f(v.B));
        if (n < 0) c = Each(c, v => l + (v - l) * l / (l - n));
        if (x > 1) c = Each(c, v => l + (v - l) * (1 - l) / (x - l));
        return c;
    }

    static PumpRgb SetLum(PumpRgb c, double l)
    {
        var d = l - Lum(c);
        return Clip(new PumpRgb(c.R + d, c.G + d, c.B + d));
    }

    static double Sat(PumpRgb c) => Most(c) - Least(c);

    static PumpRgb SetSat(PumpRgb c, double s)
    {
        double[] v = [c.R, c.G, c.B], o = [0, 0, 0];
        int[] i = [.. new[] { 0, 1, 2 }.OrderBy(k => v[k])];
        if (v[i[2]] > v[i[0]])
        {
            o[i[1]] = (v[i[1]] - v[i[0]]) * s / (v[i[2]] - v[i[0]]);
            o[i[2]] = s;
        }
        return new PumpRgb(o[0], o[1], o[2]);
    }

    /// <summary><paramref name="source"/>'s hue at <paramref name="alpha"/> over the opaque <paramref name="backdrop"/>
    /// (the backdrop's saturation and luminosity).</summary>
    internal static PumpRgb Hue(PumpRgb backdrop, PumpRgb source, double alpha) =>
        PumpTone.Over(SetLum(SetSat(source, Sat(backdrop)), Lum(backdrop)), alpha, backdrop);

    /// <summary><paramref name="source"/>'s saturation at <paramref name="alpha"/> over the opaque
    /// <paramref name="backdrop"/>.</summary>
    internal static PumpRgb Saturation(PumpRgb backdrop, PumpRgb source, double alpha) =>
        PumpTone.Over(SetLum(SetSat(backdrop, Sat(source)), Lum(backdrop)), alpha, backdrop);

    internal static PumpRgb Less(bool dark) => new(TreatmentMarks.Color("long", dark));
    internal static PumpRgb More(bool dark) => new(dark ? 0xFFD045u : 0x9A7300u);
    internal static PumpRgb Sleep(bool dark) => new(dark ? 0x9FA8DAu : 0x3949ABu);
    static readonly PumpRgb grey = new(0x808080);

    /// <summary>A range area's colour inside a band and its opacity's factor (null = unchanged): the hue of less / more
    /// insulin (amber hue only: no saturation pass, round 17), the colour gone for a pause (most of its strength too),
    /// 80 % of it and half its strength gone for the pump holding.</summary>
    internal static (PumpRgb Color, double Factor)? Look(FloorKind k, PumpRgb row, bool dark) => k switch
    {
        FloorKind.Less => (Hue(row, Less(dark), 0.9), 1),
        FloorKind.More => (Hue(row, More(dark), 0.9), 1),
        FloorKind.Paused or FloorKind.Stopped => (Saturation(row, grey, 1), 0.3),
        FloorKind.Holding => (Saturation(row, grey, 0.8), 0.45),
        _ => null,
    };

    /// <summary>The hour grid's opacity factor inside a band: the pause's fade reaches the grid too.</summary>
    internal static double GridFactor(FloorKind k) => k switch
    {
        FloorKind.Paused or FloorKind.Stopped => 0.3,
        FloorKind.Holding => 0.45,
        _ => 1,
    };

    /// <summary>The grid's factor at <paramref name="x"/>.</summary>
    internal static double GridFactor(double x, IReadOnlyList<Drawn> bands)
    {
        foreach (var b in bands) if (x >= b.A && x < b.B) return GridFactor(b.Kind);
        return 1;
    }

    // MARK: drawing

    /// <summary>A range area across the plot: <c>Top</c>…<c>Bottom</c> pt, its colour (opaque) and opacity.</summary>
    internal readonly record struct Row(double Top, double Bottom, Color Color, double Alpha);

    /// <summary>The range areas from <paramref name="left"/> to <paramref name="right"/>, each band's piece in its look
    /// (<see cref="Look"/>); no bands: one rect each.</summary>
    internal static void FillRows(
        Canvas ctx, IReadOnlyList<Row> rows, IReadOnlyList<Drawn> bands, double left, double right, bool dark)
    {
        foreach (var row in rows)
        {
            void Fill(double a, double b, Color c)
            {
                if (!(b > a)) return;
                ctx.SetFillColor(c);
                ctx.Fill(new Rect(a, row.Top, b - a, row.Bottom - row.Top));
            }
            var x = left;
            foreach (var band in bands)
            {
                Fill(x, band.A, row.Color.A(row.Alpha));
                Fill(
                    band.A, band.B,
                    Look(band.Kind, new PumpRgb(row.Color), dark) is var (color, factor)
                        ? color.Cg.A(row.Alpha * factor) : row.Color.A(row.Alpha));
                x = band.B;
            }
            Fill(x, right, row.Color.A(row.Alpha));
        }
    }

    /// <summary>Over the range areas and the grid (before the readings): each band's own marks from the plot's
    /// <paramref name="top"/> to <paramref name="floor"/> (the area's band's floor where it's drawn): the faint tint
    /// outside the range areas (less / more), the hatching (a pause, a stop; every other line while the pump holds),
    /// the dot screen (limited), an even veil (manual: a person sets the basal, nothing missing), sleep's tint
    /// (contracts/graph/pump/bands.json <c>marks</c>). <c>Knockout</c> (a tinted widget): a plain tint for the hue
    /// bands, whose colour a mask drops; every mark at half strength there, as the range areas.</summary>
    internal static void DrawOver(
        Canvas ctx, IReadOnlyList<Drawn> bands, IReadOnlyList<Row> rows, double left, double top, double floor,
        GraphPalette pal, double d)
    {
        var dark = pal.Dark;
        var k = pal.Decor < 1 ? 0.5 : 1.0;
        foreach (var band in bands)
        {
            var r = new Rect(band.A, top, band.B - band.A, floor - top);
            ctx.SaveGState();
            ctx.Clip(r);
            switch (band.Kind)
            {
                case FloorKind.Less or FloorKind.More:
                    var c = (band.Kind == FloorKind.Less ? Less(dark) : More(dark)).Cg;
                    if (pal.Knockout)
                    {
                        ctx.SetFillColor(c.A((dark ? 0.17 : 0.10) * k));
                    }
                    else
                    {
                        // a span far above the range still shows it was in the mode
                        Outside(ctx, r, rows);
                        ctx.SetFillColor(c.A((dark ? 0.07 : 0.045) * k));
                    }
                    ctx.Fill(r);
                    break;
                case FloorKind.Sleep:
                    ctx.SetFillColor(Sleep(dark).Cg.A((dark ? 0.20 : 0.12) * k));
                    ctx.Fill(r);
                    break;
                case FloorKind.Limited:
                    DotScreen(ctx, r, rows, left, pal, d, k);
                    break;
                case FloorKind.Manual:
                    ctx.SetFillColor(dark ? Color.Hex(0xFFFFFF).A(0.09 * k) : pal.Ink.A(0.07 * k));
                    ctx.Fill(r);
                    break;
                case FloorKind.Paused or FloorKind.Stopped:
                    Hatch(ctx, r, rows, band.Kind == FloorKind.Stopped, left, pal, d, k);
                    break;
                case FloorKind.Holding:
                    Hatch(ctx, r, rows, false, left, pal, d, k, every: 2);
                    break;
            }
            ctx.RestoreGState();
        }
    }

    static Rect Across(Rect r, Row row) => new(r.MinX, row.Top, r.Width, row.Bottom - row.Top);

    /// <summary>Clips to <paramref name="r"/> without the range areas.</summary>
    static void Outside(Canvas ctx, Rect r, IReadOnlyList<Row> rows)
    {
        ctx.AddRect(r);
        foreach (var row in rows) ctx.AddRect(Across(r, row));
        ctx.Clip(FillRule.EvenOdd);
    }

    /// <summary>Faint 45° lines, 5 dp apart from the plot's left (neighbouring bands line up), each stretch in the
    /// colour of the range area it crosses (soft ink outside them); all red when the pump stopped
    /// (<paramref name="alarm"/>);
    /// <paramref name="every"/> = 2 draws every other line.</summary>
    static void Hatch(
        Canvas ctx, Rect r, IReadOnlyList<Row> rows, bool alarm, double left, GraphPalette pal, double d, double k,
        double every = 1)
    {
        var dark = pal.Dark;
        var step = 5 * d * every;
        ctx.SetLineWidth(0.8 * d);
        void Lines(Color c)
        {
            ctx.SetStrokeColor(c);
            var h = r.Height;
            for (var x0 = left + Math.Floor((r.MinX - h - left) / step) * step; x0 < r.MaxX; x0 += step)
            {
                ctx.Move(new Point(x0, r.MaxY));
                ctx.AddLine(new Point(x0 + h, r.MinY));
            }
            ctx.StrokePath();
        }
        if (alarm)
        {
            Lines(pal.Low.A((dark ? 0.45 : 0.32) * k));
            return;
        }
        ctx.SaveGState();
        Outside(ctx, r, rows);
        Lines(pal.InkSoft.A((dark ? 0.26 : 0.18) * k));
        ctx.RestoreGState();
        foreach (var row in rows)
        {
            ctx.SaveGState();
            ctx.Clip(Across(r, row));
            Lines(row.Color.A((dark ? 0.55 : 0.42) * k));
            ctx.RestoreGState();
        }
    }

    /// <summary>A fine hexagonal dot screen, each dot in the colour of the range area it sits in (soft ink outside
    /// them): no tint and no fade, so it can't read as a pause (insulin still flows; the loop just isn't steering
    /// it).</summary>
    static void DotScreen(
        Canvas ctx, Rect r, IReadOnlyList<Row> rows, double left, GraphPalette pal, double d, double k)
    {
        var dark = pal.Dark;
        double step = 4.6 * d, dr = 0.62 * d;
        Color Colour(double y)
        {
            foreach (var row in rows)
                if (y >= row.Top && y <= row.Bottom) return row.Color.A((dark ? 0.62 : 0.5) * k);
            return pal.InkSoft.A((dark ? 0.34 : 0.26) * k);
        }
        var i = 0;
        for (var y = r.MinY + step / 2; y < r.MaxY; y += step * 0.866, i++)
        {
            // a fixed phase from the plot's left, so neighbouring bands line up
            var off = i % 2 == 0 ? 0 : step / 2;
            ctx.SetFillColor(Colour(y));
            for (var x = left + Math.Floor((r.MinX - left) / step) * step + off; x < r.MaxX + step; x += step)
                ctx.FillEllipse(new Rect(x - dr, y - dr, 2 * dr, 2 * dr));
        }
    }
}
