// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>One pump state in a header slot (docs/50 "Slots and their priority"; contracts/graph/pump/slots.json): the
/// slot rule, a ring for a state that ends (<c>Share</c> = its time left of the whole, emptying; a bolus's delivered of
/// programmed, filling) and a filled rounded square with no border for one that doesn't (null); <c>Main</c> the time
/// (left on a ring, since on a square) or a bolus's count-up, <c>Sub</c> the mode's value or its word.</summary>
/// <param name="Detail">The spoken sentence's pieces: the state's own detail (a mode's value or word, a bolus's
/// count-up, the units still to come) and its time (<c>LeftS</c>, <c>SinceS</c>).</param>
/// <param name="Dose">A bolus's dose, as written without its unit ("6.5").</param>
sealed record PumpSlot(
    OverrideKind Kind, double? Share, string Main, string Sub, string? Detail = null, long? LeftS = null,
    long? SinceS = null, string? Dose = null)
{
    public bool Ring => Share != null;

    /// <summary>The layout report's and the fixture's words: kind, the ring's share (two decimals) or square, the two
    /// lines.</summary>
    public string Describe =>
        $"{Kind.RawValue} {(Share is { } s ? "ring " + s.ToString("F2", CultureInfo.InvariantCulture) : "square")} "
        + $"{Main} · {Sub}";
}

/// <summary>A state's colours, opaque over the ground (the Mac's <c>PumpSlots.Inks</c>): the ring's progress, its words
/// and icon, the square's fill, the square's words and icon, the time, the ring's track.</summary>
readonly record struct PumpSlotInks(Color Ring, Color Ink, Color Fill, Color SquareInk, Color Number, Color Track);

/// <summary>The pump's states in the header slots: what each says and how one is drawn (<see cref="MetricPlaces"/> says
/// which show).</summary>
static class PumpSlots
{
    /// <summary>Whether the slots may show <paramref name="p"/>'s states at <paramref name="now"/>: only fresh data (a
    /// state without its age is never shown).</summary>
    public static bool Live(PumpCard p, long now) => now - p.T < p.Stale;

    /// <summary><paramref name="p"/>'s states as slots, most important first; none while its data is old
    /// (<see cref="Live"/>). Her own name for a mode (<paramref name="names"/>, <c>pump.modeNames</c>) takes the place
    /// of her system's word and of its value.</summary>
    public static IReadOnlyList<PumpSlot> Of(
        PumpCard p, long now, GlucoseUnit unit, CardWords words,
        IReadOnlyDictionary<OverrideKind, string>? names = null) =>
        !Live(p, now) ? [] :
        [
            .. p.States
                .Select(s => names?.GetValueOrDefault(s.Kind) is { } name && !string.IsNullOrWhiteSpace(name)
                    ? s with { Name = name, Target = null, Percent = null } : s)
                .Select(s => One(s, p, now, unit, words)).OfType<PumpSlot>(),
        ];

    static PumpSlot? One(PumpCard.State s, PumpCard p, long now, GlucoseUnit unit, CardWords w)
    {
        long? since = s.Since is { } b ? Math.Max(0, now - b) : null;
        long? left = s.End > now ? s.End - now : null;
        long? span = s.End > s.Since ? s.End - s.Since : null;
        var d = w.Drawn;
        // a state that ends: its time left on the ring (the share of the whole, a full ring when the start isn't
        // known); one that doesn't: the time since it began on the square
        PumpSlot Timed(string sub, string? detail = null) => left is { } l
            ? new PumpSlot(
                s.Kind, span is { } all ? (double)l / all : 1, w.Duration(l, up: true), sub, detail, LeftS: l)
            : Since(sub, detail);
        PumpSlot Since(string sub, string? detail = null) => new(
            s.Kind, null, since is { } x ? w.Duration(x) : sub, since == null ? "" : sub, detail, SinceS: since);
        switch (s.Kind)
        {
            case OverrideKind.Stopped or OverrideKind.PauseOver:
                return Since(d.PumpStopped);
            case OverrideKind.Paused:
                return Timed(d.PumpPaused);
            case OverrideKind.Bolus:
                if (p.Bolus is not { } bolus) return null;
                // only its share said (AAPS): the share, no dose
                if (bolus.Percent is { } said)
                {
                    var share = w.Floor.Percent($"{Num.Int(said)}");
                    return new PumpSlot(s.Kind, Math.Min(1, Math.Max(0.001, bolus.Share)), share, "", share);
                }
                var count = PumpFace.OneDecimal(bolus.Delivered, w.Locale);
                return new PumpSlot(
                    s.Kind, Math.Min(1, Math.Max(0.001, bolus.Delivered / Math.Max(bolus.Programmed, 0.01))), count,
                    d.PumpOf(PumpAmount.Units(bolus.Programmed, w.Locale)), count,
                    Dose: PumpAmount.Of(bolus.Programmed, w.Locale));
            case OverrideKind.Extended:
                if (p.Extended is not { } e) return null;
                var toEnd = Math.Max(0, e.End - now);
                double length = Math.Max(e.Length, 60);
                // the insulin still to come: its share of the slow part's units, as its time left says
                var toCome = e.Units * Math.Min(1, toEnd / length);
                return new PumpSlot(
                    s.Kind, Math.Min(1, Math.Max(0.001, toEnd / length)), w.Duration(toEnd, up: true),
                    toCome is { } u ? "+" + PumpAmount.Units(u, w.Locale) : d.PumpExtended,
                    toCome is { } v ? PumpAmount.Of(v, w.Locale) : null, LeftS: toEnd);
            case OverrideKind.Limited:
                return Timed(d.PumpLimited);
            case OverrideKind.Manual:
                var pct = s.Percent is { } m ? $"{Num.Int(m)}%" : null;
                return Since(pct ?? d.PumpManual, pct);
            case OverrideKind.More:
                // the owner: the value when it has one ("+35%", a target), else her system's word
                var k = s.Percent is { } more ? Num.Int(more) - 100 : 0;
                var word = k != 0 ? $"{(k > 0 ? "+" : "−")}{Math.Abs(k)}%" : Target() ?? d.PumpMode(s.Name, s.Kind);
                return Timed(word, word);
            case OverrideKind.Less:
                word = Target() ?? (s.Percent is { } less ? $"{Num.Int(less)}%" : null) ?? d.PumpMode(s.Name, s.Kind);
                return Timed(word, word);
            case OverrideKind.Sleep:
                word = d.PumpMode(s.Name, s.Kind);
                return Timed(word, word);
            default:
                return null;
        }

        string? Target() => s.Target is { } t ? unit.Format(Num.Int(t), w.Locale) : null;
    }

    /// <summary>More insulin's amber (round 17: the golden end, kept apart from high glucose's orange amber).</summary>
    static PumpRgb Boost(bool dark) => PumpBands.More(dark);

    public static PumpSlotInks Inks(OverrideKind kind, GraphPalette pal, PumpRgb ground)
    {
        if (pal.Knockout)
        {
            // tinted widgets: hue is lost; white words and progress, a faint white track and fill
            var white = Color.Hex(0xFFFFFF);
            return new PumpSlotInks(white, white, white.WithAlpha(0.22), white, white, white.WithAlpha(0.25));
        }
        var dark = pal.Dark;
        Color O(PumpRgb c, double a = 1) => PumpTone.Over(c, a, ground).Cg;
        PumpRgb Kind(string k) => new(TreatmentMarks.Color(k, dark));
        PumpRgb Tonal(string k) => new(TreatmentMarks.TonalInk(k, dark));
        PumpRgb ink = new(pal.Ink), soft = new(pal.InkSoft);
        Color greyInk = O(ink, 0.8), greyFill = O(soft, dark ? 0.24 : 0.16);
        var (ring, words, fill) = kind switch
        {
            OverrideKind.Stopped or OverrideKind.PauseOver =>
                (pal.Low, pal.Low, O(new PumpRgb(pal.Low), dark ? 0.26 : 0.14)),
            OverrideKind.Limited or OverrideKind.Manual => (O(soft), greyInk, greyFill),
            OverrideKind.Less => (O(Kind("long")), O(Tonal("long")), O(Kind("long"), dark ? 0.26 : 0.14)),
            OverrideKind.More => (O(Boost(dark)), BoostInk(dark, ground), O(Boost(dark), dark ? 0.26 : 0.16)),
            OverrideKind.Sleep =>
                (O(PumpBands.Sleep(dark)), O(PumpBands.Sleep(dark)), O(PumpBands.Sleep(dark), dark ? 0.26 : 0.14)),
            OverrideKind.Bolus or OverrideKind.Extended =>
                (O(Kind("rapid")), O(Tonal("rapid")), O(Kind("rapid"), dark ? 0.26 : 0.14)),
            _ => (O(ink, 0.7), greyInk, greyFill),
        };
        return new PumpSlotInks(ring, words, fill, words, O(ink), pal.Grid);
    }

    /// <summary>Words in more insulin's amber: the colour itself in dark; in light a deeper shade that keeps 4.5:1 on
    /// <paramref name="ground"/>.</summary>
    static Color BoostInk(bool dark, PumpRgb ground)
    {
        PumpRgb amber = Boost(dark), ink = amber;
        if (dark) return amber.Cg;
        for (var k = 0.0; k < 0.6 && PumpTone.Contrast(ink, ground) < 4.5;)
        {
            k += 0.025;
            ink = PumpTone.Mix(amber, PumpRgb.Black, k);
        }
        return ink.Cg;
    }

    static double Fit(string s, double size, FontWeight weight, double room) =>
        Math.Min(size, size * room / Math.Max(Ink.Width(s, Ink.Font(size, weight)), 1));

    /// <summary>Draw <paramref name="s"/> in the slot of <paramref name="radius"/> around <paramref name="center"/>
    /// (round 16's <c>drawState</c>): a ring with its time left (grey track, the state's colour from 12 o'clock) or a
    /// rounded square with no border, simply filled, with the time since; the state's icon above the time, the value or
    /// word under it. <paramref name="square"/> = the panel's morph between ring (0) and square (1) while a state gains
    /// or loses its end (<see cref="CardMotion"/>); null = drawn as it is.</summary>
    public static void Draw(
        Canvas ctx, PumpSlot s, PumpSlotInks inks, Point center, double radius, CardLayout? rec = null,
        double? square = null)
    {
        var c = center;
        var r = radius;
        double inner;
        Color words;
        DrawPath Rounded(double half, double corner) =>
            DrawPath.RoundedRect(new Rect(c.X - half, c.Y - half, 2 * half, 2 * half), corner, corner);
        double sw = r * 0.2, rr = r - sw / 2;
        if (square is { } m)
        {
            // the ring's outline becomes the square's: the size and the corners meet halfway, the ring's stroke fades
            // out as the fill fades in
            var hs = rr + (r * 0.84 - rr) * m;
            var path = Rounded(hs, hs + (hs * 0.42 - hs) * m);
            ctx.SaveGState();
            ctx.SetAlpha(m);
            ctx.SetFillColor(inks.Fill);
            ctx.Fill(path);
            ctx.SetAlpha(1 - m);
            ctx.SetLineWidth(sw * (1 - m));
            ctx.SetLineCap(LineCap.Round);
            ctx.SetStrokeColor(inks.Ring);
            ctx.Stroke(path);
            ctx.RestoreGState();
            inner = r - sw + (hs * 0.92 - (r - sw)) * m;
            words = m < 0.5 ? inks.Ink : inks.SquareInk;
        }
        else if (s.Share is { } share)
        {
            ctx.SaveGState();
            ctx.SetLineWidth(sw);
            ctx.SetLineCap(LineCap.Round);
            ctx.SetStrokeColor(inks.Track);
            ctx.StrokeEllipse(new Rect(c.X - rr, c.Y - rr, 2 * rr, 2 * rr));
            ctx.SetStrokeColor(inks.Ring);
            var sweep = Math.Max(2, 360 * share) * Math.PI / 180;
            ctx.Stroke(new DrawPath().AddArc(c, rr, -Math.PI / 2, -Math.PI / 2 + sweep, clockwise: false));
            ctx.RestoreGState();
            inner = r - sw;
            words = inks.Ink;
        }
        else
        {
            var hs = r * 0.84;
            ctx.SaveGState();
            ctx.SetFillColor(inks.Fill);
            ctx.Fill(Rounded(hs, hs * 0.42));
            ctx.RestoreGState();
            inner = hs * 0.92;
            words = inks.SquareInk;
        }
        var gs = r * 0.36;
        Icon(ctx, s.Kind, new Rect(c.X - gs / 2, c.Y - r * 0.42 - gs / 2, gs, gs), words);
        var size = Fit(s.Main, r * 0.5, FontWeight.Heavy, inner * 2 * 0.86);
        var y = c.Y + r * 0.17;
        Ink.Draw(ctx, s.Main, c.X, y, Ink.Font(size, FontWeight.Heavy), inks.Number, 0.5);
        if (s.Sub.Length > 0)
        {
            var sub = Fit(s.Sub, Math.Min(r * 0.3, size * 0.75), FontWeight.Bold, inner * 2 * 0.72);
            Ink.Draw(ctx, s.Sub, c.X, y + r * 0.375, Ink.Font(sub, FontWeight.Bold), words, 0.5);
        }
        rec?.Add("slot.state", new Rect(c.X - r, c.Y - r, 2 * r, 2 * r), s.Describe);
    }

    /// <summary>Material Symbols Rounded, filled (Apache 2.0): "report" (the octagon, a pump that stopped itself) and
    /// "water_drop" (a fingerstick: Enter BG).</summary>
    static readonly DrawPath report = SVGPath.Parse(PumpMarks.Paths[AlarmIcon.Stopped]);
    static readonly DrawPath drop = SVGPath.Parse(
        "M480-80q-137 0-228.5-94T160-408q0-62 28-124t70-119q42-57 91-107t91-87q8-8 18.5-11.5T480-860q11 0 21.5 3.5"
        + "T520-845q42 37 91 87t91 107q42 57 70 119t28 124q0 140-91.5 234T480-80Zm11-120q12-1 20.5-9.5T520-230q0-14-"
        + "9-22.5t-23-7.5q-41 3-87-22.5T343-375q-2-11-10.5-18t-19.5-7q-14 0-23 10.5t-6 24.5q17 91 80 130t127 35Z");

    /// <summary>The octagon (<paramref name="stop"/>) or the drop, its ink centred in <paramref name="box"/> (the 960
    /// box fitted).</summary>
    public static void Glyph(Canvas ctx, bool stop, Rect box, Color color)
    {
        var path = stop ? report : drop;
        PumpIcons.Scaled(
            ctx, path, path.BoundingBoxOfPath, box.Center, Math.Min(box.Width, box.Height) / 960, color);
    }

    /// <summary>A state's icon in <paramref name="box"/> (its ink fitted to it): the octagon, ❙❙, the half-shield, the
    /// hand, the rocket, the runner, the moon, the ▼.</summary>
    public static void Icon(Canvas ctx, OverrideKind kind, Rect box, Color color)
    {
        var s = box.Width;
        switch (kind)
        {
            case OverrideKind.Stopped:
                Glyph(ctx, true, box, color);
                break;
            case OverrideKind.PauseOver:
                PumpIcons.Draw(ctx, OverrideKind.Paused, box.Inset(s * 0.05, s * 0.05), color);
                break;
            case OverrideKind.Bolus:
                TreatmentMarks.Marker(ctx, "rapid", box.MidX, box.MidY + s * 0.03, s * 0.5, color);
                break;
            case OverrideKind.Extended:
                Extended(ctx, box, color);
                break;
            case OverrideKind.Treatment:
                break;
            default:
                PumpIcons.Draw(ctx, kind, box.Inset(s * 0.04, s * 0.04), color);
                break;
        }
    }

    /// <summary>An extended bolus: the bolus ▼ with its floor-line stretch running on from it (the chart's own picture
    /// of one), wider than the box and centred on it.</summary>
    static void Extended(Canvas ctx, Rect box, Color color)
    {
        double s = box.Width, r = s * 0.5, lw = s * 0.2, len = s * 0.62;
        double tx = box.MidX - (2 * r + len) / 2 + r, ty = box.MidY + s * 0.03;
        TreatmentMarks.Marker(ctx, "rapid", tx, ty, r, color);
        ctx.SaveGState();
        ctx.SetStrokeColor(color);
        ctx.SetLineWidth(lw);
        ctx.SetLineCap(LineCap.Round);
        var ly = ty - r * 0.78 + lw / 2;
        ctx.StrokeLineSegments(new Point(tx + r * 0.5, ly), new Point(tx + r + len - lw / 2, ly));
        ctx.RestoreGState();
    }
}
