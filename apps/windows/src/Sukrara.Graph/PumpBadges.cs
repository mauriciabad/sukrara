// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The parts she looks after, stacked on the sensor badge (docs/50 "Badges and parts";
/// contracts/graph/pump/badges.json): set D or Pod A with its whole days, the drop with insulin left, Battery A (calm
/// cyan while charging), the controller phone only when low. Each item's text, colour and spoken words, which ones the
/// stack keeps where fewer rows fit, and its drawing (icons in opaque colours, centred by their ink).</summary>
static class PumpBadges
{
    public enum Icon { Set, Pod, Drop, Battery, Phone }

    /// <param name="Level">Its colour.</param>
    /// <param name="Fill">The icon's level: a drop's or battery's fill (0…1).</param>
    /// <param name="Spoken">What a screen reader says of it.</param>
    public sealed record Item(
        PartKind Kind, Icon Icon, string Text, CareLevel Level, double Fill, bool Charging, string Spoken);

    /// <summary>Sukrara's own thresholds where the pump says none (its low / empty alarm wins): insulin low at 20 u or
    /// under a day left, a battery low at 20 % or under a day left and empty at 5 %, the controller phone shown from
    /// 20 %.</summary>
    const double InsulinLowU = 20, BatteryLowPct = 20, BatteryEmptyPct = 5;
    const long LowLeftS = 86_400;
    /// <summary>The drop's fill: the time left over a reservoir's usual 3 days.</summary>
    const long FullS = 3 * 86_400;
    /// <summary>The stack's items at most, the sensor badge included (no pump needs a 5th).</summary>
    public const int MaxItems = 4;
    /// <summary>The order bottom up, and the tie order when fewer rows fit.</summary>
    static readonly PartKind[] order = [PartKind.Site, PartKind.Insulin, PartKind.Battery, PartKind.Controller];

    static int Rank(CareLevel l) => l == CareLevel.Error ? 2 : l == CareLevel.Warning ? 1 : 0;
    static CareLevel Worst(CareLevel a, CareLevel? b) => b is { } x && Rank(x) > Rank(a) ? x : a;

    /// <summary>The part's colour level: Sukrara's thresholds, the pump's own alarm when worse.</summary>
    public static CareLevel Level(PumpCard.Part p)
    {
        CareLevel mine;
        switch (p.Kind)
        {
            case PartKind.Site:
                mine = p.Days is { } d ? PumpDays.Level(d) : CareLevel.Ok;
                break;
            case PartKind.Insulin:
                mine = p.Units <= 0 || p.LeftS == 0 ? CareLevel.Error
                    : p.Units <= InsulinLowU || p.LeftS < LowLeftS ? CareLevel.Warning
                    : CareLevel.Ok;
                break;
            default:
                if (p.Charging) return CareLevel.Ok;
                var pct = p.Pct ?? 100;
                mine = pct <= BatteryEmptyPct || p.LeftS == 0 ? CareLevel.Error
                    : pct <= BatteryLowPct || p.LeftS < LowLeftS ? CareLevel.Warning
                    : CareLevel.Ok;
                break;
        }
        return Worst(mine, p.Alarm);
    }

    /// <summary>Every part with something to show, bottom up (site, insulin, battery, the controller phone only when
    /// low). </summary>
    public static IReadOnlyList<Item> Items(
        IEnumerable<PumpCard.Part> parts, CardWords words, BadgeFormat reservoir = BadgeFormat.Both,
        BadgeFormat battery = BadgeFormat.Both)
    {
        var w = words;
        var pw = w.Parts;
        var dw = w.Drawn.Durations;
        var all = parts.ToList();
        var items = new List<Item>();
        foreach (var kind in order)
        {
            if (all.Find(p => p.Kind == kind) is not { } p) continue;
            var lv = Level(p);
            string? time = p.LeftS is { } s ? Durations.Whole((int)(s / 60), dw) : null;
            switch (kind)
            {
                case PartKind.Site:
                    if (p.Days is not { } d) continue;
                    var pod = p.Look == SiteLook.Pod;
                    items.Add(new Item(
                        kind, pod ? Icon.Pod : Icon.Set, (d < 0 ? PumpAmount.Minus : "") + dw.Days(Math.Abs(d)), lv, 1,
                        false, pw.Site(pod, d, w)));
                    break;
                case PartKind.Insulin:
                    var amount = p.Units is { } u ? $"{(int)Math.Floor(Math.Max(0, u))}u"
                        : p.AtLeast is { } least ? $">{(int)least}u" : null;
                    var text = reservoir.Text(amount, TimeSaid(p) ? time : null);
                    if (text.Length == 0) continue;
                    var fill = p.LeftS is { } left ? Math.Min(1, (double)left / FullS)
                        : p.Units is { } units ? Math.Min(1, units / 200) : 0.5;
                    items.Add(new Item(kind, Icon.Drop, text, lv, fill, false, pw.Insulin(p, w)));
                    break;
                default:
                    if (p.Pct is not { } pct || kind == PartKind.Controller && (p.Charging || lv == CareLevel.Ok))
                        continue;
                    var level = w.Floor.Percent($"{(int)Math.Floor(Math.Max(0, pct))}");
                    items.Add(new Item(
                        kind, kind == PartKind.Battery ? Icon.Battery : Icon.Phone,
                        battery.Text(level, kind == PartKind.Battery && !p.Charging ? time : null), lv,
                        Math.Min(1, Math.Max(0, pct / 100)), p.Charging, pw.Battery(p, w)));
                    break;
            }
        }
        return items;
    }

    /// <summary>Insulin's time only beside an amount the source sent (">50u" has none), and none once empty.</summary>
    internal static bool TimeSaid(PumpCard.Part p) => (p.Units ?? 1) > 0 && (p.Units != null || p.AtLeast == null);

    /// <summary>Every part <paramref name="st"/> shows with something to say.</summary>
    public static IReadOnlyList<Item> Items(IEnumerable<PumpCard.Part> parts, CardWords words, GraphStyle st) =>
        Items(parts.Where(p => st.PumpParts.Contains(p.Kind)), words, st.PumpReservoir, st.PumpBattery);

    /// <summary>The rows the stack keeps where <paramref name="room"/> fit (bottom up): every item while they fit, else
    /// the most urgent (ties: set, insulin, battery), in their order.</summary>
    public static IReadOnlyList<Item> Pick(IReadOnlyList<Item> items, int room) =>
        items.Count <= room ? items
        : [
            .. items.Index().OrderByDescending(x => Rank(x.Item.Level)).Take(Math.Max(0, room)).OrderBy(x => x.Index)
                .Select(x => x.Item),
        ];

    // MARK: drawing

    static DrawFont Font(double h) => Ink.Font(h * 0.95, FontWeight.Semibold, rounded: true);

    /// <summary>The icon's width at height <paramref name="h"/>.</summary>
    static double IconW(Item i, double h) => i.Icon switch
    {
        Icon.Set => h * 1.2,
        Icon.Pod => h * 1.1,
        Icon.Battery => i.Charging ? h * 1.48 : h * 1.02,
        _ => h,
    };

    /// <summary>The room a row keeps free (the <see cref="TextModel"/>, as the sensor badge's
    /// <c>GlucoseGraph.SensorWidth</c>): what the dent steps by.</summary>
    public static double Room(Item i, double h) => IconW(i, h) + h * 0.3 + TextModel.Width(i.Text, h * 0.95);

    /// <summary>The row as drawn (the font's width).</summary>
    public static double Width(Item i, double h) => IconW(i, h) + h * 0.3 + Ink.Width(i.Text, Font(h));

    public static Color Color(CareLevel l, GraphPalette pal) => l switch
    {
        CareLevel.Warning => pal.High,
        CareLevel.Error => pal.Low,
        _ => pal.InkSoft,
    };

    /// <summary>The charging bolt's calm cyan: no range colour, not a warning's.</summary>
    static PumpRgb Charging(bool dark) => new(dark ? 0x5CC8DCu : 0x0B7D91u);

    /// <summary>The item <paramref name="h"/> tall, top-left at (<paramref name="x"/>, <paramref name="y"/>), its
    /// colours laid opaque over <paramref name="ground"/>; returns its width.</summary>
    public static double Draw(Canvas ctx, Item i, double x, double y, double h, GraphPalette pal, PumpRgb ground)
    {
        var text = Color(i.Level, pal);
        var iw = IconW(i, h);
        DrawIcon(ctx, i, new Rect(x, y, iw, h), i.Charging ? Charging(pal.Dark) : new PumpRgb(text), ground);
        var f = Font(h);
        Ink.Draw(ctx, i.Text, x + iw + h * 0.3, y + h / 2 + f.CapHeight / 2, f, text);
        return Width(i, h);
    }

    /// <summary><paramref name="i"/>'s icon alone, its ink centred in <paramref name="box"/>.</summary>
    public static void Mark(Canvas ctx, Item i, Rect box, GraphPalette pal, PumpRgb ground)
    {
        var ink = new PumpRgb(Color(i.Level, pal));
        var w = InkBounds(Pieces(i, box.Height, ink, ground)).Width;
        DrawIcon(ctx, i, new Rect(box.MidX - w / 2, box.MinY, w, box.Height), ink, ground);
    }

    /// <summary>One piece of an icon: a path filled or stroked (width, in units of h) in a colour.</summary>
    readonly record struct Piece(DrawPath Path, Color Color, double Stroke = 0, DrawPath? Clip = null);

    static DrawPath Rounded(Rect r, double k)
    {
        k = Math.Min(k, Math.Min(r.Width / 2, r.Height / 2));
        return DrawPath.RoundedRect(r, k, k);
    }

    /// <summary>The icon's pieces in a box <paramref name="h"/> tall at the origin (the prototype's drawings: set D,
    /// Pod A, the drop, Battery A, the phone).</summary>
    static Piece[] Pieces(Item i, double h, PumpRgb ink, PumpRgb ground)
    {
        var col = ink.Cg;
        Color faint = PumpTone.Over(ink, 0.31, ground).Cg, soft = PumpTone.Over(ink, 0.42, ground).Cg;
        var sw = h * 0.14;
        var f = Math.Min(1, Math.Max(0, i.Fill));
        switch (i.Icon)
        {
            case Icon.Set:
                {
                    // a soft round pad, the hub at its edge, the tube curving up to the side
                    double r = h * 0.31, w = h * 1.2;
                    var pc = new Point(r + sw / 2, h - r - sw / 2);
                    Point a = new(pc.X + r * 0.6, pc.Y), e = new(w - sw / 2, h * 0.08);
                    var tube = new DrawPath().Move(a)
                        .AddCurve(e, new Point(e.X - h * 0.02, a.Y), new Point(e.X, a.Y - h * 0.2));
                    var s = h * 0.22;
                    return
                    [
                        new(DrawPath.Ellipse(new Rect(0, pc.Y - r - sw / 2, 2 * r + sw, 2 * r + sw)), soft),
                    new(tube, col, sw),
                    new(Rounded(new Rect(a.X - s / 2, a.Y - s / 2, s, s), s * 0.28), col),
                ];
                }
            case Icon.Pod:
                {
                    // the device on its adhesive, seen from the side
                    var strip = new Rect(0, h * 0.74, h * 1.1, h * 0.22);
                    var body = Rounded(new Rect(h * 0.16 + sw / 2, h * 0.16, h * 0.78 - sw, h * 0.58), h * 0.2);
                    return [new(Rounded(strip, strip.Height / 2), soft), new(body, soft), new(body, col, sw * 0.9)];
                }
            case Icon.Drop:
                {
                    // a drop filled to what is left: the faint outline, then the level over the body and its outline
                    var p = DropPath(h / 2, sw * 0.4, h - sw * 0.9);
                    var whole = new DrawPath().AddPath(p)
                        .AddPath(p.Stroked(sw * 0.9, LineCap.Round, LineJoin.Round, 4));
                    var level = DrawPath.Rectangle(new Rect(-h, h - h * 0.94 * f - sw * 0.3, 3 * h, 2 * h));
                    return [new(p, f >= 0.99 ? col : faint, sw * 0.9), new(level, col, Clip: whole)];
                }
            case Icon.Battery:
                {
                    // the level battery, its nub, and the bolt beside it while charging
                    var r = new Rect(sw / 2, h * 0.23, h * 0.9 - sw, h * 0.54);
                    var inner = r.Inset(sw, sw);
                    List<Piece> all =
                    [
                        new(Rounded(r, h * 0.1), faint, sw),
                    new(
                        DrawPath.Rectangle(
                            new Rect(inner.MinX, inner.MinY, Math.Max(inner.Width * f, sw * 0.6), inner.Height)),
                        col),
                    new(DrawPath.Rectangle(new Rect(r.MaxX + sw * 0.5, h * 0.4, h * 0.1, h * 0.2)), col),
                ];
                    if (i.Charging) all.Add(new(Bolt(new Point(h * 1.26, h / 2), h * 0.8), col));
                    return [.. all];
                }
            default:
                {
                    var r = new Rect(h * 0.2 + sw / 2, sw / 2, h * 0.6 - sw, h - sw);
                    var inner = r.Inset(sw * 1.1, sw * 1.1);
                    var fh = (inner.Height - h * 0.1) * f;
                    return
                    [
                        new(Rounded(r, h * 0.14), col, sw * 0.9),
                    new(DrawPath.Rectangle(new Rect(inner.MinX, inner.MaxY - fh, inner.Width, fh)), soft),
                    new(DrawPath.Rectangle(new Rect(h * 0.42, r.MinY + sw * 0.9, h * 0.16, sw * 0.55)), col),
                ];
                }
        }
    }

    /// <summary>A <i>Set changed</i> entry's marker (<c>TreatmentMarks.Marker</c> "site"; "pod" = Pod A): set D in
    /// <paramref name="color"/>, <paramref name="r"/> = half its height, centred on (<paramref name="x"/>,
    /// <paramref name="y"/>); the soft pieces in the colour at 42 %.</summary>
    public static void SiteMark(Canvas ctx, double x, double y, double r, Color color, Icon icon = Icon.Set)
    {
        var ink = new PumpRgb(color);
        var ps = Pieces(new Item(PartKind.Site, icon, "", CareLevel.Ok, 0, false, ""), 2 * r, ink, ink);
        var bounds = InkBounds(ps);
        // the set's pad; the pod's strip and the inside of its body
        var soft = icon == Icon.Pod ? 2 : 1;
        ctx.SaveGState();
        ctx.TranslateBy(x - bounds.MidX, y - bounds.MidY);
        foreach (var (k, p) in ps.Index())
            Paint(ctx, p with { Color = k < soft ? color.WithAlpha(color.Alpha * 0.42) : color });
        ctx.RestoreGState();
    }

    static void Paint(Canvas ctx, Piece p)
    {
        if (p.Stroke > 0)
        {
            ctx.SetStrokeColor(p.Color);
            ctx.SetLineWidth(p.Stroke);
            ctx.SetLineCap(LineCap.Round);
            ctx.SetLineJoin(LineJoin.Round);
            ctx.Stroke(p.Path);
            return;
        }
        ctx.SetFillColor(p.Color);
        ctx.Fill(p.Path);
    }

    /// <summary>The icon in <paramref name="box"/>, its ink centred vertically and starting at the box's
    /// left.</summary>
    static void DrawIcon(Canvas ctx, Item i, Rect box, PumpRgb ink, PumpRgb ground)
    {
        var ps = Pieces(i, box.Height, ink, ground);
        var bounds = InkBounds(ps);
        ctx.SaveGState();
        ctx.TranslateBy(box.MinX - bounds.MinX, box.MidY - bounds.MidY);
        foreach (var p in ps)
        {
            ctx.SaveGState();
            if (p.Clip is { } clip)
            {
                ctx.AddPath(clip);
                ctx.Clip();
            }
            Paint(ctx, p);
            ctx.RestoreGState();
        }
        ctx.RestoreGState();
    }

    /// <summary>Where the pieces put ink (a stroke's half width outside its path, a clipped fill inside its clip).
    /// </summary>
    static Rect InkBounds(Piece[] ps)
    {
        Rect? all = null;
        foreach (var p in ps)
        {
            Rect? b = p.Path.BoundingBoxOfPath.Inset(-p.Stroke / 2, -p.Stroke / 2);
            if (p.Clip is { } clip) b = b.Value.Intersection(clip.BoundingBoxOfPath);
            if (b is { } x) all = all?.Union(x) ?? x;
        }
        return all ?? default;
    }

    static DrawPath DropPath(double cx, double y, double h)
    {
        var r = h * 0.36;
        var c = new Point(cx, y + h - r);
        return new DrawPath().Move(new Point(cx, y))
            .AddCurve(
                new Point(cx + r, c.Y), new Point(cx + r * 0.25, y + h * 0.2), new Point(cx + r, c.Y - r * 0.6))
            .AddArc(c, r, 0, Math.PI, clockwise: false)
            .AddCurve(new Point(cx, y), new Point(cx - r, c.Y - r * 0.6), new Point(cx - r * 0.25, y + h * 0.2))
            .CloseSubpath();
    }

    static readonly (double X, double Y)[] bolt =
        [(0.12, -0.5), (-0.3, 0.08), (-0.02, 0.08), (-0.12, 0.5), (0.3, -0.08), (0.02, -0.08)];

    static DrawPath Bolt(Point c, double s) =>
        new DrawPath().AddLines(bolt.Select(q => new Point(c.X + q.X * s, c.Y + q.Y * s))).CloseSubpath();
}

/// <summary>The parts' spoken words, English and Spanish: one sentence per badge, as the sensor badge's "Sensor ends in
/// 13 days".</summary>
/// <param name="InsulinLeft">"Insulin left 112 units, 2 days"; "over 50 units".</param>
/// <param name="SetLeft">The time left and whether it is one unit (as <c>PodLeft</c> and <c>Left</c>).</param>
sealed record PartWords(
    Func<string, bool, string> SetLeft, Func<string, bool, string> PodLeft, string SetDue, string PodDue,
    Func<string, string> SetLate, Func<string, string> PodLate, Func<string, string> InsulinLeft,
    Func<string, string> Over, Func<string, string> PumpBattery, Func<string, string> PhoneBattery,
    Func<string, bool, string> Left, string Charging)
{
    /// <summary>A whole number of days as said ("3 days", "1 day").</summary>
    public string Site(bool pod, int d, CardWords w) =>
        d > 0 ? (pod ? PodLeft : SetLeft)(w.Days(d), d == 1)
        : d == 0 ? pod ? PodDue : SetDue
        : (pod ? PodLate : SetLate)(w.Days(-d));

    /// <summary>A time left as said: whole days from a day, else hours and minutes ("5 h", "30 min"), and whether it's
    /// one unit.</summary>
    static (string Said, bool One) Time(long s, CardWords w)
    {
        var m = (int)(Math.Max(0, s) / 60);
        if (m >= 1440) return (w.Days(m / 1440), m / 1440 == 1);
        if (m >= 60) return (Durations.Text(m / 60 * 60), m / 60 == 1);
        return (Durations.Text(m), m == 1);
    }

    public string Insulin(PumpCard.Part p, CardWords w)
    {
        string? amount = null;
        if (p.Units is { } u)
        {
            var n = (int)Math.Floor(Math.Max(0, u));
            amount = w.Units($"{n}", n == 1);
        }
        else if (p.AtLeast is { } least)
        {
            amount = Over(w.Units($"{(int)least}", false));
        }
        var time = PumpBadges.TimeSaid(p) && p.LeftS is { } s ? Time(s, w).Said : null;
        return InsulinLeft(string.Join(", ", new[] { amount, time }.Where(x => x != null)));
    }

    public string Battery(PumpCard.Part p, CardWords w)
    {
        var pct = w.Floor.Percent($"{(int)Math.Floor(Math.Max(0, p.Pct ?? 0))}");
        if (p.Kind == PartKind.Controller) return PhoneBattery(pct);
        if (p.Charging) return PumpBattery(pct) + ", " + Charging;
        if (p.LeftS is not { } s) return PumpBattery(pct);
        var (time, one) = Time(s, w);
        return PumpBattery(pct) + ", " + Left(time, one);
    }

    public static readonly PartWords En = new(
        SetLeft: (l, _) => $"Infusion set, {l} left", PodLeft: (l, _) => $"Pod, {l} left",
        SetDue: "Infusion set due today", PodDue: "Pod due today", SetLate: x => $"Infusion set {x} late",
        PodLate: x => $"Pod {x} late", InsulinLeft: x => $"Insulin left {x}", Over: x => $"over {x}",
        PumpBattery: x => $"Pump battery {x}", PhoneBattery: x => $"Phone battery {x}", Left: (l, _) => $"{l} left",
        Charging: "charging");

    static string Queda(bool one) => one ? "queda" : "quedan";

    public static readonly PartWords Es = new(
        SetLeft: (l, one) => $"Equipo de infusión, {Queda(one)} {l}", PodLeft: (l, one) => $"Pod, {Queda(one)} {l}",
        SetDue: "Equipo de infusión: cambiar hoy", PodDue: "Pod: cambiar hoy",
        SetLate: x => $"Equipo de infusión, {x} de retraso", PodLate: x => $"Pod, {x} de retraso",
        InsulinLeft: x => $"Insulina restante {x}", Over: x => $"más de {x}",
        PumpBattery: x => $"Batería de la bomba {x}", PhoneBattery: x => $"Batería del teléfono {x}",
        Left: (l, one) => $"{Queda(one)} {l}", Charging: "cargando");
}

static class PartCardWords
{
    extension(CardWords w)
    {
        /// <summary>The parts' spoken words in this language.</summary>
        public PartWords Parts => w.Language == "es" ? PartWords.Es : PartWords.En;
    }
}

/// <summary>One part as the Pump page lists it (docs/50 "Badges and parts"): the card's badge text exactly
/// (<see cref="PumpBadges"/>, so the page and the card never disagree), its level and what a screen reader
/// says.</summary>
public sealed record PumpPartLine
{
    internal PumpPartLine(PumpBadges.Item item) => this.item = item;

    readonly PumpBadges.Item item;

    public PartKind Kind => item.Kind;
    public string Text => item.Text;
    public string Spoken => item.Spoken;
    public CareLevel Level => item.Level;

    /// <summary>A pod or patch, not a set with a tube.</summary>
    public bool Pod => item.Icon == PumpBadges.Icon.Pod;

    /// <summary>Every part with something to show, the card's order (site, insulin, battery, the phone only when low).
    /// </summary>
    public static ValueList<PumpPartLine> Of(IEnumerable<PumpCard.Part> parts, CardWords? words = null) =>
        [.. PumpBadges.Items(parts, words ?? CardWords.Current).Select(i => new PumpPartLine(i))];

    /// <summary>The set's own icon (set D, or Pod A) alone in <paramref name="size"/> × <paramref name="size"/>, black
    /// with its soft parts see-through: a template image (the panel's <i>Log Set Change</i>).</summary>
    public static SKBitmap SetIcon(bool pod, double size, double scale = 2) => Square(size, scale, ctx =>
        PumpBadges.SiteMark(
            ctx, size / 2, size / 2, size * 0.4, Graph.Color.Hex(0), pod ? PumpBadges.Icon.Pod : PumpBadges.Icon.Set));

    /// <summary>The icon beside the graph of <paramref name="kind"/>'s time left (null = the sensor's), alone in
    /// <paramref name="size"/> × <paramref name="size"/> as the card draws it, its colours laid over
    /// <paramref name="ground"/>: its row's picture in Settings.</summary>
    public static SKBitmap Icon(PartKind? kind, double size, bool dark, Color ground, double scale = 2) =>
        Square(size, scale, ctx =>
        {
            var pal = GraphPalette.Of(dark);
            double h = size * 0.7, top = (size - h) / 2;
            if (kind != null)
            {
                var parts = ExampleCard.Parts.Where(p => p.Kind == kind);
                foreach (var item in PumpBadges.Items(parts, CardWords.En).Take(1))
                    PumpBadges.Mark(ctx, item, new Rect(0, top, size, h), pal, new PumpRgb(ground));
                return;
            }
            double now = ExampleCard.Now;
            var sensor = new SensorInfo(now - 6 * 86_400, now + 9 * 86_400, now - 5 * 86_400);
            if (SensorBadge.LookOf(sensor, now, now, CardWords.En) is { } look)
                SensorBadge.Draw(ctx, top, top, h, look, pal, label: false);
        });

    static SKBitmap Square(double size, double scale, Action<Canvas> draw)
    {
        var px = Math.Max(4, (int)(size * scale));
        return GlucoseCard.Paint(px, px, scale, draw);
    }

    /// <summary>The badge as the card draws it (icon and text), <paramref name="height"/> tall, at
    /// <paramref name="scale"/> px per point: for the quick actions window's switch and the panel's row.</summary>
    public SKBitmap? Image(double height, bool dark, double scale = 2)
    {
        int w = (int)Math.Ceiling(PumpBadges.Width(item, height) * scale), h = (int)Math.Ceiling(height * scale);
        if (w <= 0 || h <= 0) return null;
        return GlucoseCard.Paint(w, h, scale, ctx => PumpBadges.Draw(
            ctx, item, 0, 0, height, GraphPalette.Of(dark), new PumpRgb(dark ? 0x3A3A3Cu : 0xF2F2F2u)));
    }

    /// <summary>The colour <paramref name="level"/> has on the card's badges (a warning the high amber, an error the
    /// low red; ok = null): for the words a page writes beside a part (the Pump page's set state and parts), so the
    /// page and the badge say it alike.</summary>
    public static Color? Color(CareLevel level, bool dark) =>
        level == CareLevel.Ok ? null : PumpBadges.Color(level, GraphPalette.Of(dark));
}
