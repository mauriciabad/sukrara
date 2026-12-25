// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;

namespace Sukrara.Graph;

// The drawing layer's shapes: CoreGraphics' names and rules (CGPoint, CGRect, CGPath, CGColor), so a twin of a Mac
// drawing file reads like it line by line. Everything is y-down and in points, as the Mac draws the card.

public readonly record struct Point(double X, double Y)
{
    public static readonly Point Zero = new(0, 0);
    internal SKPoint Sk => new((float)X, (float)Y);
}

public readonly record struct Size(double Width, double Height);

/// <summary>CGRect: an origin and a size.</summary>
public readonly record struct Rect(double X, double Y, double Width, double Height)
{
    public Rect(Point origin, Size size) : this(origin.X, origin.Y, size.Width, size.Height) { }

    public double MinX => X;
    public double MinY => Y;
    public double MaxX => X + Width;
    public double MaxY => Y + Height;
    public double MidX => X + Width / 2;
    public double MidY => Y + Height / 2;
    public Point Origin => new(X, Y);
    public Size Size => new(Width, Height);
    public Point Center => new(MidX, MidY);
    public bool IsEmpty => Width <= 0 || Height <= 0;

    public Rect Inset(double dx, double dy) => new(X + dx, Y + dy, Width - 2 * dx, Height - 2 * dy);
    public Rect Offset(double dx, double dy) => this with { X = X + dx, Y = Y + dy };

    /// <summary>CGRect.contains(point): the left and top edges belong to it, the right and bottom ones don't.</summary>
    public bool Contains(Point p) => p.X >= MinX && p.X < MaxX && p.Y >= MinY && p.Y < MaxY;
    public bool Contains(Rect r) => r.MinX >= MinX && r.MaxX <= MaxX && r.MinY >= MinY && r.MaxY <= MaxY;

    /// <summary>CGRect.intersects: rectangles that only touch don't.</summary>
    public bool Intersects(Rect r) => r.MinX < MaxX && r.MaxX > MinX && r.MinY < MaxY && r.MaxY > MinY;

    /// <summary>What both cover; null = nothing (CGRect.null).</summary>
    public Rect? Intersection(Rect r)
    {
        double x0 = Math.Max(MinX, r.MinX), x1 = Math.Min(MaxX, r.MaxX);
        double y0 = Math.Max(MinY, r.MinY), y1 = Math.Min(MaxY, r.MaxY);
        return x1 < x0 || y1 < y0 ? null : new Rect(x0, y0, x1 - x0, y1 - y0);
    }

    public Rect Union(Rect r)
    {
        double x0 = Math.Min(MinX, r.MinX), y0 = Math.Min(MinY, r.MinY);
        return new Rect(x0, y0, Math.Max(MaxX, r.MaxX) - x0, Math.Max(MaxY, r.MaxY) - y0);
    }

    internal SKRect Sk => new((float)MinX, (float)MinY, (float)MaxX, (float)MaxY);
    internal static Rect Of(SKRect r) => new(r.Left, r.Top, r.Width, r.Height);
}

/// <summary>An sRGB colour, 0…1 each (CGColor).</summary>
public readonly record struct Color(double R, double G, double B, double Alpha = 1)
{
    /// <summary>0xRRGGBB, opaque (GraphPalette.hex).</summary>
    public static Color Hex(uint v) => new(((v >> 16) & 0xFF) / 255.0, ((v >> 8) & 0xFF) / 255.0, (v & 0xFF) / 255.0);

    /// <summary>CGColor.copy(alpha:).</summary>
    public Color WithAlpha(double alpha) => this with { Alpha = alpha };

    /// <summary><c>a(_: Int)</c> of the Mac: the alpha from 0…255.</summary>
    public Color A(int alpha) => WithAlpha(alpha / 255.0);

    /// <summary><c>a(_: CGFloat)</c> of the Mac: the alpha from 0…1.</summary>
    public Color A(double alpha) => WithAlpha(alpha);

    /// <summary>#RRGGBB, for tests and messages.</summary>
    public string HexText => $"#{Byte(R):X2}{Byte(G):X2}{Byte(B):X2}";

    static byte Byte(double v) => (byte)Math.Round(Math.Clamp(v, 0, 1) * 255, MidpointRounding.AwayFromZero);

    internal SKColorF Sk(double alpha) => new((float)R, (float)G, (float)B, (float)Math.Clamp(Alpha * alpha, 0, 1));
}

public enum LineCap { Butt, Round, Square }

public enum LineJoin { Miter, Round, Bevel }

public enum FillRule { Winding, EvenOdd }

/// <summary>CGPath / CGMutablePath.</summary>
public sealed class DrawPath
{
    // kept as built; a Skia path is made for each use, so a path can be read while it is still being added to
    readonly SKPathBuilder b = new();
    bool open;

    public bool IsEmpty { get; private set; } = true;
    public Point CurrentPoint { get; private set; }
    Point start;

    public DrawPath Move(Point to)
    {
        b.MoveTo(to.Sk);
        (CurrentPoint, start, open, IsEmpty) = (to, to, true, false);
        return this;
    }

    public DrawPath AddLine(Point to)
    {
        if (!open) return Move(to);
        b.LineTo(to.Sk);
        CurrentPoint = to;
        return this;
    }

    public DrawPath AddLines(IEnumerable<Point> between)
    {
        var first = true;
        foreach (var p in between)
        {
            if (first) Move(p); else AddLine(p);
            first = false;
        }
        return this;
    }

    public DrawPath AddCurve(Point to, Point control1, Point control2)
    {
        b.CubicTo(control1.Sk, control2.Sk, to.Sk);
        CurrentPoint = to;
        return this;
    }

    public DrawPath AddQuadCurve(Point to, Point control)
    {
        b.QuadTo(control.Sk, to.Sk);
        CurrentPoint = to;
        return this;
    }

    /// <summary>CoreGraphics' arc: a line from the current point to its start, then from <paramref name="startAngle"/>
    /// to <paramref name="endAngle"/> with growing angles unless <paramref name="clockwise"/> (in a y-down drawing
    /// growing angles turn clockwise on screen, as on the Mac).</summary>
    public DrawPath AddArc(Point center, double radius, double startAngle, double endAngle, bool clockwise)
    {
        const double turn = 2 * Math.PI;
        var sweep = endAngle - startAngle;
        if (!clockwise)
        {
            if (sweep > turn) sweep = turn;
            while (sweep < 0) sweep += turn;
        }
        else
        {
            if (sweep < -turn) sweep = -turn;
            while (sweep > 0) sweep -= turn;
        }
        Point At(double a) => new(center.X + radius * Math.Cos(a), center.Y + radius * Math.Sin(a));
        AddLine(At(startAngle));
        if (sweep == 0 || radius <= 0) return this;
        var oval = new Rect(center.X - radius, center.Y - radius, 2 * radius, 2 * radius).Sk;
        // Skia takes a whole turn as none: two halves
        var parts = Math.Abs(sweep) > turn * 0.999 ? 2 : 1;
        const double deg = 180 / Math.PI;
        for (var i = 0; i < parts; i++)
            b.ArcTo(oval, (float)((startAngle + sweep * i / parts) * deg), (float)(sweep / parts * deg), false);
        CurrentPoint = At(startAngle + sweep);
        return this;
    }

    public DrawPath AddRect(Rect r)
    {
        b.AddRect(r.Sk);
        return Added(r.Origin);
    }

    public DrawPath AddEllipse(Rect inside)
    {
        b.AddOval(inside.Sk);
        return Added(new Point(inside.MaxX, inside.MidY));
    }

    public DrawPath AddRoundedRect(Rect r, double cornerWidth, double cornerHeight)
    {
        b.AddRoundRect(new SKRoundRect(r.Sk, (float)cornerWidth, (float)cornerHeight));
        return Added(r.Origin);
    }

    public DrawPath AddPath(DrawPath other)
    {
        if (other.IsEmpty) return this; // nothing to add: the current point stays
        using var p = other.Sk();
        b.AddPath(p);
        (CurrentPoint, start, open, IsEmpty) = (other.CurrentPoint, other.start, other.open, IsEmpty && other.IsEmpty);
        return this;
    }

    DrawPath Added(Point at)
    {
        (CurrentPoint, start, open, IsEmpty) = (at, at, false, false);
        return this;
    }

    public DrawPath CloseSubpath()
    {
        if (!open) return this;
        b.Close();
        // as CoreGraphics: what is added next starts at the subpath's start
        CurrentPoint = start;
        b.MoveTo(start.Sk);
        return this;
    }

    public static DrawPath RoundedRect(Rect r, double cornerWidth, double cornerHeight) =>
        new DrawPath().AddRoundedRect(r, cornerWidth, cornerHeight);

    public static DrawPath Ellipse(Rect inside) => new DrawPath().AddEllipse(inside);

    public static DrawPath Rectangle(Rect r) => new DrawPath().AddRect(r);

    /// <summary>The outline a stroke of this path covers (CGPath.copy(strokingWithWidth:…)).</summary>
    public DrawPath Stroked(double width, LineCap cap, LineJoin join, double miterLimit)
    {
        using var paint = new SKPaint
        {
            Style = SKPaintStyle.Stroke,
            StrokeWidth = (float)width,
            StrokeMiter = (float)miterLimit,
            StrokeCap = Canvas.Cap(cap),
            StrokeJoin = Canvas.Join(join),
        };
        using var p = Sk();
        using var outline = paint.GetFillPath(p);
        return Of(outline);
    }

    internal static DrawPath Of(SKPath? path)
    {
        var d = new DrawPath();
        if (path is null || path.IsEmpty) return d;
        d.b.AddPath(path);
        d.IsEmpty = false;
        return d;
    }

    /// <summary>The box of the drawn curve itself, not of its control points (CGPath.boundingBoxOfPath).</summary>
    public Rect BoundingBoxOfPath
    {
        get
        {
            using var p = Sk();
            return Rect.Of(p.TightBounds);
        }
    }

    public bool Contains(Point point, FillRule rule = FillRule.Winding)
    {
        using var p = Sk(rule);
        return p.Contains((float)point.X, (float)point.Y);
    }

    internal SKPath Sk(FillRule rule = FillRule.Winding)
    {
        var p = b.Snapshot();
        p.FillType = rule == FillRule.EvenOdd ? SKPathFillType.EvenOdd : SKPathFillType.Winding;
        return p;
    }
}
