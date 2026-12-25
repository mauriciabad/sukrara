// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using SkiaSharp;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Draws the tray icon at its real pixels (docs/65-windows-look.md, A1): the number with one to three small
/// triangles above it (rising) or below (falling); a filled square only when very low, very high or extremely high. Three
/// digits have to fit in 16 pixels, so they are drawn for that size and not set in a font.</summary>
static class TrayPicture
{
    /// <summary><paramref name="title"/> as a picture <paramref name="n"/> pixels square for a dark or light taskbar. The
    /// caller disposes it.</summary>
    public static SKBitmap Draw(TrayTitle title, int n, bool dark)
    {
        var picture = new SKBitmap(new SKImageInfo(n, n, SKColorType.Rgba8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(picture);
        sk.Clear(SKColors.Transparent);
        var ctx = new Canvas(sk);
        switch (title.Mark)
        {
            case TrayMark.NoReadings: NoReadings(ctx, n, MenubarInk.Grey(dark)); break;
            case TrayMark.Ended: Flag(ctx, n, MenubarInk.Plain(dark)); break;
            default: Number(ctx, title, n, dark); break;
        }
        return picture;
    }

    static void Number(Canvas ctx, TrayTitle t, int n, bool dark)
    {
        var urgent = t.Range is RangeState.VeryLow or RangeState.VeryHigh or RangeState.ExtremelyHigh;
        if (urgent && t.Range is { } r)
        {
            // the filled square: the number and its marks cut out of it, so they read on any taskbar
            ctx.SetFillColor(r.Color(dark));
            ctx.Fill(DrawPath.RoundedRect(new Rect(0, 0, n, n), n * 0.22, n * 0.22));
            var ink = MenubarInk.On(r.Color(dark));
            var y = t.Trend > 0 ? 0.31 : t.Trend < 0 ? 0.17 : 0.21;
            Digits(ctx, t.Value, n * 0.06, n * 0.88, n * y, n * (t.Trend != 0 ? 0.52 : 0.58), Stroke(t, n), n, ink);
            Triangles(ctx, t.Trend, (int)Math.Max(1, Math.Round(n * 0.05)), n, ink);
            if (t.Muted) Cross(ctx, n * 0.84, n * (t.Trend > 0 ? 0.88 : 0.12), n * 0.05, n, ink);
            return;
        }
        var color = t.Grey ? MenubarInk.Grey(dark) : t.Range is { } out_ ? MenubarInk.Readable(out_.Color(dark), dark)
            : MenubarInk.Plain(dark);
        Digits(ctx, t.Value, 0, n, n * 0.235, n * 0.53, Stroke(t, n), n, color);
        if (t.Strike) StrikeOut(ctx, n, color);
        Triangles(ctx, t.Trend, 0, n, color);
        if (t.Muted) Cross(ctx, n * 0.9, t.Trend > 0 ? n * 0.9 : n * 0.1, n * 0.07, n, MenubarInk.Plain(dark));
    }

    static double Stroke(TrayTitle t, int n) => n * (t.Value.Length > 3 ? 0.082 : 0.097);

    /// <summary>One to three triangles on whole pixels (rows of 1, 3, 5…): above the number pointing up while rising,
    /// below it pointing down while falling.</summary>
    static void Triangles(Canvas ctx, int trend, int edge, int n, Color ink)
    {
        var k = Math.Abs(trend);
        if (k == 0) return;
        int rows = Math.Max(3, (int)Math.Round(n * 0.19)), wide = 2 * rows - 1;
        if (k * wide + k - 1 > n)
        {
            rows--;
            wide = n == 16 ? 4 : 2 * rows - 1;
        }
        var x0 = (int)Math.Round((n - k * wide - k + 1) / 2.0);
        ctx.SetFillColor(ink);
        for (var i = 0; i < k; i++)
            for (var r = 0; r < rows; r++)
            {
                var w = wide - 2 * (rows - 1 - r);
                if (w > 0) ctx.Fill(new Rect(x0 + i * (wide + 1) + rows - 1 - r, trend > 0 ? edge + r : n - edge - 1 - r, w, 1));
            }
    }

    /// <summary>Muted: a small ×, as Windows' own muted speaker.</summary>
    static void Cross(Canvas ctx, double x, double y, double r, int n, Color ink)
    {
        if (n == 16)
        {
            ctx.SetFillColor(ink);
            double a = Math.Clamp(Math.Round(x - 1.5), 0, n - 3), b = Math.Clamp(Math.Round(y - 1.5), 0, n - 3);
            foreach (var (i, j) in new[] { (0, 0), (2, 0), (1, 1), (0, 2), (2, 2) }) ctx.Fill(new Rect(a + i, b + j, 1, 1));
            return;
        }
        ctx.SetStrokeColor(ink);
        ctx.SetLineWidth(n * 0.085);
        ctx.SetLineCap(LineCap.Round);
        ctx.StrokeLineSegments(new(x - r, y - r), new(x + r, y + r), new(x + r, y - r), new(x - r, y + r));
    }

    /// <summary>An old value: a line through it, with a gap around the line so the digits stay readable.</summary>
    static void StrikeOut(Canvas ctx, int n, Color ink)
    {
        ctx.SetLineCap(LineCap.Butt);
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.DestinationOut);
        ctx.SetLineWidth(n * 0.14);
        ctx.StrokeLineSegments(new(0, n * 0.5), new(n, n * 0.5));
        ctx.RestoreGState();
        ctx.SetStrokeColor(ink);
        ctx.SetLineWidth(n * 0.07);
        ctx.StrokeLineSegments(new(0, n * 0.5), new(n, n * 0.5));
    }

    /// <summary>No readings for 20 min: the sensor's waves crossed out.</summary>
    static void NoReadings(Canvas ctx, int n, Color ink)
    {
        var line = n * 0.092;
        var c = new Point(n / 2.0, n / 2.0);
        ctx.SetFillColor(ink);
        ctx.FillEllipse(new Rect(c.X - n * 0.085, c.Y - n * 0.085, n * 0.17, n * 0.17));
        ctx.SetStrokeColor(ink);
        ctx.SetLineWidth(line);
        ctx.SetLineCap(LineCap.Round);
        foreach (var r in new[] { 0.24, 0.41 })
            foreach (var a in new[] { 0, Math.PI })
            {
                ctx.AddArc(c, n * r, a - 0.75, a + 0.75, clockwise: false);
                ctx.StrokePath();
            }
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.DestinationOut);
        ctx.SetLineWidth(n * 0.24);
        ctx.StrokeLineSegments(new(n * 0.14, n * 0.14), new(n * 0.86, n * 0.86));
        ctx.RestoreGState();
        ctx.StrokeLineSegments(new(n * 0.12, n * 0.12), new(n * 0.88, n * 0.88));
    }

    /// <summary>The sensor has ended: the checkered flag, its squares on whole pixels.</summary>
    static void Flag(Canvas ctx, int n, Color ink)
    {
        double u = Math.Round(n * 0.19), x0 = Math.Round(n * 0.19), y0 = Math.Round(n * 0.1);
        ctx.SetFillColor(ink);
        ctx.Fill(new Rect(Math.Round(n * 0.06), y0, Math.Max(1, Math.Round(n * 0.085)), n - 2 * y0));
        for (var i = 0; i < 4; i++)
            for (var j = 0; j < 3; j++)
            {
                ctx.SetFillColor((i + j) % 2 == 0 ? ink : ink.A(0.35));
                ctx.Fill(new Rect(x0 + i * u, y0 + j * u, u, u));
            }
    }

    // MARK: digits

    /// <summary>Each digit as strokes in a unit square, y down: M x y, L x y, C x1 y1 x2 y2 x y, Z.</summary>
    static readonly Dictionary<char, string> shapes = new()
    {
        ['0'] = "M.5 0C.86 0 1 .2 1 .5C1 .8 .86 1 .5 1C.14 1 0 .8 0 .5C0 .2 .14 0 .5 0Z",
        ['1'] = "M0 .2L1 0L1 1",
        ['2'] = "M0 .24C0 .08 .2 0 .5 0C.8 0 1 .1 1 .28C1 .52 .45 .62 0 1L1 1",
        ['3'] = "M0 .1C.12 .03 .3 0 .5 0C.8 0 .95 .1 .95 .24C.95 .4 .75 .47 .4 .47C.8 .47 1 .57 1 .74C1 .92 .8 1 .5 1"
            + "C.28 1 .1 .97 0 .9",
        ['4'] = "M.76 1L.76 0L0 .72L1 .72",
        ['5'] = "M.94 0L.12 0L.06 .45C.2 .4 .34 .37 .5 .37C.82 .37 1 .48 1 .68C1 .9 .8 1 .5 1C.28 1 .1 .97 0 .9",
        ['6'] = "M.92 .06C.8 .02 .66 0 .54 0C.15 0 0 .25 0 .62C0 .9 .2 1 .5 1C.82 1 1 .9 1 .7C1 .5 .82 .42 .5 .42"
            + "C.2 .42 0 .5 0 .68",
        ['7'] = "M0 0L1 0L.36 1",
        ['8'] = "M.5 .46C.2 .46 .05 .37 .05 .23C.05 .08 .2 0 .5 0C.8 0 .95 .08 .95 .23C.95 .37 .8 .46 .5 .46"
            + "C.18 .46 0 .57 0 .74C0 .92 .18 1 .5 1C.82 1 1 .92 1 .74C1 .57 .82 .46 .5 .46Z",
        ['9'] = "M.08 .94C.2 .98 .34 1 .46 1C.85 1 1 .75 1 .38C1 .1 .8 0 .5 0C.18 0 0 .1 0 .3C0 .5 .18 .58 .5 .58"
            + "C.8 .58 1 .5 1 .32",
        ['m'] = "M0 1L0 .42M0 .6C.06 .36 .5 .36 .5 .62L.5 1M.5 .62C.5 .36 1 .36 1 .62L1 1",
        ['h'] = "M0 1L0 0M0 .62C.06 .36 1 .3 1 .66L1 1",
        ['L'] = "M0 0L0 1L1 1",
        ['O'] = "M.5 0C.86 0 1 .2 1 .5C1 .8 .86 1 .5 1C.14 1 0 .8 0 .5C0 .2 .14 0 .5 0Z",
        ['H'] = "M0 0L0 1M1 0L1 1M0 .48L1 .48",
        ['I'] = "M.5 0L.5 1",
        ['—'] = "M0 .5L1 .5",
    };

    /// <summary><paramref name="text"/> centred in <paramref name="room"/> pixels from <paramref name="x0"/>: a 1 and a
    /// decimal point are narrow, so three digits always fit.</summary>
    static void Digits(
        Canvas ctx, string text, double x0, double room, double y, double h, double line, int n, Color ink)
    {
        double gap = n * 0.062, one = n * 0.17 + line * 0.2, dot = line * 1.25;
        static bool Dot(char c) => c is '.' or ',';
        double Thin(char c) => c is '1' or 'I' ? one : dot;
        bool Narrow(char c) => c is '1' or 'I' || Dot(c);
        var thin = text.Where(Narrow).Sum(Thin);
        var count = text.Count(c => !Narrow(c));
        var wide = Math.Min(
            (room - gap * (text.Length - 1) - thin) / Math.Max(1, count), n * (text.Length == 2 ? 0.42 : 0.36));
        double Wide(char c) => c == 'm' ? wide * 1.25 : wide;
        var all = gap * (text.Length - 1) + thin + text.Where(c => !Narrow(c)).Sum(Wide);
        var x = x0 + (room - all) / 2;
        ctx.SetStrokeColor(ink);
        ctx.SetFillColor(ink);
        ctx.SetLineWidth(line);
        ctx.SetLineCap(LineCap.Round);
        ctx.SetLineJoin(LineJoin.Round);
        foreach (var c in text)
        {
            var w = Narrow(c) ? Thin(c) : Wide(c);
            if (Dot(c)) ctx.FillEllipse(new Rect(x + w / 2 - line * 0.62, y + h - line * 1.22, line * 1.24, line * 1.24));
            else if (shapes.TryGetValue(c, out var shape))
                ctx.Stroke(Shape(shape, new Rect(x + line / 2, y + line / 2, w - line, h - line)));
            x += w + gap;
        }
    }

    static DrawPath Shape(string text, Rect into)
    {
        var path = new DrawPath();
        var i = 0;
        double Next()
        {
            while (i < text.Length && text[i] == ' ') i++;
            var from = i;
            // ".5" follows "1" without a space
            while (i < text.Length && (char.IsAsciiDigit(text[i]) || text[i] == '.' && !text.AsSpan(from, i - from).Contains('.')))
                i++;
            return double.Parse(text.AsSpan(from, i - from), CultureInfo.InvariantCulture);
        }
        Point At()
        {
            var x = Next();
            return new Point(into.X + into.Width * x, into.Y + into.Height * Next());
        }
        while (i < text.Length)
            switch (text[i++])
            {
                case 'M': path.Move(At()); break;
                case 'L': path.AddLine(At()); break;
                case 'C':
                    var (c1, c2) = (At(), At());
                    path.AddCurve(At(), c1, c2);
                    break;
                case 'Z': path.CloseSubpath(); break;
            }
        return path;
    }
}
