// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The sparkline of the last hours for text places that can show a picture (the Mac's menu bar, #219; the
/// taskbar's preview): Sukrara Aura's (contracts/watchface/aura/SPEC.md §6.5) at the menu bar's size. A logarithmic
/// time axis that ends at now (the last hour takes two thirds of the box, at most 3 hours), a fixed height scale (a
/// slope always means the same speed), the window framed on the person's range or panned on the last hour, what runs
/// past the box squeezed into a fading band instead of cut, a missed reading breaks the line, the range as a quiet
/// band, a short ray at the trend's angle and the end dot. Unlike the watch the box has one width: an item that changes
/// width moves its neighbours.</summary>
static class Spark
{
    /// <summary>The box (points): <see cref="W"/> wide from x 0, <see cref="H"/> tall from <see cref="Top"/>; the
    /// picture adds <see cref="Pad"/> on the right for the ray and the dot, <see cref="Band"/> above and below for the
    /// overflow. </summary>
    public const double W = 32, H = 14, Top = 4, Band = 4, Pad = 6;
    public static readonly Size Size = new(W + Pad, Top + H + Band);
    /// <summary>Points per mg/dL: the window is <c>H / PerMgdl</c> = 140 mg/dL (70–180 fits with room).</summary>
    public const double PerMgdl = 0.1;
    public const double Span = H / PerMgdl;
    /// <summary>The oldest age shown (minutes) and the axis's constant: x(age) = w − k·ln(1 + age/10), 0 at 3
    /// h.</summary>
    public const double MaxAge = 180;
    public static readonly double K = W / Math.Log(1 + MaxAge / 10);
    /// <summary>The series' step (minutes) and how far a reading may be from its point.</summary>
    public const double Step = 5, Tolerance = 2.5;
    public const double Line = 1.5, Ray = 4.5, RayWidth = 1.2, Dot = 2.2;

    /// <summary>x of a reading <paramref name="age"/> minutes old.</summary>
    public static double X(double age) => W - K * Math.Log(1 + age / 10);

    /// <summary>One point every 5 min back from the newest reading, newest first (age in minutes, value or null =
    /// missed), as far back as the box reaches.</summary>
    public static List<(double Age, double? V)> Series(IReadOnlyList<GraphReading> readings, double now)
    {
        var points = new List<(double Age, double? V)>();
        if (GlucoseCard.Newest(readings) is not { } latest) return points;
        var a0 = Math.Max(0, (now - latest.T) / 60);
        var near = readings.Where(r => latest.T - r.T <= (MaxAge + Step) * 60 && r.T <= latest.T).ToList();
        for (var j = 0; a0 + j * Step <= MaxAge; j++)
        {
            var t = latest.T - j * Step * 60;
            var best = near.MinBy(r => Math.Abs(r.T - t));
            points.Add((a0 + j * Step, best != null && Math.Abs(best.T - t) <= Tolerance * 60 ? best.V : null));
        }
        return points;
    }

    /// <summary>The window's middle (mg/dL): framed on the last hour and the range <paramref name="low"/>–
    /// <paramref name="high"/> when both fit, else the hour's middle kept within 0.4 of the window from the newest
    /// value. </summary>
    public static double? Mid(IReadOnlyList<(double Age, double? V)> series, double low, double high)
    {
        if (series.Count == 0 || series[0].V is not { } last) return null;
        var hour = series.Where(p => p.Age - series[0].Age <= 60).Select(p => p.V).OfType<double>().ToList();
        double lo = hour.Min(), hi = hour.Max();
        double top = Math.Max(hi, high), bottom = Math.Min(lo, low);
        if (top - bottom <= Span) return (top + bottom) / 2;
        return Math.Min(Math.Max((lo + hi) / 2, last - 0.4 * Span), last + 0.4 * Span);
    }

    /// <summary>y of <paramref name="v"/> unsqueezed (y-down).</summary>
    public static double Y0(double v, double mid) => Top + H / 2 - (v - mid) * PerMgdl;

    /// <summary>The squeeze's opacity (<see cref="Squeeze"/>) by height, top to bottom of the picture: a mask for the
    /// line (<see cref="BlendMode.DestinationIn"/>), so the line fades as one layer.</summary>
    public static Gradient Fade()
    {
        const double bottom = Top + H;
        (double At, double Alpha)[] stops =
        [
            (Top - Band, 0.15), (Top - Band / 2, 0.45), (Top, 1), (bottom, 1), (bottom + Band / 2, 0.45),
            (bottom + Band, 0.15),
        ];
        return new Gradient([.. stops.Select(s => (Color.Hex(0).A(s.Alpha), s.At / Size.Height))]);
    }

    /// <summary><see cref="Y0"/> squeezed into the band past the edge it crossed, and the opacity there: 1 inside, 0.45
    /// halfway into the band, 0.15 at its end.</summary>
    public static (double Y, double Alpha) Squeeze(double y0)
    {
        const double bottom = Top + H;
        var y = y0 < Top ? Top - Band * (1 - Math.Exp((y0 - Top) / Band))
            : y0 > bottom ? bottom + Band * (1 - Math.Exp((bottom - y0) / Band)) : y0;
        var past = Math.Max(Math.Max(Top - y, y - bottom), 0) / Band;
        var alpha = past <= 0 ? 1 : past <= 0.5 ? 1 - 1.1 * past : 0.45 - 0.6 * (past - 0.5);
        return (y, Math.Max(0.15, alpha));
    }
}

public static partial class GlucoseCard
{
    /// <summary>The sparkline's size in points (<see cref="Sparkline"/>).</summary>
    public static Size SparkSize => Spark.Size;

    /// <summary>THE sparkline of <paramref name="readings"/> up to <paramref name="now"/> (<see cref="Spark"/>), <see
    /// cref="SparkSize"/> points at <paramref name="scale"/> pixels per point: the line, the range band (<paramref
    /// name="bands"/>' low to high) in <paramref name="ink"/>, the ray and the end dot in <paramref name="dot"/>.
    /// <paramref name="rate"/> null = no trend (no ray, a hollow dot); <paramref name="ray"/> = draw the ray (off
    /// beside the arrow, which says the same); <paramref name="stale"/> = the reading is old (the line and dot dimmed,
    /// the dot hollow). Null without a reading in the last 3 hours.</summary>
    public static SKBitmap? Sparkline(
        IReadOnlyList<GraphReading> readings, double now, Bands bands, double? rate, bool stale, Color ink, Color dot,
        bool ray = true, double scale = 2)
    {
        var series = Spark.Series(readings, now);
        var b = bands.Sane();
        if (series.Count == 0 || series[0].V is not { } last || Spark.Mid(series, b.Low, b.High) is not { } mid)
            return null;
        var size = Spark.Size;
        return Paint(Num.Int(size.Width * scale), Num.Int(size.Height * scale), scale, ctx =>
        {
            var dim = stale ? 0.5 : 1;

            // the range: a quiet band between the limits, inside the box only (a range out of the window shows no band:
            // at this size a squeezed sliver reads as an underline)
            var yHigh = Math.Max(Spark.Top, Spark.Y0(b.High, mid));
            var yLow = Math.Min(Spark.Top + Spark.H, Spark.Y0(b.Low, mid));
            if (yLow > yHigh)
            {
                ctx.SetFillColor(ink.A(ink.Alpha * 0.14));
                ctx.Fill(new Rect(0, yHigh, Spark.W, yLow - yHigh));
            }

            // the line: oldest to newest, broken at a missed reading, every run one path (clean joins), drawn opaque in
            // one layer; the squeezed bands fade by height afterwards (`Spark.Fade`), so no joint of two faded pieces
            // adds up to a darker spot
            var runs = new DrawPath();
            var dots = new List<Point>();
            List<Point?> pts =
            [
                .. series.AsEnumerable().Reverse().Select(p => p.V is { } v
                    ? new Point(Spark.X(p.Age), Spark.Squeeze(Spark.Y0(v, mid)).Y) : (Point?)null),
            ];
            for (var i = 0; i < pts.Count; i++)
            {
                if (pts[i] is not { } a) continue;
                var from = i > 0 ? pts[i - 1] : null;
                var next = i + 1 < pts.Count ? pts[i + 1] : null;
                if (from == null && next == null) dots.Add(a);  // a lone reading between two gaps: a dot
                if (next is not { } to) continue;
                if (from == null) runs.Move(a);
                runs.AddLine(to);
            }
            ctx.SaveGState();
            ctx.SetAlpha(ink.Alpha * dim);
            ctx.Group(null, () =>
            {
                var solid = ink.WithAlpha(1);
                ctx.SetLineWidth(Spark.Line);
                ctx.SetLineCap(LineCap.Round);
                ctx.SetLineJoin(LineJoin.Round);
                ctx.SetStrokeColor(solid);
                ctx.Stroke(runs);
                ctx.SetFillColor(solid);
                const double r = Spark.Line / 2;
                foreach (var p in dots) ctx.FillEllipse(new Rect(p.X - r, p.Y - r, 2 * r, 2 * r));
                ctx.SetBlendMode(BlendMode.DestinationIn);
                ctx.DrawLinearGradient(Spark.Fade(), Point.Zero, new Point(0, size.Height));
            });
            ctx.RestoreGState();

            // the ray at the trend's angle and the end dot, at the newest reading
            var end = new Point(Spark.X(series[0].Age), Spark.Squeeze(Spark.Y0(last, mid)).Y);
            if (rate is { } speed && !stale && ray)
            {
                var a = TrendAngle.Deg(speed) * Math.PI / 180;
                ctx.SetLineWidth(Spark.RayWidth);
                ctx.SetStrokeColor(dot);  // the value's colour, like the dot (SPEC §6.5)
                ctx.StrokeLineSegments(
                    end, new Point(end.X + Math.Cos(a) * Spark.Ray, end.Y + Math.Sin(a) * Spark.Ray));
            }
            var circle = new Rect(end.X - Spark.Dot, end.Y - Spark.Dot, 2 * Spark.Dot, 2 * Spark.Dot);
            if (rate != null && !stale)
            {
                ctx.SetFillColor(dot);
                ctx.FillEllipse(circle);
            }
            else
            {
                ctx.SetStrokeColor(dot.A(dot.Alpha * dim));
                ctx.SetLineWidth(1.1);
                ctx.StrokeEllipse(circle.Inset(0.55, 0.55));
            }
        });
    }
}
