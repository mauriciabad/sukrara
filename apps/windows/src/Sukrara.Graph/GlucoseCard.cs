// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph;

// MARK: - Card

/// <summary>Value + trend arrow + rings + chart in one drawing (GlucoseCard.kt), adapting to the size.</summary>
public static partial class GlucoseCard
{
    /// <summary>A metric beside the value is drawn only when its window has at least this much data (Settings › Metrics
    /// says why a metric under it isn't on the card: <see cref="SlotNumbers.Need"/>; Android
    /// <c>GlucoseMetrics.SLOT_MIN_COVERAGE</c>).</summary>
    internal const double MinCoverage = 0.25;

    /// <summary>With a pill the number keeps at least this share of its size without it (contracts/graph "The value
    /// with a pill").</summary>
    internal const double PillKeep = 0.85;

    /// <summary>A pill row's gap under the number's baseline, in pill heights (digits have no descent).</summary>
    internal const double RowGap = 0.15;

    /// <summary>A row under the number only while the number's box keeps this height (pt; as before #36).</summary>
    internal const double MinRowNumber = 26;

    /// <summary>The value's place beside the chart is at least this wide (pt; GlucoseCard.kt <c>BESIDE_CHART_DP</c>).
    /// </summary>
    internal const double BesideChart = 72;

    /// <summary>Draw <paramref name="part"/> of the card <paramref name="st"/> for <paramref name="surface"/> and
    /// return what was laid out. <paramref name="metricsOf"/> gives a slot's numbers; by default computed from
    /// <paramref name="readings"/> (enough for windows they cover). <paramref name="alerts"/> = what the alert rules
    /// decided (the badge, the last-treatment slot, the mute lines), computed by the caller with the alert engine's
    /// rules. <paramref name="fontScale"/> = a larger system text size: the card's words grow with it up to
    /// <see cref="GlucoseGraph.MaxTextScale"/>.</summary>
    internal static CardLayout Draw(
        Canvas ctx, Size size, IReadOnlyList<GraphReading> readings, IReadOnlyList<GraphMark> marks, double now,
        CardStyle st, GraphPalette pal, CardSurface surface, CardPart part, double d = 1,
        Func<RingSpec, Bands, GlucoseMetrics>? metricsOf = null, CardAlerts? alerts = null, ChartView? view = null,
        double fontScale = 1)
    {
        double w = size.Width, h = size.Height;
        alerts ??= CardAlerts.None;
        var rec = new CardLayout(surface, part, st, w: w, h: h, d: d);
        var latest = Newest(readings);
        var last = st.Last ? alerts.Last : null;
        var fr = Freshness.Of(latest, now);
        var words = st.Words;
        var sl = SensorBadge.LookOf(st.Sensor, now: now, latest: latest?.T, words: words);
        // a zoomed chart: the same style with the window's length the surface zoomed to
        var graph = fr.ShowGraph && st.Graph is { } g
            ? g with { Window = view?.Span ?? g.Window, Unit = st.Unit } : null;
        var bands = st.Bands.Sane();
        var metrics = metricsOf ?? ((r, b) => GlucoseMetrics.Of(readings, now - r.Window, now, b));
        var spot = SensorSpot(st, sl, fr);
        var countdown = SensorBadge.Ring(sl, st.Sensor, now: now, hours: st.CountdownHours);
        // the pill under the value: an alert's or the pump's (a pump card's third slot gives way to it)
        var look = st.Badge ? StatusBadge.Card(alerts.Status, pump: st.Pump, now: now, words: words) : null;
        if (part == CardPart.Slots)
        {
            DrawRings(
                ctx, new Rect(0, 0, w, h), st, last, now, pal, d, metrics, countdown, rec, dedicated: true,
                pill: false);
            return rec;
        }
        var rowH = Math.Min(Math.Max(h * 0.34, 30 * d), 80 * d);
        // A low, wide card has its value beside the chart (a widget one row tall); a less wide one too where a chart
        // under the value had no room for its line and what was logged (the iPhone's Lock Screen, 143 x 58).
        var roomUnder = h - rowH - 6 * d >= GlucoseGraph.LineRoom * d;
        var low = part == CardPart.All && st.Graph != null && st.Value && h < 100 * d
            && w > (roomUnder ? 2.6 : 2) * h;
        // Words instead of a value have no room there on a narrow one: they take all of it. No ring either: its number
        // would be the only one, the largest of all, and read as the glucose.
        var wordsAlone = low && w * 0.32 < BesideChart * d && !Face(latest, now, sensor: sl).Shown;
        if (wordsAlone && graph != null)
        {
            rec.Add("chart.gone");
            graph = null;
        }
        var sideBySide = low && graph != null;
        // A chart card with no chart (no reading for 3 h, none yet): the value's face takes the chart's place; a card
        // tall enough for a chart keeps the slots in the header's row and puts the face where the chart was
        // (GlucoseCard.kt).
        var noChart = st.Graph != null && graph == null && part == CardPart.All;
        // one part in a box of its own: that box is the part's whole area
        var stacked = noChart && st.Value && h - rowH - 6 * d >= 48 * d;
        var headerH = part is CardPart.Value or CardPart.Header ? h
            : part == CardPart.Graph || !st.Value ? 0
            : stacked ? rowH : graph == null || sideBySide ? h : rowH;
        var valueRight = sideBySide ? Math.Min(Math.Max(w * 0.32, BesideChart * d), 120 * d) : w;

        var under = headerH + (st.Value ? 6 * d : 0);
        var chart = sideBySide ? new Rect(valueRight + 6 * d, 0, w - valueRight - 6 * d, h)
            : part == CardPart.Graph ? new Rect(0, 0, w, h)
            : new Rect(0, under, w, h - under);
        // a card without a value still shows how old its data is (Freshness.AgeMark)
        var age = !st.Value && part == CardPart.All && graph != null ? fr.AgeMark : AgeMark.None;
        if (part is CardPart.All or CardPart.Graph && graph != null)
        {
            if (age.Dims)
            {
                ctx.SaveGState();
                ctx.SetAlpha(AgeMark.DimAlpha);
                ctx.BeginTransparencyLayer();
            }
            GlucoseGraph.Draw(
                ctx, chart, readings, marks, now, graph, pal, d, alerts,
                sensor: spot == Sukrara.Graph.SensorSpot.Graph ? sl : null, rec, view, latestT: latest?.T, fontScale: fontScale, pump: st.Pump, ground: PumpGround(st, pal));
            if (age.Dims)
            {
                ctx.EndTransparencyLayer();
                ctx.RestoreGState();
            }
        }
        // over the plot itself, clear of the % column and the y axis labels; a sensor that ended or is warming up
        // says so instead of the reading's time, which would read as a gap
        if (age != AgeMark.None && latest != null)
            DrawAgeLabel(
                ctx, rec.First("chart.plot")?.Box ?? chart, latest, now, age, sensor: sl, pause: st.Pause, pal, d,
                words, rec);
        // a graph-only card without its chart: the value's face alone
        if (noChart && !st.Value)
            DrawValue(
                ctx, chart, latest, fr, now, bands, pal, d, look: null, sensor: sl, pause: st.Pause, st.Unit, st.Arrows,
                words, rec);
        if (st.Value && part != CardPart.Graph)
        {
            var box = new Rect(0, 0, valueRight, sideBySide ? h : headerH);
            var ringsW = sideBySide || wordsAlone || part == CardPart.Value ? 0 : DrawRings(
                ctx, box, st, last, now, pal, d, metrics, countdown, rec, dedicated: false, pill: look != null);
            DrawValue(
                ctx, stacked ? chart : box with { Width = box.Width - ringsW }, latest, fr, now, bands, pal, d, look,
                sensor: sl, pause: st.Pause, st.Unit, st.Arrows, words, rec);
        }
        return rec;
    }

    /// <summary>The newest reading, the first of equals; null = none.</summary>
    internal static GraphReading? Newest(IReadOnlyList<GraphReading> readings)
    {
        GraphReading? newest = null;
        for (var i = 0; i < readings.Count; i++)
            if (newest is null || readings[i].T > newest.T) newest = readings[i];
        return newest;
    }

    /// <summary>The y range (mg/dL) the chart of <paramref name="st"/> draws for the window ending at
    /// <paramref name="end"/> (<c>GlucoseGraph.YRange</c>): a scrolling surface animates <c>ChartView.Y</c> towards it,
    /// so the scale never jumps (GlucoseCard.kt <c>yRange</c>).</summary>
    internal static ClosedRange YRange(IReadOnlyList<GraphReading> readings, double end, GraphStyle st) =>
        GlucoseGraph.YRange(GlucoseStats.Window(readings, end - st.Window - 60, end), st.Bands.Sane());

    /// <summary>The value's decision for the newest reading <paramref name="latest"/> (GlucoseCard.face on Android): a
    /// warming-up or ended sensor says so first, then the reading's <see cref="Freshness"/> (struck when stale, gone
    /// when old).</summary>
    internal static GlucoseLook Face(
        GraphReading? latest, double now, SensorBadge.Look? sensor, Func<int, string>? format = null) =>
        Freshness.Look(
            sgv: latest?.Sgv, t: latest?.T, rate: latest?.Rate, band: latest?.TrendBand, now: now,
            ended: sensor?.Ended == true, pastEnd: sensor?.PastEnd == true, warmup: sensor?.Warmup,
            stale: latest?.StaleAge ?? Freshness.StaleS, format: format)
        with
        { Renew = sensor?.Renew ?? SensorRenew.Here };

    /// <summary>Where the sensor's time left goes on a card <paramref name="st"/> (the WHOLE card, also when its parts
    /// are drawn in separate boxes): the one decision every surface uses (GlucoseCard.kt <c>sensorSpot</c>, checked by
    /// contracts/graph/place). In the chart's hour-label row whenever the card shows a chart with hour labels (with or
    /// without the % column), nowhere else: a card without a labelled chart shows just the number and its trend (the
    /// user, 2026-10-21: beside the arrow it turned "120 ○" into "120°"), nor when the place's setting hides it,
    /// nothing is known, or the sensor warms up / has ended (the value's place shows those states).</summary>
    internal static SensorSpot SensorSpot(CardStyle st, SensorBadge.Look? look, Freshness fr) =>
        look is { Warmup: null, Ended: false } && st.SensorTime && fr.ShowGraph && st.Graph?.AxisLabels == true
            ? Sukrara.Graph.SensorSpot.Graph : Sukrara.Graph.SensorSpot.None;

    /// <summary>The slots a card <paramref name="st"/> shows for <paramref name="data"/>, main first, at most
    /// <paramref name="max"/>: the choice the drawn card makes, for what a screen reader says (<see cref="A11y"/>;
    /// GlucoseCard.kt <c>slotItems</c>).</summary>
    internal static IReadOnlyList<SlotItem> SlotItems(CardData data, CardStyle st, int max)
    {
        var pill = st.Badge
            && StatusBadge.Card(data.Alerts.Status, pump: st.Pump, now: data.Now, words: st.Words) != null;
        var (items, main) = Arranged(
            st, data.Now, st.Last ? data.Alerts.Last : null, Math.Min(max, st.MaxSlots), pill, GraphPalette.Of(false),
            data.Metrics);
        return main is > 0 and var m ? [items[m], .. items.Where((_, i) => i != m)] : items;
    }

    /// <summary>A card's metrics and temporary ones, at most <paramref name="n"/>, from the main end outwards, and the
    /// main metric's index in them (<see cref="MetricPlaces"/>; contracts/graph/pump/slots.json; GlucoseCard.kt
    /// <c>arranged</c>). The metrics: the person's three (<c>CardStyle.Metrics</c>) without those that have nothing to
    /// show (no data yet, active insulin without a pump that sends it). The temporary ones: the pump's statuses she
    /// shows (insulin stopped always), and the treatment logged in Sukrara between less insulin and sleep, with a pump
    /// never its own boluses (active insulin covers them). A pill under the value takes a pump card's third place
    /// (<paramref name="pill"/>). Active insulin's shape wears what no slot beside it says (<c>shown</c>).</summary>
    internal static (IReadOnlyList<SlotItem> Items, int? Main) Arranged(
        CardStyle st, double now, LastTreatment.Info? last, int n, bool pill, GraphPalette pal,
        Func<RingSpec, Bands, GlucoseMetrics> metricsOf)
    {
        var p = st.Pump?.Showing(st.PumpStatuses);
        var bands = st.Bands.Sane();
        // each metric with its rank among those other than active insulin (what dims the second and the third); null =
        // active insulin, whose shape is made once what stands beside it is known
        var rank = 0;
        var metrics = new List<SlotItem.Metric?>();
        foreach (var spec in st.Metrics)
        {
            if (spec.Kind == SlotKind.Iob)
            {
                if (p?.SendsIob == true) metrics.Add(null);
                continue;
            }
            var m = metricsOf(spec, bands);
            if (m.Tir.Coverage >= MinCoverage) metrics.Add(new SlotItem.Metric(spec, m, Slots.Emphasis(rank, spec)));
            rank++;
        }
        var ground = PumpGround(st, pal);
        var temporary = new List<(OverrideKind Kind, SlotItem Item)>();
        if (p != null)
            foreach (var s in PumpSlots.Of(p, now: (long)now, unit: st.Unit, words: st.Words, names: st.PumpModeNames))
                temporary.Add((s.Kind, new SlotItem.State(s, PumpSlots.Inks(s.Kind, pal, ground))));
        if ((p == null ? last : PumpLast(last)) is { } logged)
        {
            var at = temporary.FindIndex(x => x.Kind > OverrideKind.Treatment);
            temporary.Insert(at < 0 ? temporary.Count : at, (OverrideKind.Treatment, new SlotItem.Last(logged)));
        }
        var (places, main) = MetricPlaces.Of(
            insulin: [.. metrics.Select(m => m == null)],
            treatments: [.. temporary.Select(x => x.Kind == OverrideKind.Treatment)],
            n: pill && p != null ? Math.Min(n, 2) : n, before: st.TemporaryBefore);
        var shown = places.Where(x => x.Temporary).Select(x => temporary[x.I].Kind).ToHashSet();
        var items = new List<SlotItem>();
        for (var i = 0; i < places.Count; i++)
        {
            var place = places[i];
            SlotItem? item = place.Temporary ? temporary[place.I].Item
                // the main one is never dimmed
                : metrics[place.I] is { } m ? m with { Emphasis = i == main ? 1 : m.Emphasis }
                : p != null ? PumpItem(st, p, now, pal, shown, ground) : null;
            if (item != null) items.Add(item);
        }
        return (items, main);
    }

    /// <summary>The metrics at the right of <paramref name="box"/>, the main one at its right end or at the glucose's
    /// side (<c>CardStyle.MainLeft</c>); returns the width used. Beside the value (<paramref name="dedicated"/> false)
    /// at most <c>CardStyle.SlotShare</c> of the row, or all of them smaller (<c>CardStyle.Smaller</c>): <see
    /// cref="MetricRoom"/>. In a box of their own (<c>CardPart.Slots</c>) as many as fit whole.</summary>
    static double DrawRings(
        Canvas ctx, Rect box, CardStyle st, LastTreatment.Info? last, double now, GraphPalette pal, double d,
        Func<RingSpec, Bands, GlucoseMetrics> metricsOf, double? countdown, CardLayout rec, bool dedicated, bool pill)
    {
        if (st.MaxSlots < 1) return 0;
        var whole = Math.Min(box.Height * 0.96, 84 * d);
        var apart = whole * 0.14;
        IReadOnlyList<SlotItem> List(CardStyle s, int n) => Arranged(s, now, last, n, pill, pal, metricsOf).Items;
        (IReadOnlyList<SlotItem> Items, double Scale) Fitted(CardStyle s)
        {
            var (count, scale) = MetricRoom.Of(
                w: box.Width, h: box.Height, size: whole, gap: apart, d: d, want: List(s, s.MaxSlots).Count,
                alone: dedicated, smaller: s.Smaller, unit: s.Unit, share: s.SlotShare, extra: n =>
                {
                    var list = List(s, n);
                    return Slots.ExtraWidth(list, r: whole / 2, mainLeft: s.MainLeft)
                        + (dedicated ? 0 : Slots.LeftInset(list, r: whole / 2, mainLeft: s.MainLeft));
                });
            return (List(s, count), scale);
        }
        var x = box.MaxX;
        var (items, share) = Fitted(st);
        double size = whole * share, gap = apart * share;
        // the panel's pump motion: the slots as they were before the change (the same rules, the pump before it)
        var motion = st.Motion is { T: < 1 } moves ? moves : null;
        IReadOnlyList<SlotItem> before =
            motion == null ? [] : Fitted(st with { Pump = motion.From, Motion = null }).Items;
        if (items.Count == 0 && before.Count == 0) return 0;
        var main = Slots.MainIndex(items);
        var cx = Slots.Centers(items, right: x, size: size, gap: gap, mainLeft: st.MainLeft);
        var cx0 = Slots.Centers(before, right: x, size: size, gap: gap, mainLeft: st.MainLeft);
        double cy = box.MidY, r = size / 2;
        // each slot now: where it was (a slot that stays slides), how far it has grown in, how square it is
        var t = motion?.T ?? 1;
        var keys0 = before.Select(Slots.Key).ToList();
        (double X, double Grown, double? Square) Moving(int i)
        {
            if (motion == null) return (cx[i], 1, null);
            var j = keys0.IndexOf(Slots.Key(items[i]));
            if (j < 0) return (cx[i], t, null);
            double? square = (items[i], before[j]) is (SlotItem.State { Slot: var to }, SlotItem.State { Slot: var was })
                && to.Ring != was.Ring ? to.Ring ? 1 - t : t : null;
            return (cx0[j] + (cx[i] - cx0[j]) * t, 1, square);
        }
        var moving = Enumerable.Range(0, items.Count).Select(Moving).ToList();
        if (items.Count > 0) Slots.DrawUnder(ctx, items, cx: [.. moving.Select(m => m.X)], cy: cy, radius: r, pal);
        // a slot leaving shrinks away where it was
        if (motion != null)
        {
            var keys = items.Select(Slots.Key).ToHashSet();
            for (var j = 0; j < before.Count; j++)
            {
                if (keys.Contains(keys0[j])) continue;
                var c = new Point(cx0[j], cy);
                var item = before[j];
                Slots.Grown(ctx, c, 1 - t, () => Slots.Draw(
                    ctx, item, center: c, radius: r, now: now, pal, d: d, unit: st.Unit, words: st.Words));
            }
        }
        for (var i = 0; i < items.Count; i++)
        {
            var item = items[i];
            var c = new Point(moving[i].X, cy);
            var left0 = i == main ? countdown : null;
            string? centre = null;
            Slots.Grown(ctx, c, moving[i].Grown, () => centre = Slots.Draw(
                ctx, item, center: c, radius: r, now: now, pal, d: d, unit: st.Unit, words: st.Words, countdown: left0,
                rec: rec, square: moving[i].Square));
            // exactly what a ring writes in its centre (contracts/graph/widgets/poc.json `rings`: the number, no "%")
            if (centre != null) rec.Add("slot.text", null, centre);
            var place = new Rect(cx[i] - size / 2, box.MidY - size / 2, size, size);
            var says = Slots.Describe(item, main: i == main, countdown: left0, unit: st.Unit);
            rec.Add("slot", place, says);
            // a slot drawn under full strength (a second ring, the fallback beside a metric; layout rule `slot-dim`)
            if (item is SlotItem.Metric { Emphasis: < 1 }) rec.Add("slot.dimmed", place, says);
        }
        // the room the slots take: while they move it goes from the one end's to the other's, so the value grows or
        // gives way with the slots and never snaps (G7's gap). A slot shrinking away (`Slots.Grown`: to 0.6 of its
        // size, faded) gives its room late, a slot growing in takes it early: the value only meets a slot nearly faded
        // out
        double Used(IReadOnlyList<SlotItem> list, IReadOnlyList<double> centres) => centres.Count == 0 ? 0
            : x - (centres.Min() - size / 2) + gap + Slots.LeftInset(list, r: size / 2, mainLeft: st.MainLeft);
        double Room(double used)
        {
            if (motion == null) return used;
            var was = Used(before, cx0);
            var k = used < was ? t * t * t : 1 - (1 - t) * (1 - t) * (1 - t);
            return was + (used - was) * k;
        }
        if (items.Count == 0) return Room(0);
        var left = cx.Min() - size / 2;
        rec.Add("slots", new Rect(left, box.MinY, x - left, box.Height), $"{items.Count}");
        rec.Add("slots.box", box);
        // a laurel on the leftmost slot reaches past its ring: what is left of the slots keeps clear of it too
        return Room(Used(items, cx));
    }

    /// <summary>The treatment a pump card's slot shows: one she logged in Sukrara, never rapid insulin (her boluses are
    /// the pump's: the shape covers them); running insulin's carbs riding along take its place.</summary>
    internal static LastTreatment.Info? PumpLast(LastTreatment.Info? last) =>
        last?.Tr.K == "rapid" ? last.Carbs?.Info : last;

    /// <summary>The active-insulin shape's slot for the pump <paramref name="card"/>; null = a source that sends no
    /// active insulin (iLet: the other metrics take the places). <paramref name="shown"/> = the pump states the slots
    /// beside it show: the shape carries the rest itself (alone, every one).</summary>
    internal static SlotItem? PumpItem(
        CardStyle st, PumpCard card, double now, GraphPalette pal, IReadOnlySet<OverrideKind> shown, PumpRgb ground)
    {
        var p = card;
        var full = st.PumpScale.Tip(p.Usual);
        // the panel's motion: the number counts from the one before, the fill and the point ease with it
        if (st.Motion is { From: { } f } m)
        {
            p = p with { Iob = m.Mix(f.Iob, p.Iob) };
            if (f.Flow == PumpFlow.Flowing && p.Flow == PumpFlow.Flowing) p = p with { Rate = m.Mix(f.Rate, p.Rate) };
        }
        return PumpFace.Of(p, kind: st.PumpShape, now: (long)now, full: full, shown: shown, words: st.Words) is { } face
            ? new SlotItem.Pump(face, PumpInks.Of(face, st.PumpScale.Peak(p.Peak), ground, pal), p) : null;
    }

    /// <summary>What the shape's colours are blended over: the surface's own ground, else the palette's card (opaque).
    /// </summary>
    internal static PumpRgb PumpGround(CardStyle st, GraphPalette pal) =>
        new(st.Ground ?? (pal.Bg.Alpha > 0.99 ? pal.Bg : GraphPalette.Of(pal.Dark).Bg));

    /// <summary>A card without a value: the reading's time centred over the top of the chart's <paramref name="plot"/>
    /// on a background pill, after the "no readings" icon from 20 min (<paramref name="age"/>, freshness.json
    /// <c>graph_only</c>; GlucoseCard.kt <c>drawAgeLabel</c>). The sensor's own states instead, as the value's place
    /// says them, so they never read as a gap in the readings: once it has ended the checkered flag and "Sensor ended";
    /// while a new one warms up its disc filling and "Warming up · 40m" ("Almost ready" past the warm-up's end), the
    /// time left always labelled and at the pill's size, never a figure that could pass for a value (#27). The text
    /// shrinks to fit the plot's width (down to 60 %) and the pill never grows past it.</summary>
    static void DrawAgeLabel(
        Canvas ctx, Rect plot, GraphReading r, double now, AgeMark age, SensorBadge.Look? sensor, CardPause? pause,
        GraphPalette pal, double d, CardWords w, CardLayout rec)
    {
        var warmup = sensor?.Warmup;
        var ended = sensor?.Ended == true && warmup == null;
        // LibreView's maintenance once no reading has come for 20 min: what is happening and until when, not an error
        var paused = !ended && warmup == null && age == AgeMark.NoReadings ? pause : null;
        var text = warmup != null ? sensor!.Waiting(now) ? warmup : $"{w.Drawn.WarmingUp} · {warmup}"
            : ended ? w.Drawn.SensorEnded
            : paused != null ? string.Join(" · ", paused.Lines(w))
            : Freshness.TimeText(r.T, now);
        var own = warmup != null || ended || paused != null;
        var hasIcon = own || age == AgeMark.NoReadings;
        var size = Math.Min(Math.Max(10 * d, plot.Height * 0.12), 16 * d);
        double Width(double s) => (hasIcon ? s * 1.45 : 0) + Ink.Width(text, Ink.Font(s, FontWeight.Semibold)) + s;
        var room = Math.Max(0, plot.Width - 4 * d);
        if (Width(size) > room) size *= Math.Max(0.6, room / Width(size));
        var font = Ink.Font(size, FontWeight.Semibold);
        var icon = hasIcon ? size * 1.15 : 0;
        var gap = icon > 0 ? size * 0.3 : 0;
        double padX = size * 0.5, padY = size * 0.25;
        double bw = Math.Min(icon + gap + Ink.Width(text, font) + 2 * padX, room), bh = size * 1.2 + 2 * padY;
        var box = new Rect(plot.MidX - bw / 2, plot.MinY + 2 * d, bw, bh);
        if (!pal.Knockout)
        {
            ctx.SetFillColor(pal.Bg.A(0.9));
            ctx.Fill(DrawPath.RoundedRect(box, bh / 2, bh / 2));
        }
        ctx.SaveGState();
        ctx.Clip(box);
        var iconBox = new Rect(box.MinX + padX, box.MidY - icon / 2, icon, icon);
        if (warmup != null)
            SensorBadge.Draw(ctx, iconBox.MinX, iconBox.MinY, icon, sensor!, pal, label: false);
        else if (ended)
            SensorBadge.Flag(ctx, iconBox, icon, pal.InkSoft);
        else if (icon > 0)
            SensorBadge.Symbol(ctx, GlucoseLook.NoReadingsSymbol, iconBox, icon, pal.InkSoft);
        Ink.Draw(ctx, text, box.MinX + padX + icon + gap, box.MidY + size * 0.36, font, pal.InkSoft);
        ctx.RestoreGState();
        rec.Add(
            "graph.age", box, warmup != null ? "warmup" : ended ? "ended" : paused != null ? "pause" : age.RawValue);
        rec.Add(own ? "graph.age.text" : "time.text", null, text);
    }

    /// <summary>Where the pill (or the range word alone) stands: nowhere, in a row under the number, beside the arrow,
    /// or beside it with the number a little smaller.</summary>
    enum PillMode { None, Row, Beside, BesideSmaller }

    /// <summary>The number + arrow, and under it the late reading's time and/or the status badge (<paramref
    /// name="alert"/>). The badge takes a row under the number when the box is tall enough to keep the number at least
    /// 26 pt; otherwise it shrinks to its icon beside the arrow, or is left out when there's no room there
    /// either.</summary>
    static void DrawValue(
        Canvas ctx, Rect box, GraphReading? r, Freshness fr, double now, Bands bands, GraphPalette pal, double d,
        StatusBadge.Look? look, SensorBadge.Look? sensor, CardPause? pause, GlucoseUnit unit, ArrowStyle arrows,
        CardWords w, CardLayout rec)
    {
        var small = Ink.Font(Math.Max(11 * d, box.Height * 0.17), FontWeight.Regular);
        var face = Face(r, now, sensor, format: v => unit.CardText(v));
        if (face.State == LookState.WarmingUp && sensor != null)
        {
            DrawWarmup(ctx, box, sensor, small, now, pal, d, rec);
            return;
        }
        // an ended sensor says so as soon as it has ended, instead of a value or "No reading since" (not an error)
        if (face.State == LookState.Ended)
        {
            DrawEnded(ctx, box, pal, d, w, face.Renew, rec);
            return;
        }
        if (r is null || !face.Shown || face.Text is not { } s)
        {
            DrawNone(ctx, box, r, face, now, pause, pal, d, w, rec);
            return;
        }
        // a sensor past its end whose readings keep arriving: its pill when no alert's takes the place (#3)
        look ??= StatusBadge.Sensor(face, w);
        var color = fr.Strike ? pal.InkSoft : pal.At(bands, r.Sgv);
        // which colour, by name, for the cross-surface test (layout rules "value-color")
        rec.Add(
            "value.color", null,
            fr.Strike ? "grey" : r.Sgv >= bands.ExtremelyHigh ? "EXTREMELY_HIGH" : bands.Of(r.Sgv).Name());
        // A late reading's time goes under the number (the user: beside it, it took the rings' room).
        var time = fr.ShowTime ? Freshness.TimeText(r.T, now) : "";
        var smallH = fr.ShowTime ? small.Size * 1.25 : 0;
        var badgeH = Math.Min(Math.Max(box.Height * 0.24, 14 * d), 24 * d);
        // the range in words under an out-of-range value, never by colour alone (#26): in the pill's row, after it;
        // not where the place around the card already says it (`CardStyle.RangeSaid`)
        var ground = rec.Style.Ground;
        var range = rec.Style.RangeSaid ? null : RangeState.Shown(face, sgv: r.Sgv, bands: bands, pill: look);
        var rangeWord = range is { } known ? w.RangeWord(known) : "";
        // A pill costs the number little (contracts/graph README "The value with a pill"; ValueFace.kt `drawNumber`):
        // the number keeps `PillKeep` of its size without the pill or more.
        var pill = look != null || range != null;
        const double arrowFactor = 0.62;
        double NumberW(double size) => Ink.Width(s, Ink.Font(size, FontWeight.Bold, rounded: true));
        // the number's size in a box `h` tall, fitted to the width too: number + arrow stay left of the slots
        double Sized(double h)
        {
            var size = h * 1.18;
            for (var i = 0; i < 3; i++)
            {
                var n = NumberW(size) + size * arrowFactor * 1.1;
                if (n > box.Width) size *= box.Width / n * 0.995;
            }
            return size;
        }
        var capRatio = Ink.Font(100, FontWeight.Bold, rounded: true).CapHeight / 100;
        // as without a pill (the late time on its own row)
        var full = Sized(box.Height - smallH);
        // a row right under the baseline: as large as without the pill, smaller only to fit the row
        var rowSize = Math.Min(full, (box.Height - badgeH * (1 + RowGap)) / capRatio);
        var iconH = Math.Min((box.Height - smallH) * 0.5, 24 * d);
        var besideNeed = look != null ? iconH
            : range != null ? RangeTag.Width(rangeWord, Math.Min(iconH, 20 * d)) : double.MaxValue;
        var wordsNeed = look != null ? StatusBadge.Width(look, iconH, isShort: true) : besideNeed;
        double BesideRoom(double size) => box.Width - (NumberW(size) + size * arrowFactor * 1.2);
        var rowFits = rowSize >= MinRowNumber * 1.18 * d;
        var mode = !pill ? PillMode.None
            : rowFits && rowSize >= full * 0.999 ? PillMode.Row  // the number as without the pill: under it
            : BesideRoom(full) >= wordsNeed ? PillMode.Beside  // the number as without the pill: beside it, with words
            : rowFits && rowSize >= full * PillKeep * 0.999 ? PillMode.Row  // a little smaller (never under PillKeep)
            : BesideRoom(full) >= besideNeed ? PillMode.Beside
            : BesideRoom(full * PillKeep) >= besideNeed ? PillMode.BesideSmaller
            : rowFits ? PillMode.Row  // the last resort: under a number as large as the row allows
            : PillMode.None;
        var badgeRow = mode == PillMode.Row;
        var numSize = mode switch
        {
            PillMode.Row => rowSize,
            // as large as leaves the pill its room (text widths scale with the size)
            PillMode.BesideSmaller => Math.Min(
                Math.Max((box.Width - besideNeed) / (NumberW(full) / full + arrowFactor * 1.2), full * PillKeep), full),
            _ => full,
        };
        var num = Ink.Font(numSize, FontWeight.Bold, rounded: true);
        double capH = num.CapHeight, numW = Ink.Width(s, num);
        // the number's box: the whole box but the time's own row; in a row the number and the pill as one group,
        // centred
        var numBox = mode == PillMode.Row
            ? new Rect(box.MinX, box.MinY + (box.Height - (capH + badgeH * (1 + RowGap))) / 2, box.Width, capH)
            : box with { Height = box.Height - smallH };
        var iconBadge = look != null && !badgeRow && BesideRoom(numSize) >= iconH;
        var baseY = numBox.MidY + capH / 2;
        Ink.Draw(ctx, s, box.MinX - numSize * 0.04, baseY, num, color, strike: fr.Strike);
        rec.Add("value.number", new Rect(box.MinX, numBox.MidY - capH / 2, numW, capH), fr.Strike ? $"{s} struck" : s);
        var x = box.MinX + numW + numSize * 0.08;
        var arrowSize = numSize * arrowFactor;
        if (face is { Trend: TrendMark.Arrow, Rate: { } rate, Band: { } band })
        {
            // stacked arrows take the room there is right of the number (a pill beside it: their square), as wide as
            // they are; the number never gives way to them
            var beside = mode is PillMode.Beside or PillMode.BesideSmaller;
            var room = beside ? arrowSize : Math.Max(arrowSize, box.MaxX - x);
            var count = arrows == ArrowStyle.Stacked ? Math.Abs(TrendAngle.Stack(band)) : 0;
            var width = count > 0
                ? ArrowStack.PlanOf(count, size: arrowSize * ArrowInBox, room: room).Width : arrowSize;
            ctx.SaveGState();
            ctx.TranslateBy(x + width / 2, numBox.MidY);
            DrawTrend(ctx, rate, band, arrows, arrowSize, color, room);
            ctx.RestoreGState();
            rec.Add(
                "value.trend", new Rect(x, numBox.MidY - arrowSize / 2, width, arrowSize),
                TrendAngle.LayoutInfo(band, arrows));
        }
        else
        {
            // no trend (no rate, or the value is struck through): the hollow ring in the arrow's place
            ctx.SetStrokeColor(color);
            ctx.SetLineWidth(TrendMark.RingStroke(arrowSize));
            var rr = TrendMark.RingRadius(arrowSize);
            ctx.StrokeEllipse(new Rect(x + arrowSize / 2 - rr, numBox.MidY - rr, 2 * rr, 2 * rr));
            rec.Add("value.trend", new Rect(x, numBox.MidY - arrowSize / 2, arrowSize, arrowSize), "ring");
        }
        if (badgeRow)
        {
            var top = baseY + badgeH * RowGap;
            var tx = box.MinX;
            if (look != null)
            {
                // the pill keeps room for the range word: its short words or its icon rather than no word
                var keep = range != null ? RangeTag.Width(rangeWord, badgeH) + badgeH * 0.35 : 0;
                var maxW = box.Width - keep >= badgeH ? box.Width - keep : box.Width;
                var bw = StatusBadge.Draw(
                    ctx, box.MinX, top, badgeH, maxW: maxW, look, dark: pal.Dark, knockout: pal.Knockout,
                    ground: ground);
                rec.Add("value.status", new Rect(box.MinX, top, bw, badgeH), $"{look.Kind} [row]");
                tx += bw + badgeH * 0.35;
            }
            if (range is { } shown)
            {
                if (tx + RangeTag.Width(rangeWord, badgeH) <= box.MaxX)
                {
                    var b = RangeTag.Draw(ctx, tx, top, badgeH, rangeWord, tint: color, pal, ground: ground);
                    rec.Add("value.range", b, $"{shown.Raw()} [row]");
                    tx = b.MaxX + badgeH * 0.35;
                }
                else rec.Add("value.range", null, $"{shown.Raw()} [row] (no room)");
            }
            if (fr.ShowTime)
            {
                // the late time shares the row
                var t = Ink.Font(badgeH * 0.56, FontWeight.Regular);
                if (tx + Ink.Width(time, t) <= box.MaxX)
                {
                    Ink.Draw(ctx, time, tx, top + badgeH / 2 + badgeH * 0.56 * 0.36, t, pal.InkSoft);
                    rec.Add("value.time", new Rect(tx, top, Ink.Width(time, t), badgeH), "[badge row]");
                    rec.Add("time.text", null, time);
                }
                else rec.Add("value.time", null, "[badge row] (no room)");
            }
            return;
        }
        // no row: the pill (its words where they fit, else its icon), then the range word, beside the arrow
        var ix = x + arrowSize * 1.15;
        var th = Math.Min(iconH, 20 * d);
        if (iconBadge)
        {
            // the range word keeps its room when the pill can still say something shorter
            var keep = range != null ? RangeTag.Width(rangeWord, th) + iconH * 0.3 : 0;
            var room = box.MaxX - ix - keep >= iconH ? box.MaxX - ix - keep : box.MaxX - ix;
            var bw = StatusBadge.Draw(
                ctx, ix, numBox.MidY - iconH / 2, iconH, maxW: room, look!, dark: pal.Dark, knockout: pal.Knockout,
                ground: ground);
            rec.Add("value.status", new Rect(ix, numBox.MidY - iconH / 2, bw, iconH), $"{look!.Kind} [beside]");
            ix += bw + iconH * 0.3;
        }
        else if (look != null) rec.Add("value.status", null, $"{look.Kind} (no room)");
        if (range is { } word)
        {
            if (ix + RangeTag.Width(rangeWord, th) <= box.MaxX)
                rec.Add(
                    "value.range",
                    RangeTag.Draw(ctx, ix, numBox.MidY - th / 2, th, rangeWord, tint: color, pal, ground: ground),
                    $"{word.Raw()} [beside]");
            else
                rec.Add("value.range", null, $"{word.Raw()} (no room)");
        }
        if (fr.ShowTime)
        {
            Ink.Draw(ctx, time, box.MinX, baseY + small.Size * 1.25, small, pal.InkSoft);
            rec.Add("value.time", new Rect(box.MinX, baseY, Ink.Width(time, small), small.Size * 1.25), "[own row]");
            rec.Add("time.text", null, time);
        }
    }

    /// <summary>No value to show: "No reading since" and when, or "No readings yet". Fit the longer line into the space
    /// left of the rings; no readings for 20 min: the "no readings" symbol of the tray before the words, as tall as
    /// both lines. LibreView's maintenance: what is happening and until when instead of "No reading since" (an expected
    /// wait, in the same soft ink).</summary>
    static void DrawNone(
        Canvas ctx, Rect box, GraphReading? r, GlucoseLook face, double now, CardPause? pause, GraphPalette pal,
        double d, CardWords w, CardLayout rec)
    {
        var paused = face.State == LookState.NoReadings ? pause?.Lines(w) : null;
        IReadOnlyList<string> lines = paused
            ?? (r != null ? [w.Drawn.NoReadingSince, Freshness.TimeText(r.T, now)] : [w.Drawn.NoReadingsYet]);
        var size = Math.Min(box.Height * 0.26, 20 * d);
        double IconW(double x) => r == null ? 0 : x * 2.1 + x * 0.35;
        var font = Ink.Font(size, FontWeight.Semibold);
        var widest = lines.Max(l => Ink.Width(l, font));
        if (widest + IconW(size) > box.Width - 8 * d && widest > 0)
            size *= Math.Max(0.4, (box.Width - 8 * d) / (widest + IconW(size)));
        var big = Ink.Font(size, FontWeight.Semibold);
        var y = box.MidY - (lines.Count == 1 ? -size / 3 : size * 0.15);
        if (r != null)
            SensorBadge.Symbol(
                ctx, GlucoseLook.NoReadingsSymbol, new Rect(box.MinX, y - size * 0.95, size * 2.1, size * 2.1),
                size * 2.1, pal.InkSoft);
        var x = box.MinX + IconW(size);
        Ink.Draw(ctx, lines[0], x, y, big, pal.InkSoft);
        if (lines.Count > 1)
        {
            Ink.Draw(ctx, lines[1], x, y + size * 1.25, big, pal.InkSoft);
            if (paused == null) rec.Add("time.text", null, lines[1]);
        }
        if (paused != null) rec.Add("value.pause.text", null, string.Join(" · ", paused));
        rec.Add(
            "value.none", new Rect(box.MinX, y - size, box.Width, size * lines.Count * 1.25), face.State.LayoutName());
    }

    /// <summary>The sensor has ended: "Sensor ended" in the secondary colour (a state, not an error) and under it the
    /// action pill "Replace sensor" (<c>StatusBadge.ReplaceSensor</c>, the same pill as "Eat carbs": full, short or
    /// icon only as room allows); a box too short for the pill's row gets the icon-only pill beside the words
    /// (GlucoseCard.drawEnded).</summary>
    static void DrawEnded(
        Canvas ctx, Rect box, GraphPalette pal, double d, CardWords w, SensorRenew renew, CardLayout rec)
    {
        var words = w.Drawn.SensorEnded;
        var badgeH = Math.Min(Math.Max(box.Height * 0.24, 14 * d), 24 * d);
        var row = box.Height - badgeH * 1.25 >= 20 * d;
        var textBox = row ? box with { Height = box.Height - badgeH * 1.25 } : box;
        var size = Math.Min(textBox.Height * 0.5, 20 * d);
        var iconRoom = row ? 0 : badgeH * 1.3;
        // the checkered flag before the words: the tray's "sensor ended" glyph, so the two read as one thing
        var tw = Ink.Width(words, Ink.Font(size, FontWeight.Semibold)) + size * 1.25;
        if (tw > box.Width - iconRoom && tw > 0) size *= Math.Max(0.45, (box.Width - iconRoom) / tw);
        var f = Ink.Font(size, FontWeight.Semibold);
        double at = textBox.MidY + size * 0.36, fs = size * 1.05, cap = f.CapHeight;
        SensorBadge.Flag(ctx, new Rect(box.MinX, at - cap - (fs - cap) / 2, fs, fs), fs, pal.InkSoft);
        Ink.Draw(ctx, words, box.MinX + size * 1.25, at, f, pal.InkSoft);
        rec.Add(
            "value.ended", new Rect(box.MinX, textBox.MinY, size * 1.25 + Ink.Width(words, f), textBox.Height));
        var pill = StatusBadge.ReplaceSensor(w, renew);
        if (row)
        {
            var y = textBox.MaxY + badgeH * 0.25;
            var pw = StatusBadge.Draw(
                ctx, box.MinX, y, badgeH, maxW: box.Width, pill, dark: pal.Dark, knockout: pal.Knockout,
                ground: rec.Style.Ground);
            rec.Add("value.pill", new Rect(box.MinX, y, pw, badgeH), "[row]");
            return;
        }
        var x = box.MinX + size * 1.25 + Ink.Width(words, f) + badgeH * 0.3;
        if (x + badgeH <= box.MaxX)
        {
            StatusBadge.Draw(
                ctx, x, box.MidY - badgeH / 2, badgeH, maxW: badgeH, pill, dark: pal.Dark, knockout: pal.Knockout,
                ground: rec.Style.Ground);
            rec.Add("value.pill", new Rect(x, box.MidY - badgeH / 2, badgeH, badgeH), "[icon]");
        }
        else rec.Add("value.pill", null, "(no room)");
    }

    /// <summary>The largest a warming-up sensor's words are drawn (pt): the size of "Sensor ended", never a value's
    /// (#27). </summary>
    internal const double WarmupTextMax = 20;
    /// <summary>The stacked warm-up's disc: at most this large (pt), this share of the box's width, ≥ this many times
    /// its words.</summary>
    internal const double WarmupRingMax = 84, WarmupRingShare = 0.5, WarmupStackRing = 1.6;
    /// <summary>The stacked warm-up's words never smaller than this (pt), nor in a box this many times wider than tall.
    /// </summary>
    internal const double WarmupMinText = 6, WarmupWide = 3;
    /// <summary>The row's disc spans the words and the line under them only from this many times the words'
    /// size.</summary>
    internal const double WarmupRingRow = 1.6;

    /// <summary>A new sensor warming up, labelled so it can never pass for a value (#27): the sensor's disc filling
    /// over the warm-up and "Warming up · 42m" ("Almost ready" past the warm-up's end) at the size of "Sensor ended"
    /// (at most <see cref="WarmupTextMax"/>, never the number's), with "Ready at 19:45" / "Waiting for the first
    /// reading" under it when there is room. Two layouts (#226): <b>stacked</b> wherever it fits (every widget; the
    /// owner: small widgets "should center too"): the disc at least <see cref="WarmupStackRing"/> times the words'
    /// size, as large as the box lets it, the words centred under it, the group centred in the box; a <b>row</b> in a
    /// wide, short box (the panel's card beside its rings: <see cref="WarmupWide"/>): the disc as tall as the words and
    /// the line under them, the lines left-aligned beside it, the group centred in the box (GlucoseCard.drawWarmup on
    /// Android).</summary>
    static void DrawWarmup(
        Canvas ctx, Rect box, SensorBadge.Look look, DrawFont small, double now, GraphPalette pal, double d,
        CardLayout rec)
    {
        if (look.Warmup is not { } s) return;
        var waiting = look.Waiting(now);
        var warming = look.Words.Drawn.WarmingUp;
        var title = waiting ? s : $"{warming} · {s}";
        var line = look.WarmupLine(now);
        var subSize = Math.Min(small.Size, 15 * d);
        double Width(string t, double size) => Ink.Width(t, Ink.Font(size, FontWeight.Semibold));
        double SubWidth(string t, double size) => Ink.Width(t, Ink.Font(size, FontWeight.Regular));
        if (DrawWarmupStacked(ctx, box, look, s, title, line, waiting, subSize, pal, d, rec)) return;
        var subH = subSize * 1.3;
        var withSub = box.Height - subH >= 20 * d;
        var textH = withSub ? box.Height - subH : box.Height;
        var size = Math.Min(textH * 0.5, WarmupTextMax * d);
        // the disc before the words, as the flag before "Sensor ended" (its smallest: one line tall)
        var one = size * 1.3 + Width(title, size);
        string[] lines;
        if (one <= box.Width || waiting || box.Width / one >= 0.6)
        {
            if (one > box.Width) size *= Math.Max(0.45, box.Width / one);
            lines = [title];
        }
        else
        {
            // two lines: the words, then the time left under them (never alone at a bigger size)
            size = Math.Min(textH / 2.6, WarmupTextMax * d);
            var widest = size * 1.3 + Math.Max(Width(warming, size), Width(s, size));
            if (widest > box.Width) size *= Math.Max(0.45, box.Width / widest);
            lines = [warming, s];
        }
        var f = Ink.Font(size, FontWeight.Semibold);
        var lh = size * 1.25;
        var textW = lines.Max(l => Ink.Width(l, f));
        var gap = size * 0.3;
        // the disc as tall as the group it heads (the words and the line under them), in the room the words leave;
        // where that leaves it hardly larger than a line, the small disc beside the first line
        var tall = Math.Min((lines.Length * lh + (withSub ? subSize * 1.3 : 0)) * 0.9, box.Width - textW - gap);
        var big = tall >= size * WarmupRingRow;
        var ds = big ? tall : size * 1.05;
        var indent = big ? ds + gap : size * 1.3;
        var room = box.Width - indent;
        var lw = SubWidth(line, subSize);
        if (withSub && lw > room && lw > 0) subSize *= room / lw;
        // the disc and its lines as one group, centred in the box (#226, the owner: small widgets "should center too")
        var groupW = indent + Math.Max(textW, withSub ? SubWidth(line, subSize) : 0);
        var left = box.MinX + Math.Max(0, (box.Width - groupW) / 2);
        var x = left + indent;
        var groupH = lines.Length * lh + (withSub ? subSize * 1.3 : 0);
        var top = box.MidY - groupH / 2;
        var at = top + lh / 2 + size * 0.36;
        var discY = big ? top + groupH / 2 - ds / 2 : at - size * 0.36 - ds / 2;
        SensorBadge.Draw(ctx, left, discY, ds, look, pal, label: false);
        for (var i = 0; i < lines.Length; i++) Ink.Draw(ctx, lines[i], x, at + i * lh, f, pal.InkSoft);
        rec.Add("value.warmup", new Rect(left, at - size, x + textW - left, size), s);
        rec.Add("value.warmup.text", null, title);
        if (!withSub) return;
        Ink.Draw(
            ctx, line, x, top + lines.Length * lh + subSize * 1.05, Ink.Font(subSize, FontWeight.Regular), pal.InkSoft);
        if (!waiting) rec.Add("time.text", null, line);
    }

    /// <summary>The stacked warm-up (<see cref="DrawWarmup"/>), sized to the box: the words on one line or as "Warming
    /// up" over "42m", with or without the line under them, whichever keeps them largest (the line kept while the words
    /// stay at least <see cref="WarmupMinText"/>); the disc takes the height left. false = a wide, short box (<see
    /// cref="WarmupWide"/>) or no fit.</summary>
    static bool DrawWarmupStacked(
        Canvas ctx, Rect box, SensorBadge.Look look, string s, string title, string line, bool waiting, double sub0,
        GraphPalette pal, double d, CardLayout rec)
    {
        if (box.Width >= box.Height * WarmupWide) return false;
        var maxSize = WarmupTextMax * d;
        var f0 = Ink.Font(maxSize, FontWeight.Semibold);
        // the line under the words keeps its share of their size
        var subShare = sub0 / maxSize;
        var subUnit = Ink.Width(line, Ink.Font(sub0, FontWeight.Regular)) / sub0 * subShare;
        string[][] options = waiting ? [[title]] : [[title], [look.Words.Drawn.WarmingUp, s]];
        double SizeOf(string[] words, bool sub)
        {
            var wUnit = words.Max(l => Ink.Width(l, f0)) / maxSize;
            var hUnit = words.Length * 1.2 + 0.5 + WarmupStackRing + (sub ? subShare * 1.45 : 0);
            var size = Math.Min(maxSize, Math.Min(box.Width / wUnit, box.Height / hUnit));
            return sub ? Math.Min(size, box.Width / subUnit) : size;
        }
        string[]? lines = null;
        var withSub = false;
        var t = 0.0;
        foreach (var sub in new[] { true, false })
        {
            var best = options.MaxBy(o => SizeOf(o, sub))!;
            if (SizeOf(best, sub) < WarmupMinText * d) continue;
            (lines, withSub, t) = (best, sub, SizeOf(best, sub));
            break;
        }
        if (lines == null) return false;
        var f = Ink.Font(t, FontWeight.Semibold);
        var subSize = t * subShare;
        var sf = Ink.Font(subSize, FontWeight.Regular);
        var lh = t * 1.2;
        var gap = t * 0.5;
        var textH = lines.Length * lh + (withSub ? subSize * 1.45 : 0);
        var ring = Math.Min(box.Height - textH - gap, Math.Min(box.Width * WarmupRingShare, WarmupRingMax * d));
        var top = box.MidY - (ring + gap + textH) / 2;
        var cx = box.MidX;
        SensorBadge.Draw(ctx, cx - ring / 2, top, ring, look, pal, label: false);
        var at = top + ring + gap + t * 0.9;
        for (var i = 0; i < lines.Length; i++) Ink.Draw(ctx, lines[i], cx, at + i * lh, f, pal.InkSoft, align: 0.5);
        var titleW = Ink.Width(lines[0], f);
        rec.Add("value.warmup", new Rect(cx - titleW / 2, at - t, titleW, t), s);
        rec.Add("value.warmup.text", null, title);
        if (withSub)
        {
            Ink.Draw(ctx, line, cx, at + (lines.Length - 1) * lh + subSize * 1.45, sf, pal.InkSoft, align: 0.5);
            if (!waiting) rec.Add("time.text", null, line);
        }
        return true;
    }

    /// <summary>THE drawn trend of <paramref name="rate"/> and <paramref name="band"/> in <paramref name="style"/>,
    /// centred at the origin in a <paramref name="box"/> square (the card's mark box): Sukrara's arrow turned to
    /// <c>TrendAngle.Deg</c> (in steps: to the band's angle; doubled at ±3), or the band's stacked arrows side by side,
    /// centred in the <paramref name="room"/> they may take (null = the square).</summary>
    internal static void DrawTrend(
        Canvas ctx, double rate, int band, ArrowStyle style, double box, Color color, double? room = null)
    {
        if (style == ArrowStyle.Stacked)
        {
            ArrowStack.Draw(ctx, TrendAngle.Stack(band), size: box * ArrowInBox, room: room ?? box, color);
            return;
        }
        ctx.SaveGState();
        ctx.Rotate(TrendAngle.MarkDeg(rate, band, style) * Math.PI / 180);
        DrawArrow(ctx, box * ArrowInBox, color, twice: TrendAngle.IsDouble(band));
        ctx.RestoreGState();
    }

    /// <summary>The card's arrow's size over its mark box (Android ValueGlyphs.ARROW_IN_BOX).</summary>
    internal const double ArrowInBox = 1.05;

    /// <summary>Same geometry as GlucoseNotification.drawArrow / the menubar TrendArrow: unit arrow pointing
    /// +x.</summary>
    internal static void DrawArrow(Canvas ctx, double s, Color color, bool twice)
    {
        ctx.SetFillColor(color);
        ctx.Fill(new Rect(-0.42 * s, -0.07 * s, 0.67 * s, 0.14 * s));
        void Head(double tip) => ctx.Fill(
            new DrawPath().Move(new Point(tip * s, 0)).AddLine(new Point((tip - 0.40) * s, 0.30 * s))
                .AddLine(new Point((tip - 0.30) * s, 0)).AddLine(new Point((tip - 0.40) * s, -0.30 * s))
                .CloseSubpath());
        Head(0.46);
        if (twice) Head(0.12);
    }

    /// <summary>A picture <paramref name="width"/> × <paramref name="height"/> px (RGBA, premultiplied, plain sRGB)
    /// drawn by <paramref name="body"/> in points, <paramref name="scale"/> px each, y-down; the caller disposes
    /// it.</summary>
    internal static SKBitmap Paint(int width, int height, double scale, Action<Canvas> body)
    {
        var picture = new SKBitmap(new SKImageInfo(width, height, SKColorType.Rgba8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(picture);
        sk.Clear(SKColors.Transparent);
        sk.Scale((float)scale);
        body(new Canvas(sk));
        sk.Flush();
        return picture;
    }

    /// <summary>The card as a bitmap (widgets, PNG evidence): <paramref name="scale"/> px per point, y-down.
    /// <paramref name="overflow"/>: room around the card in the picture (it is <paramref name="overflow"/> larger on
    /// every side) for what overflows the card, such as a ring's laurel or crown; the card itself keeps <paramref
    /// name="size"/>.
    /// <paramref name="background"/> fills the whole picture, the overflow too.</summary>
    internal static SKBitmap Image(
        Size size, IReadOnlyList<GraphReading> readings, IReadOnlyList<GraphMark> marks, double now, CardStyle st,
        GraphPalette pal, CardSurface surface, double scale = 2, Color? background = null,
        Func<RingSpec, Bands, GlucoseMetrics>? metricsOf = null, CardAlerts? alerts = null, double overflow = 0,
        ChartView? view = null) =>
        Render(size, readings, marks, now, st, pal, surface, scale, background, metricsOf, alerts, overflow, view)
            .Image;

    /// <summary><c>Image</c> with what it laid out (one drawing for both).</summary>
    internal static (SKBitmap Image, CardLayout Layout) Render(
        Size size, IReadOnlyList<GraphReading> readings, IReadOnlyList<GraphMark> marks, double now, CardStyle st,
        GraphPalette pal, CardSurface surface, double scale = 2, Color? background = null,
        Func<RingSpec, Bands, GlucoseMetrics>? metricsOf = null, CardAlerts? alerts = null, double overflow = 0,
        ChartView? view = null)
    {
        double w = size.Width + 2 * overflow, h = size.Height + 2 * overflow;
        CardLayout? layout = null;
        var image = Paint(Math.Max(16, (int)(w * scale)), Math.Max(16, (int)(h * scale)), scale, ctx =>
        {
            if (background is { } ground)
            {
                ctx.SetFillColor(ground);
                ctx.Fill(new Rect(0, 0, w, h));
            }
            ctx.TranslateBy(overflow, overflow);
            layout = Draw(
                ctx, size, readings, marks, now, st, pal, surface, CardPart.All, metricsOf: metricsOf, alerts: alerts,
                view: view);
        });
        return (image, layout!);
    }
}

// MARK: - Public entry points (every Windows surface draws and words the card only through these)

/// <summary>The source paused for a known reason that isn't an error: LibreView's maintenance
/// (contracts/sources/health.json <c>maintenance</c>, docs/45), <c>Until</c> its end (epoch s) when Abbott's status
/// page gives one. Once no reading has come for 20 min the value's place says it ("LibreView maintenance" / "until
/// 23:00") and a graph-only card's age pill too, instead of "No reading since" (GlucoseCard.kt
/// <c>CardPause</c>).</summary>
public sealed record CardPause(double? Until)
{
    /// <summary>The value's place's lines: "LibreView maintenance", then "until 23:00" when its end is known.</summary>
    internal IReadOnlyList<string> Lines(CardWords w) => Until is { } t
        ? [w.Drawn.Maintenance, w.Drawn.Until(Clock.Time(DateTimeOffset.FromTimeIntervalSince1970(t)))]
        : [w.Drawn.Maintenance];
}

/// <summary>What a card shows at <c>Now</c>: the history (oldest first is not required), the treatments, the sensor and
/// what the alert rules decided. Never made-up data on a release build: the app fills it from its stores
/// only.</summary>
public sealed record CardData
{
    public required ValueList<GraphReading> Readings { get; init; }
    public ValueList<GraphMark> Marks { get; init; } = [];
    public SensorInfo? Sensor { get; init; }

    /// <summary>LibreView's maintenance while LibreLinkUp is the source (null = none): the card says it instead of "No
    /// reading since".</summary>
    public CardPause? Pause { get; init; }

    public CardAlerts Alerts { get; init; } = CardAlerts.None;
    public required double Now { get; init; }

    /// <summary>The slots' numbers counted over the stored history (<see cref="SlotNumbers.Of"/>), so every surface
    /// shows the same 7 / 14 / 30-day rings whatever stretch of <see cref="Readings"/> it draws; null = counted from
    /// <see cref="Readings"/>.</summary>
    public SlotNumbers? Slots { get; init; }

    /// <summary>A pump card's active insulin and state (<c>PumpCard.Of</c>): the shape takes the main slot; null = no
    /// pump. </summary>
    public PumpCard? Pump { get; init; }

    /// <summary>The newest reading, or null.</summary>
    [JsonIgnore]
    public GraphReading? Latest => GlucoseCard.Newest(Readings);

    /// <summary>A slot's numbers: the stored history's for a window longer than <see cref="Readings"/> cover (counted
    /// for these ranges in the last day), else counted from <see cref="Readings"/> at <see cref="Now"/> (exact, also in
    /// a widget frame hours ahead). Numbers counted over these same readings at this same moment are taken as they are:
    /// the same count, not done again.</summary>
    internal GlucoseMetrics Metrics(RingSpec spec, Bands bands)
    {
        if (Slots is { } s && s.At == Now && s.Counted == Readings.Count && s.Metrics(spec.Window, bands) is { } same)
            return same;
        var oldest = Now;
        foreach (var r in Readings) oldest = Math.Min(oldest, r.T);
        if (spec.Window > Now - oldest + 3600 && Slots is { } stored && Now - stored.At < 86_400
            && Now >= stored.At - 3600 && stored.Metrics(spec.Window, bands) is { } m)
            return m;
        return GlucoseMetrics.Of(Readings, Now - spec.Window, Now, bands);
    }
}

/// <summary>Every slot's numbers (time in range, average, GMI, CV) over the whole stored history, counted once per new
/// reading by the app and handed to every card surface in <c>CardData.Slots</c> (the widgets get them in their snapshot
/// instead of a month of readings). Android: <c>MetricsCache</c> over the stored days.</summary>
public sealed record SlotNumbers
{
    internal sealed record Entry(double Window, Bands Bands, GlucoseMetrics Metrics);

    [JsonInclude]
    internal ValueList<Entry> Entries { get; init; } = [];

    /// <summary>When they were counted (epoch s): the windows end then.</summary>
    public double At { get; init; }

    /// <summary>How many readings they were counted over (with <see cref="At"/>: a card drawn over that very history at
    /// that moment takes them as they are instead of counting again; the panel's chart redraws on every scroll step).
    /// </summary>
    [JsonInclude]
    internal int Counted { get; init; }

    /// <summary>The numbers for every window a card with any of <paramref name="configs"/> can show (its metrics, or
    /// the defaults with and without a pump), over <paramref name="history"/> up to <paramref name="now"/>. A window
    /// that reaches before <paramref name="history"/> counts <paramref name="all"/> instead: the stored history's last
    /// 90 days when the card holds less (the panel's 31; contracts/graph/metrics/stored.json), made only for such a
    /// window. <see cref="Counted"/> stays <paramref name="history"/>'s: the panel drawing it takes them as they
    /// are.</summary>
    public static SlotNumbers Of(
        IReadOnlyList<GraphReading> history, double now, IEnumerable<GraphConfig> configs,
        Func<IReadOnlyList<GraphReading>>? all = null)
    {
        var entries = new List<Entry>();
        IReadOnlyList<GraphReading>? longer = null;
        var first = history.Count > 0 ? history[0].T : double.PositiveInfinity;
        foreach (var config in configs)
        {
            var bands = config.Bands.Sane();
            foreach (var window in config.Metrics(sendsIob: true).Concat(config.Metrics(sendsIob: false))
                         .Select(s => s.Window))
            {
                if (window <= 0 || entries.Any(e => e.Window == window && e.Bands == bands)) continue;
                var readings = history;
                if (all != null && now - window < first) readings = longer ??= all();
                entries.Add(new Entry(window, bands, GlucoseMetrics.Of(readings, now - window, now, bands)));
            }
        }
        return new SlotNumbers { Entries = [.. entries], At = now, Counted = history.Count };
    }

    internal GlucoseMetrics? Metrics(double window, Bands bands) =>
        Entries.FirstOrDefault(e => e.Window == window && e.Bands == bands)?.Metrics;

    /// <summary>Why a metric of <paramref name="window"/> isn't drawn (the card's rule,
    /// <see cref="GlucoseCard.MinCoverage"/>): the seconds its readings cover and the seconds it needs; null = drawn
    /// (enough readings) or not counted. Settings › Metrics says it.</summary>
    public (double Have, double Need)? Need(double window) =>
        Entries.FirstOrDefault(e => e.Window == window)?.Metrics.Tir.Coverage is { } coverage
        && coverage < GlucoseCard.MinCoverage
            ? (coverage * window, GlucoseCard.MinCoverage * window) : null;
}

public static partial class GlucoseCard
{
    /// <summary>What a surface shows while there is no reading to show (never a made-up value).</summary>
    public const string NoValueText = "—";

    /// <summary><paramref name="surface"/>'s card at <paramref name="size"/> (points) as a bitmap,
    /// <paramref name="scale"/> px per point, with the app's graph settings <paramref name="config"/> and the
    /// placement's
    /// <paramref name="overrides"/>. <paramref name="tinted"/> = a tinted widget rendering mode (one ink): the card
    /// comes back as a <see cref="TintedMask"/>, the same in light and dark, for the surface to fill with its
    /// foreground colour.
    /// <paramref name="overflow"/>: room around the card for what overflows it (a ring's laurel or crown).
    /// <paramref name="words"/> = the language it draws in (the person's).</summary>
    public static SKBitmap Image(
        CardSurface surface, Size size, GraphConfig config, CardData data, GlucoseUnit unit, bool dark,
        PlaceOverrides? overrides = null, bool tinted = false, double scale = 2, double overflow = 0,
        ChartView? view = null, bool contrast = false, CardWords? words = null)
    {
        // tinted: drawn light-on-clear (the dark palette's inks, the tinted decoration), then made a mask
        var palette = Palette(surface, dark || tinted, contrast);
        var img = Image(
            size, data.Readings, data.Marks, data.Now, StyleOf(surface, config, overrides, data, unit, words),
            tinted ? palette.Tinted() : palette, surface, scale, metricsOf: data.Metrics, alerts: data.Alerts,
            overflow: overflow, view: view);
        if (!tinted) return img;
        using (img) return TintedMask(img);
    }

    /// <summary>The style of <paramref name="surface"/>'s card for <paramref name="data"/>, in <paramref name="unit"/>.
    /// </summary>
    static CardStyle StyleOf(
        CardSurface surface, GraphConfig config, PlaceOverrides? overrides, CardData data, GlucoseUnit unit,
        CardWords? words) =>
        surface.Style(
            config, overrides, sensor: data.Sensor, pause: data.Pause, pump: data.Pump,
            words: words ?? CardWords.Current)
        with
        { Unit = unit };

    /// <summary>A desktop widget's picture of <paramref name="surface"/> at <paramref name="size"/>,
    /// <paramref name="overflow"/> pt larger on every side (it reaches over the widget's margins to its edges). In full
    /// colour the card is drawn on its own opaque background (<see cref="WidgetBackground"/>) over the whole picture;
    /// <paramref name="tinted"/> (the system asked for one ink) gives the <see cref="TintedMask"/> instead.
    ///
    /// Opaque because of how the Mac's dimmed desktop draws a widget (an app in front, #189): greyscale, each pixel by
    /// its luminance, with its opacity lifted, and the container background the same way. A dark card on a see-through
    /// background turned into light inks on a light grey card. On its own dark card the light inks stay light on dark,
    /// and the grid and band, already blended into the card, stay as faint as they look.</summary>
    public static SKBitmap WidgetImage(
        CardSurface surface, Size size, GraphConfig config, CardData data, GlucoseUnit unit, bool dark, bool tinted,
        double scale, double overflow, PlaceOverrides? overrides = null, CardWords? words = null)
    {
        if (tinted)
            return Image(
                surface, size, config, data, unit, dark, overrides, tinted: true, scale: scale, overflow: overflow,
                words: words);
        return Image(
            size, data.Readings, data.Marks, data.Now, StyleOf(surface, config, overrides, data, unit, words),
            Palette(surface, dark, contrast: false), surface, scale, background: WidgetBackground(dark),
            metricsOf: data.Metrics, alerts: data.Alerts, overflow: overflow);
    }

    /// <summary>A desktop widget's container background: the card's own colour, opaque (<see cref="WidgetImage"/>).
    /// </summary>
    public static Color WidgetBackground(bool dark) => GraphPalette.Of(dark).Bg;

    /// <summary>A tinted widget's card: white, its opacity how strongly each pixel shows (the pixel's brightness, its
    /// largest channel, × its opacity), no colour of its own, for the widget to fill with the system's primary ink. The
    /// brightness rather than the luminance keeps a range colour (a red value, a green arc) as strong as the grey ink
    /// it stands for, while the grid and band keep the tinted palette's faintness.</summary>
    internal static SKBitmap TintedMask(SKBitmap img)
    {
        var mask = img.Copy();
        var px = mask.GetPixelSpan();
        for (var i = 0; i + 3 < px.Length; i += 4)
            // premultiplied: the largest channel is already brightness × opacity
            px.Slice(i, 4).Fill(Math.Max(px[i], Math.Max(px[i + 1], px[i + 2])));
        return mask;
    }

    /// <summary>The panel's card sits on a recessed module: its grid (and with Increase Contrast its secondary ink) is
    /// stronger.</summary>
    internal static GraphPalette Palette(CardSurface surface, bool dark, bool contrast)
    {
        var p = GraphPalette.Of(dark);
        return surface == CardSurface.MenubarCard ? p.OnModule(contrast) : p;
    }

    /// <summary>The room every surface leaves around the card, on every side, for what the card draws past its edges: a
    /// ring's laurel, flowers and crown, the value's digits overhanging the card's left edge (#181: the panel cut
    /// them). The renderer keeps all its ink within it (<c>OverflowTests</c>).</summary>
    public const double OverflowRoom = 12;

    /// <summary>What a pressable, scrollable card (the panel) needs from one drawing: the card as a bitmap (as
    /// <c>Image</c>, with <see cref="OverflowRoom"/> around the card on every side: place it that much past the card's
    /// frame; the caller disposes it), and where it drew its plot, the "Now" pill (while <c>view</c> scrolls or zooms
    /// it) and its status pill (Eat carbs, Take insulin, a mute), in points from the card's top left; null when not
    /// drawn. The panel turns gestures over the plot into a <see cref="ChartView"/> and puts its buttons on the pills.
    /// One drawing per frame: a scroll redraws only this.</summary>
    /// <param name="Pill">Where the pill under or beside the value is, whichever it is (an alert's, the pump's, the
    /// ended sensor's).</param>
    /// <param name="PillStatus">The alert status whose pill that is (<c>StatusBadge.Shown</c>); <c>None</c> = the
    /// pump's or the sensor's, or no pill.</param>
    /// <param name="PumpShape">The pump's active-insulin shape (its slot) and the badge stack
    /// (<c>chart.pump.badges</c>): the Pump page opens from them (S3); null = not drawn.</param>
    public sealed record Picture(
        SKBitmap Image, Rect? Plot, Rect? Now, Rect? Pill, AlertStatus PillStatus, Rect? PumpShape, Rect? PumpBadges)
        : IDisposable
    {
        /// <summary>The room around the card in <see cref="Image"/>, on every side.</summary>
        public double Overflow => OverflowRoom;

        public void Dispose() => Image.Dispose();
    }

    /// <summary>One drawing of a pressable, scrollable card (Swift's <c>picture(…)</c>). <paramref name="motion"/> =
    /// the panel's pump motion while it runs (<see cref="CardMotion"/>; null = still).</summary>
    public static Picture PictureOf(
        CardSurface surface, Size size, GraphConfig config, CardData data, GlucoseUnit unit, bool dark,
        double scale = 2, ChartView? view = null, bool contrast = false, CardWords? words = null, CardMotion? motion = null)
    {
        var style = StyleOf(surface, config, null, data, unit, words) with { Motion = motion };
        var (image, layout) = Render(
            size, data.Readings, data.Marks, data.Now, style, Palette(surface, dark, contrast), surface, scale,
            metricsOf: data.Metrics, alerts: data.Alerts, overflow: OverflowRoom, view: view);
        // the shape's slot: the first "slot" after its "slot.pump" (the slot's record follows its drawing)
        var shape = layout.Elements.SkipWhile(e => e.Name != "slot.pump").FirstOrDefault(e => e.Name == "slot")?.Box;
        // an alert's, a pump's and a value's ended sensor's pill, else the one under "Sensor ended"
        var pill = layout.First("value.status")?.Box;
        return new Picture(
            image, Plot: layout.First("chart.plot")?.Box, Now: layout.First("chart.now")?.Box,
            Pill: pill ?? layout.First("value.pill")?.Box,
            PillStatus: pill == null
                ? AlertStatus.None : StatusBadge.Shown(data.Alerts.Status, pump: data.Pump, now: data.Now),
            PumpShape: shape, PumpBadges: layout.First("chart.pump.badges")?.Box);
    }

    /// <summary>The length of <paramref name="surface"/>'s chart window (s) with <paramref name="config"/>: what a zoom
    /// starts from (null = no chart).</summary>
    public static double? ChartSpan(CardSurface surface, GraphConfig config) =>
        surface.Style(config, null, sensor: null).Graph?.Window;

    /// <summary>The y range (mg/dL) <paramref name="surface"/>'s chart draws for the window ending at
    /// <paramref name="end"/> with length <paramref name="span"/> (null = its own): a scrolling surface eases
    /// <c>ChartView.Y</c> towards it, so the scale never jumps.</summary>
    public static ClosedRange? YRange(
        CardSurface surface, GraphConfig config, IReadOnlyList<GraphReading> readings, double end, double? span) =>
        surface.Style(config, null, sensor: null).Graph is { } g
            ? YRange(readings, end, g with { Window = span ?? g.Window }) : null;

    /// <summary>Draws <paramref name="part"/> of <paramref name="surface"/>'s card into <paramref name="ctx"/> (y-down,
    /// points) at <paramref name="size"/>: for surfaces that paint into a view.</summary>
    public static void Draw(
        CardSurface surface, Canvas ctx, Size size, GraphConfig config, CardData data, GlucoseUnit unit, bool dark,
        CardPart part = CardPart.All, PlaceOverrides? overrides = null, CardWords? words = null) =>
        Draw(
            ctx, size, data.Readings, data.Marks, data.Now, StyleOf(surface, config, overrides, data, unit, words),
            GraphPalette.Of(dark), surface, part, metricsOf: data.Metrics, alerts: data.Alerts);

    /// <summary>The value's decision for text places (the tray icon's words, notifications): the state, the value in
    /// <paramref name="unit"/>, the strike and the trend mark, from the same rule the card draws with.
    /// <paramref name="surface"/> = the registered place asking (contracts/graph/surfaces/surfaces.json; tools/check
    /// <c>card-surface</c>). <paramref name="words"/> = the language of a warm-up's time left
    /// (<c>GlucoseLook.Warmup</c>). </summary>
    public static GlucoseLook Face(CardData data, GlucoseUnit unit, CardSurface surface, CardWords? words = null)
    {
        _ = surface;
        var latest = data.Latest;
        return Face(
            latest, data.Now,
            SensorBadge.LookOf(data.Sensor, now: data.Now, latest: latest?.T, words: words ?? CardWords.Current),
            v => unit.CardText(v));
    }

    /// <summary>What a screen reader says for <paramref name="surface"/>'s card with the user's settings
    /// <paramref name="config"/> (its ranges and chart window): "112 milligrams per decilitre, falling, in range, 2 min
    /// ago. Eat carbs. Last 12 hours: 82% in range, 3% below, 15% above" (<see cref="A11y"/>; Android's A11y.card). The
    /// tray says the value sentence only.</summary>
    public static string AccessibilityLabel(
        CardData data, GlucoseUnit unit, CardSurface surface, GraphConfig config, PlaceOverrides? overrides = null,
        CardWords? words = null)
    {
        var w = words ?? CardWords.Current;
        return A11y.Card(
            data, unit, surface,
            surface.Style(config, overrides, sensor: data.Sensor, pause: data.Pause, pump: data.Pump, words: w), w);
    }
}
