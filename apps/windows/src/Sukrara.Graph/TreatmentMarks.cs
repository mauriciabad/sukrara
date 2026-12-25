// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>Treatments along the bottom lane, as TreatmentMarks.kt: rapid = filled blue drop, long = outlined violet
/// drop, carbs = amber dot, note = grey diamond; from each rapid / carbs mark a line to the end of its alert mute. The
/// labels (amount and time since, <c>4.5u 12m</c>) go under the markers, in the hour labels' row (they give way) and,
/// when needed, a second row under it, never over the glucose line; close entries share one
/// (<see cref="Layout"/>).</summary>
static class TreatmentMarks
{
    /// <summary>The kind a marker name draws in: a look's (<see cref="MarkLook"/>: the pile is insulin, a meal is
    /// carbs), else itself.</summary>
    public static string KindOf(string k) => MarkLooks.Of(k) is { } l ? l.Kind() : k;

    public static Color Color(string k, bool dark) => KindOf(k) switch
    {
        "rapid" => Hex(dark ? 0x8AB4FFu : 0x1A62D6),
        "long" => Hex(dark ? 0xC9B0FFu : 0x6D45C4),
        // light #A65A00: white on it 5.1:1 (#C86E00 was 3.7:1, UX review F5; Android TreatmentMarks.palette)
        "carbs" => Hex(dark ? 0xFFB74Du : 0xA65A00),
        _ => Hex(dark ? 0xB4B4B4u : 0x707070),
    };

    /// <summary>Words and marker on a kind's tonal pill (its colour at 18 % over the light card): a deeper shade,
    /// ≥ 4.5:1 on that tint (the kind's own colour is 4.3:1 or less there, UX review F5). Dark theme: the kind's colour
    /// (≥ 5.6:1).</summary>
    public static Color TonalInk(string k, bool dark) => dark ? Color(k, true) : KindOf(k) switch
    {
        "rapid" => Hex(0x1550B4),
        "long" => Hex(0x5A32A8),
        "carbs" => Hex(0x8A4A00),
        _ => Hex(0x555555),
    };

    /// <summary>Text on a filled chip of a kind's colour: near-black on the light dark-theme colours, white on the deep
    /// light ones.</summary>
    public static Color OnColor(bool dark) => Hex(dark ? 0x1C1C1Eu : 0xFFFFFF);

    static Color Hex(uint v) => Graph.Color.Hex(v);

    /// <summary>"4.5u", "1.725u" (Spanish "1,725u": insulin exactly as dosed in <paramref name="locale"/>'s decimal
    /// separator, <see cref="AmountText"/>), "12u", "30g" (whole grams; lowercase, no space: the user, 2026-10-18);
    /// null for notes. contracts/treatments/amounts.json.</summary>
    public static string? Amount(string k, double a, CultureInfo locale) => k switch
    {
        "rapid" or "long" => AmountText.Units(a, locale),
        "carbs" => AmountText.Grams(a) + "g",
        _ => null,
    };

    public static string? Amount(GraphMark m, CultureInfo locale) => Amount(m.K, m.A, locale);

    /// <summary>A pump entry's own words (<see cref="MarkLook"/>): the pile's amount with a "?" ("1.5u?", "?" when
    /// unknown), a meal's size ("usual"); null = none (a treatment: its <see cref="Amount(GraphMark, CultureInfo)"/>).
    /// </summary>
    public static string? Own(GraphMark m, MarkLook? look, CardWords words) => look switch
    {
        null => null,
        MarkLook.Unconfirmed => (m.A > 0 ? AmountText.Units(m.A, words.Locale) : "") + "?",
        MarkLook.MealLess => words.Marks.Meal(MealSize.Less),
        MarkLook.MealUsual => words.Marks.Meal(MealSize.Usual),
        _ => words.Marks.Meal(MealSize.More),
    };

    /// <summary>Whether <see cref="Amount(GraphMark, CultureInfo)"/> writes one for <paramref name="m"/> (not a note).
    /// </summary>
    public static bool HasAmount(GraphMark m) => m.K is "rapid" or "long" or "carbs";

    /// <summary>A short duration in the card's language (<c>CardWords.Duration</c>): "now" under a minute, "12m",
    /// "1h 5m", "3h" (whole hours drop the minutes; from 6 h only hours), "2d" from two days; Spanish "ahora",
    /// "12 min", "1 h 5 min". <paramref name="up"/> rounds partial minutes up (time left: "1m" until it is over).
    /// </summary>
    public static string Duration(double s, CardWords words, bool up = false) => words.Duration(s, up: up);

    /// <summary>The kinds' order in a label and on the lane; −1 = not one the lane draws.</summary>
    static int Order(string k) => k switch { "rapid" => 0, "long" => 1, "carbs" => 2, "note" => 3, _ => -1 };

    /// <summary>One marker of kind <paramref name="k"/> centred on (<paramref name="x"/>, <paramref name="y"/>),
    /// <paramref name="r"/> = its half-size (4.5 on the chart). <paramref name="hole"/> fills the outlined long-acting
    /// drop (the background colour, or null for none).</summary>
    public static void Marker(Canvas ctx, string k, double x, double y, double r, Color c, Color? hole = null)
    {
        ctx.SaveGState();
        switch (k)
        {
            case "rapid" or "long":
                var drop = new DrawPath().Move(new Point(x - r, y - r * 0.78)).AddLine(new Point(x + r, y - r * 0.78))
                    .AddLine(new Point(x, y + r * 0.89)).CloseSubpath();
                if (k == "rapid")
                {
                    ctx.SetFillColor(c);
                    ctx.Fill(drop);
                    break;
                }
                if (hole is { } h)
                {
                    ctx.SetFillColor(h);
                    ctx.Fill(drop);
                }
                ctx.SetStrokeColor(c);
                ctx.SetLineWidth(r / 3);
                ctx.SetLineJoin(LineJoin.Round);
                ctx.Stroke(drop);
                break;
            // a Set changed entry (the treatment lists, the quick actions window; never a chart mark): the site badge's
            // icon
            case "site": PumpBadges.SiteMark(ctx, x, y, r, c); break;
            case "pod": PumpBadges.SiteMark(ctx, x, y, r, c, PumpBadges.Icon.Pod); break;
            case "carbs":
                ctx.SetFillColor(c);
                ctx.FillEllipse(new Rect(x - r * 0.8, y - r * 0.8, r * 1.6, r * 1.6));
                break;
            // a bolus the pump hasn't confirmed (MarkLook.Unconfirmed): the ▼'s outline built from a 3-2-1 pile of
            // balls 0.25 of `r`, same box and centre as the ▼ (docs/50 "Treatments")
            case "unconfirmed":
                {
                    ctx.SetFillColor(c);
                    double b = r * 0.25, dx = r * 0.64, dy = dx * 0.866, top = y - r * 0.48;
                    for (var row = 0; row < 3; row++)
                    {
                        var n = 3 - row;
                        var cy = top + row * dy;
                        for (var i = 0; i < n; i++)
                        {
                            var cx = x + (i - (n - 1) / 2.0) * dx;
                            ctx.FillEllipse(new Rect(cx - b, cy - b, 2 * b, 2 * b));
                        }
                    }
                    break;
                }
            // a meal announced by size (MarkLook.Meal*): the level, a plate ring filled from the bottom a third, two
            // thirds or full (docs/50 "Treatments", the owner's pick)
            case "meal-less" or "meal-usual" or "meal-more":
                {
                    double w = r * 0.2, ro = r * 0.92;
                    ctx.SetStrokeColor(c);
                    ctx.SetLineWidth(w);
                    ctx.StrokeEllipse(new Rect(x - ro + w / 2, y - ro + w / 2, 2 * ro - w, 2 * ro - w));
                    var inner = ro - w - r * 0.12;
                    var level = 2 * inner * (k == "meal-less" ? 1.0 / 3 : k == "meal-usual" ? 2.0 / 3 : 1);
                    ctx.AddEllipse(new Rect(x - inner, y - inner, 2 * inner, 2 * inner));
                    ctx.Clip();
                    ctx.SetFillColor(c);
                    ctx.Fill(new Rect(x - inner, y + inner - level, 2 * inner, level));
                    break;
                }
            // the "Replace sensor" pill (StatusBadge.ReplaceSensor): the Libre sensor disc, a ring with a centre dot
            case "sensor":
                ctx.SetStrokeColor(c);
                ctx.SetLineWidth(r * 0.26);
                ctx.StrokeEllipse(new Rect(x - r * 0.8, y - r * 0.8, r * 1.6, r * 1.6));
                ctx.SetFillColor(c);
                ctx.FillEllipse(new Rect(x - r * 0.3, y - r * 0.3, r * 0.6, r * 0.6));
                break;
            // the "Now" pill over a scrolled chart (StatusBadge.BackToNow): an arrow to the right (Mac: SF Symbol
            // arrow.right; Android: Material arrow_forward)
            case "now":
                {
                    var size = r * 2.2;
                    SensorBadge.Symbol(ctx, "arrow.right", new Rect(x - size / 2, y - size / 2, size, size), size, c);
                    break;
                }
            default:
                {
                    var q = r * 0.67;
                    ctx.SetFillColor(c);
                    ctx.Fill(new DrawPath().Move(new Point(x, y - q)).AddLine(new Point(x + q, y))
                        .AddLine(new Point(x, y + q)).AddLine(new Point(x - q, y)).CloseSubpath());
                    break;
                }
        }
        ctx.RestoreGState();
    }

    // MARK: label layout: docs/16-graph.md "Treatment labels" (the same rules in TreatmentMarks.kt)

    /// <summary>Label text size; least space between two labels in a lane; entries this close in time (s) or on the
    /// chart (a marker's width) share a label; chart height from which a second lane may be used, and its height; how
    /// far a marker stays inside its label when the label slides (all dp).</summary>
    public const double LabelSize = 9, LabelGap = 4, MergeS = 180, MergeDp = 9;
    public const double TwoLanesH = 90, LaneH = 11, Inset = 3;
    public const string Sep = " · ";

    /// <summary>Whether the sensor badge (drawn over the start of the first label row, its erased outline ending at
    /// <paramref name="badgeEnd"/>) covers <paramref name="l"/>: such a label is left out whole, as an hour label is
    /// (#71), so no amount ever shows cut ("5u" of "1.95u", #216); the labels are still laid out as if the badge
    /// weren't there (layout/rules.json <c>badge</c>).</summary>
    public static bool Covered(Label l, double? badgeEnd) => badgeEnd is { } end && l.Lane == 0 && l.Left < end;

    /// <summary>One label: <c>Members</c> in label order (kind, then time), the entries with a label part shown
    /// (<c>MarkShow.Label</c>); <c>ShownAmounts</c> = those whose amount shows and <c>Amounts</c> their texts;
    /// <c>Time</c> = since <c>TimeOf</c>, the newest member whose time shows (null = none wants it, or left out for
    /// room); <c>Lane</c> 0 (the axis row) or 1 (under it), <c>Left</c> + <c>W</c> = its modelled box (TextModel).
    /// </summary>
    public sealed record Label(
        IReadOnlyList<GraphMark> Members, IReadOnlyList<GraphMark> ShownAmounts, IReadOnlyList<string> Amounts,
        GraphMark? TimeOf, string? Time, int Lane, double Left, double W)
    {
        public string Text => TreatmentMarks.Text(Amounts, Time);
    }

    /// <summary>"4u · 40g 1h 4m", "40g", "1h 4m": the amounts joined by " · ", then the time.</summary>
    public static string Text(IReadOnlyList<string> amounts, string? time) =>
        string.Join(' ', new[] { amounts.Count == 0 ? null : string.Join(Sep, amounts), time }.Where(x => x != null));

    /// <summary>Where the labels go (Swift <c>TreatmentMarks.Layout</c>); <c>Dropped</c> = the groups left without a
    /// label (their markers stay).</summary>
    public sealed record LabelLayout(IReadOnlyList<Label> Labels, IReadOnlyList<IReadOnlyList<GraphMark>> Dropped)
    {
        public bool TwoLanes => Labels.Any(l => l.Lane == 1);

        /// <summary>Whether <paramref name="a"/>…<paramref name="b"/> touches a lane-0 label: an hour label there gives
        /// way.</summary>
        public bool Blocks(double a, double b) => Labels.Any(l => l.Lane == 0 && l.Left < b && a < l.Left + l.W);
    }

    /// <summary>The label layout (TreatmentMarks.kt <c>layout</c>, same steps): group (≤ <see cref="MergeS"/> after the
    /// group's last entry, chained, or &lt; <see cref="MergeDp"/> from the group's first marker), label = amounts in
    /// kind order joined by " · " + the time since the newest, anchored mid-group; newest group first, each in the
    /// first of lane 0 / lane 1 with the time, lane 0 / lane 1 without it that has a free place (<see cref="Place"/>),
    /// else no label. Nothing else takes room in the lanes: the sensor badge is drawn over the row, masking what passes
    /// under it. <paramref name="textScale"/> = the chart's text scale (<c>GlucoseGraph.TextScale</c>): the labels'
    /// size, not the markers' spacing.</summary>
    public static LabelLayout Layout(
        IReadOnlyList<GraphMark> marks, Func<double, double> x, double? now, double minX, double maxX, int lanes,
        double d, CardWords words, MarkShow? show = null, double textScale = 1, double? reserve = null,
        IReadOnlyDictionary<string, MarkLook>? looks = null)
    {
        show ??= MarkShow.Defaults;
        MarkLook? Look(GraphMark m) => looks != null && looks.TryGetValue(m.Id, out var l) ? l : null;
        // a pump entry's own words show wherever the entry does (the "?" and the meal's size are what it says)
        var items = marks.Where(m => HasAmount(m) && (show.Label(m.K) || Look(m) != null))
            .OrderBy(m => m.T).ThenBy(m => Order(m.K)).ThenBy(m => m.A).ThenBy(m => m.Id, StringComparer.Ordinal);
        var groups = new List<List<GraphMark>>();
        foreach (var m in items)
        {
            if (groups.Count > 0 && groups[^1] is var g
                && (m.T - g[^1].T <= MergeS || x(m.T) - x(g[0].T) < MergeDp * d))
                g.Add(m);
            else
                groups.Add([m]);
        }
        double size = LabelSize * d * textScale, gap = LabelGap * d;
        // a pump card's hour row up to `reserve` is the badge stack's (PumpDent.HourX): a label there slides clear of
        // it
        List<(double A, double B)>[] taken = [reserve is { } end ? [(minX - gap, end)] : [], []];
        var labels = new List<Label>();
        var dropped = new List<IReadOnlyList<GraphMark>>();
        foreach (var g in groups.OrderByDescending(g => g[^1].T))
        {
            var members = g.OrderBy(m => Order(m.K)).ThenBy(m => m.T).ThenBy(m => m.A)
                .ThenBy(m => m.Id, StringComparer.Ordinal).ToList();
            var shownAmounts = members.Where(m => show.Has(m.K, MarkShow.Amount) || Look(m) != null).ToList();
            var amounts = shownAmounts.Select(m => Own(m, Look(m), words) ?? Amount(m, words.Locale)).OfType<string>()
                .ToList();
            // the time once, since the newest member that wants it
            var timeOf = g.FindLastIndex(m => show.Has(m.K, MarkShow.Time)) is >= 0 and var i ? g[i] : null;
            var time = timeOf is { } of && now is { } n ? words.Duration(n - of.T) : null;
            var cx = (x(g[0].T) + x(g[^1].T)) / 2;
            Label? placed = null;
            var tries = new List<(int Lane, string? Time)>();
            foreach (var t in new (int Lane, string? Time)[] { (0, time), (1, time), (0, null), (1, null) })
                if (t.Lane < lanes && (amounts.Count > 0 || t.Time != null) && !tries.Contains(t)) tries.Add(t);
            foreach (var (lane, t) in tries)
            {
                var w = TextModel.Width(Text(amounts, t), size);
                if (Place(cx, w, taken[lane], minX, maxX, gap, Inset * d) is not { } left) continue;
                taken[lane].Add((left - gap / 2, left + w + gap / 2));
                placed = new Label(members, shownAmounts, amounts, timeOf, t, lane, left, w);
                break;
            }
            if (placed != null) labels.Add(placed); else dropped.Add(members);
        }
        return new LabelLayout(labels, dropped);
    }

    /// <summary>The left edge for a box <paramref name="w"/> wide anchored at <paramref name="cx"/> in a lane holding
    /// <paramref name="taken"/>, or null (TreatmentMarks.kt <c>place</c>): centred if free, else slid while the anchor
    /// stays <paramref name="inset"/> inside the box; candidates in order: preferred, the slide's two ends, then right
    /// of / left of each taken box; the free one nearest the preferred wins (first on a tie).</summary>
    public static double? Place(
        double cx, double w, IReadOnlyList<(double A, double B)> taken, double minX, double maxX, double gap,
        double inset)
    {
        if (w > maxX - minX) return null;
        var pref = Math.Min(Math.Max(cx - w / 2, minX), Math.Max(maxX - w, minX));
        double lo = Math.Max(minX, cx - w + inset), hi = Math.Min(maxX - w, cx - inset);
        if (lo > hi) (lo, hi) = (pref, pref);
        bool Free(double l) => !taken.Any(t => l - gap / 2 < t.B - 0.01 && t.A + 0.01 < l + w + gap / 2);
        List<double> cands = [Math.Min(Math.Max(pref, lo), hi), lo, hi];
        foreach (var (a, b) in taken) cands.AddRange([b + gap / 2, a - w - gap / 2]);
        double? best = null;
        foreach (var c in cands)
            if (c >= lo && c <= hi && Free(c) && (best is not { } b || Math.Abs(c - pref) < Math.Abs(b - pref)))
                best = c;
        return best;
    }

    /// <summary>The mute lines' strength (0xB0), the whole set faded as one layer.</summary>
    public const double MuteAlpha = 0xB0 / 255.0;

    /// <summary>Draw <paramref name="marks"/> (live entries) into the plot <paramref name="left"/>…
    /// <paramref name="right"/> × …<paramref name="bottom"/>: markers, mute lines (<paramref name="muteUntil"/>, null =
    /// none; <paramref name="now"/> = the plot's right edge), then <paramref name="layout"/>'s labels with baselines
    /// <paramref name="base0"/> / <paramref name="base1"/>. Each label's outline (3 dp) is first erased
    /// (<see cref="BlendMode.DestinationOut"/>) from what is under it, so it reads over anything on any background (the
    /// caller draws the chart in its own transparency layer).</summary>
    public static void Draw(
        Canvas ctx, IReadOnlyList<GraphMark> marks, Func<double, double> x, double left, double right, double bottom,
        bool dark, double d, LabelLayout? layout, double base0, double base1, Color sep, double? now = null,
        Func<GraphMark, double?>? muteUntil = null, MarkShow? show = null, double textScale = 1,
        double? badgeEnd = null, IReadOnlyDictionary<string, MarkLook>? looks = null, bool ride = false)
    {
        show ??= MarkShow.Defaults;
        looks ??= new Dictionary<string, MarkLook>();
        // notes at the back, insulin in front
        var back = marks.Where(m => Order(m.K) >= 0).Select(m => (M: m, X: x(m.T)))
            .Where(i => i.X >= left - 1 && i.X <= right + 1).OrderByDescending(i => Order(i.M.K)).ToList();
        if (back.Count == 0) return;
        var cy = bottom - 5 * d;

        if (muteUntil != null)
        {
            // one layer at the lines' strength, opaque inside: a chevron or tick over its line's cap, two mutes of a
            // kind on one y, a chevron across the other kind's line never add up to a darker patch
            var room = new Rect(left - 6 * d, cy - 8 * d, right - left + 12 * d, 16 * d);
            ctx.OneLayer(MuteAlpha, room, () =>
            {
                ctx.SaveGState();
                ctx.SetLineWidth(2 * d);
                ctx.SetLineCap(LineCap.Round);
                ctx.SetLineJoin(LineJoin.Round);
                // Insulin's line just above the lane's middle, carbs' just below: a meal's two lines lie side by side.
                foreach (var (m, px) in back)
                {
                    if (!show.Has(m.K, MarkShow.Line) || muteUntil(m) is not { } until) continue;
                    var ly = cy + (m.K == "carbs" ? 1.5 : -1.5) * d;
                    var running = until > now;
                    var ex = running ? right : Math.Min(x(until), right);
                    if (ex <= px + d) continue;
                    ctx.SetStrokeColor(Color(m.K, dark));
                    ctx.StrokeLineSegments(new Point(px, ly), new Point(ex, ly));
                    if (!running)
                        ctx.StrokeLineSegments(new Point(ex, ly - 3 * d), new Point(ex, ly + 3 * d));  // over: a tick
                    else if (ex - px > 8 * d)
                        // still muting: a chevron at the edge
                        ctx.Stroke(new DrawPath().Move(new Point(ex - 3 * d, ly - 3 * d)).AddLine(new Point(ex, ly))
                            .AddLine(new Point(ex - 3 * d, ly + 3 * d)));
                }
                ctx.RestoreGState();
            });
        }
        // a pump card's carbs ride on their bolus's ▼ (● only for carbs alone: docs/50 "The chart")
        foreach (var (m, px) in back)
        {
            if (!show.Has(m.K, MarkShow.Point) || ride && PumpMarks.Rides(m, marks, looks)) continue;
            var k = looks.TryGetValue(m.Id, out var look) ? look.Raw() : m.K;
            Marker(ctx, k, px, cy, 4.5 * d, Color(m.K, dark));
        }

        if (layout is null || layout.Labels.Count == 0) return;
        DrawFont bold = Ink.Font(LabelSize * d * textScale, FontWeight.Bold),
            medium = Ink.Font(LabelSize * d * textScale, FontWeight.Medium);
        // each label's pieces (text, font, colour), each with its place: the real text is centred in its modelled box
        var drawn = new List<(string S, DrawFont Font, Color C, double X, double Base)>();
        foreach (var l in layout.Labels.Where(l => !Covered(l, badgeEnd)))
        {
            var pieces = new List<(string S, DrawFont Font, Color C)>();
            foreach (var (m, text) in l.ShownAmounts.Where(HasAmount).Zip(l.Amounts))
            {
                if (pieces.Count > 0) pieces.Add((Sep, medium, sep.A(0xC0)));
                pieces.Add((text, bold, Color(m.K, dark)));
            }
            if (l.Time is { } t && l.TimeOf is { } of)
                pieces.Add(((pieces.Count == 0 ? "" : " ") + t, medium, Color(of.K, dark).A(0xC0)));
            var px = l.Left + (l.W - pieces.Sum(p => Ink.Width(p.S, p.Font))) / 2;
            foreach (var (s, font, c) in pieces)
            {
                drawn.Add((s, font, c, px, l.Lane == 0 ? base0 : base1));
                px += Ink.Width(s, font);
            }
        }
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.DestinationOut);
        ctx.SetLineJoin(LineJoin.Round);
        foreach (var p in drawn) Ink.Halo(ctx, p.S, p.X, p.Base, p.Font, 3 * d);
        ctx.RestoreGState();
        foreach (var p in drawn) Ink.Draw(ctx, p.S, p.X, p.Base, p.Font, p.C);
    }
}

public static partial class GlucoseCard
{
    /// <summary>A treatment kind's badge for places that list entries (the Treatments window): THE chart's marker
    /// (<c>Marker</c>: rapid ▼ filled, long ▽ outlined, carbs ●, note ◆, and a pump entry's look: the unconfirmed
    /// bolus's ball pile, a meal's level) in the kind's tonal ink on a circle of its tonal tint, the colours of the
    /// card's taken (tonal) pill (<c>StatusBadge.Colors</c>). <paramref name="kind"/> = rapid | long | carbs | note | a
    /// <see cref="MarkLook"/> id; <paramref name="size"/> points square, <paramref name="scale"/> pixels per point.
    /// </summary>
    public static SKBitmap TreatmentBadge(string kind, double size, bool dark, double scale = 2)
    {
        var px = Math.Max(4, (int)(size * scale));
        return Paint(px, px, scale, ctx =>
        {
            var (tint, ink) = StatusBadge.Colors(
                new StatusBadge.Look(TreatmentMarks.KindOf(kind), "", "", Tonal: true), dark, knockout: false);
            ctx.SetFillColor(tint);
            ctx.FillEllipse(new Rect(0, 0, size, size));
            // a drop's area sits above its box's centre: nudged down so it looks centred in the circle
            var dy = kind is "rapid" or "long" or "unconfirmed" ? size * 0.03 : 0;
            TreatmentMarks.Marker(ctx, kind, size / 2, size / 2 + dy, size * 0.26, ink);
        });
    }

    /// <summary>A past reading as a screen reader says it, in the card's words: "142 milligrams per decilitre, rising"
    /// (<paramref name="band"/> = the reading's own trend band, null = "trend unknown"); LO / HI as "below 40 …" /
    /// "above 400 …".</summary>
    public static string SpokenReading(int sgv, int? band, GlucoseUnit unit, CardWords? words = null) =>
        A11y.Reading(sgv, band, unit, words ?? CardWords.Current);
}
