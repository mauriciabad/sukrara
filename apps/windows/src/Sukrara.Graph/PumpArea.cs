// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The pump's band under the plot (docs/50 "The chart"): the active-insulin area in a padding band of its own
/// at the plot panel's bottom, its value in the values column at the band's level, and the floor line under it with its
/// segments, icons and extended stretches. It gives way where the plot would drop under <see cref="MinPlotDp"/>
/// (<see cref="Fits"/>); the header's shape keeps the number there.</summary>
static class PumpArea
{
    /// <summary>The plot keeps at least this (dp) beside the band; under it the band gives way.</summary>
    public const double MinPlotDp = 56;
    /// <summary>The gap between the plot and the area's band, and the band's height (dp).</summary>
    public const double GapDp = 3, AreaDp = 24;
    /// <summary>The floor line's centre under the plot's bottom, with the area over it (dp).</summary>
    public const double FloorDp = 29;

    /// <summary>What stands under the plot: the active insulin graph (<c>Area</c>), the pump status line (<c>Line</c>),
    /// or both (<see cref="Both"/>).</summary>
    public readonly record struct Strip(bool Area, bool Line)
    {
        public static readonly Strip Both = new(true, true);

        public bool Any => Area || Line;

        /// <summary>The line's centre under the plot's bottom (dp): under the area, else with room for its icons alone.
        /// </summary>
        public double FloorDp => Area ? PumpArea.FloorDp : GapDp + PumpFloor.IconDp + 1 + PumpFloor.ThickDp / 2;

        /// <summary>Everything it takes under the plot (dp).</summary>
        public double Dp => Line ? FloorDp + PumpFloor.ThickDp / 2 : Area ? GapDp + AreaDp + 1 : 0;

        /// <summary>How far the plot's shading goes down into it (dp): to the line.</summary>
        public double ShadeDp => Area ? GapDp + AreaDp : FloorDp - PumpFloor.ThickDp / 2 - 1;
    }

    /// <summary>The area's scale reaches at least this (units), so a quiet day stays low.</summary>
    const double MinScaleU = 3;
    /// <summary>Points further apart than this (s) leave a gap (or the source's own stale step, when longer).</summary>
    const long GapS = 900;
    /// <summary>The radius of a point with a gap on both sides.</summary>
    const double LoneDp = 1.2;

    /// <summary>Whether the band fits a chart <paramref name="areaH"/> pt tall (<paramref name="d"/> pt per dp,
    /// <paramref name="t"/> pt per dp of text): decided from the surface's size alone (as if the marker lane and the
    /// hour row were there), so it never comes and goes with the data. <paramref name="under"/> null = both.</summary>
    public static bool Fits(double areaH, double d, double t, Strip? under = null) =>
        areaH - 3 * d - GlucoseGraph.TextRow * t - 12 * d - (under ?? Strip.Both).Dp * d >= MinPlotDp * d;

    /// <summary>Material Symbols Rounded <c>report</c> (filled, even-odd): the stop's octagon.</summary>
    static readonly DrawPath report = SVGPath.Parse(PumpMarks.Paths[AlarmIcon.Stopped]);

    static PumpRgb Insulin(bool dark) => new(TreatmentMarks.Color("rapid", dark));

    /// <summary>Draws the band under the plot ending at <paramref name="plotBottom"/>, over
    /// <paramref name="left"/>…<paramref name="right"/> for the window <paramref name="from"/>…<paramref name="end"/>:
    /// the area from <paramref name="card"/>'s stored series, the band's floor, the floor line, its icons, the extended
    /// stretches, and the value at <paramref name="valuesX"/> (pushed under the values column's lowest label,
    /// <paramref name="axisBottom"/>, never under the band). <paramref name="dentX"/> = where the badge stack's dent
    /// ends (<see cref="PumpDent.BandX"/>): the area starts there, fading in over <see cref="PumpDent.FadeDp"/>.
    /// <paramref name="under"/> = which of the two her settings show here; <paramref name="line"/> = the statuses on
    /// the line.</summary>
    public static void Draw(
        Canvas ctx, PumpCard card, PumpChart chart, long from, long end, double left, double right, double plotBottom,
        double valuesX, double areaRight, double? axisBottom, GraphPalette pal, PumpRgb ground, double d, double t,
        Strip under, IReadOnlySet<FloorKind> line, CardWords words, CardLayout rec, double? dentX = null)
    {
        if (under.Area) DrawArea(ctx, card, chart, from, end, left, right, plotBottom, pal, ground, d, rec, dentX);
        if (under.Line)
        {
            var ly = plotBottom + under.FloorDp * d;
            var drawn = PumpFloor.Layout(chart.Floor.Where(s => line.Contains(s.Kind)), from, end, left, right, d);
            DrawSegments(ctx, drawn, ly, pal, ground, d);
            DrawStretches(
                ctx, PumpFloor.Stretches(chart.Extended, from, end, left, right, d), ly, Insulin(pal.Dark), ground, d);
            DrawIcons(ctx, drawn, ly, pal, d, words);
            if (drawn.Count > 0)
                rec.Add(
                    "chart.pump.floor", null,
                    string.Join(" ", drawn.Select(s => s.Kind.Raw() + (s.IconX != null ? "*" : ""))));
        }
        if (under.Area) DrawValue(ctx, card, end, plotBottom, valuesX, areaRight, axisBottom, pal, d, t, words, rec);
    }

    /// <summary>The active insulin graph: the area from the pump's own numbers and its floor.</summary>
    static void DrawArea(
        Canvas ctx, PumpCard card, PumpChart chart, long from, long end, double left, double right, double plotBottom,
        GraphPalette pal, PumpRgb ground, double d, CardLayout rec, double? dentX)
    {
        var insulin = Insulin(pal.Dark);
        double bandTop = plotBottom + GapDp * d, bandBot = bandTop + AreaDp * d;
        double span = Math.Max(1, end - from);
        double X(long tt) => left + (tt - from) / span * (right - left);
        var gap = Math.Max(GapS, card.Stale);
        var pts = chart.Iob.Where(p => p.T >= from - gap && p.T <= end + gap).ToArray();
        var scale = pts.Where(p => p.T >= from && p.T <= end).Select(p => p.Units).Append(MinScaleU).Max();
        double Y(double u) => bandBot - Math.Min(Math.Max(u, 0), scale) / scale * AreaDp * d;
        Point At(IobPoint p) => new(X(p.T), Y(p.Units));
        // the runs between gaps: each an area down to the band's floor and its line
        var runs = new List<List<IobPoint>>();
        foreach (var p in pts)
        {
            if (runs.Count > 0 && p.T - runs[^1][^1].T <= gap) runs[^1].Add(p);
            else runs.Add([p]);
        }
        var bl = Math.Max(left, dentX ?? left);
        var fade = bl > left ? PumpDent.FadeDp * d : 0;
        // the dent's edge: what `draw` puts down fades in from bl over fade (one layer, its start erased)
        void Faded(Action draw)
        {
            if (!(fade > 0))
            {
                draw();
                return;
            }
            ctx.BeginTransparencyLayer();
            draw();
            ctx.SaveGState();
            ctx.SetBlendMode(BlendMode.DestinationOut);
            ctx.Clip(new Rect(bl - 1 * d, plotBottom, fade + 1 * d, bandBot + 1 * d - plotBottom));
            ctx.DrawLinearGradient(
                new Gradient([(Color.Hex(0), 0), (Color.Hex(0).WithAlpha(0), 1)]), new Point(bl, 0),
                new Point(bl + fade, 0), before: true);
            ctx.RestoreGState();
            ctx.EndTransparencyLayer();
        }
        ctx.SaveGState();
        ctx.Clip(new Rect(bl, plotBottom, right - bl, bandBot + 1 * d - plotBottom));
        Faded(() =>
        {
            ctx.SetFillColor(insulin.Cg.A(pal.Dark ? 0x3D : 0x29));
            foreach (var run in runs)
            {
                ctx.Fill(PumpOutline.Path(
                    [new Point(X(run[0].T), bandBot), .. run.Select(At), new Point(X(run[^1].T), bandBot)]));
            }
        });
        // the band's floor, so the row under it stays apart
        ctx.SetFillColor(pal.Grid);
        ctx.Fill(new Rect(bl, bandBot, right - bl, 1 * d));
        Faded(() =>
        {
            var stroke = PumpTone.Over(insulin, 0.75, ground).Cg;
            ctx.SetStrokeColor(stroke);
            ctx.SetLineWidth(1.1 * d);
            ctx.SetLineJoin(LineJoin.Round);
            ctx.SetLineCap(LineCap.Round);
            foreach (var run in runs)
            {
                // one point alone (the first after a gap) has no line yet: a dot, so it shows with the number
                if (run.Count == 1)
                {
                    var c = At(run[0]);
                    var r = LoneDp * d;
                    ctx.SetFillColor(stroke);
                    ctx.FillEllipse(new Rect(c.X - r, c.Y - r, 2 * r, 2 * r));
                    continue;
                }
                ctx.Stroke(new DrawPath().AddLines(run.Select(At)));
            }
        });
        ctx.RestoreGState();
        rec.Add("chart.pump.band", new Rect(left, bandTop, right - left, AreaDp * d), $"{runs.Count} runs");
    }

    /// <summary>The area's value: the shape's number at the window's end (none past a gap), in the values column at its
    /// level.</summary>
    static void DrawValue(
        Canvas ctx, PumpCard card, long end, double plotBottom, double valuesX, double areaRight, double? axisBottom,
        GraphPalette pal, double d, double t, CardWords words, CardLayout rec)
    {
        double bandTop = plotBottom + GapDp * d, bandBot = bandTop + AreaDp * d;
        if (ValueAt(card, end) is not { } v) return;
        var text = PumpAmount.Units(v, words.Locale);
        var size = 10 * t;
        // within the column: a long number steps down rather than reach past the card's edge
        while (Ink.Width(text, Ink.Font(size, FontWeight.Bold)) > areaRight - valuesX && size > 7 * t) size -= 0.5 * t;
        var font = Ink.Font(size, FontWeight.Bold);
        var capH = size * 0.72;
        var clear = (axisBottom ?? double.NegativeInfinity) + 3 * d + capH;
        var y = Math.Min(Math.Max(bandTop + AreaDp * d / 2 + capH / 2, clear), bandBot);
        Ink.Draw(ctx, text, valuesX, y, font, Insulin(pal.Dark).Cg);
        rec.Add("chart.pump.value", new Rect(valuesX, y - capH, Ink.Width(text, font), capH), text);
    }

    /// <summary>Each segment on the line at <paramref name="ly"/>: limited dotted, holding an outline, the others a
    /// solid capsule (<see cref="Colour"/>).</summary>
    public static void DrawSegments(
        Canvas ctx, IReadOnlyList<PumpFloor.Drawn> drawn, double ly, GraphPalette pal, PumpRgb ground, double d)
    {
        var tt = PumpFloor.ThickDp * d;
        foreach (var s in drawn)
        {
            double a = s.A + 0.6 * d, b = s.B - 0.6 * d;
            if (!(b > a)) continue;
            var colour = Colour(s.Kind, pal, ground).Cg;
            ctx.SaveGState();
            switch (s.Kind)
            {
                case FloorKind.Limited:
                    // round dots in the soft ink: the pump runs on its fallback
                    ctx.SetStrokeColor(colour);
                    ctx.SetLineWidth(tt);
                    ctx.SetLineCap(LineCap.Round);
                    ctx.SetLineDash(0, 0.01, DotsDp * d);
                    ctx.StrokeLineSegments(new Point(a + tt / 2, ly), new Point(Math.Max(a + tt / 2, b - tt / 2), ly));
                    break;
                case FloorKind.Holding:
                    // the pause's capsule as an outline: nothing went in, and the pump chose it
                    var w = 0.9 * d;
                    var r = new Rect(a + w / 2, ly - tt / 2 + w / 2, Math.Max(0, b - a - w), tt - w);
                    ctx.SetStrokeColor(colour);
                    ctx.SetLineWidth(w);
                    ctx.Stroke(DrawPath.RoundedRect(r, r.Height / 2, r.Height / 2));
                    break;
                default:
                    var bar = new Rect(a, ly - tt / 2, b - a, tt);
                    ctx.SetFillColor(colour);
                    ctx.Fill(DrawPath.RoundedRect(bar, Math.Min(tt / 2, bar.Width / 2), tt / 2));
                    break;
            }
            ctx.RestoreGState();
        }
    }

    /// <summary>The distance between a limited segment's round dots (dp).</summary>
    public const double DotsDp = 4.8;

    /// <summary>A segment's colour, opaque over <paramref name="ground"/> (contracts/graph/pump/bands.json
    /// <c>line</c>): 3:1 on the card's at least.</summary>
    public static PumpRgb Colour(FloorKind k, GraphPalette pal, PumpRgb ground)
    {
        var dark = pal.Dark;
        var soft = new PumpRgb(pal.InkSoft);
        return k switch
        {
            FloorKind.Stopped => new PumpRgb(pal.Low),
            FloorKind.Paused or FloorKind.Holding => PumpTone.Over(soft, dark ? 0.7 : 0.8, ground),
            // a person sets the basal: the ink, far from the suspended grey
            FloorKind.Manual => PumpTone.Over(new PumpRgb(pal.Ink), 0.75, ground),
            // the states' colours (docs/50: violet less insulin, amber more, indigo sleep): the bands'
            FloorKind.Less => PumpTone.Over(PumpBands.Less(dark), dark ? 0.9 : 0.8, ground),
            FloorKind.More => PumpTone.Over(PumpBands.More(dark), 0.9, ground),
            FloorKind.Sleep => PumpTone.Over(PumpBands.Sleep(dark), dark ? 0.8 : 0.7, ground),
            _ => soft,
        };
    }

    /// <summary>The extended bolus's slow part: a treatment's mute line, opaque, a chevron while it runs, a tick where
    /// it ended.</summary>
    static void DrawStretches(
        Canvas ctx, IReadOnlyList<PumpFloor.Stretch> stretches, double ly, PumpRgb insulin, PumpRgb ground, double d)
    {
        if (stretches.Count == 0) return;
        ctx.SaveGState();
        ctx.SetStrokeColor(PumpTone.Over(insulin, 0xB0 / 255.0, ground).Cg);
        ctx.SetLineWidth(2 * d);
        ctx.SetLineCap(LineCap.Round);
        ctx.SetLineJoin(LineJoin.Round);
        foreach (var s in stretches)
        {
            var p = new DrawPath().Move(new Point(s.A, ly)).AddLine(new Point(s.B, ly));
            if (!s.Running)
            {
                p.Move(new Point(s.B, ly - 3 * d)).AddLine(new Point(s.B, ly + 3 * d));
            }
            else if (s.B - s.A > 8 * d)
            {
                p.Move(new Point(s.B - 3 * d, ly - 3 * d)).AddLine(new Point(s.B, ly))
                    .AddLine(new Point(s.B - 3 * d, ly + 3 * d));
            }
            ctx.Stroke(p);
        }
        ctx.RestoreGState();
    }

    /// <summary>Each segment's icon over its start, its ink centred in its box; a manual temp's % after the hand.
    /// </summary>
    static void DrawIcons(
        Canvas ctx, IReadOnlyList<PumpFloor.Drawn> drawn, double ly, GraphPalette pal, double d, CardWords words)
    {
        double tt = PumpFloor.ThickDp * d, gh = PumpFloor.IconDp * d;
        var top = ly - tt / 2 - gh - 1 * d;
        var lastEnd = double.NegativeInfinity;
        foreach (var s in drawn)
        {
            if (s.IconX is { } gx)
            {
                FloorIcon(ctx, s.Kind, new Rect(gx, top, gh, gh), pal, d);
                lastEnd = gx + gh;
            }
            if (s.Kind != FloorKind.Manual || s.Percent is not { } pct) continue;
            var label = words.Floor.Percent($"{pct}");
            var font = Ink.Font(8.5 * d, FontWeight.Bold);
            double tx = Math.Max(s.A, lastEnd + 2 * d), w = Ink.Width(label, font);
            if (!(tx + w <= s.B + 6 * d)) continue;
            var y = ly - tt / 2 - 2.5 * d;
            ctx.SaveGState();
            ctx.SetBlendMode(BlendMode.DestinationOut);
            Ink.Halo(ctx, label, tx, y, font, 2.5 * d);
            ctx.RestoreGState();
            Ink.Draw(ctx, label, tx, y, font, new PumpRgb(pal.InkSoft).Cg);
            lastEnd = tx + w;
        }
    }

    /// <summary><paramref name="kind"/>'s floor-line icon in <paramref name="box"/> (its height = the icon's), as the
    /// line draws it; its tile in Settings too.</summary>
    public static void FloorIcon(Canvas ctx, FloorKind kind, Rect box, GraphPalette pal, double d)
    {
        var gh = box.Height;
        var dark = pal.Dark;
        var soft = new PumpRgb(pal.InkSoft).Cg;
        void Icon(OverrideKind k, double size, Color color) => PumpIcons.Draw(
            ctx, k, new Rect(box.MidX - size / 2, box.MidY - size / 2, size, size), color);
        switch (kind)
        {
            case FloorKind.Holding: AutoGlyph(ctx, box, gh * 0.85, soft, d); break;
            case FloorKind.Paused: Icon(OverrideKind.Paused, gh * 0.72, soft); break;
            case FloorKind.Stopped: PumpIcons.Fitted(ctx, report, box.Center, gh * 0.86, pal.Low); break;
            case FloorKind.Limited: Icon(OverrideKind.Limited, gh * 0.82, soft); break;
            case FloorKind.Manual: Icon(OverrideKind.Manual, gh * 0.82, soft); break;
            case FloorKind.More: Icon(OverrideKind.More, gh * 0.86, PumpBands.More(dark).Cg); break;
            case FloorKind.Less: Icon(OverrideKind.Less, gh * 0.86, PumpBands.Less(dark).Cg); break;
            case FloorKind.Sleep: Icon(OverrideKind.Sleep, gh * 0.8, PumpBands.Sleep(dark).Cg); break;
        }
    }

    /// <summary>The pump holding basal back (<c>outspark</c>, the owner's pick): the pause's bars hollow, a small
    /// four-point sparkle at their top right cut clear of them; its ink <paramref name="s"/> tall, centred in
    /// <paramref name="box"/>, in one layer so the cut stays inside it.</summary>
    public static void AutoGlyph(Canvas ctx, Rect box, double s, Color color, double d)
    {
        // laid out from (0, 0) like the prototype, then moved so its ink is centred in the box
        double cy = 0.47 * s, h = 0.66 * s, by = cy + 0.05 * s;
        double lw = Math.Max(0.75 * d, h * 0.13), bw = h * 0.38, gap = h * 0.2;
        var right = 2 * bw + gap;
        double cx = right + 0.07 * s, sy = cy - 0.33 * s, r = 0.27 * s;
        var top = Math.Min(by - h / 2, sy - r);
        var ink = new Rect(0, top, cx + r, by + h / 2 - top);
        double dx = box.MidX - ink.MidX, dy = box.MidY - ink.MidY;
        ctx.SaveGState();
        ctx.BeginTransparencyLayer(ink.Offset(dx, dy).Inset(-2 * d, -2 * d));
        ctx.TranslateBy(dx, dy);
        ctx.SetStrokeColor(color);
        ctx.SetLineWidth(lw);
        for (var i = 0; i < 2; i++)
        {
            var bar = new Rect(i * (bw + gap), by - h / 2, bw, h).Inset(lw / 2, lw / 2);
            ctx.AddPath(DrawPath.RoundedRect(bar, lw * 0.25, lw * 0.25));
        }
        ctx.StrokePath();
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.DestinationOut);
        ctx.SetFillColor(Color.Hex(0));
        ctx.FillEllipse(new Rect(cx - r * 0.95, sy - r * 0.95, 2 * r * 0.95, 2 * r * 0.95));
        ctx.RestoreGState();
        var w = r * 0.16;
        ctx.SetFillColor(color);
        ctx.Fill(new DrawPath().Move(new Point(cx, sy - r))
            .AddQuadCurve(new Point(cx + r, sy), new Point(cx + w, sy - w))
            .AddQuadCurve(new Point(cx, sy + r), new Point(cx + w, sy + w))
            .AddQuadCurve(new Point(cx - r, sy), new Point(cx - w, sy + w))
            .AddQuadCurve(new Point(cx, sy - r), new Point(cx - w, sy - w))
            .CloseSubpath());
        ctx.EndTransparencyLayer();
        ctx.RestoreGState();
    }

    /// <summary>Active insulin at <paramref name="t"/>: the pump's own number now (the shape's) when
    /// <paramref name="t"/> is at or past it, else the stored series' point at or before <paramref name="t"/>; null
    /// past a gap or before the series, and null once the pump's data is old at <paramref name="t"/> (the shape strikes
    /// it and says its age: never a value without it).</summary>
    public static double? ValueAt(PumpCard card, long t)
    {
        var gap = Math.Max(GapS, card.Stale);
        if (t >= card.NumberT && t - card.NumberT >= card.Stale) return null;
        if (card.Iob is { } v && t >= card.NumberT) return v;
        var before = card.Chart?.Iob.Where(p => p.T <= t).TakeLast(1).ToArray() ?? [];
        return before.Length > 0 && t - before[0].T <= gap ? before[0].Units : null;
    }

    /// <summary>What a screen reader says of the band at <paramref name="now"/>: "Active insulin 5.9 units, basal at 0"
    /// (the series' value where it isn't past a gap, then the floor line's state now and an extended bolus going in);
    /// null = nothing.</summary>
    public static string? Spoken(
        PumpCard card, long now, CardWords words, long window = 3 * 3600, bool active = true,
        IReadOnlySet<FloorKind>? line = null)
    {
        if (card.Chart is not { } chart) return null;
        var w = words;
        var f = w.Floor;
        var on = line ?? PumpLook.LineDefaults;
        string? value = null;
        if (active && ValueAt(card, now) is { } v)
        {
            var n = PumpAmount.Of(v, w.Locale);
            value = f.Active(w.Units(n, n == "1"));
        }
        // with the shape said (`active` false), the header already said the state now (its slot, or the shape alone, or
        // its age): only holding adds to it (the shape says 0 units per hour, not why)
        var running = chart.Floor.Where(s => s.Start <= now && s.End >= now && on.Contains(s.Kind))
            .Select(s => (FloorKind?)s.Kind).LastOrDefault();
        var state = running is { } k && (active || k == FloorKind.Holding) ? f.State(k) : null;
        var ext = active && on.Count > 0 && chart.Extended.Any(e => e.Running && e.Start <= now && e.End > now)
            ? f.Extended : null;
        // the treatment row's pump marks in the window: the newest unconfirmed bolus, the most serious alarm icon
        var m = w.Marks;
        var pile = chart.Entries.LastOrDefault(e => e.Look == MarkLook.Unconfirmed && e.T > now - window && e.T <= now);
        var unsure = pile is null ? null
            : m.Unconfirmed(pile.Units is { } u ? w.Units(AmountText.Of(u, w.Locale), u == 1) : "?");
        var alarm = chart.Alarms.Where(a => a.T > now - window && a.T <= now).Select(a => (AlarmIcon?)a.Icon)
            .MaxBy(i => i!.Value.Rank());
        string?[] parts = [value, state, ext, unsure, alarm is { } icon ? m.Alarm(icon) : null];
        return parts.All(p => p is null) ? null : string.Join(", ", parts.Where(p => p != null));
    }
}

/// <summary>The floor line's words, English and Spanish.</summary>
/// <param name="Percent">"50%": a manual temp basal's share on the floor line (drawn).</param>
/// <param name="Active">"Active insulin 5.9 units" (said).</param>
sealed record FloorWords(
    Func<string, string> Percent, Func<string, string> Active, string Holding, string Paused, string Stopped,
    string Limited, string Manual, string More, string Less, string Sleep, string Extended)
{
    public string State(FloorKind k) => k switch
    {
        FloorKind.Holding => Holding,
        FloorKind.Paused => Paused,
        FloorKind.Stopped => Stopped,
        FloorKind.Limited => Limited,
        FloorKind.Manual => Manual,
        FloorKind.More => More,
        FloorKind.Less => Less,
        _ => Sleep,
    };

    public static readonly FloorWords En = new(
        Percent: x => $"{x}%", Active: x => $"Active insulin {x}", Holding: "basal at 0", Paused: "insulin suspended",
        Stopped: "insulin stopped", Limited: "automation limited", Manual: "manual mode", More: "more insulin",
        Less: "less insulin", Sleep: "sleep mode", Extended: "extended bolus going in");

    public static readonly FloorWords Es = new(
        Percent: x => $"{x} %", Active: x => $"Insulina activa {x}", Holding: "basal a 0",
        Paused: "insulina suspendida", Stopped: "insulina parada", Limited: "automatización limitada",
        Manual: "modo manual", More: "más insulina", Less: "menos insulina", Sleep: "modo sueño",
        Extended: "bolo extendido en curso");
}

static class FloorCardWords
{
    extension(CardWords w)
    {
        /// <summary>The floor line's words in this language.</summary>
        public FloorWords Floor => w.Language == "es" ? FloorWords.Es : FloorWords.En;
    }
}
