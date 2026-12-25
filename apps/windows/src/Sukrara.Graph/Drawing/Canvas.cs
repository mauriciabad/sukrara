// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;

namespace Sukrara.Graph;

public enum BlendMode { Normal, Clear, DestinationOut, DestinationIn, Copy }

/// <summary>Colours along a line (CGGradient): each with its place, 0…1.</summary>
public sealed record Gradient(IReadOnlyList<(Color Color, double At)> Stops);

/// <summary>A CGContext over Skia: the same state (colours, line, alpha, blend mode), the same current path, the same
/// transparency layers, so the card's drawing code is the Mac's line by line. Y-down, in points.</summary>
public sealed class Canvas
{
    struct State
    {
        public Color Fill, Stroke;
        public double LineWidth, MiterLimit, Alpha, DashPhase;
        public LineCap Cap;
        public LineJoin Join;
        public double[]? Dash;
        public BlendMode Blend;
    }

    readonly SKCanvas sk;
    readonly Stack<State> saved = new();
    State s = new() { Fill = new(0, 0, 0), Stroke = new(0, 0, 0), LineWidth = 1, MiterLimit = 10, Alpha = 1 };
    DrawPath path = new();

    public Canvas(SKCanvas canvas) => sk = canvas;

    // MARK: state

    public void SaveGState() { saved.Push(s); sk.Save(); }
    public void RestoreGState() { s = saved.Pop(); sk.Restore(); }

    public void SetFillColor(Color c) => s.Fill = c;
    public void SetStrokeColor(Color c) => s.Stroke = c;
    public void SetLineWidth(double w) => s.LineWidth = w;
    public void SetLineCap(LineCap c) => s.Cap = c;
    public void SetLineJoin(LineJoin j) => s.Join = j;
    public void SetMiterLimit(double m) => s.MiterLimit = m;
    public void SetLineDash(double phase, params double[] lengths) =>
        (s.DashPhase, s.Dash) = (phase, lengths.Length == 0 ? null : lengths);
    public void SetAlpha(double a) => s.Alpha = a;
    public void SetBlendMode(BlendMode m) => s.Blend = m;

    public void TranslateBy(double x, double y) => sk.Translate((float)x, (float)y);
    public void ScaleBy(double x, double y) => sk.Scale((float)x, (float)y);

    /// <summary>Radians; growing angles turn clockwise on screen (y-down), as on the Mac.</summary>
    public void Rotate(double by) => sk.RotateRadians((float)by);

    public Point ConvertToDeviceSpace(Point p)
    {
        var q = sk.TotalMatrix.MapPoint(p.Sk);
        return new Point(q.X, q.Y);
    }

    public Point ConvertToUserSpace(Point p)
    {
        if (!sk.TotalMatrix.TryInvert(out var inverse)) return p;
        var q = inverse.MapPoint(p.Sk);
        return new Point(q.X, q.Y);
    }

    // MARK: transparency layers

    /// <summary>What is drawn until <see cref="EndTransparencyLayer"/> is one picture, put down with the alpha and the
    /// blend mode in force now; inside, both start again at full and normal. <paramref name="room"/> = what it can
    /// reach.</summary>
    public void BeginTransparencyLayer(Rect? room = null)
    {
        using var paint = new SKPaint { BlendMode = Blend(s.Blend) };
        paint.ColorF = new SKColorF(0, 0, 0, (float)Math.Clamp(s.Alpha, 0, 1));
        saved.Push(s);
        if (room is { } r) sk.SaveLayer(r.Sk, paint); else sk.SaveLayer(paint);
        (s.Alpha, s.Blend) = (1, BlendMode.Normal);
    }

    public void EndTransparencyLayer() { s = saved.Pop(); sk.Restore(); }

    // MARK: the current path (drawing it takes it)

    public void BeginPath() => path = new DrawPath();
    public void Move(Point to) => path.Move(to);
    public void AddLine(Point to) => path.AddLine(to);
    public void AddLines(IEnumerable<Point> between) => path.AddLines(between);
    public void AddCurve(Point to, Point control1, Point control2) => path.AddCurve(to, control1, control2);
    public void AddQuadCurve(Point to, Point control) => path.AddQuadCurve(to, control);
    public void AddArc(Point center, double radius, double startAngle, double endAngle, bool clockwise) =>
        path.AddArc(center, radius, startAngle, endAngle, clockwise);
    public void AddRect(Rect r) => path.AddRect(r);
    public void AddEllipse(Rect inside) => path.AddEllipse(inside);
    public void AddPath(DrawPath p) => path.AddPath(p);
    public void ClosePath() => path.CloseSubpath();

    DrawPath Take()
    {
        var p = path;
        path = new DrawPath();
        return p;
    }

    public void FillPath(FillRule rule = FillRule.Winding) => Fill(Take(), rule);

    public void StrokePath() => Stroke(Take());

    /// <summary>CGContext.drawPath(using: .fillStroke).</summary>
    public void FillStrokePath()
    {
        var p = Take();
        Fill(p);
        Stroke(p);
    }

    public void Clip(FillRule rule = FillRule.Winding)
    {
        using var p = Take().Sk(rule);
        sk.ClipPath(p, SKClipOperation.Intersect, true);
    }

    public void Clip(Rect to) => sk.ClipRect(to.Sk, SKClipOperation.Intersect, true);

    // MARK: whole shapes

    public void Fill(DrawPath p, FillRule rule = FillRule.Winding)
    {
        using var shape = p.Sk(rule);
        using var paint = FillPaint();
        sk.DrawPath(shape, paint);
    }

    public void Stroke(DrawPath p)
    {
        using var shape = p.Sk();
        using var paint = StrokePaint();
        sk.DrawPath(shape, paint);
    }

    public void Fill(Rect r)
    {
        using var paint = FillPaint();
        sk.DrawRect(r.Sk, paint);
    }

    public void FillEllipse(Rect inside)
    {
        using var paint = FillPaint();
        sk.DrawOval(inside.Sk, paint);
    }

    public void StrokeEllipse(Rect inside)
    {
        using var paint = StrokePaint();
        sk.DrawOval(inside.Sk, paint);
    }

    /// <summary>Each pair of points as a line of its own.</summary>
    public void StrokeLineSegments(params ReadOnlySpan<Point> between)
    {
        var p = new DrawPath();
        for (var i = 0; i + 1 < between.Length; i += 2) p.Move(between[i]).AddLine(between[i + 1]);
        Stroke(p);
    }

    /// <summary><paramref name="g"/> from <paramref name="start"/> to <paramref name="end"/> over the clip;
    /// <paramref name="before"/> / <paramref name="after"/>: its end colours go on past its ends.</summary>
    public void DrawLinearGradient(Gradient g, Point start, Point end, bool before = false, bool after = false)
    {
        var colors = g.Stops.Select(x => x.Color.Sk(1)).ToList();
        var at = g.Stops.Select(x => (float)x.At).ToList();
        if (!before) { colors.Insert(0, new SKColorF(0, 0, 0, 0)); at.Insert(0, at[0]); }
        if (!after) { colors.Add(new SKColorF(0, 0, 0, 0)); at.Add(at[^1]); }
        using var shader = SKShader.CreateLinearGradient(
            start.Sk, end.Sk, [.. colors], null, [.. at], SKShaderTileMode.Clamp);
        using var paint = new SKPaint { Shader = shader, IsAntialias = true, BlendMode = Blend(s.Blend) };
        paint.ColorF = new SKColorF(0, 0, 0, (float)Math.Clamp(s.Alpha, 0, 1));
        sk.DrawPaint(paint);
    }

    /// <summary>A picture over <paramref name="inside"/>, with the alpha and blend mode in force.</summary>
    public void Draw(SKImage image, Rect inside)
    {
        using var paint = new SKPaint { IsAntialias = true, BlendMode = Blend(s.Blend) };
        paint.ColorF = new SKColorF(0, 0, 0, (float)Math.Clamp(s.Alpha, 0, 1));
        sk.DrawImage(image, inside.Sk, new SKSamplingOptions(SKCubicResampler.Mitchell), paint);
    }

    // MARK: text (Ink)

    /// <summary><paramref name="line"/> with its baseline's left end at <paramref name="at"/>, in the fill colour.
    /// </summary>
    internal void DrawText(TextLine line, Point at)
    {
        using var paint = FillPaint();
        line.Draw(sk, at, paint);
    }

    /// <summary>The outline of <paramref name="line"/>, <paramref name="width"/> wide, with round joins.</summary>
    internal void StrokeText(TextLine line, Point at, double width)
    {
        using var outline = line.Outline(at);
        using var paint = StrokePaint();
        paint.StrokeWidth = (float)width;
        paint.StrokeJoin = SKStrokeJoin.Round;
        paint.PathEffect = null;
        sk.DrawPath(outline, paint);
    }

    // MARK: Skia

    SKPaint FillPaint() => new()
    {
        IsAntialias = true,
        Style = SKPaintStyle.Fill,
        ColorF = s.Fill.Sk(s.Alpha),
        BlendMode = Blend(s.Blend),
    };

    SKPaint StrokePaint()
    {
        var p = new SKPaint
        {
            IsAntialias = true,
            Style = SKPaintStyle.Stroke,
            ColorF = s.Stroke.Sk(s.Alpha),
            BlendMode = Blend(s.Blend),
            StrokeWidth = (float)s.LineWidth,
            StrokeMiter = (float)s.MiterLimit,
            StrokeCap = Cap(s.Cap),
            StrokeJoin = Join(s.Join),
        };
        if (s.Dash is { } dash)
        {
            // CoreGraphics repeats an odd list; Skia wants pairs
            var pairs = dash.Length % 2 == 0 ? dash : [.. dash, .. dash];
            p.PathEffect = SKPathEffect.CreateDash([.. pairs.Select(x => (float)x)], (float)s.DashPhase);
        }
        return p;
    }

    internal static SKStrokeCap Cap(LineCap c) =>
        c switch { LineCap.Round => SKStrokeCap.Round, LineCap.Square => SKStrokeCap.Square, _ => SKStrokeCap.Butt };

    internal static SKStrokeJoin Join(LineJoin j) =>
        j switch { LineJoin.Round => SKStrokeJoin.Round, LineJoin.Bevel => SKStrokeJoin.Bevel, _ => SKStrokeJoin.Miter };

    static SKBlendMode Blend(BlendMode m) => m switch
    {
        BlendMode.Clear => SKBlendMode.Clear,
        BlendMode.DestinationOut => SKBlendMode.DstOut,
        BlendMode.DestinationIn => SKBlendMode.DstIn,
        BlendMode.Copy => SKBlendMode.Src,
        _ => SKBlendMode.SrcOver,
    };
}
