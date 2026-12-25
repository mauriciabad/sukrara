// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.Graph;

// MARK: - Status badge and last-treatment slot (Badges.swift, CardStatus.kt)

/// <summary>The badge under the glucose value, from <see cref="AlertStatus"/>: none → nothing; needed → a filled pill
/// in the colour of what to log, with its marker ("Eat carbs" / "Take insulin"); taken → the same pill tonal, with the
/// "notifications paused" bell and the time left of the mute ("45m left").</summary>
static class StatusBadge
{
    /// <summary><c>Kind</c> = the treatment kind whose colour and marker the badge uses; <c>Tonal</c> =
    /// taken.</summary>
    public sealed record Look(string Kind, string Text, string Short, bool Tonal);

    /// <summary>The action pill beside the value of a sensor past its end that still sends (#343), and under "Sensor
    /// ended": the same pill, kind "sensor" (neutral colour, sensor disc). <paramref name="renew"/>: where the new one
    /// is started (<i>Replace sensor</i> in Sukrara, <i>Replace in Libre app</i> with LibreLinkUp).</summary>
    public static Look ReplaceSensor(CardWords w, SensorRenew renew = SensorRenew.Here) =>
        new("sensor", w.Drawn.ReplaceIn(renew), w.Drawn.ReplaceSensorShort, Tonal: false);

    /// <summary>The pill beside the last value of a sensor that has just ended (it said so itself): "Ended · Replace
    /// sensor". An alert's pill wins over it (the action that matters now); it comes back once that one is
    /// gone.</summary>
    public static Look SensorEnded(CardWords w, SensorRenew renew = SensorRenew.Here) =>
        new("sensor", w.Drawn.SensorEndedIn(renew), w.Drawn.SensorEndedPillShort, Tonal: false);

    /// <summary>The sensor's pill for <paramref name="face"/> (contracts/graph/sensor <c>pill</c>; StatusBadge.sensor
    /// on Android): past its end, ended with its last value or without one, or none.</summary>
    public static Look? Sensor(GlucoseLook face, CardWords w) =>
        face.State == LookState.Ended || face.PastEnd ? ReplaceSensor(w, face.Renew)
        : face.Ended ? SensorEnded(w, face.Renew) : null;

    /// <summary>The pill over a scrolled chart (GlucoseGraph, <c>ChartView.Now</c>): the same pill, kind "now" (neutral
    /// colour, arrow).</summary>
    public static Look BackToNow(CardWords w) => new("now", w.Drawn.BackToNow, w.Drawn.BackToNow, Tonal: false);

    /// <summary>The pill for <paramref name="s"/> at <paramref name="now"/> in the card's language
    /// <paramref name="words"/> (the Mac's <c>StatusBadge.look</c>); null for none, and for a mute that has already
    /// ended.</summary>
    public static Look? LookOf(AlertStatus s, double now, CardWords words)
    {
        var d = words.Drawn;
        switch (s.Current(now))
        {
            case AlertStatus.Needed { Side: AlertStatus.Side.Low }:
                return new Look("carbs", d.EatCarbs, d.CarbsShort, Tonal: false);
            case AlertStatus.Needed:
                return new Look("rapid", d.TakeInsulin, d.InsulinShort, Tonal: false);
            case AlertStatus.Taken t:
                return Left(t.Treatment.K, t.Until - now, words);
            case AlertStatus.Paused p:  // muted on this device: the colour of what answers it
                var kind = p.Side == AlertStatus.Side.Low ? "carbs" : "rapid";
                return p.Until >= AlertStatus.Never
                    ? new Look(kind, d.Muted, d.Muted, Tonal: true) : Left(kind, p.Until - now, words);
            case AlertStatus.Muted m:  // Mute all in range: neutral, the "notifications off" bell
                return new Look(
                    "muted", m.Until >= AlertStatus.Never ? d.Muted : BadgeCopy.Pill(BadgeCopy.LeftMin(m.Until - now), words),
                    d.Muted, Tonal: true);
            default:
                return null;
        }
    }

    /// <summary>The pump's action pills' kinds: red (insulin isn't going in) with the octagon or ❙❙, grey with the drop
    /// or the half-shield (StatusBadge.kt).</summary>
    public const string PumpStop = "pump-stop", PumpOver = "pump-over", PumpBg = "pump-bg", PumpLimited = "pump-limited";

    /// <summary>Whether <paramref name="kind"/> is one of the pump's red pills (insulin isn't going in).</summary>
    public static bool Red(string kind) => kind is PumpStop or PumpOver;

    /// <summary>The pump's action pill for <paramref name="p"/> at <paramref name="now"/> (docs/50 "Pills: only for
    /// actions"; contracts/graph/status.json <c>pump</c> cases), null = none: <i>Insulin flow blocked</i> (an
    /// occlusion) or <i>Delivery stopped</i> when the pump stopped itself; <i>Insulin stopped</i> when a pause ran past
    /// its end; <i>Enter BG</i> when a fingerstick restores automation; <i>Automation limited</i> only when she can
    /// restore it (the phone lost the pump, automation exited). Never on old data: a pump state is never shown without
    /// its age (the shape strikes it).</summary>
    public static Look? Pump(PumpCard? p, double now, CardWords words)
    {
        if (PumpKind(p, now) is not { } kind) return null;
        var d = words.Drawn.Pump;
        var (text, brief) = kind switch
        {
            PumpStop when p?.Alarm == AlarmKind.Occlusion => (d.FlowBlocked, d.BlockedShort),
            PumpStop => (d.DeliveryStopped, d.StoppedShort),
            PumpOver => (d.InsulinStopped, d.StoppedShort),
            PumpBg => (d.EnterBg, d.EnterBgShort),
            _ => (d.LimitedPill, d.LimitedShort),
        };
        return new Look(kind, text, brief, Tonal: false);
    }

    /// <summary>Which of the pump's action pills <paramref name="p"/> asks for at <paramref name="now"/> (<c>Pump</c>);
    /// null = none.</summary>
    static string? PumpKind(PumpCard? p, double now)
    {
        if (p is null || !PumpSlots.Live(p, (long)now)) return null;
        if (p.Flow == PumpFlow.Stopped) return PumpStop;
        if (p.Flow == PumpFlow.PauseOver) return PumpOver;
        if (p.Alarm == AlarmKind.BgRequired) return PumpBg;
        return p.Overrides.Contains(OverrideKind.Limited) && p.Alarm is AlarmKind.PumpLinkLost or AlarmKind.AutomationExit
            ? PumpLimited : null;
    }

    /// <summary>Whether <paramref name="p"/>'s pump corrects highs by itself at <paramref name="now"/>, or could and
    /// nobody knows (contracts/alerts/SPEC.md §2 "Automatic doses"; docs/50 "Pills: only for actions"): its automation
    /// is <i>automatic</i> and insulin flows or the algorithm holds it; or its source doesn't say its automation, or
    /// says one Sukrara doesn't know (#339); or its data, or only its automation's, is older than the source's
    /// freshness, whatever it said last (a dose on top of the pump's own would be a double one, #315). Fresh data that
    /// says limited (Safe Basal), manual, off, a pause or a stop: it doesn't, so <i>Take insulin</i> shows. No card:
    /// the app answers for a pump nothing is heard of (its model's <c>PumpUnheard</c>).</summary>
    static bool Automatic(PumpCard? p, double now)
    {
        if (p is null) return false;
        if (!PumpSlots.Live(p, (long)now)) return true;
        if (p.Flow is not (PumpFlow.Flowing or PumpFlow.Holding)) return false;
        if ((long)now - (p.AutomationT ?? p.T) >= p.Stale) return true;
        return p.Automation is not (Automation.Limited or Automation.Manual or Automation.Off);
    }

    /// <summary>THE alert status whose pill the card draws at <paramref name="now"/>: <paramref name="s"/>, or
    /// <c>None</c> while it draws the pump's pill or none. By what she must do first: <i>Eat carbs</i>, then the pump's
    /// red pills (insulin isn't going in), then <i>Take insulin</i> (never while the pump corrects by itself, or may:
    /// <c>Automatic</c>), then the pump's grey ones, then a mute's countdown. Whatever says or does the pill without
    /// drawing it (the panel's button) asks this, never the raw status (Android the same).</summary>
    public static AlertStatus Shown(AlertStatus s, PumpCard? pump, double now)
    {
        var status = s.Current(now);
        var needed = (status as AlertStatus.Needed)?.Side;
        if (needed == AlertStatus.Side.High && Automatic(pump, now)) return AlertStatus.None;
        if (PumpKind(pump, now) is not { } kind) return status;
        return needed == AlertStatus.Side.Low || needed != null && !Red(kind) ? status : AlertStatus.None;
    }

    /// <summary>The card's one pill: the alert's (<c>LookOf</c> of <c>Shown</c>), else the pump's (<c>Pump</c>); null =
    /// none. </summary>
    public static Look? Card(AlertStatus s, PumpCard? pump, double now, CardWords words) =>
        LookOf(Shown(s, pump, now), now, words) ?? Pump(pump, now, words);

    /// <summary>A pump pill's icon in <paramref name="box"/>: the octagon, ❙❙, the drop, the half-shield.</summary>
    static void PumpIcon(Canvas ctx, string kind, Rect box, Color color)
    {
        switch (kind)
        {
            case PumpStop: PumpSlots.Glyph(ctx, stop: true, box, color); break;
            case PumpBg: PumpSlots.Glyph(ctx, stop: false, box, color); break;
            case PumpOver:
                PumpSlots.Icon(ctx, OverrideKind.Paused, box.Inset(box.Width * 0.08, box.Width * 0.08), color);
                break;
            default: PumpSlots.Icon(ctx, OverrideKind.Limited, box, color); break;
        }
    }

    /// <summary>A mute's pill counting down: "45m left" (short "45m") / "quedan 45 min" ("45 min").</summary>
    static Look Left(string kind, double s, CardWords w) =>
        new(kind, w.TimeLeft(BadgeCopy.LeftMin(s)), w.Duration(s, up: true), Tonal: true);

    /// <summary>Material Symbols "notifications_paused" (Apache 2.0), viewBox 0 -960 960 960.</summary>
    internal const string BellPaused =
        "M370-320h220v-72H480l110-136v-72H370v72h110L370-392v72ZM160-200v-80h80v-280q0-83 50-147.5"
        + "T420-792v-28q0-25 17.5-42.5T480-880q25 0 42.5 17.5T540-820v28q80 20 130 84.5T720-560v280h80v80H160Zm320-300Zm0 420q-33 "
        + "0-56.5-23.5T400-160h160q0 33-23.5 56.5T480-80ZM320-280h320v-280q0-66-47-113t-113-47q-66 0-113 47t-47 113v280Z";

    /// <summary>Material Symbols "notifications_off" (Apache 2.0; Android ic_sym_notifications_off): the Mute all pill.
    /// </summary>
    internal const string BellOff =
        "M160-200v-80h80v-280q0-33 8.5-65t25.5-61l60 60q-7 16-10.5 32.5T320-560v280h248L56-792l56-56 736 736-56 56-146-144H160Zm560-154"
        + "-80-80v-126q0-66-47-113t-113-47q-26 0-50 8t-44 24l-58-58q20-16 43-28t49-18v-28q0-25 17.5-42.5T480-880q25 0 42.5 17.5T540-820v28q80 20 "
        + "130 84.5T720-560v206Zm-276-50Zm36 324q-33 0-56.5-23.5T400-160h160q0 33-23.5 56.5T480-80Zm33-481Z";

    static readonly Lazy<DrawPath> bellPath = new(() => SVGPath.Parse(BellPaused));
    static readonly Lazy<DrawPath> bellOffPath = new(() => SVGPath.Parse(BellOff));

    /// <summary>The bell, <paramref name="size"/> square, its ink centred in the square at (<paramref name="x"/>,
    /// <paramref name="y"/>) (Glyphs.drawCentred on Android); <paramref name="off"/> = the "notifications off" one
    /// (Mute all). </summary>
    public static void Bell(Canvas ctx, double x, double y, double size, Color color, bool off = false)
    {
        var path = (off ? bellOffPath : bellPath).Value;
        var ink = path.BoundingBoxOfPath;
        var k = size / 960;
        ctx.SaveGState();
        ctx.TranslateBy(x + size / 2 - ink.MidX * k, y + size / 2 - ink.MidY * k);
        ctx.ScaleBy(k, k);
        ctx.SetFillColor(color);
        ctx.Fill(path);
        ctx.RestoreGState();
    }

    /// <summary>The pill's colours; on <paramref name="ground"/> (<c>CardStyle.Ground</c>; null = the palette's
    /// surface) <see cref="PillContrast"/> keeps it legible.</summary>
    public static (Color Bg, Color Fg) Colors(Look look, bool dark, bool knockout, Color? ground = null)
    {
        // Tinted: white (full opacity in either tinted mode); needed = solid pill with the words cut out, taken = a
        // faint pill under solid words, so the two stay apart as in full colour.
        if (knockout)
            return look.Tonal ? (new Color(1, 1, 1, 0.22), PillContrast.White) : (PillContrast.White, PillContrast.Black);
        var c = Red(look.Kind) ? GraphPalette.Of(dark).Low : TreatmentMarks.Color(look.Kind, dark);
        var (bg, fg) = look.Tonal
            ? (c.A(dark ? 0x3D : 0x2E), TreatmentMarks.TonalInk(look.Kind, dark)) : (c, TreatmentMarks.OnColor(dark));
        var r = PillContrast.Of(bg, fg, ground ?? GraphPalette.Of(dark).Bg, boundary: !look.Tonal);
        return (r.Fill, r.Fg);
    }

    static DrawFont Font(double h) => Ink.Font(h * 0.56, FontWeight.Semibold);

    /// <summary>Width of the full badge <paramref name="h"/> tall; <paramref name="isShort"/> = the shorter words (the
    /// Mac's <c>short</c>).</summary>
    public static double Width(Look look, double h, bool isShort = false) =>
        h * 0.4 + h * 0.62 + h * 0.25 + Ink.Width(isShort ? look.Short : look.Text, Font(h)) + h * 0.45;

    /// <summary>Draw the badge <paramref name="h"/> tall with its top-left at (<paramref name="x"/>,
    /// <paramref name="y"/>), at most <paramref name="maxW"/> wide: the full words, the short ones, or (no room for
    /// words) only the icon in a circle. Returns the width used, 0 if not even the circle fits.
    /// <paramref name="knockout"/> (tinted widgets): see <c>GraphPalette.Knockout</c>. <paramref name="ground"/> = what
    /// it sits on (<c>CardStyle.Ground</c>).</summary>
    public static double Draw(
        Canvas ctx, double x, double y, double h, double maxW, Look look, bool dark, bool knockout = false,
        Color? ground = null)
    {
        var (bg, fg) = Colors(look, dark, knockout, ground);
        var cut = knockout && !look.Tonal;
        string? words;
        if (Width(look, h) <= maxW) words = look.Text;
        else if (Width(look, h, isShort: true) <= maxW) words = look.Short;
        else if (h <= maxW) words = null;
        else return 0;
        var icon = h * 0.62;
        var f = Font(h);
        var w = words is null ? h : h * 0.4 + h * 0.25 + h * 0.45 + icon + Ink.Width(words, f);
        if (cut) ctx.BeginTransparencyLayer(new Rect(x, y, w, h));
        ctx.SaveGState();
        ctx.AddPath(DrawPath.RoundedRect(new Rect(x, y, w, h), h / 2, h / 2));
        ctx.SetFillColor(bg);
        ctx.FillPath();
        if (cut) ctx.SetBlendMode(BlendMode.DestinationOut);
        var ix = words is null ? x + (h - icon) / 2 : x + h * 0.4;
        if (look.Tonal)
            Bell(ctx, ix, y + (h - icon) / 2, icon, fg, off: look.Kind == "muted");
        else if (look.Kind.StartsWith("pump-", StringComparison.Ordinal))
            PumpIcon(ctx, look.Kind, new Rect(ix, y + (h - icon) / 2, icon, icon), fg);
        else
            TreatmentMarks.Marker(ctx, look.Kind, ix + icon / 2, y + h / 2, icon * 0.42, fg);
        if (words != null) Ink.Draw(ctx, words, ix + icon + h * 0.25, y + h / 2 + (f.Ascent - f.Descent) / 2, f, fg);
        ctx.RestoreGState();
        if (cut) ctx.EndTransparencyLayer();
        return w;
    }
}

/// <summary>One slot beside the value, ready to draw.</summary>
abstract record SlotItem
{
    SlotItem() { }

    public sealed record Metric(RingSpec Spec, GlucoseMetrics M, double Emphasis) : SlotItem;

    public sealed record Last(LastTreatment.Info Info) : SlotItem;

    /// <summary>The active-insulin shape (a pump card's main slot): what it shows, its inks (<c>PumpShape</c>) and the
    /// pump input it was decided from (its spoken sentence, <c>A11y.PumpShape</c>).</summary>
    public sealed record Pump(PumpFace Face, PumpInks Inks, PumpCard Card) : SlotItem;

    /// <summary>A pump state beside the shape (<c>PumpSlots</c>): a ring when it ends, a filled square when it doesn't.
    /// </summary>
    public sealed record State(PumpSlot Slot, PumpSlotInks Inks) : SlotItem;
}

static class Slots
{
    /// <summary>The person's metrics: main, second and third.</summary>
    public const int MetricCount = 3;
    /// <summary>The most a card shows beside the glucose, temporary ones included.</summary>
    public const int MaxCount = 3;
    static readonly double[] ringEmphasis = [1, 0.55, 0.35];

    /// <summary>The strength of a metric that isn't the main one: full, or dimmed by its rank <paramref name="i"/>
    /// among the metrics other than active insulin. The main one is always at full strength (Slots.emphasis).</summary>
    public static double Emphasis(int i, RingSpec spec) => spec.Faded ? ringEmphasis[Math.Min(Math.Max(i, 0), 2)] : 1;

    /// <summary>Which slot an item is across a change (the panel's motion, <see cref="CardMotion"/>): a metric by its
    /// window and kind, the last treatment, the shape, a pump state by its kind (a pause and the same pause past its
    /// end are one slot: it morphs from ring to square).</summary>
    public static string Key(SlotItem item) => item switch
    {
        SlotItem.Metric { Spec: var s } => $"metric {s.Kind.Raw()} {s.Range.Raw()} {(long)s.Window}",
        SlotItem.Last => "last",
        SlotItem.Pump => "pump",
        SlotItem.State { Slot.Kind: OverrideKind.PauseOver } => "state " + OverrideKind.Paused.RawValue,
        SlotItem.State s => "state " + s.Slot.Kind.RawValue,
        _ => throw new InvalidOperationException(),
    };

    /// <summary>Draws <paramref name="body"/> grown to <paramref name="k"/> (0 … 1) about <paramref name="center"/>:
    /// scaled from 0.6 and faded in (a slot entering, <c>1 - t</c> one leaving); 1 draws it as it is.</summary>
    public static void Grown(Canvas ctx, Point center, double k, Action body)
    {
        if (k >= 1)
        {
            body();
            return;
        }
        if (k <= 0) return;
        var s = 0.6 + 0.4 * k;
        ctx.SaveGState();
        ctx.SetAlpha(k);
        ctx.BeginTransparencyLayer();
        ctx.TranslateBy(center.X, center.Y);
        ctx.ScaleBy(s, s);
        ctx.TranslateBy(-center.X, -center.Y);
        body();
        ctx.EndTransparencyLayer();
        ctx.RestoreGState();
    }

    static int IndexOf(IReadOnlyList<SlotItem> items, Func<SlotItem, bool> match)
    {
        for (var i = 0; i < items.Count; i++) if (match(items[i])) return i;
        return -1;
    }

    /// <summary>The slot the sensor countdown ring covers: the first metric of her readings (<paramref name="items"/>
    /// go from the main end outwards), else the last treatment; -1 = none (the pump's shape and states never carry it;
    /// Slots.mainIndex on Android).</summary>
    public static int MainIndex(IReadOnlyList<SlotItem> items) =>
        IndexOf(items, i => i is SlotItem.Metric) is >= 0 and var metric ? metric : IndexOf(items, i => i is SlotItem.Last);

    static TirMark Mark(SlotItem item) =>
        item is SlotItem.Metric { Spec.Kind: SlotKind.Tir } m ? TirRing.Mark(m.M.Tir, m.Spec) : TirMark.None;

    static bool HasLaurel(SlotItem item) => Mark(item) != TirMark.None;

    /// <summary>Extra room between <c>items[i]</c> and the next one outwards when either wears a laurel
    /// (<paramref name="r"/> = a slot's radius; Slots.extraGap in CardStatus.kt): 0.22 r, so the gap is 0.5 r and two
    /// laurels' facing stems touch in its middle.</summary>
    public static double ExtraGap(IReadOnlyList<SlotItem> items, int i, double r) =>
        i + 1 < items.Count && (HasLaurel(items[i]) || HasLaurel(items[i + 1])) ? r * 0.22 : 0;

    /// <summary>Room beside <paramref name="item"/> at an edge of the slots, so its laurel's leaves keep clear of the
    /// card's edge or the value.</summary>
    static double Inset(SlotItem? item, double r) => item != null && HasLaurel(item) ? r * 0.3 : 0;

    /// <summary>Room left of the slots when the one beside the glucose wears a laurel (Slots.leftInset on
    /// Android).</summary>
    public static double LeftInset(IReadOnlyList<SlotItem> items, double r, bool mainLeft = false) =>
        Inset(mainLeft ? items.FirstOrDefault() : items.LastOrDefault(), r);

    /// <summary>All the <c>ExtraGap</c>s of <paramref name="items"/> and the room at the card's edge together
    /// (Slots.extraWidth).</summary>
    public static double ExtraWidth(IReadOnlyList<SlotItem> items, double r, bool mainLeft = false)
    {
        double gaps = 0;
        for (var i = 0; i < items.Count; i++) gaps += ExtraGap(items, i, r);
        return gaps + Inset(mainLeft ? items.LastOrDefault() : items.FirstOrDefault(), r);
    }

    /// <summary>What a slot shows, for the layout report (Slots.describe in Slots.kt, the same words): kind, window,
    /// range, the number in it, its mark, and whether it is the main one (and carries the sensor countdown
    /// ring).</summary>
    public static string Describe(SlotItem item, bool main, double? countdown, GlucoseUnit unit)
    {
        string text;
        switch (item)
        {
            case SlotItem.Metric(var spec, var m, _):
                var tir = spec.Kind == SlotKind.Tir;
                text = $"{spec.Kind.Raw()} {(long)spec.Window}{(tir ? " " + spec.Range.Raw() : "")} "
                    + (m.Empty ? "-"
                        : tir ? TirRing.Text(m.Tir, spec)
                        : MetricGauge.Text(spec.Kind, m, unit, CultureInfo.InvariantCulture).Number);
                if (Mark(item) is var mark and not TirMark.None) text += " " + mark.Raw();
                break;
            case SlotItem.Last(var info):
                text = "LAST " + info.Tr.K + (info.Carbs is { } c ? "+" + c.Tr.K : "");
                break;
            // the shape's face changes with what the slots beside it show (alone it carries every state): its words are
            // `slot.pump`'s, so a smaller card's slots stay a cut of a larger one's
            case SlotItem.Pump:
                text = "PUMP";
                break;
            case SlotItem.State(var slot, _):
                text = "STATE " + slot.Describe;
                break;
            default: throw new InvalidOperationException();
        }
        return text + (main ? " [main]" : "") + (countdown != null ? " [countdown]" : "");
    }

    /// <summary>The slots' centres in <paramref name="items"/>' order (from the main one outwards), their block ending
    /// at <paramref name="right"/> with the main metric at that end, or at the other one (<paramref name="mainLeft"/>).
    /// The block stays where it is on either side: the glucose and the metrics never move with a digit that comes or
    /// goes (Slots.centers).</summary>
    public static ValueList<double> Centers(
        IReadOnlyList<SlotItem> items, double right, double size, double gap, bool mainLeft = false)
    {
        var placed = mainLeft ? items.Reverse().ToList() : items;
        var centers = new double[placed.Count];
        var x = right - Inset(placed.FirstOrDefault(), size / 2) - size / 2;
        for (var i = 0; i < placed.Count; i++)
        {
            centers[i] = x;
            x -= size + gap + ExtraGap(placed, i, size / 2);
        }
        if (mainLeft) Array.Reverse(centers);
        return [.. centers];
    }

    /// <summary>What goes under all the slots, before any <c>Draw</c> (Slots.drawUnder in CardStatus.kt): the rings'
    /// laurels. <paramref name="cx"/> = each item's centre (same order). Between two laurelled rings the facing sides
    /// meet (<c>Laurel.Side.Merged</c>); every other side is the whole branch, which the neighbour covers where it
    /// still reaches it. </summary>
    public static void DrawUnder(
        Canvas ctx, IReadOnlyList<SlotItem> items, IReadOnlyList<double> cx, double cy, double radius, GraphPalette pal)
    {
        var colors = items.Select(Color? (item) => HasLaurel(item) && item is SlotItem.Metric m
            ? (pal.Knockout ? PillContrast.White : pal.Tight).A(m.Emphasis) : null).ToList();
        if (cx.Count == 0 || colors.All(c => c is null)) return;
        double lo = cx.Min(), hi = cx.Max();
        // one group: each laurel and flower replaces what it covers in it (Replacing), so where two faded laurels meet,
        // or a flower sits on its leaves, nothing adds up to a darker patch; the fainter laurels first, so the stronger
        // one shows where two cross
        ctx.Group(
            new Rect(lo - 2.5 * radius, cy - 2.5 * radius, hi - lo + 5 * radius, 5 * radius),
            () => DrawUnder(ctx, items, colors, cx, cy, radius, pal));
    }

    static void DrawUnder(
        Canvas ctx, IReadOnlyList<SlotItem> items, List<Color?> colors, IReadOnlyList<double> cx, double cy, double radius,
        GraphPalette pal)
    {
        var order = Enumerable.Range(0, items.Count).OrderBy(i => cx[i]).ToList();  // left to right
        int? At(int p) => p >= 0 && p < order.Count ? order[p] : null;
        Laurel.Side Side(int? n) => n is { } i && colors[i] != null ? Laurel.Side.Merged : Laurel.Side.Full;
        foreach (var p in Enumerable.Range(0, order.Count).OrderBy(p => colors[order[p]]?.Alpha ?? 0))
        {
            var i = order[p];
            if (colors[i] is { } c)
                Laurel.Draw(ctx, new Point(cx[i], cy), radius, c, left: Side(At(p - 1)), right: Side(At(p + 1)));
        }
        // The flowers: a tip flower on each side, except where two flowered laurels meet: one shared piece there, the
        // flower of the ring that isn't faded, or of the higher number when both are faded or neither is.
        var blooms = items.Select(item => item is SlotItem.Metric { Spec: { Kind: SlotKind.Tir, Marks: true } } m
            ? Bloom.Of(m.M.Tir, m.Spec.Range) : null).ToList();
        double Fade(int i) => items[i] is SlotItem.Metric m ? m.Emphasis : 1;
        double Share(int i) => items[i] is SlotItem.Metric m ? m.M.Tir.Of(m.Spec.Range) : 0;
        for (var p = 0; p < order.Count; p++)
        {
            var i = order[p];
            if (blooms[i] is not { } b) continue;
            if (At(p - 1) is not { } l || blooms[l] is null)
                Blooms.Tip(ctx, b, cx[i], cy, radius, isLeft: true, pal, Fade(i));
            if (At(p + 1) is { } r && blooms[r] is { } rb)
            {
                var mine = Fade(i) != Fade(r) ? Fade(i) > Fade(r) : Share(i) >= Share(r);
                Blooms.Center(ctx, mine ? b : rb, cx[i], cx[r], cy, radius, pal, la: Fade(i), ra: Fade(r));
            }
            else
            {
                Blooms.Tip(ctx, b, cx[i], cy, radius, isLeft: false, pal, Fade(i));
            }
        }
    }

    /// <summary>Draw <paramref name="item"/> as a circle of <paramref name="radius"/> around <paramref name="center"/>,
    /// with the sensor <paramref name="countdown"/> ring over it (the main slot's; a time-in-range ring draws it under
    /// its crown); returns what a time-in-range ring wrote in its centre (null for the other slots), for the layout
    /// report (<c>slot.text</c>; the last-treatment slot reports its two lines into <paramref name="rec"/> itself,
    /// <c>slot.last</c> and <c>slot.last.amount</c>).</summary>
    public static string? Draw(
        Canvas ctx, SlotItem item, Point center, double radius, double now, GraphPalette pal, double d, GlucoseUnit unit,
        CardWords words, double? countdown = null, CardLayout? rec = null, double? square = null)
    {
        switch (item)
        {
            case SlotItem.Metric({ Kind: SlotKind.Tir } spec, var m, var e):
                return TirRing.Draw(ctx, center, radius, m.Tir, spec, pal, e, words, countdown);
            case SlotItem.Metric(var spec, var m, var e):
                MetricGauge.Draw(ctx, center, radius, m, spec, pal, e, d, unit, words);
                break;
            case SlotItem.Last(var info):
                LastSlot.Draw(ctx, center, radius, info, now, pal, d, words, rec);
                break;
            case SlotItem.Pump(var face, var inks, _):
                rec?.Add("slot.pump", null, PumpShape.Draw(ctx, face, inks, center, radius, d, words));
                break;
            case SlotItem.State(var slot, var inks):
                PumpSlots.Draw(ctx, slot, inks, center, radius, rec, square);
                break;
        }
        SensorBadge.DrawCountdown(ctx, center, radius, countdown, pal);
        return null;
    }
}

/// <summary>The last-treatment slot: the kind's marker, the time since it ("12m") as the main number in the middle and
/// the amount ("4.5u", "30g") under it in the kind's colour (#206, the owner: "the time since it was done is more
/// important than the amount"); around it a ring in the kind's colour for the share of the alert mute still left,
/// shrinking back to 12 o'clock. When the mute is over (or the kind mutes nothing) only the grey track is left. Both
/// lines shrink to fit the ring (the time stays the larger): the slot's text follows its ring, not the system font
/// (contracts/graph/layout/rules.json <c>lastSlot</c>; Slots.kt <c>LastSlot</c>).</summary>
static class LastSlot
{
    /// <summary>Smallest slot radius (pt) that draws insulin + carbs concentric; smaller slots show the insulin alone
    /// (PAIR_MIN_DP).</summary>
    public const double PairMin = 20;
    /// <summary>The amount's text is at most this share of the time's.</summary>
    const double amountOfTime = 0.75;

    /// <summary>The size of <paramref name="s"/> in <paramref name="weight"/>: <paramref name="size"/>, smaller when it
    /// would be wider than <paramref name="room"/>.</summary>
    static double Fit(string s, double size, FontWeight weight, double room) =>
        Math.Min(size, size * room / Math.Max(Ink.Width(s, Ink.Font(size, weight)), 1));

    /// <summary>The box of <paramref name="s"/> drawn centred on <paramref name="x"/> at <paramref name="baseline"/> in
    /// <paramref name="font"/> (its cap height), for the layout report.</summary>
    static Rect Box(string s, double x, double baseline, DrawFont font)
    {
        var w = Ink.Width(s, font);
        return new Rect(x - w / 2, baseline - font.Size * 0.72, w, font.Size * 0.72);
    }

    /// <summary>A mute's ring: the track, and the share of it left.</summary>
    static void Ring(Canvas ctx, Point c, double r, double sw, double left, Color color, GraphPalette pal)
    {
        ctx.SetLineWidth(sw);
        // Tinted: hue is lost, so the grey track would be as solid as the coloured arc; a faint white track, white arc.
        ctx.SetStrokeColor(pal.Knockout ? new Color(1, 1, 1, 0.25) : pal.Grid);
        ctx.StrokeEllipse(new Rect(c.X - r, c.Y - r, 2 * r, 2 * r));
        if (left <= 0) return;
        ctx.SetStrokeColor(color);
        var sweep = Math.Max(2, 360 * left) * Math.PI / 180;
        ctx.AddArc(c, r, -Math.PI / 2, -Math.PI / 2 + sweep, clockwise: false);
        ctx.StrokePath();
    }

    static Color KindColor(string k, GraphPalette pal) =>
        pal.Knockout ? PillContrast.White : TreatmentMarks.Color(k, pal.Dark);

    public static void Draw(
        Canvas ctx, Point center, double radius, LastTreatment.Info info, double now, GraphPalette pal, double d,
        CardWords words, CardLayout? rec = null)
    {
        if (info.Carbs is { } carbs && radius >= PairMin * d)
        {
            DrawPair(ctx, center, radius, info, carbs.Info, now, pal, words, rec);
            return;
        }
        var c = center;
        var sw = radius * 0.2;
        var col = KindColor(info.Tr.K, pal);
        ctx.SaveGState();
        ctx.SetLineCap(LineCap.Round);
        Ring(ctx, c, radius - sw / 2, sw, info.Left(now), col, pal);
        ctx.RestoreGState();
        TreatmentMarks.Marker(
            ctx, info.Tr.K, c.X, c.Y - radius * 0.4, radius * 0.14, col,
            hole: !pal.Knockout && pal.Bg.Alpha > 0 ? pal.Bg : null);
        // the time: the main number, in the middle
        var time = words.Duration(now - info.Tr.T);
        var font = Ink.Font(Fit(time, radius * 0.5, FontWeight.Heavy, room: (radius - sw) * 2 * 0.86), FontWeight.Heavy);
        var baseline = c.Y + radius * 0.17;
        Ink.Draw(ctx, time, c.X, baseline, font, pal.Ink, align: 0.5);
        // the amount under it, smaller, in the kind's colour (the circle is narrower there)
        var amount = TreatmentMarks.Amount(info.Tr, words.Locale) ?? "";
        var subFont = Ink.Font(
            Fit(amount, Math.Min(radius * 0.3, font.Size * amountOfTime), FontWeight.Bold, room: (radius - sw) * 2 * 0.7),
            FontWeight.Bold);
        var subBase = baseline + radius * 0.3 * 1.25;
        Ink.Draw(ctx, amount, c.X, subBase, subFont, col, align: 0.5);
        rec?.Add("slot.last", Box(time, c.X, baseline, font), time);
        rec?.Add("slot.last.amount", Box(amount, c.X, subBase, subFont), amount);
    }

    /// <summary>Insulin with carbs logged while it works (the user, 2026-10-21; Slots.kt <c>LastSlot.drawPair</c>): two
    /// concentric rings, the outer one the insulin's mute left, the inner one the carbs', and inside the insulin's time
    /// as the main number over the two amounts in their colours ("4.5u 45g"); no markers.</summary>
    static void DrawPair(
        Canvas ctx, Point c, double radius, LastTreatment.Info ins, LastTreatment.Info carbs, double now, GraphPalette pal,
        CardWords words, CardLayout? rec)
    {
        double outerSw = radius * 0.16, innerSw = radius * 0.13;
        double outerR = radius - outerSw / 2, innerR = radius - outerSw - radius * 0.05 - innerSw / 2;
        ctx.SaveGState();
        ctx.SetLineCap(LineCap.Round);
        Ring(ctx, c, outerR, outerSw, ins.Left(now), KindColor(ins.Tr.K, pal), pal);
        Ring(ctx, c, innerR, innerSw, carbs.Left(now), KindColor(carbs.Tr.K, pal), pal);
        ctx.RestoreGState();
        // inside the inner circle: the insulin's time as the main number, the two amounts under it in their colours
        var inside = innerR - innerSw / 2;
        var time = words.Duration(now - ins.Tr.T);
        var font = Ink.Font(Fit(time, radius * 0.42, FontWeight.Heavy, room: inside * 2 * 0.84), FontWeight.Heavy);
        var baseline = c.Y + radius * 0.04;
        Ink.Draw(ctx, time, c.X, baseline, font, pal.Ink, align: 0.5);
        string a = TreatmentMarks.Amount(ins.Tr, words.Locale) ?? "", b = TreatmentMarks.Amount(carbs.Tr, words.Locale) ?? "";
        var both = $"{a} {b}";
        var subFont = Ink.Font(
            Fit(both, Math.Min(radius * 0.26, font.Size * amountOfTime), FontWeight.Bold, room: inside * 2 * 0.72),
            FontWeight.Bold);
        var subBase = baseline + radius * 0.26 * 1.3;
        var x = c.X - Ink.Width(both, subFont) / 2;
        Ink.Draw(ctx, a, x, subBase, subFont, KindColor(ins.Tr.K, pal));
        Ink.Draw(ctx, b, x + Ink.Width($"{a} ", subFont), subBase, subFont, KindColor(carbs.Tr.K, pal));
        rec?.Add("slot.last", Box(time, c.X, baseline, font), time);
        rec?.Add("slot.last.amount", Box(both, c.X, subBase, subFont), both);
    }
}

/// <summary>A minimal SVG path-data parser (M L H V Q T Z, absolute and relative) for the Material Symbols
/// icons.</summary>
static class SVGPath
{
    public static DrawPath Parse(string d)
    {
        var p = new DrawPath();
        Point cur = Point.Zero, start = Point.Zero;
        Point? lastCtrl = null;
        foreach (var (cmd, a) in Commands(d))
        {
            var rel = char.IsLower(cmd);
            Point Pt(int i) => rel ? new Point(cur.X + a[i], cur.Y + a[i + 1]) : new Point(a[i], a[i + 1]);
            switch (char.ToUpperInvariant(cmd))
            {
                case 'M':
                    for (var i = 0; i + 1 < a.Count; i += 2)
                    {
                        cur = Pt(i);
                        if (i == 0) (start, _) = (cur, p.Move(cur)); else p.AddLine(cur);
                    }
                    lastCtrl = null;
                    break;
                case 'L':
                    for (var i = 0; i + 1 < a.Count; i += 2) p.AddLine(cur = Pt(i));
                    lastCtrl = null;
                    break;
                case 'H':
                    foreach (var v in a) p.AddLine(cur = new Point(rel ? cur.X + v : v, cur.Y));
                    lastCtrl = null;
                    break;
                case 'V':
                    foreach (var v in a) p.AddLine(cur = new Point(cur.X, rel ? cur.Y + v : v));
                    lastCtrl = null;
                    break;
                case 'Q':
                    for (var i = 0; i + 3 < a.Count; i += 4)
                    {
                        Point ctrl = Pt(i), end = Pt(i + 2);
                        p.AddQuadCurve(end, ctrl);
                        (lastCtrl, cur) = (ctrl, end);
                    }
                    break;
                case 'T':
                    for (var i = 0; i + 1 < a.Count; i += 2)
                    {
                        var ctrl = lastCtrl is { } l ? new Point(2 * cur.X - l.X, 2 * cur.Y - l.Y) : cur;
                        var end = Pt(i);
                        p.AddQuadCurve(end, ctrl);
                        (lastCtrl, cur) = (ctrl, end);
                    }
                    break;
                case 'Z':
                    p.CloseSubpath();
                    cur = start;
                    lastCtrl = null;
                    break;
            }
        }
        return p;
    }

    /// <summary>Each letter with the numbers after it; "76-76" and "17.5.5" are two numbers each.</summary>
    static List<(char Command, List<double> Numbers)> Commands(string d)
    {
        var commands = new List<(char, List<double>)>();
        List<double> nums = [];
        var from = -1;
        var point = false;
        void Flush(int to)
        {
            if (from >= 0) nums.Add(double.Parse(d.AsSpan(from, to - from), NumberStyles.Float, CultureInfo.InvariantCulture));
            (from, point) = (-1, false);
        }
        for (var i = 0; i < d.Length; i++)
        {
            var ch = d[i];
            if (char.IsLetter(ch) && ch != 'e')
            {
                Flush(i);
                commands.Add((ch, nums = []));
            }
            else if (ch is ' ' or ',')
            {
                Flush(i);
            }
            else if (from < 0 || ch == '-' && d[i - 1] != 'e' || ch == '.' && point)
            {
                Flush(i);
                (from, point) = (i, ch == '.');
            }
            else
            {
                point |= ch == '.';
            }
        }
        Flush(d.Length);
        return commands;
    }
}
