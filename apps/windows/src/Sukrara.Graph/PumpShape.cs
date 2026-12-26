// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Concurrent;
using System.Collections.Frozen;
using Sukrara.Core;

namespace Sukrara.Graph;

// MARK: - Outlines (unit radius, centred on 0, y-down, clockwise from the top)

static class PumpOutline
{
    public static Point[] Circle(int n = 240) =>
    [
        .. Enumerable.Range(0, n).Select(i =>
        {
            var a = -Math.PI / 2 + 2 * Math.PI * i / n;
            return new Point(Math.Cos(a), Math.Sin(a));
        }),
    ];

    internal static double Hypot(double x, double y) => Math.Sqrt(x * x + y * y);

    /// <summary>A bead (f = 0) that grows a drop's point as <paramref name="f"/> rises: the body shrinks and drops so
    /// the point reaches the top; the point's sides hollow near the tip, as a falling drop. Returns the outline, where
    /// the words centre and the radius they scale with.</summary>
    public static (Point[] Pts, Point C, double R) Drop(double f)
    {
        if (!(f > 0.004)) return (Circle(), Point.Zero, 1);
        var g = Math.Pow(f, 0.7);
        double b = 1 - 0.27 * g, cy = 1 - b;
        var A = new Point(0, -1);
        var phi = Math.Acos(Math.Min(1, b / (cy + 1)));
        var psi = phi + (Math.PI / 2 - phi) * 0.22 * g;
        var J = new Point(b * Math.Sin(psi), cy - b * Math.Cos(psi));
        var tJ = new Point(Math.Cos(psi), Math.Sin(psi));
        var alpha = (Math.PI / 2 - phi) * (1 - 0.45 * g);
        var L = Hypot(J.X - A.X, J.Y - A.Y);
        var P1 = new Point(A.X + L * 0.42 * Math.Sin(alpha), A.Y + L * 0.42 * Math.Cos(alpha));
        var P2 = new Point(J.X - L * 0.38 * tJ.X, J.Y - L * 0.38 * tJ.Y);
        Point Cubic(double t)
        {
            var u = 1 - t;
            return new Point(
                u * u * u * A.X + 3 * u * u * t * P1.X + 3 * u * t * t * P2.X + t * t * t * J.X,
                u * u * u * A.Y + 3 * u * u * t * P1.Y + 3 * u * t * t * P2.Y + t * t * t * J.Y);
        }
        var pts = new List<Point>(300);
        for (var i = 0; i < 60; i++) pts.Add(Cubic(i / 60.0));
        double a0 = -Math.PI / 2 + psi, a1 = -Math.PI / 2 + 2 * Math.PI - psi;
        for (var i = 0; i < 180; i++)
        {
            var a = a0 + (a1 - a0) * i / 180;
            pts.Add(new Point(b * Math.Cos(a), cy + b * Math.Sin(a)));
        }
        for (var i = 0; i < 60; i++)
        {
            var p = Cubic(1 - i / 60.0);
            pts.Add(new Point(-p.X, p.Y));
        }
        return ([.. pts], new Point(0, cy), b);
    }

    /// <summary>The Material cookie: a circle (f = 0) whose edge ruffles into 9 soft lobes as <paramref name="f"/>
    /// rises (the outer edge stays 1).</summary>
    public static Point[] Cookie(double f, int lobes = 9)
    {
        var A = f < 0.004 ? 0 : 0.03 + 0.12 * f;
        var R = 1 / (1 + A);
        return
        [
            .. Enumerable.Range(0, 360).Select(i =>
            {
                var a = -Math.PI / 2 + 2 * Math.PI * i / 360;
                var rr = R * (1 + A * Math.Cos(lobes * (a + Math.PI / 2)));
                return new Point(rr * Math.Cos(a), rr * Math.Sin(a));
            }),
        ];
    }

    /// <summary>A stop sign: an octagon with a flat top and soft corners, from the top centre clockwise.</summary>
    public static Point[] Octagon(double round = 0.12)
    {
        var v = Enumerable.Range(0, 8).Select(i =>
        {
            var a = -Math.PI / 2 + Math.PI / 8 + i * Math.PI / 4;
            return new Point(Math.Cos(a), Math.Sin(a));
        }).ToArray();
        List<Point> pts = [new Point(0, -Math.Cos(Math.PI / 8))];
        for (var i = 0; i < 8; i++)
        {
            Point p = v[i], prev = v[(i + 7) % 8], next = v[(i + 1) % 8];
            var cut = Hypot(next.X - p.X, next.Y - p.Y) * round;
            Point Toward(Point q)
            {
                var l = Hypot(q.X - p.X, q.Y - p.Y);
                return new Point(p.X + (q.X - p.X) * cut / l, p.Y + (q.Y - p.Y) * cut / l);
            }
            Point a = Toward(prev), b = Toward(next);
            for (var j = 0; j <= 12; j++)
            {
                double t = j / 12.0, u = 1 - t;
                pts.Add(new Point(
                    u * u * a.X + 2 * u * t * p.X + t * t * b.X, u * u * a.Y + 2 * u * t * p.Y + t * t * b.Y));
            }
        }
        return [.. pts];
    }

    /// <summary>The outline for <paramref name="face"/> around <paramref name="c"/> at radius <paramref name="r"/>:
    /// points, where the words centre, the radius they scale with.</summary>
    public static (Point[] Pts, Point Tc, double Tr) Of(PumpFace face, Point c, double r)
    {
        Point[] unit;
        var tc = Point.Zero;
        double tr = 1;
        switch (face.Outline)
        {
            case FaceOutline.Octagon:
                unit = Octagon();
                tr = Math.Cos(Math.PI / 8);
                break;
            case FaceOutline.Drop:
                (unit, tc, tr) = Drop(face.Level);
                break;
            default:
                unit = Cookie(face.Level);
                // a little outside the ruffle's valleys, so the words stay centred however deep it is
                var valley = unit.Min(p => Hypot(p.X, p.Y));
                tr = valley + (1 - valley) * 0.25;
                break;
        }
        return (
            [.. unit.Select(p => new Point(c.X + p.X * r, c.Y + p.Y * r))],
            new Point(c.X + tc.X * r, c.Y + tc.Y * r), tr * r);
    }

    public static DrawPath Path(IEnumerable<Point> pts) => new DrawPath().AddLines(pts).CloseSubpath();

    /// <summary>The outline moved <paramref name="dist"/> inwards along its normals (dense outlines only).</summary>
    public static Point[] Inset(Point[] pts, double dist)
    {
        var n = pts.Length;
        double a = 0;
        for (var i = 0; i < n; i++)
        {
            Point p = pts[i], q = pts[(i + 1) % n];
            a += p.X * q.Y - q.X * p.Y;
        }
        double sgn = a > 0 ? 1 : -1;
        var moved = new Point[n];
        for (var i = 0; i < n; i++)
        {
            Point p0 = pts[(i - 1 + n) % n], p1 = pts[(i + 1) % n];
            double tx = p1.X - p0.X, ty = p1.Y - p0.Y;
            var l = Math.Max(Hypot(tx, ty), 1e-6);
            tx /= l;
            ty /= l;
            moved[i] = new Point(pts[i].X - ty * sgn * dist, pts[i].Y + tx * sgn * dist);
        }
        return moved;
    }
}

// MARK: - The band: every border, one width, an exact region on the outline (round 5)

/// <summary>The band inside an outline, <c>w</c> wide: the outline minus the outline moved <c>w</c> in (a parallel
/// curve whose loop at a sharp apex is cut off), so it fills the drop's tip itself. Lengths run along its centre line
/// from the apex / top centre clockwise; progress pieces are cut square across it.</summary>
sealed class PumpBand
{
    // O the outline, I and C it moved in by the band and by half of it; X, Y where C and I cross at a sharp apex
    readonly Point[] O, I, C;
    readonly bool sharp;
    readonly int lo, hi;
    readonly Point tip, Y, X;
    /// <summary>The centre line's length at an index.</summary>
    readonly SortedDictionary<int, double> at = [];
    readonly double total;
    int N => O.Length;

    /// <summary>The band's inner edge.</summary>
    public Point[] Inner { get; }

    static Point? Cross(Point a, Point b, Point c, Point e)
    {
        Point r = new(b.X - a.X, b.Y - a.Y), q = new(e.X - c.X, e.Y - c.Y);
        var den = r.X * q.Y - r.Y * q.X;
        if (!(Math.Abs(den) > 1e-9)) return null;
        double t = ((c.X - a.X) * q.Y - (c.Y - a.Y) * q.X) / den, u = ((c.X - a.X) * r.Y - (c.Y - a.Y) * r.X) / den;
        return t > 0 && t < 1 && u > 0 && u < 1 ? new Point(a.X + r.X * t, a.Y + r.Y * t) : null;
    }

    /// <summary>The moved sides' outermost crossing near index 0 (a sharp apex): the trimmed line and where it was cut.
    /// </summary>
    static (Point[] Pts, int I, int J, Point X)? Trim(Point[] q)
    {
        var n = q.Length;
        if (n <= 8) return null;
        (int I, int J, Point X)? best = null;
        for (var i = 0; i < n / 4; i++)
        {
            for (var j = n - 1; j >= 3 * n / 4; j--)
            {
                if (i == 0 && j == n - 1) continue;
                if (Cross(q[i], q[i + 1], q[j], q[(j + 1) % n]) is { } x
                    && (best is not { } b || i + (n - j) > b.I + (n - b.J)))
                    best = (i, j, x);
            }
        }
        return best is { } f ? ([f.X, .. q[(f.I + 1)..(f.J + 1)]], f.I, f.J, f.X) : null;
    }

    static double Length(Point a, Point b) => PumpOutline.Hypot(a.X - b.X, a.Y - b.Y);

    public PumpBand(Point[] pts, double w)
    {
        var n = pts.Length;
        O = pts;
        C = PumpOutline.Inset(pts, w / 2);
        I = PumpOutline.Inset(pts, w);
        tip = pts[0];
        if (Trim(I) is { } ti && Trim(C) is { } tc)
        {
            var acc = Length(C[tc.I + 1], tc.X);
            for (var k = tc.I + 1; k <= tc.J; k++)
            {
                if (k > tc.I + 1) acc += Length(C[k], C[k - 1]);
                at[k] = acc;
            }
            (sharp, lo, hi, Y, X) = (true, ti.I + 1, ti.J, ti.X, tc.X);
            total = acc + Length(tc.X, C[tc.J]);
            Inner = ti.Pts;
            return;
        }
        double sum = 0;
        at[0] = 0;
        for (var k = 1; k <= n; k++)
        {
            sum += Length(C[k % n], C[k - 1]);
            at[k] = sum;
        }
        (sharp, lo, hi, Y, X, total, Inner) = (false, 0, n, I[0], C[0], sum, I);
    }

    double? At(int k) => at.TryGetValue(k, out var s) ? s : null;

    /// <summary>The fractional index at centre-line length <paramref name="s"/>, within the band's valid stretch.
    /// </summary>
    double Position(double s)
    {
        var k = lo;
        while (k < hi && At(k + 1) is { } next && next < s) k++;
        if (At(k) is not { } s0 || k >= hi || At(k + 1) is not { } s1) return Math.Min(Math.Max(k, lo), hi);
        return k + Math.Max(0, Math.Min(1, (s - s0) / Math.Max(s1 - s0, 1e-6)));
    }

    static Point Lerp(Point[] a, double p)
    {
        int n = a.Length, k = (int)Math.Floor(p);
        var f = p - k;
        Point u = a[((k % n) + n) % n], v = a[(((k + 1) % n) + n) % n];
        return new Point(u.X + (v.X - u.X) * f, u.Y + (v.Y - u.Y) * f);
    }

    /// <summary>The band's piece from length <paramref name="s0"/> to <paramref name="s1"/>, cut square across; at a
    /// sharp apex it takes its half of the tip.</summary>
    DrawPath Piece(double s0, double s1)
    {
        if (!sharp && s1 > total + 0.01)
            return new DrawPath().AddPath(Piece(s0, total)).AddPath(Piece(0, s1 - total));
        var startApex = sharp && s0 <= (At(lo) ?? 0);
        var endApex = sharp && s1 >= (At(hi) ?? total);
        if (startApex && endApex)
            return new DrawPath().AddPath(PumpOutline.Path(O)).AddPath(PumpOutline.Path(Inner));
        List<Point> outer = [], inn = [];
        double pa = startApex ? lo : Position(s0), pb = endApex ? hi : Position(s1);
        if (startApex)
        {
            outer.Add(tip);
            for (var k = 1; k <= Math.Max(1, (int)Math.Floor(pb)); k++) outer.Add(O[k % N]);
        }
        else
        {
            outer.Add(Lerp(O, pa));
            for (var k = (int)Math.Ceiling(pa); k <= (int)Math.Floor(pb); k++) outer.Add(O[k % N]);
        }
        if (endApex)
        {
            var k0 = (int)Math.Ceiling(pa);
            for (var k = k0; k <= N - 1; k++) outer.Add(O[k]);
            outer.Add(tip);
            inn.Add(Y);
            for (var k = hi; k >= k0; k--) inn.Add(I[k]);
            inn.Add(Lerp(I, pa));
        }
        else
        {
            outer.Add(Lerp(O, pb));
            inn.Add(Lerp(I, pb));
            var lowK = startApex ? lo : (int)Math.Ceiling(pa);
            for (var k = (int)Math.Floor(pb); k >= lowK; k--) inn.Add(I[k % N]);
            inn.Add(startApex ? Y : Lerp(I, pa));
        }
        return PumpOutline.Path(outer.Concat(inn));
    }

    /// <summary>The whole band (a track, the 0u outline, a low fill's border).</summary>
    public void Fill(Canvas ctx, Color col)
    {
        ctx.SaveGState();
        ctx.AddPath(PumpOutline.Path(O));
        ctx.AddPath(PumpOutline.Path(Inner));
        ctx.SetFillColor(col);
        ctx.FillPath(FillRule.EvenOdd);
        ctx.RestoreGState();
    }

    /// <summary>The progress, clockwise for <paramref name="share"/> of the band, round caps centred on it: from the
    /// top centre, or from the drop's apex vertical where the centre lines meet (X), its body cut square there; the tip
    /// above stays the track's, so the drop stays sharp.</summary>
    public void Run(Canvas ctx, double share, double w, Color col)
    {
        var s1 = total * Math.Max(0.005, Math.Min(1, share));
        ctx.SaveGState();
        ctx.SetFillColor(col);
        void Dot(Point c) => ctx.FillEllipse(new Rect(c.X - w / 2, c.Y - w / 2, w, w));
        if (sharp && share < 0.999 && at.Count > 0)
        {
            var q = C[Math.Min(N - 1, at.Keys.First() + 4)];
            double dx = q.X - X.X, dy = q.Y - X.Y;
            var l = Math.Max(PumpOutline.Hypot(dx, dy), 1e-6);
            dx /= l;
            dy /= l;
            var L = w * 40;
            ctx.SaveGState();
            ctx.AddPath(PumpOutline.Path(
            [
                new Point(X.X + dy * L, X.Y - dx * L), new Point(X.X + dy * L + dx * L, X.Y - dx * L + dy * L),
                new Point(X.X - dy * L + dx * L, X.Y + dx * L + dy * L), new Point(X.X - dy * L, X.Y + dx * L),
            ]));
            ctx.Clip();
            ctx.AddPath(Piece(0, s1));
            ctx.FillPath(FillRule.EvenOdd);
            ctx.RestoreGState();
            Dot(X);
        }
        else
        {
            ctx.AddPath(Piece(0, s1));
            ctx.FillPath(FillRule.EvenOdd);
            if (!sharp && share < 0.999) Dot(C[0]);
        }
        if (share < 0.999) Dot(Lerp(C, sharp && s1 >= (At(hi) ?? total) ? hi : Position(s1)));
        ctx.RestoreGState();
    }

    /// <summary>Whole dashes on the band, one centred on the apex / top centre.</summary>
    public void Dashes(Canvas ctx, double w, Color col)
    {
        var k = Math.Max(6, Num.Rounded(total / (w * 2.6)));
        double unit = total / k, a = unit * 0.55;
        ctx.SaveGState();
        ctx.SetFillColor(col);
        for (var m = 0; m < (int)k; m++)
        {
            var mid = m * unit;
            if (m == 0)
            {
                ctx.AddPath(Piece(0, a / 2));
                ctx.AddPath(Piece(total - a / 2, total));
            }
            else
            {
                ctx.AddPath(Piece(mid - a / 2, mid + a / 2));
            }
        }
        ctx.FillPath(FillRule.EvenOdd);
        ctx.RestoreGState();
    }
}

// MARK: - The shape

/// <summary>The active-insulin shape in the card's main slot (docs/50 "The active-insulin shape"): the drop or the
/// cookie filled by active insulin on the log curve, the point / ruffle for what goes in now, the number and the rate
/// under it, every state of docs/50's table. Every colour opaque (<see cref="PumpInks"/>), every border the
/// band.</summary>
static class PumpShape
{
    /// <summary>The band's width: max(2.2 pt, 0.13 r), the same for every border, the dashes' ring half of
    /// it.</summary>
    public static double BandWidth(double r, double d) => Math.Max(2.2 * d, r * 0.13);

    /// <summary>Draws <paramref name="face"/> (its inks <paramref name="k"/>) centred on <paramref name="center"/> at
    /// <paramref name="radius"/>; returns what it wrote, for the layout report.</summary>
    public static string Draw(
        Canvas ctx, PumpFace face, PumpInks k, Point center, double radius, double d, CardWords words)
    {
        var (pts, tc, tr) = PumpOutline.Of(face, center, radius);
        var shape = PumpOutline.Path(pts);
        var bw = BandWidth(radius, d);
        var band = new PumpBand(pts, bw);
        // 1. the body; every border is the band, on the edge
        switch (face.Border)
        {
            case FaceBorder.Band or FaceBorder.Fade:
                ctx.SetFillColor(k.Fill.Cg);
                ctx.Fill(shape);
                band.Fill(ctx, k.Band.Cg);
                break;
            case FaceBorder.Dashed:
                // one dashed ring half the band wide on the silhouette: the shape in the gaps' grey, the inside in the
                // fill's, then the dashes
                var thin = new PumpBand(pts, bw / 2);
                ctx.SetFillColor(k.Gap.Cg);
                ctx.Fill(shape);
                ctx.SetFillColor(k.Fill.Cg);
                ctx.Fill(PumpOutline.Path(thin.Inner));
                thin.Dashes(ctx, bw, k.Band.Cg);
                break;
            case FaceBorder.Ring:
                // the fill keeps clear of the ring by a band and a gap (everything that near the edge erased in its
                // layer)
                ctx.SaveGState();
                ctx.BeginTransparencyLayer(shape.BoundingBoxOfPath.Inset(-2, -2));
                ctx.SetFillColor(k.Fill.Cg);
                ctx.Fill(shape);
                ctx.SetBlendMode(BlendMode.DestinationOut);
                ctx.SetLineWidth(2 * bw * 1.55);
                ctx.SetLineJoin(LineJoin.Round);
                ctx.SetStrokeColor(Color.Hex(0));
                ctx.Stroke(shape);
                ctx.EndTransparencyLayer();
                ctx.RestoreGState();
                band.Fill(ctx, k.Band.Cg);
                band.Run(ctx, face.Ring ?? 0, bw, k.Progress.Cg);
                break;
            default:
                ctx.SetFillColor(k.Fill.Cg);
                ctx.Fill(shape);
                break;
        }
        // 2. the words, as large as the outline's circle lets them (PumpWords): the number, one line under it, an icon
        // over it on the shape alone
        var (w, R) = Words(face, tr, bw, d);
        Ink.Draw(
            ctx, face.Main, tc.X, tc.Y + w.Baseline, Font(w.Number, FontWeight.Heavy), k.Ink.Cg, 0.5, face.Strike);
        var under = w.Under > 0 ? face.Under : null;
        if (under != null)
            Ink.Draw(ctx, under, tc.X, tc.Y + w.UnderBaseline, Font(w.Under, FontWeight.Bold), k.Under.Cg, 0.5);
        if (face.Icon is { } icon)
        {
            var h = R * PumpWords.Icon;
            PumpIcons.Draw(ctx, icon, new Rect(tc.X - h / 2, tc.Y + w.Icon - h / 2, h, h), k.Icon.Cg);
        }
        return under is null ? face.Main : $"{face.Main} {under}";
    }

    /// <summary>The words of <paramref name="face"/> in an outline whose text circle is <paramref name="circle"/> wide
    /// (radius) and whose border <paramref name="band"/>, and the radius left for them inside it.</summary>
    public static (PumpWords.Fitted Fit, double Radius) Words(PumpFace face, double circle, double band, double d)
    {
        var R = Math.Max(
            circle * 0.5, circle - (face.Border == FaceBorder.Ring ? band * 1.95 : face.Banded ? band * 1.15 : 0));
        var isWord = face.UnderKind == FaceUnder.Word;
        PumpWords.Line? line = null;
        if (face.Under is { } under)
        {
            var text = PumpWords.Text.Of(under, FontWeight.Bold);
            line = new PumpWords.Line(
                text,
                Target: R * (face.Border == FaceBorder.Ring
                    ? PumpWords.RingLine : Math.Min(PumpWords.LineSize, PumpWords.LineWidth / text.Width)),
                Floor: (isWord ? 4 : 7) * d, Drop: !isWord || face.Border == FaceBorder.Ring);
        }
        var fit = PumpWords.Fit(
            R, R * PumpWords.Margin(face.Border), 1.8 * d, PumpWords.Text.Of(face.Main, FontWeight.Heavy), line,
            face.Icon != null);
        return (fit, R);
    }

    static DrawFont Font(double size, FontWeight w) => Ink.Font(size, w);
}

/// <summary>The words on the shape, as large as its text circle lets them (contracts/graph/pump/shape.json <c>fit</c>,
/// README.md "The words on the shape"): the number, at most one line under it, a state's icon over it, every corner a
/// margin clear of the circle.</summary>
static class PumpWords
{
    /// <summary>The line's size and a bolus's ring's, × the circle's radius; the icon's, and the gap between two rows.
    /// </summary>
    public const double LineSize = 0.44, RingLine = 0.56, Icon = 0.56, Gap = 0.13;
    /// <summary>The line at most this wide, × the radius: a long word ("22m ago") leaves the widest part to the number.
    /// </summary>
    public const double LineWidth = 1.5;
    /// <summary>The number at most this large with a line under it, and alone.</summary>
    const double Most = 1.18, MostAlone = 1.35;
    /// <summary>What a glyph's round corners leave free of its box's corners, × its height.</summary>
    const double Corner = 0.16;
    /// <summary>The line at most this share of the number, so the number stays the main one; at its least size, the
    /// number at least this many times it, else the line goes (a state's word stays: it says why the number is grey).
    /// </summary>
    const double LineOfNumber = 0.62, NumberOfLine = 1.2;

    /// <summary>The margin to the circle, × its radius: the fill's edge needs air; a band is an edge of its own, a
    /// bolus's ring most of all (the owner, #315).</summary>
    public static double Margin(FaceBorder b) => b switch
    {
        FaceBorder.None => 0.16,
        FaceBorder.Ring => 0.07,
        _ => 0.09,
    };

    /// <summary>A text's width, its cap height and what hangs under its baseline (a decimal comma), in em; every digit
    /// as wide as a 0, so a size never moves with the digits. (The Mac's font has a second design at small sizes, whose
    /// comma hangs lower: <c>smallDescent</c>. Windows' has one.)</summary>
    public readonly record struct Text(double Width, double Cap, double Descent = 0)
    {
        static readonly ConcurrentDictionary<(string, FontWeight), Text> known = new();

        public static Text Of(string s, FontWeight weight)
        {
            if (known.TryGetValue((s, weight), out var t)) return t;
            if (known.Count > 2000) known.Clear();
            var f = Ink.Font(100, weight);
            var digits = string.Concat(s.Select(c => char.IsNumber(c) ? '0' : c));
            return known[(s, weight)] = new Text(
                Ink.Width(digits, f) / 100 - 0.06, f.CapHeight / 100,
                // a digit's own overshoot doesn't count
                Math.Max(0, -Ink.Bounds(s, f).MinY - Overshoot) / 100);
        }
    }

    /// <summary>The line under the number keeps this far (of the radius) from the number's decimal comma.</summary>
    const double Clear = 0.05;
    /// <summary>How far a round digit hangs under its baseline at 100 pt: not a comma.</summary>
    const double Overshoot = 2;

    public readonly record struct Line(Text Text, double Target, double Floor, bool Drop);

    /// <summary>The sizes (the line's 0: none), and the baselines and the icon's centre from the circle's centre
    /// (y-down).</summary>
    public readonly record struct Fitted(
        double Number, double Baseline, double Under, double UnderBaseline, double Icon);

    public static Fitted Fit(double radius, double margin, double gapMin, Text number, Line? under, bool icon)
    {
        var R = radius;
        double rho = R - margin, gap = Math.Max(gapMin, Gap * R), ih = icon ? Icon * R : 0;
        // the rows at these sizes centred in the range they fit in, null when they don't
        Fitted? Place(double n, double u)
        {
            double lo = double.NegativeInfinity, hi = double.PositiveInfinity, y = 0;
            bool Row(double half, double h)
            {
                var c = h * Corner;
                ReadOnlySpan<(double, double)> corners =
                    [(half - c, y), (half, y + c), (half, y + h - c), (half - c, y + h)];
                foreach (var (px, py) in corners)
                {
                    if (!(px <= rho)) return false;
                    var q = Math.Sqrt(rho * rho - px * px);
                    lo = Math.Max(lo, -q - py);
                    hi = Math.Min(hi, q - py);
                }
                y += h;
                return true;
            }
            if (icon)
            {
                if (!Row(ih / 2, ih)) return null;
                y += gap;
            }
            if (!Row(n * number.Width / 2, n * number.Cap)) return null;
            var @base = y;
            if (u > 0 && under is { } line)
            {
                y += Math.Max(gap, n * number.Descent + Clear * R);
                if (!Row(u * line.Text.Width / 2, u * line.Text.Cap)) return null;
            }
            if (!(lo <= hi)) return null;
            var top = (lo + hi) / 2;
            return new Fitted(n, top + @base, u, u > 0 ? top + y : 0, top + ih / 2);
        }
        // the largest number over a line of u
        Fitted? Largest(double u)
        {
            double a = 0.3 * R, b = (u > 0 ? Most : MostAlone) * R;
            if (Place(b, u) is { } whole) return whole;
            if (Place(a, u) is not { } best) return null;
            for (var i = 0; i < 20; i++)
            {
                var m = (a + b) / 2;
                if (Place(m, u) is { } f)
                {
                    a = m;
                    best = f;
                }
                else
                {
                    b = m;
                }
            }
            return best;
        }
        if (under is { } l)
        {
            var top = Math.Max(l.Target, l.Floor);
            for (var k = 0; k < 34; k++)
            {
                var u = Math.Max(l.Floor, top * (1 - 0.03 * k));
                var last = u <= l.Floor;
                if (Largest(u) is { } f
                    && (f.Number * LineOfNumber >= u || last && (f.Number >= NumberOfLine * u || !l.Drop)))
                    return f;
                if (last) break;
            }
        }
        return Largest(0) ?? new Fitted(0.3 * R, 0.15 * R * number.Cap, 0, 0, 0);
    }
}

/// <summary>The states' icons on the shape alone (Material Symbols Rounded, filled, Apache 2.0; viewBox 0 -960 960
/// 960): ❙❙ paused, the half-shield limited, the hand manual, the rocket more insulin, the runner less insulin, the
/// moon sleep. Drawn by their ink, fitted to the box.</summary>
static class PumpIcons
{
    public static readonly FrozenDictionary<OverrideKind, string> Paths = new Dictionary<OverrideKind, string>
    {
        [OverrideKind.Paused] =
            "M640-200q-33 0-56.5-23.5T560-280v-400q0-33 23.5-56.5T640-760q33 0 56.5 23.5T720-680v400q0 33-23.5 56.5T"
            + "640-200Zm-320 0q-33 0-56.5-23.5T240-280v-400q0-33 23.5-56.5T320-760q33 0 56.5 23.5T400-680v400q0 33-23."
            + "5 56.5T320-200Z",
        [OverrideKind.Limited] =
            "M480-84q-7 0-13-1t-12-3q-135-45-215-166.5T160-516v-189q0-25 14.5-45t37.5-29l240-90q14-5 28-5t28 5l240 9"
            + "0q23 9 37.5 29t14.5 45v189q0 140-80 261.5T505-88q-6 2-12 3t-13 1Zm0-80q104-33 172-132t68-220v-189l-240-"
            + "90-240 90v189q0 121 68 220t172 132ZM480-164V-795l-240 90v189q0 121 68 220t172 132Z",
        [OverrideKind.Manual] =
            "M500-40q-142 0-241-99t-99-241v-380q0-17 11.5-28.5T200-800q17 0 28.5 11.5T240-760v240h80v-320q0-17 11.5-"
            + "28.5T360-880q17 0 28.5 11.5T400-840v320h80v-360q0-17 11.5-28.5T520-920q17 0 28.5 11.5T560-880v360h80v-2"
            + "80q0-17 11.5-28.5T680-840q17 0 28.5 11.5T720-800v230q-29 21-44.5 53T660-450v50h-50q-63 0-106.5 43.5T460"
            + "-250v50q0 13 8.5 21.5T490-170q13 0 21.5-8.5T520-200v-50q0-38 26-64t64-26h70q17 0 28.5-11.5T720-380v-70q"
            + "0-38 26-64t64-26q13 0 21.5 8.5T840-510v130q0 142-99 241T500-40Z",
        [OverrideKind.More] =
            "M245-474q26-66 62.5-127T390-716l-52-11q-20-4-39 2t-33 20L140-579q-15 15-11.5 36t23.5 29l93 40Zm588-390q"
            + "-106-5-201.5 41T461-702q-48 48-84.5 104T313-480q-5 13-5 26.5t10 23.5l125 125q10 10 23.5 10t26.5-5q62-27"
            + " 118-63.5T715-448q75-75 121-170.5T877-820q0-8-4-16t-10-14q-6-6-14-10t-16-4ZM579-566q-23-23-23-56.5t23-5"
            + "6.5q23-23 56.5-23t56.5 23q23 23 23 56.5T692-566q-23 23-56.5 23T579-566Zm-92 334 40 93q8 20 29 24t36-11l"
            + "126-126q14-14 20-33.5t2-39.5l-10-52q-55 46-115.5 82.5T487-232Zm-325-86q35-35 85-35.5t85 34.5q35 35 35 8"
            + "5t-35 85q-48 48-113.5 57T87-74q9-66 18.5-131.5T162-318Z",
        [OverrideKind.Less] =
            "M520-80v-200l-84-80-31 138q-4 16-17.5 24.5T358-192l-198-40q-17-3-26-17t-6-31q3-17 17-26.5t31-5.5l152 32"
            + " 64-324-72 28v96q0 17-11.5 28.5T280-440q-17 0-28.5-11.5T240-480v-122q0-12 6.5-21.5T264-638l134-58q35-15"
            + " 51.5-19.5T480-720q21 0 39 11t29 29l40 64q21 34 54.5 59t77.5 33q17 3 28.5 15t11.5 29q0 17-11.5 28t-27.5"
            + " 9q-54-8-101-33.5T540-540l-24 120 72 68q6 6 9 13.5t3 15.5v243q0 17-11.5 28.5T560-40q-17 0-28.5-11.5T520"
            + "-80Zm20-660q-33 0-56.5-23.5T460-820q0-33 23.5-56.5T540-900q33 0 56.5 23.5T620-820q0 33-23.5 56.5T540-74"
            + "0Z",
        [OverrideKind.Sleep] =
            "M524-40q-84 0-157.5-32t-128-86.5Q184-213 152-286.5T120-444q0-128 72-232t193-146q22-8 41 5.5t18 36.5q-3 "
            + "85 27 162t90 137q60 60 137 90t162 27q26-1 38.5 17.5T903-305q-44 120-147.5 192.5T524-40Z",
    }.ToFrozenDictionary();

    static readonly ConcurrentDictionary<OverrideKind, DrawPath> cache = new();

    public static DrawPath? Path(OverrideKind k) =>
        Paths.TryGetValue(k, out var d) ? cache.GetOrAdd(k, _ => SVGPath.Parse(d)) : null;

    /// <summary><paramref name="k"/>'s icon, its ink fitted to <paramref name="box"/> (the larger side) and centred in
    /// it, even-odd (the half-shield's hole).</summary>
    public static void Draw(Canvas ctx, OverrideKind k, Rect box, Color color)
    {
        if (Path(k) is { } p) Fitted(ctx, p, box.Center, Math.Min(box.Width, box.Height), color);
    }

    /// <summary>A symbol's ink with its larger side <paramref name="size"/>, centred on <paramref name="center"/>,
    /// even-odd.</summary>
    internal static void Fitted(Canvas ctx, DrawPath path, Point center, double size, Color color)
    {
        var ink = path.BoundingBoxOfPath;
        Scaled(ctx, path, ink, center, size / Math.Max(Math.Max(ink.Width, ink.Height), 1), color);
    }

    internal static void Scaled(Canvas ctx, DrawPath path, Rect ink, Point center, double k, Color color)
    {
        ctx.SaveGState();
        ctx.TranslateBy(center.X - ink.MidX * k, center.Y - ink.MidY * k);
        ctx.ScaleBy(k, k);
        ctx.SetFillColor(color);
        ctx.Fill(path, FillRule.EvenOdd);
        ctx.RestoreGState();
    }
}
