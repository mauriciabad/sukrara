// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.Graph;

// MARK: - Ring (Ring.swift)

/// <summary>The mark a time-in-range ring wears (TirMark in GlucoseCard.kt; contracts/graph/mark), by the share the
/// ring shows: a laurel from 90 %, a laurel with a flower on each branch tip from 95 %, and at 100 % (no reading in the
/// window outside the ring's range) the crown with the flowered laurel, by that share alone (the user, 2026-10-19: lows
/// don't take it away), every mark the report's 70 % of data. The 100 in the % column beside the chart wears the crown
/// on the same rule (<c>TirMark.Column</c>). In their order: a later one is more.</summary>
enum TirMark { None, Laurel, Flowers, Crown }

static class TirMarks
{
    public static string Raw(this TirMark m) => m.RawValue;

    extension(TirMark)
    {
        public static TirMark Of(TimeInRange tir, TirRange range)
        {
            if (tir.Coverage < Goal.MinCoverage) return TirMark.None;
            var x = tir.Of(range);
            if (x >= 1) return TirMark.Crown;
            var shown = Num.Rounded(x * 100);
            return shown >= 95 ? TirMark.Flowers : shown >= 90 ? TirMark.Laurel : TirMark.None;
        }

        public static bool Column(TimeInRange tir) => TirMark.Of(tir, TirRange.InRange) == TirMark.Crown;
    }
}

/// <summary>The flower a laurel wears from 95 % (Bloom in Blooms.kt; contracts/graph/mark): 95 lavender, 96
/// forget-me-not, 97 daisy, 98 cherry blossom, 99 golden rosette; the crowned 100 % keeps the rosette; 99.6 counts as
/// 99.</summary>
enum Bloom
{
    Lavender,
    [Raw("forget_me_not")] ForgetMeNot,
    Daisy, Cherry, Rosette,
}

/// <summary>The flower drawings (Blooms in Blooms.kt), in units of a ring's radius r: a tip flower just past a laurel
/// stem's end (lavender grows from the stem's end, tangent to it) and the piece shared where two flowered laurels meet.
/// Fixed colours ("reward", not a glucose range); tinted widgets draw them white.</summary>
static class Blooms
{
    extension(Bloom)
    {
        public static Bloom? Of(TimeInRange tir, TirRange range)
        {
            var m = TirMark.Of(tir, range);
            if (m < TirMark.Flowers) return null;
            if (m == TirMark.Crown) return Bloom.Rosette;
            return Math.Min(99, Num.Int(tir.Of(range) * 100)) switch
            {
                95 => Bloom.Lavender,
                96 => Bloom.ForgetMeNot,
                97 => Bloom.Daisy,
                98 => Bloom.Cherry,
                _ => Bloom.Rosette,
            };
        }
    }

    static readonly Color white = new(1, 1, 1);

    public static void Tip(
        Canvas ctx, Bloom b, double cx, double cy, double r, bool isLeft, GraphPalette pal, double alpha) =>
        Faded(ctx, alpha, Around(cx, cx, cy, r), () =>
        {
            if (b == Bloom.Lavender) Spike(ctx, At(cx, cy, r * 1.25, isLeft ? 214 : -34), r, isLeft ? -56 : -124, pal);
            else Flower(ctx, b, At(cx, cy, r * 1.25, isLeft ? 219 : -39), Unit(r, 1), pal);
        });

    /// <summary>Where two flowered laurels meet (rings at <paramref name="lx"/>, <paramref name="rx"/>): lavender grows
    /// a spike from each meeting branch, in its own ring's fade; the others draw one centre piece between the two inner
    /// tips. </summary>
    public static void Center(
        Canvas ctx, Bloom b, double lx, double rx, double cy, double r, GraphPalette pal, double la, double ra)
    {
        if (b == Bloom.Lavender)
        {
            Tip(ctx, b, lx, cy, r, isLeft: false, pal, la);
            Tip(ctx, b, rx, cy, r, isLeft: true, pal, ra);
            return;
        }
        Point p1 = At(lx, cy, r * 1.25, -39), p2 = At(rx, cy, r * 1.25, 219);
        Faded(ctx, Math.Max(la, ra), Around(lx, rx, cy, r),
            () => CenterPiece(ctx, b, new Point((p1.X + p2.X) / 2, p1.Y), Unit(r, 1.3), pal));
    }

    /// <summary>The room a flower drawn by rings of outer radius <paramref name="r"/> centred between
    /// <paramref name="lx"/> and <paramref name="rx"/> can take: what a layer needs (a layer the size of the whole card
    /// made every scroll step of the panel slow).</summary>
    static Rect Around(double lx, double rx, double cy, double r) =>
        new(Math.Min(lx, rx) - 2.5 * r, cy - 2.5 * r, Math.Abs(rx - lx) + 5 * r, 5 * r);

    /// <summary>Faded as one layer that replaces the laurel under it (<c>Slots.DrawUnder</c>'s group), so its leaves
    /// never show through a faded flower.</summary>
    static void Faded(Canvas ctx, double a, Rect room, Action body) => ctx.Replacing(a, room, body);

    static double Rad(double deg) => deg * Math.PI / 180;
    static Point At(double x, double y, double d, double deg) => new(x + d * Math.Cos(Rad(deg)), y + d * Math.Sin(Rad(deg)));
    static double Unit(double r, double k) => r * 0.14 * k;
    static Color C(GraphPalette pal, uint v) => pal.Knockout ? white : Color.Hex(v);

    /// <summary>Tinted widgets keep only the opacity: there the flowers are white with their details cut out
    /// (<c>Cut</c>) or half see-through, so they read as flowers rather than one solid shape.</summary>
    static Color Half(GraphPalette pal, uint v) => pal.Knockout ? white.A(0.5) : Color.Hex(v);

    static void Cut(Canvas ctx, GraphPalette pal, Action body)
    {
        if (!pal.Knockout) return;
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.Clear);
        body();
        ctx.RestoreGState();
    }

    static Color Edge(GraphPalette pal) =>
        !pal.Dark ? Color.Hex(0xC9D3CB) : pal.Bg.Alpha > 0 ? pal.Bg : PillContrast.Black;

    static void Circle(Canvas ctx, Point p, double rad, Color color)
    {
        ctx.SetFillColor(color);
        ctx.FillEllipse(new Rect(p.X - rad, p.Y - rad, 2 * rad, 2 * rad));
    }

    static void Ellipse(
        Canvas ctx, Point p, double rx, double ry, double rot, Color fill, Color? stroke = null, double lineW = 0)
    {
        ctx.SaveGState();
        ctx.TranslateBy(p.X, p.Y);
        ctx.Rotate(Rad(rot));
        var rect = new Rect(-rx, -ry, 2 * rx, 2 * ry);
        ctx.SetFillColor(fill);
        ctx.FillEllipse(rect);
        if (stroke is { } edge)
        {
            ctx.SetStrokeColor(edge);
            ctx.SetLineWidth(lineW);
            ctx.StrokeEllipse(rect);
        }
        ctx.RestoreGState();
    }

    static void LeafPair(Canvas ctx, Point p, double u, GraphPalette pal)
    {
        foreach (var s in (ReadOnlySpan<int>)[-1, 1])
            Ellipse(
                ctx, new Point(p.X + s * u * 1.55, p.Y + u * 0.95), u * 1.3, u * 0.5, s * 28,
                pal.Knockout ? white.A(0.5) : pal.Tight);
    }

    static void Flower(Canvas ctx, Bloom b, Point p, double u, GraphPalette pal)
    {
        switch (b)
        {
            case Bloom.ForgetMeNot: ForgetMeNot(ctx, p, u, pal); break;
            case Bloom.Daisy: Daisy(ctx, p, u, doubled: false, pal); break;
            case Bloom.Cherry: Blossom(ctx, p, u, 0, pal); break;
            case Bloom.Rosette: Rosette(ctx, p, u, pal); break;
            default: Spike(ctx, p, u / 0.14, -90, pal); break;
        }
    }

    static void CenterPiece(Canvas ctx, Bloom b, Point p, double u, GraphPalette pal)
    {
        Point Off(double x, double y) => new(p.X + x * u, p.Y + y * u);
        switch (b)
        {
            case Bloom.ForgetMeNot:
                LeafPair(ctx, p, u, pal);
                foreach (var (x, y) in (ReadOnlySpan<(double, double)>)
                    [(-1.45, 0.55), (1.45, 0.55), (-0.75, -0.7), (0.75, -0.7), (0, 0.25)])
                    ForgetMeNot(ctx, Off(x, y), u * 0.6, pal);
                break;
            case Bloom.Daisy:
                LeafPair(ctx, p, u, pal);
                foreach (var (x, y, s) in (ReadOnlySpan<(double, double, double)>)
                    [(-1.85, 0.55, 0.5), (1.85, 0.55, 0.5), (-1.2, -1.25, 0.34), (1.2, -1.25, 0.34)])
                    Daisy(ctx, Off(x, y), u * s, doubled: false, pal);
                Daisy(ctx, p, u * 0.85, doubled: true, pal);
                break;
            case Bloom.Cherry:
                LeafPair(ctx, p, u, pal);
                Blossom(ctx, Off(-1.6, 0.55), u * 0.58, 20, pal);
                Blossom(ctx, Off(1.6, 0.55), u * 0.58, -20, pal);
                Blossom(ctx, Off(0, -0.2), u, 0, pal);
                break;
            case Bloom.Rosette:
                // an award rosette with two ribbon tails hanging into the gap
                foreach (var (s, v) in (ReadOnlySpan<(int, uint)>)[(1, 0xC98A12), (-1, 0xB57A0E)])
                {
                    ctx.BeginPath();
                    ctx.AddLines(
                        [Off(s * -0.25, 0.3), Off(s * -1.35, 2.75), Off(s * -0.9, 2.45), Off(s * -0.62, 3.0),
                            Off(s * 0.35, 0.55)]);
                    ctx.ClosePath();
                    ctx.SetFillColor(s > 0 ? C(pal, v) : Half(pal, v));
                    ctx.FillPath();
                }
                Rosette(ctx, p, u * 1.1, pal);
                break;
            default: Spike(ctx, p, u / 0.14, -90, pal); break;
        }
    }

    /// <summary>Lavender: a bare stem continuing the branch along <paramref name="dir"/>, then five pairs of violet
    /// buds. </summary>
    static void Spike(Canvas ctx, Point p, double r, double dir, GraphPalette pal)
    {
        var u = Unit(r, 1);
        ctx.SaveGState();
        ctx.SetStrokeColor(pal.Knockout ? white : pal.Tight);
        ctx.SetLineWidth(u * 0.16);
        ctx.SetLineCap(LineCap.Round);
        ctx.Move(p);
        ctx.AddLine(At(p.X, p.Y, u * 3.6, dir));
        ctx.StrokePath();
        ctx.RestoreGState();
        for (var i = 0; i < 5; i++)
        {
            var bp = At(p.X, p.Y, u * (0.9 + i * 0.68), dir);
            var sz = u * (0.58 - i * 0.07);
            foreach (var side in (ReadOnlySpan<int>)[-1, 1])
                Ellipse(
                    ctx, At(bp.X, bp.Y, sz * 0.55, dir + side * 90), sz, sz * 0.62, dir + side * 35,
                    i % 2 == 1 ? Half(pal, 0xA98BE0) : C(pal, 0x8E6CD4));
        }
    }

    static void ForgetMeNot(Canvas ctx, Point p, double u, GraphPalette pal)
    {
        for (var i = 0; i < 5; i++) Circle(ctx, At(p.X, p.Y, u, -90 + i * 72), u * 0.8, C(pal, 0x7DB8F2));
        // tinted: the white ring becomes a hole, the yellow dot stays
        if (pal.Knockout) Cut(ctx, pal, () => Circle(ctx, p, u * 0.55, white));
        else Circle(ctx, p, u * 0.55, white);
        Circle(ctx, p, u * 0.28, C(pal, 0xF2C230));
    }

    static void Daisy(Canvas ctx, Point p, double u, bool doubled, GraphPalette pal)
    {
        var n = doubled ? 16 : 10;
        for (var i = 0; i < n; i++)
        {
            var a = -90 + i * 360.0 / n;
            var at = At(p.X, p.Y, u * 1.15, a);
            var ry = u * (doubled ? 0.3 : 0.38);
            Ellipse(ctx, at, u, ry, a, white, pal.Knockout ? null : Edge(pal), u * 0.12);
            if (!pal.Knockout) continue;
            // tinted: each petal's edge cut, so the petals stay apart
            ctx.SaveGState();
            ctx.SetBlendMode(BlendMode.Clear);
            Ellipse(ctx, at, u, ry, a, white.A(0.0), white, u * 0.14);
            ctx.RestoreGState();
            Ellipse(ctx, at, u * 0.9, u * (doubled ? 0.22 : 0.29), a, white);
        }
        void Seeds(Color color)
        {
            for (var i = 0; i < 6; i++) Circle(ctx, At(p.X, p.Y, u * 0.3, -90 + i * 60), u * 0.09, color);
        }
        if (doubled)
        {
            for (var i = 0; i < 10; i++)
            {
                var a = -72 + i * 36;
                Ellipse(
                    ctx, At(p.X, p.Y, u * 0.78, a), u * 0.62, u * 0.26, a, pal.Knockout ? white : Color.Hex(0xFFFDF4),
                    Edge(pal), u * 0.12);
            }
        }
        // tinted: a gap between the petals and the heart, and the seeds cut out of it
        Cut(ctx, pal, () => Circle(ctx, p, u * 0.8, white));
        Circle(ctx, p, u * 0.62, C(pal, 0xF2C230));
        if (!doubled) return;
        Seeds(C(pal, 0xC9940F));
        Cut(ctx, pal, () => Seeds(white));
    }

    static void Blossom(Canvas ctx, Point p, double u, double rot, GraphPalette pal)
    {
        double l = u * 2, w = u * 0.95;
        for (var i = 0; i < 5; i++)
        {
            ctx.SaveGState();
            ctx.TranslateBy(p.X, p.Y);
            ctx.Rotate(Rad(i * 72 + rot));
            ctx.BeginPath();
            ctx.Move(Point.Zero);
            ctx.AddCurve(new Point(w * 0.35, -l), new Point(w, -l * 0.25), new Point(w * 1.05, -l * 0.9));
            ctx.AddLine(new Point(0, -l * 0.82));
            ctx.AddLine(new Point(-w * 0.35, -l));
            ctx.AddCurve(Point.Zero, new Point(-w * 1.05, -l * 0.9), new Point(-w, -l * 0.25));
            ctx.ClosePath();
            ctx.SetFillColor(C(pal, 0xF7A9C4));
            ctx.FillPath();
            ctx.RestoreGState();
        }
        void Stamens(double size, Color color)
        {
            for (var i = 0; i < 5; i++) Circle(ctx, At(p.X, p.Y, u * 0.55, -90 + rot + i * 72), u * size, color);
        }
        if (pal.Knockout)
        {
            // tinted: the heart and the stamens cut out of the white petals
            Cut(ctx, pal, () =>
            {
                Circle(ctx, p, u * 0.42, white);
                Stamens(0.12, white);
                for (var i = 0; i < 5; i++)
                {
                    // a thin line between the petals
                    ctx.SetLineWidth(u * 0.12);
                    ctx.Move(p);
                    ctx.AddLine(At(p.X, p.Y, u * 2.2, -90 + rot + 36 + i * 72));
                    ctx.StrokePath();
                }
            });
            Circle(ctx, p, u * 0.2, white);
            return;
        }
        Stamens(0.1, C(pal, 0xC93F70));
        Circle(ctx, p, u * 0.42, C(pal, 0xD9487A));
    }

    static void Rosette(Canvas ctx, Point p, double u, GraphPalette pal)
    {
        void Inner(double size, Color color)
        {
            for (var i = 0; i < 8; i++) Circle(ctx, At(p.X, p.Y, u * 0.62, -67.5 + i * 45), u * size, color);
        }
        for (var i = 0; i < 8; i++) Circle(ctx, At(p.X, p.Y, u * 1.1, -90 + i * 45), u * 0.62, C(pal, 0xE7B53C));
        // tinted: the inner row as outlined petals and a ring round the heart
        Cut(ctx, pal, () => Inner(0.48, white));
        Inner(pal.Knockout ? 0.3 : 0.42, C(pal, 0xF6D576));
        Cut(ctx, pal, () => Circle(ctx, p, u * 0.5, white));
        Circle(ctx, p, u * (pal.Knockout ? 0.3 : 0.42), C(pal, 0xC98A12));
    }
}

/// <summary>The crown (Crown in GlucoseCard.kt): a 12 × 7.4 outline with rounded joins, <c>w</c> wide, bottom centre at
/// (<c>x</c>, <c>bottom</c>).</summary>
static class Crown
{
    static readonly (double X, double Y)[] pts =
        [(0.7, 7.4), (0, 1.7), (3.3, 4.3), (6, 0), (8.7, 4.3), (12, 1.7), (11.3, 7.4)];

    public const double H = 7.4 / 12;

    /// <param name="grow">&gt; 0: the outline widened by that much on every side (a cut-out's margin).</param>
    public static void Fill(Canvas ctx, double x, double bottom, double w, Color color, double grow = 0)
    {
        var k = w / 12;
        ctx.SaveGState();
        ctx.BeginPath();
        ctx.AddLines(pts.Select(p => new Point(x + (p.X - 6) * k, bottom + (p.Y - 7.4) * k)));
        ctx.ClosePath();
        ctx.SetLineJoin(LineJoin.Round);
        ctx.SetLineWidth(w * 0.8 / 12 + 2 * grow);
        ctx.SetFillColor(color);
        ctx.SetStrokeColor(color);
        ctx.FillStrokePath();
        ctx.RestoreGState();
    }
}

/// <summary>The laurel (Laurel in GlucoseCard.kt): two branches of leaves up the sides of a ring of outer radius
/// <c>r</c>, open at the top and bottom, the stems on a circle of 1.25 <c>r</c>. Next to a slot without a laurel a side
/// stays whole (the slots move apart, <c>Slots.ExtraGap</c>). Between two laurelled rings the slots sit so their facing
/// stems touch in the middle of the gap, so the wreaths meet there; those sides (<c>Merged</c>) keep their stem and
/// inner leaves but leave out the outer leaves that would cross into the other branch. A faded colour fades the whole
/// laurel at once (a layer).</summary>
static class Laurel
{
    public enum Side { Full, Merged }

    public static void Draw(
        Canvas ctx, Point center, double r, Color color, Side left = Side.Full, Side right = Side.Full)
    {
        // one layer, only as large as the wreath can reach (a card-sized one made every scroll step of the panel slow),
        // replacing what is under it: a neighbour's merged side crosses this one's leaves and stem
        var solid = color.WithAlpha(1);
        ctx.Replacing(color.Alpha, new Rect(center.X - 2.5 * r, center.Y - 2.5 * r, 5 * r, 5 * r), () =>
        {
            Branch(ctx, center, r, solid, isLeft: true, left);
            Branch(ctx, center, r, solid, isLeft: false, right);
        });
    }

    /// <summary>One side's branch: climbing from below the middle (135° / 45°) to above it (210° / -30°), an outer and
    /// an inner leaf per step leaning up it, the inner ones clear of the ring; a merged side keeps only its two lowest
    /// and its highest outer leaves. The flowers are <see cref="Blooms"/>'.</summary>
    static void Branch(Canvas ctx, Point c, double r, Color color, bool isLeft, Side side)
    {
        const double rad = Math.PI / 180;
        ctx.SaveGState();
        ctx.SetStrokeColor(color);
        ctx.SetFillColor(color);
        ctx.SetLineWidth(r * 0.032);
        ctx.SetLineCap(LineCap.Round);
        double a0 = isLeft ? 131 : -34;
        ctx.AddArc(c, r * 1.25, a0 * rad, (a0 + 83) * rad, clockwise: false);
        ctx.StrokePath();
        void Leaf(double distance, double deg, double rot)
        {
            ctx.SaveGState();
            ctx.TranslateBy(c.X + distance * Math.Cos(deg * rad), c.Y + distance * Math.Sin(deg * rad));
            ctx.Rotate(rot * rad);
            ctx.FillEllipse(new Rect(-r * 0.135, -r * 0.056, r * 0.27, r * 0.112));
            ctx.RestoreGState();
        }
        double s = isLeft ? 1 : -1;
        for (var k = 0; k < 6; k++)
        {
            double a = isLeft ? 135 + 15 * k : 45 - 15 * k;
            if (side == Side.Full || k <= 1 || k == 5) Leaf(r * 1.35, a, a + s * 90 - s * 32);
            Leaf(r * 1.17, a + s * 5, a + s * 90 + s * 32);
        }
        ctx.RestoreGState();
    }
}

/// <summary>The segmented time-in-range ring (TirRing in GlucoseCard.kt), with the sensor <c>countdown</c> ring over
/// it. A ring with a <see cref="TirMark"/> leaves the ring its full size and may overflow the slot: the laurel up its
/// sides (from 95 %, also at 100 %; <c>Slots.DrawUnder</c>, drawn for every slot before the rings, so what is next to
/// it covers it), and at 100 % the crown in the text colour set into 12 o'clock like a cap, cut out of the ring and the
/// countdown.</summary>
static class TirRing
{
    /// <summary>The weight of a slot's number (here and <see cref="MetricGauge"/>): the PoC's heavy rounded face
    /// (TirRing.NUMBER_WEIGHT).</summary>
    public const FontWeight NumberWeight = FontWeight.Heavy;

    /// <summary>The ring's <see cref="TirMark"/> (none without data).</summary>
    public static TirMark Mark(TimeInRange tir, RingSpec spec) =>
        tir.Empty || !spec.Marks ? TirMark.None : TirMark.Of(tir, spec.Range);

    /// <summary>The number in the middle: the share in whole percent (<c>ShareText.Whole</c>; TirRing.text).</summary>
    public static string Text(TimeInRange tir, RingSpec spec) => ShareText.Whole(tir.Of(spec.Range));

    /// <summary>Returns the number in its centre.</summary>
    public static string Draw(
        Canvas ctx, Point center, double radius, TimeInRange tir, RingSpec spec, GraphPalette pal, double emphasis,
        CardWords words, double? countdown = null)
    {
        double r = radius, sw = r * 0.2, rr = r - sw / 2;
        var crowned = Mark(tir, spec) == TirMark.Crown;
        double crownW = r * 0.74, crownBottom = center.Y - r * 0.72;
        // the crown's layers only as large as the ring and its crown (not the whole card: the panel redraws per scroll)
        var room = new Rect(center.X - 1.6 * r, center.Y - 1.6 * r, 3.2 * r, 3.2 * r);
        if (crowned) ctx.BeginTransparencyLayer(room);
        ctx.SaveGState();
        ctx.SetLineWidth(sw);
        ctx.SetLineCap(LineCap.Butt);
        // Clockwise from 12 o'clock in the user's order (RingOrder); gaps between below | very good | in range | above.
        var order = spec.Order.Distinct().Count() == 6 ? spec.Order : RingOrder.Default;
        var shares = order.Select(b => (Band: b, Share: tir.Share(b))).Where(s => s.Share >= 0.004).ToList();
        bool GapAfter(int i)
        {
            if (shares.Count <= 1) return false;
            Band x = shares[i].Band, y = shares[(i + 1) % shares.Count].Band;
            // also between very good and the rest of in range (the user, 0.11.9); the two lows / two highs touch
            return x.Group() != y.Group() || (x, y) is (Band.Tight, Band.Target) or (Band.Target, Band.Tight);
        }
        if (shares.Count == 0)
        {
            ctx.SetStrokeColor(pal.Grid.A(emphasis));
            ctx.StrokeEllipse(new Rect(center.X - rr, center.Y - rr, 2 * rr, 2 * rr));
        }
        else
        {
            const double gap = 7;
            var gaps = Enumerable.Range(0, shares.Count).Count(GapAfter) * gap;
            double a = -90;
            for (var i = 0; i < shares.Count; i++)
            {
                var sweep = Math.Max(1.5, (360 - gaps) * shares[i].Share);
                ctx.SetStrokeColor(pal.Of(shares[i].Band).A(emphasis));
                // y-down: increasing angle runs clockwise on screen, like Android's drawArc
                ctx.AddArc(center, rr, a * Math.PI / 180, (a + sweep) * Math.PI / 180, clockwise: false);
                ctx.StrokePath();
                a += sweep + (GapAfter(i) ? gap : 0);
            }
        }
        ctx.RestoreGState();
        SensorBadge.DrawCountdown(ctx, center, r, countdown, pal);
        if (crowned)
        {
            ctx.SaveGState();
            ctx.SetBlendMode(BlendMode.DestinationOut);
            Crown.Fill(ctx, center.X, crownBottom, crownW, PillContrast.Black, grow: r * 0.06);
            ctx.RestoreGState();
            ctx.EndTransparencyLayer();
            // faded as one layer: fill and outline overlapping at partial alpha would show a darker rim
            ctx.SaveGState();
            ctx.SetAlpha(emphasis);
            ctx.BeginTransparencyLayer(room);
            Crown.Fill(ctx, center.X, crownBottom, crownW, pal.Knockout ? PillContrast.White : pal.Ink);
            ctx.EndTransparencyLayer();
            ctx.RestoreGState();
        }
        // the PoC's ring centre (#181): the share's number alone, heavy, no "%" (the owner asked for none)
        var sub = Ink.Font(r * 0.34, FontWeight.Semibold, rounded: true);
        var v = tir.Empty ? "–" : Text(tir, spec);
        var baseline = center.Y + r * 0.78 * 0.28;
        var size = r * 0.78;
        // "100" too
        size = Math.Min(
            size, size * (r - sw) * 1.5 / Math.Max(Ink.Width(v, Ink.Font(size, NumberWeight, rounded: true)), 1));
        Ink.Draw(
            ctx, v, center.X, baseline, Ink.Font(size, NumberWeight, rounded: true), pal.Ink.A(emphasis), align: 0.5);
        Ink.Draw(
            ctx, words.Period(spec.Window), center.X, baseline + r * 0.34 * 1.1, sub,
            (spec.Range == TirRange.Tight ? pal.Tight : pal.InkSoft).A(emphasis), align: 0.5);
        return v;
    }
}

/// <summary>A report number in a slot (MetricGauge in GlucoseCard.kt): the value in the middle, kind + window under it,
/// an arc on the number's scale (green = consensus goal met, orange = not) and a tick at the goal.</summary>
static class MetricGauge
{
    public static (double Lo, double Hi, double Goal) Scale(SlotKind k) => k switch
    {
        SlotKind.Gmi => (5, 10, 7),
        SlotKind.Average => (70, 250, 154),
        _ => (0, 60, 36),
    };

    public static double Value(SlotKind k, GlucoseMetrics m) => k switch
    {
        SlotKind.Gmi => m.Gmi,
        SlotKind.Average => m.Mean,
        _ => m.Cv,
    };

    public static bool Met(SlotKind k, GlucoseMetrics m) => k switch
    {
        SlotKind.Gmi => Goal.Gmi.Met(m),
        SlotKind.Average => Goal.Average.Met(m),
        _ => Goal.Cv.Met(m),
    };

    /// <summary>The number and its unit: the average in the card's <paramref name="unit"/> ("141", "7.8"; the value
    /// says the unit).</summary>
    public static (string Number, string Unit) Text(
        SlotKind k, GlucoseMetrics m, GlucoseUnit unit, CultureInfo locale) => k switch
        {
            SlotKind.Gmi => (m.Gmi.ToString("F1", locale), "%"),
            SlotKind.Average => (unit.Format(Num.Int(m.Mean), locale), ""),
            _ => (Num.Int(m.Cv).ToString(CultureInfo.InvariantCulture), "%"),
        };

    public static void Draw(
        Canvas ctx, Point center, double radius, GlucoseMetrics m, RingSpec spec, GraphPalette pal, double emphasis,
        double d, GlucoseUnit glucose, CardWords words) =>
        // faded as one layer: the arc over the track and the goal tick over both would add up (double opacity)
        ctx.OneLayer(
            emphasis, new Rect(center.X - radius, center.Y - radius, 2 * radius, 2 * radius).Inset(-radius * 0.5, -radius * 0.5),
            () => Draw(ctx, center, radius, m, spec, pal, d, glucose, words));

    static void Draw(
        Canvas ctx, Point c, double radius, GlucoseMetrics m, RingSpec spec, GraphPalette pal, double d,
        GlucoseUnit glucose, CardWords words)
    {
        double sw = radius * 0.2, rr = radius - sw / 2;
        ctx.SaveGState();
        ctx.SetLineWidth(sw);
        ctx.SetLineCap(LineCap.Round);
        ctx.SetStrokeColor(pal.Grid);
        ctx.StrokeEllipse(new Rect(c.X - rr, c.Y - rr, 2 * rr, 2 * rr));
        var (lo, hi, goal) = Scale(spec.Kind);
        if (!m.Empty)
        {
            var f = Math.Min(Math.Max((Value(spec.Kind, m) - lo) / (hi - lo), 0.02), 1);
            ctx.SetStrokeColor(Met(spec.Kind, m) ? pal.Tight : pal.High);
            ctx.AddArc(c, rr, -Math.PI / 2, -Math.PI / 2 + 2 * Math.PI * f, clockwise: false);
            ctx.StrokePath();
        }
        // goal tick across the track
        var ga = -Math.PI / 2 + 2 * Math.PI * (goal - lo) / (hi - lo);
        double r0 = radius - sw * 1.15, r1 = radius + sw * 0.15;
        ctx.SetLineCap(LineCap.Butt);
        ctx.SetLineWidth(1.6 * d);
        ctx.SetStrokeColor(pal.Ink);
        ctx.StrokeLineSegments(
            new Point(c.X + r0 * Math.Cos(ga), c.Y + r0 * Math.Sin(ga)),
            new Point(c.X + r1 * Math.Cos(ga), c.Y + r1 * Math.Sin(ga)));
        ctx.RestoreGState();
        var num = Ink.Font(radius * 0.62, TirRing.NumberWeight, rounded: true);
        var small = Ink.Font(radius * 0.3, FontWeight.Semibold, rounded: true);
        var (v, u) = m.Empty ? ("–", "") : Text(spec.Kind, m, glucose, words.Locale);
        var numberW = Ink.Width(v, num);
        var left = c.X - (numberW + Ink.Width(u, small)) / 2;
        var baseline = c.Y + radius * 0.62 * 0.3;
        Ink.Draw(ctx, v, left, baseline, num, pal.Ink);
        Ink.Draw(ctx, u, left + numberW, baseline, small, pal.Ink);
        Ink.Draw(
            ctx, $"{words.Short(spec.Kind)} {words.Period(spec.Window)}", c.X, baseline + radius * 0.3 * 1.25, small,
            pal.InkSoft, align: 0.5);
    }
}
