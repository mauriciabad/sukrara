// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

// MARK: - Chart

/// <summary>The chart with the time-in-range side profile (GlucoseGraph.kt). <c>d</c> = points per dp (1 on Windows, as
/// on the Mac). The level lines and the glucose line sit in one transparency layer; the distribution's outline is
/// erased from it (<see cref="BlendMode.DestinationOut"/>), so the lines stop short of each row of dots on any
/// background, transparent ones included.</summary>
static class GlucoseGraph
{
    /// <summary>Narrowest chart (pt) that still gets the % labels beside it.</summary>
    public const double PctMinWidth = 240;

    /// <summary>The chart's text (hour and value labels, the % column, treatment labels, the sensor badge) grows with a
    /// larger system text size up to this, never smaller than its own size (GlucoseGraph.kt <c>MAX_TEXT_SCALE</c>,
    /// #70). The scale is here so every renderer lays a large text out the same (contracts/graph/labels
    /// <c>fontScale</c>). </summary>
    public const double MaxTextScale = 1.3;

    /// <summary>The chart's text scale for a system font scale (1 … <see cref="MaxTextScale"/>).</summary>
    public static double TextScale(double fontScale) =>
        double.IsNaN(fontScale) ? 1 : Math.Min(Math.Max(fontScale, 1), MaxTextScale);

    /// <summary>The hour labels' row under the plot, and a treatment label's box (pt, at the chart's text scale;
    /// <c>TEXT_ROW_DP</c>).</summary>
    public const double TextRow = 14;

    /// <summary>The smallest plot that is drawn, each way (pt; <c>MIN_PLOT_DP</c>).</summary>
    public const double MinPlot = 20;

    /// <summary>What a chart takes at least to keep its line and the lane of what was logged (pt; <c>LINE_ROOM_DP</c>).
    /// </summary>
    public const double LineRoom = MinPlot + 3 + 12;

    /// <summary>The plot's sides and rows for one width of the values column.</summary>
    sealed record Geo(
        double ValW, double Left, double Right, TreatmentMarks.LabelLayout? Layout, double Lane1, double Top,
        double Bottom, double PlotBottom, List<(int V, double Y)> Values, List<GraphMark> Marks);

    /// <summary><paramref name="alerts"/> = the rules behind the treatments' mute lines (none = no lines).
    /// <paramref name="sensor"/> = the life badge to put in the hour-label row (<see cref="SensorTop"/>); only
    /// <see cref="GlucoseCard"/> decides that (<c>GlucoseCard.SensorSpot</c>), so only it calls this (tools/check
    /// <c>graph-surface</c>).</summary>
    public static void Draw(
        Canvas ctx, Rect area, IReadOnlyList<GraphReading> readings, IReadOnlyList<GraphMark> marks, double now,
        GraphStyle st, GraphPalette pal, double d, CardAlerts alerts, SensorBadge.Look? sensor, CardLayout rec,
        ChartView? view = null, double? latestT = null, double fontScale = 1, PumpCard? pump = null,
        PumpRgb? ground = null)
    {
        var over = ground ?? new PumpRgb(0xFFFFFF);
        // pt per dp of text: the chart's words grow with the system text size, its geometry doesn't
        double ts = TextScale(fontScale), t = d * ts;
        // The window drawn: the view's (a scrolled chart) or the last `st.Window` up to now. Everything the chart shows
        // (line, distribution, %, y range, treatments, hour labels) is about this window only.
        var end = Math.Min(view?.End ?? now, now);
        var from = end - st.Window;
        var b = st.Bands.Sane();
        var pts = GlucoseStats.Window(readings, from - 60, end);
        var tir = GlucoseStats.TimeInRange(pts, from, end, b);
        var text = Ink.Font(10 * t, FontWeight.Regular);
        DrawFont pctBig = Ink.Font(13 * t, FontWeight.Bold), pctSmall = Ink.Font(8.5 * t, FontWeight.Regular);

        var labels = st.AxisLabels;
        var p = Pct3(tir.Below, tir.InRange, tir.Above);
        // the % labels as drawn (real font): the column is the widest of them plus `SideGap` on each side
        double PctW(int v) => Ink.Width($"{v}", pctBig) + Ink.Width("%", pctSmall);
        var pctLabelW = Math.Max(PctW(p.Below), Math.Max(PctW(p.In), PctW(p.Above)));
        // Treatment labels go under their markers, in the hour labels' row and, when needed, a second row under it.
        // Only the parts the settings show (`st.Marks`): an entry with nothing shown is left out, and the marker lane
        // is there only when a point or a mute line is drawn in it.
        // A window longer than `LabelsMaxS` (zoomed far out, a long widget) shows no treatment labels: they would be
        // meaningless crowds (the user, 2026-10-21); points and mute lines follow the settings as always.
        // (a pump user's mute lines are off by her settings: the pump defaults take them off, `PumpLook.Marks`)
        var show = st.Window > LabelsMaxS ? st.Marks.WithoutLabels() : st.Marks;
        // the pump's strip under the plot (the active insulin graph, the status line, what her settings show of them),
        // where the plot keeps PumpArea.MinPlotDp beside it (decided from the size)
        var pumpChart = pump?.Chart;
        var under = new PumpArea.Strip(Area: st.PumpArea, Line: st.PumpLine.Count > 0);
        var band = pumpChart != null && under.Any && PumpArea.Fits(area.Height, d, t, under);
        var strip = band ? under.Dp * d : 0;
        // the pump's own entries among the treatments (an unconfirmed bolus, an announced meal: PumpMarks), each with
        // its look; never a mute line (they quiet no alert)
        var (rowMarks, looks) = pumpChart is { } entries
            ? PumpMarks.Marks(marks, entries.Entries) : (marks, new Dictionary<string, MarkLook>());
        double? MuteUntil(GraphMark m) => looks.ContainsKey(m.Id) ? null : alerts.MuteUntil(m);
        bool Mutes(GraphMark m) => show.Has(m.K, MarkShow.Line) && MuteUntil(m) != null;
        List<GraphMark> shownMarks0 = !st.Treatments ? [] :
        [
            .. rowMarks.Where(m => m.T >= from && m.T <= end && show.Any(m.K)
                && (show.Has(m.K, MarkShow.Point)
                    || (show.Label(m.K) || looks.ContainsKey(m.Id)) && TreatmentMarks.HasAmount(m) || Mutes(m))),
        ];
        // the pump's parts stacked on the sensor badge, and the dent they take from the bottom part (`PumpDent`): a
        // pump card with badges keeps its marker lane, so the stack's room comes from the chart's size alone
        IReadOnlyList<PumpBadges.Item> badges =
            labels && pump != null ? PumpBadges.Items(pump.Parts, st.Words, st) : [];
        // the pump's alarms with an icon in the window: the treatment row is there for them too
        List<ChartAlarm> alarms = [.. pumpChart?.Alarms.Where(a => a.T >= from && a.T <= end) ?? []];
        var marked = shownMarks0.Any(m => show.Has(m.K, MarkShow.Point) || Mutes(m)) || alarms.Count > 0;
        // A chart too low for its line and the row of words under it (the iPhone's Lock Screen: 36 pt in all) keeps the
        // line: no hours, no amounts, no badges, no empty place either.
        var hasRow = area.Height - (3 + (marked || badges.Count > 0 ? 12 : 0)) * d - TextRow * t - strip >= MinPlot * d;
        IReadOnlyList<PumpBadges.Item> partItems = hasRow ? badges : [];
        var lane = marked || partItems.Count > 0;
        var dent = pump != null && labels && hasRow
            ? PumpDent.Of(
                partItems, minX: area.MinX, maxY: area.MaxY, lane1: 0, under: band ? under : null,
                sensor: sensor?.Label, d: d, ts: ts)
            : null;
        // The y range of the window (`YRange`); a scrolling surface animates it towards that and passes the current
        // one.
        var own = YRange(pts, b);
        double yMin = view?.Y?.LowerBound ?? own.LowerBound, yMax = view?.Y?.UpperBound ?? own.UpperBound;
        rec.Add("chart.y", null, $"{Num.Int(own.LowerBound)}-{Num.Int(own.UpperBound)}");
        var split = b.Tight < b.High;
        // The values on the right: low and high always, then very good, very low / very high and the extra lines,
        // each only where it doesn't touch one already written (in the plot from `top` to `plotBottom`).
        List<int> candidates = !labels ? [] :
        [
            .. new[] { b.Low, b.High }.Concat(split ? [b.Tight] : []).Concat([b.VeryLow, b.VeryHigh, b.ExtremelyHigh])
                .Concat(st.Lines).Where(v => v > yMin && v < yMax),
        ];
        List<(int V, double Y)> AxisValues(double top, double plotBottom)
        {
            var written = new List<(int V, double Y)>();
            foreach (var v in candidates)
            {
                var ly = plotBottom - (v - yMin) / (yMax - yMin) * (plotBottom - top);
                if (!written.Any(o => Math.Abs(o.Y - ly) < 12 * t)) written.Add((v, ly));
            }
            return written;
        }
        double ValuesW(IEnumerable<int> vs) =>
            vs.Select(v => Ink.Width(st.Unit.CardText(v), text)).DefaultIfEmpty(0).Max();
        // The plot's sides: the % column and the values column, each its widest drawn label + `SideGap` on each side.
        // Which values show depends on the plot's height, which depends (second treatment lane) on its width: start
        // from every candidate and settle on the values actually written (GlucoseGraph.kt).
        Geo GeoFor(double valW)
        {
            var (l, r) = PlotX(area.MinX, area.MaxX, st.Side && !tir.Empty, labels, d, pctLabelW, valW);
            double At(double s) => l + (s - from) / st.Window * (r - l);
            // an entry whose marker falls in the marker lane's dent is left out with its label (never moved off its
            // time)
            var shown = shownMarks0.Where(m => dent?.ClearOfLane(At(m.T), d) ?? true).ToList();
            var placed = shown.Count == 0 || !hasRow ? null : TreatmentMarks.Layout(
                shown, At, now, minX: area.MinX, maxX: area.MaxX, lanes: Lanes(area.Height, d), d: d,
                words: st.Words, show: show, textScale: ts, reserve: dent?.HourX, looks: looks);
            var second = placed?.TwoLanes == true ? TreatmentMarks.LaneH * t : 0;
            var row = hasRow && (labels || placed?.Labels.Count > 0);
            var y0 = area.MinY + 3 * d;
            var y1 = area.MaxY - (row ? TextRow * t : 0) - second;
            var floor = (lane ? y1 - 12 * d : y1) - strip;
            return new Geo(valW, l, r, placed, second, y0, y1, floor, AxisValues(y0, floor), shown);
        }
        var g = GeoFor(ValuesW(candidates));
        for (var i = 0; i < 3; i++)
        {
            var w = ValuesW(g.Values.Select(v => v.V));
            if (w == g.ValW) break;
            g = GeoFor(w);
        }
        double left = g.Left, right = g.Right, top = g.Top;
        var layout = g.Layout;
        var shownMarks = g.Marks;
        // A scrolling surface eases the plot's bottom (the treatment lane and the second label row come and go with the
        // marks in the window and the zoom) instead of letting the plot jump: `view.PlotInset` is the distance from the
        // area's bottom it draws at; the marker lane and the label rows follow it (GlucoseGraph.kt).
        var eased = view?.PlotInset != null;
        var plotBottom = view?.PlotInset is { } inset
            ? Math.Min(Math.Max(area.MaxY - inset, top + MinPlot * d), area.MaxY) : g.PlotBottom;
        var textRow = hasRow && (labels || layout?.Labels.Count > 0);
        var lane1 = !eased ? g.Lane1 : Math.Min(
            Math.Max(area.MaxY - (textRow ? TextRow * t : 0) - (lane ? 12 * d : 0) - strip - plotBottom, 0),
            TreatmentMarks.LaneH * t);
        var bottom = !eased ? g.Bottom : lane ? plotBottom + strip + 12 * d : plotBottom + strip;
        var values = plotBottom == g.PlotBottom ? g.Values : AxisValues(top, plotBottom);
        var pctCol = left - area.MinX;
        double X(double s) => left + (s - from) / st.Window * (right - left);
        rec.Add("chart", area, $"{(int)(st.Window / 3600)}h");
        if (end < now) rec.Add("chart.window", null, $"{(int)((from - now) / 60)}m..{(int)((end - now) / 60)}m");
        if (right - left < MinPlot * d || plotBottom - top < MinPlot * d)
        {
            rec.Add("chart.tooSmall", area);
            if (sensor != null) rec.Add("chart.sensor", null, $"{sensor.Label} (no room)");
            return;
        }
        rec.Add("chart.plot", new Rect(left, top, right - left, plotBottom - top));
        // where the plot ends without easing (what a scrolling surface eases `view.PlotInset` towards)
        rec.Add("chart.plot.natural", new Rect(left, top, right - left, g.PlotBottom - top));
        if (lane1 > 0) rec.Add("chart.lane2");
        // The whole chart in one layer: the treatment labels' halos are erased from it (on any background). A little
        // wider than the area: a marker at the plot's edge may stick out.
        ctx.BeginTransparencyLayer(area.Inset(-6 * d, 0));

        double Y(double v) =>
            plotBottom - (Math.Min(Math.Max(v, yMin), yMax) - yMin) / (yMax - yMin) * (plotBottom - top);
        var sideW = st.Side && !tir.Empty ? Math.Min((right - left) * 0.26, 130 * d) : 0;

        // The in-range band across the whole plot; its very good part (low…tight) a little stronger, in its own colour.
        var tightTop = Y(split ? b.Tight : b.High);
        var bandDecor = pal.Decor < 1 ? 0.5 : 1;
        List<PumpBands.Row> rangeRows =
        [
            new(tightTop, Y(b.Low), pal.Tight,
                (split ? pal.Dark ? 0x2A : 0x24 : pal.Dark ? 0x1E : 0x18) / 255.0 * bandDecor),
        ];
        if (split)
            rangeRows.Add(new(Y(b.High), tightTop, pal.Target, (pal.Dark ? 0x16 : 0x14) / 255.0 * bandDecor));
        // a pump card's mode bands (docs/54 G4): on the range areas, the grid, and the marks over them
        IReadOnlyList<PumpBands.Drawn> modeBands = pumpChart == null ? [] : PumpBands.Layout(
            PumpBands.Resolve(pumpChart.States, st.PumpBands.Intersect(st.PumpLine).ToHashSet()), (long)from, (long)end,
            left, right, d, v =>
            {
                var at = ctx.ConvertToDeviceSpace(new Point(v, 0));
                return ctx.ConvertToUserSpace(new Point(Num.Rounded(at.X), at.Y)).X;
            });
        PumpBands.FillRows(ctx, rangeRows, modeBands, left, right, pal.Dark);
        if (modeBands.Count > 0)
            rec.Add("chart.pump.bands", null, string.Join(' ', modeBands.Select(m => m.Kind.Raw())));

        // Hour grid + labels: the user's step, or a longer one where labels would come closer than ~44 dp.
        var pxPerHour = (right - left) / (st.Window / 3600);
        // From a day up (a zoomed-out chart) the lines fall on midnights (every day, 2 or 3 days, a week: Mondays) and
        // the labels are dates; the steps are fixed to the calendar, not to the window, so they don't shift while the
        // chart scrolls. Labels a wider text needs further apart.
        var step = GridStep(pxPerHour, st.GridHours, t);
        var zone = TimeZoneInfo.Local;
        var hour = NextHour(from, zone);
        while (!OnStep(hour, step, zone)) hour = Later(hour, 3600, zone);
        ctx.SaveGState();
        ctx.SetStrokeColor(pal.Grid.A(pal.Decor));
        ctx.SetLineWidth(1 * d);
        ctx.SetLineDash(0, 2 * d, 3 * d);
        var lastLabelEnd = double.NegativeInfinity;
        var hoursNoted = false;
        // the sensor badge as drawn (at the chart's text size), with its erased outline, at the start of the hour row:
        // an hour label or a first-row treatment label the outline would cut into is left out (never a cut "…5u" for
        // 1.95u, #216)
        // (a pump card's: the dent's hour row, the badge stack's room)
        var badgeEnd = !labels || !hasRow ? null : dent != null ? dent.HourX
            : sensor != null ? area.MinX + SensorBadge.Width(sensor, SensorDp * t) + BadgeCut * d : (double?)null;
        while (hour.TimeIntervalSince1970 <= end)
        {
            var gx = X(hour.TimeIntervalSince1970);
            if (gx > left + sideW * 0.6)
            {
                if (st.GridHours > 0)
                {
                    // through the pump's area band too; a pause's band fades it
                    var gb = plotBottom + (band ? under.ShadeDp * d : 0);
                    var fade = PumpBands.GridFactor(gx, modeBands);
                    if (fade < 1) ctx.SetStrokeColor(pal.Grid.A(pal.Decor * fade));
                    ctx.StrokeLineSegments(new Point(gx, top), new Point(gx, gb));
                    if (fade < 1) ctx.SetStrokeColor(pal.Grid.A(pal.Decor));
                }
                if (labels && hasRow)
                {
                    var s = step >= 24 ? Clock.DayLabel(hour) : Clock.HourLabel(hour.Hour);
                    var tw = Ink.Width(s, text);
                    var lx = Math.Min(Math.Max(gx - tw / 2, left), right - tw);
                    // a label squeezed against the right edge would touch its neighbour; a treatment label wins
                    if (lx > lastLabelEnd + 6 * d && layout?.Blocks(lx - 3 * d, lx + tw + 3 * d) != true)
                    {
                        var at = area.MaxY - 2 * d - lane1;
                        var box = new Rect(lx, at - 10 * d * 0.72, tw, 10 * d * 0.72);
                        if (lx < badgeEnd)
                        {
                            // under the sensor badge (a stray "M" of "9 AM" was left beside "8d"): left out, as a
                            // treatment label leaves it out, and laid out as if drawn so the others stay where they are
                            rec.Add("chart.hour.covered", box, s);
                        }
                        else
                        {
                            Ink.Draw(ctx, s, lx, at, text, pal.InkSoft);
                            rec.Add("time.text", box, s);
                            if (!hoursNoted) rec.Add("chart.hours");
                            hoursNoted = true;
                        }
                        lastLabelEnd = lx + tw;
                    }
                }
            }
            if (step >= 24)
                do hour = NextDay(hour, zone); while (!OnStep(hour, step, zone));
            else
                hour = Later(hour, step * 3600, zone);
        }
        ctx.RestoreGState();
        if (labels && !hoursNoted) rec.Add("chart.hours", null, "(no room)");
        // The values on the right (AxisValues), left-aligned `SideGap` after the plot; the widest ends `SideGap` before
        // the area's edge.
        foreach (var (v, ly) in values)
        {
            var s = st.Unit.CardText(v);
            double at = ly + 10 * t / 3, w = Ink.Width(s, text);
            Ink.Draw(ctx, s, right + SideGap * d, at, text, pal.InkSoft);
            // the drawn label's box (LayoutTests checks the column's gaps against it: layout/rules.json "gaps")
            rec.Add("chart.values.label", new Rect(right + SideGap * d, at - 10 * t * 0.72, w, 10 * t * 0.72), s);
        }
        if (values.Count > 0)
            rec.Add(
                "chart.values", new Rect(right, top, area.MaxX - right, plotBottom - top),
                string.Join(',', values.Select(v => v.V)) + " [w" + CardLayout.Dp(area.MaxX - right, d) + "]");

        PumpBands.DrawOver(
            ctx, modeBands, rows: rangeRows, left: left, top: top,
            floor: plotBottom + (band ? under.ShadeDp * d : 0), pal, d: d);

        // Everything the distribution cuts goes into one layer: the dashed level lines and the glucose line.
        ctx.BeginTransparencyLayer(area);
        // Very low / very high / extremely high: faint dashed lines where the y range reaches them. The user's lines
        // (100 by default) a little stronger, so they still show on the in-range band.
        ctx.SaveGState();
        ctx.SetLineWidth(1 * d);
        ctx.SetLineDash(0, 4 * d, 4 * d);
        void Levels(IEnumerable<int> vs, Color color)
        {
            ctx.SetStrokeColor(color);
            foreach (var v in vs)
                if (v > yMin && v < yMax) ctx.StrokeLineSegments(new Point(left, Y(v)), new Point(right, Y(v)));
        }
        Levels([b.VeryLow, b.VeryHigh, b.ExtremelyHigh], pal.Grid.A(pal.Decor));
        Levels(st.Lines, pal.InkSoft.A(0.4 * pal.Decor));
        ctx.RestoreGState();
        var shownLines = st.Lines.Where(v => v > yMin && v < yMax).ToList();
        if (shownLines.Count > 0) rec.Add("chart.lines", null, string.Join(',', shownLines));

        // The line: a dot per reading. Zoomed far out (more than `DensePerDp` readings per pt: days of 1-minute
        // readings) each 1 pt column draws one stroke from its lowest to its highest reading instead, split where it
        // crosses a band, in the band's colour (GlucoseGraph.kt).
        var spacing = pts.Count > 1 ? (right - left) / Math.Max(1, pts.Count) : 99;
        var r = Math.Min(Math.Max(spacing * 0.55, 1.3 * d), 2.2 * d);
        ctx.SetLineCap(LineCap.Round);
        var dense = pts.Count > DensePerDp * (right - left) / d;
        var first = 0;
        while (first < pts.Count && pts[first].T < from) first++;
        if (dense)
        {
            rec.Add("chart.line", null, "columns");
            ctx.SetLineWidth(1.2 * d);  // the columns just touch: an envelope, not bars
            int[] edges = [b.VeryLow, b.Low, b.Tight, b.High, b.VeryHigh, b.ExtremelyHigh];
            var k = first < pts.Count ? first : 0;
            while (k < pts.Count)
            {
                var col = Math.Floor((X(pts[k].T) - left) / d);
                int lo = pts[k].Sgv, hi = lo, j = k + 1;
                while (j < pts.Count && Math.Floor((X(pts[j].T) - left) / d) == col
                       && pts[j].T - pts[j - 1].T <= GlucoseStats.MaxGap)
                {
                    lo = Math.Min(lo, pts[j].Sgv);
                    hi = Math.Max(hi, pts[j].Sgv);
                    j++;
                }
                var cx = left + (col + 0.5) * d;
                // each piece between two limits in the colour of the values inside it (a limit itself belongs to the
                // range beyond it: Bands.Of)
                var a = lo;
                foreach (var e in edges)
                {
                    if (e <= a || e > hi) continue;
                    ctx.SetStrokeColor(pal.At(b, (a + e) / 2.0));
                    ctx.StrokeLineSegments(new Point(cx, Y(a)), new Point(cx, Y(e)));
                    a = e;
                }
                ctx.SetStrokeColor(pal.At(b, (a + hi) / 2.0));
                ctx.StrokeLineSegments(new Point(cx, Y(a)), new Point(cx, Y(hi)));
                k = j;
            }
        }
        // the segments between the dots in one layer (`DrawSegments`), the dots over them
        var firstDot = dense ? Math.Max(first, pts.Count - 1) : first;
        if (spacing > 5 * d)
        {
            var segs = new List<(Point A, Point B, Color C)>();
            for (var i = Math.Max(firstDot, 1); i < pts.Count; i++)
                if (pts[i].T - pts[i - 1].T <= GlucoseStats.MaxGap)
                    segs.Add((new Point(X(pts[i - 1].T), Y(pts[i - 1].Sgv)), new Point(X(pts[i].T), Y(pts[i].Sgv)),
                        pal.At(b, pts[i].Sgv)));
            DrawSegments(ctx, segs, 1.6 * d, area);
        }
        void Dot(double px, double py, double radius) =>
            ctx.FillEllipse(new Rect(px - radius, py - radius, 2 * radius, 2 * radius));
        for (var i = firstDot; i < pts.Count; i++)
        {
            double px = X(pts[i].T), py = Y(pts[i].Sgv);
            var c = pal.At(b, pts[i].Sgv);
            if (i == pts.Count - 1 && pts[i].T >= (latestT ?? double.NegativeInfinity))
            {
                // the gap around the latest dot: background-coloured, or (tinted) cut out of the lines and band below
                ctx.SaveGState();
                if (pal.Knockout) ctx.SetBlendMode(BlendMode.DestinationOut);
                ctx.SetFillColor(pal.Knockout ? Color.Hex(0) : pal.Bg);
                Dot(px, py, r + 2.6 * d);
                ctx.RestoreGState();
                ctx.SetFillColor(c);
                Dot(px, py, r + 1.4 * d);
            }
            else
            {
                ctx.SetFillColor(c);
                Dot(px, py, r);
            }
        }

        // The distribution: its outline erased from the lines (transparent surfaces have no background-colour stroke),
        // then its dots.
        var rows = sideW > 0
            ? ProfileRows(
                GlucoseStats.TimeAtLevel(pts, from, end, b, tir), b, pal, left, sideW, top, plotBottom, yMin, yMax, d)
            : [];
        if (rows.Count > 0)
        {
            ctx.SaveGState();
            ctx.SetBlendMode(BlendMode.DestinationOut);
            ctx.SetFillColor(Color.Hex(0));
            var h = (ProfileR + ProfileCut) * d;
            foreach (var row in rows)
                ctx.AddPath(DrawPath.RoundedRect(
                    new Rect(area.MinX, row.Cy - h, row.EndX + ProfileCut * d - area.MinX, 2 * h), h, h));
            ctx.FillPath();
            ctx.RestoreGState();
            // the outline as erased and the dots it surrounds (LayoutTests checks the margin: layout/rules.json
            // "distribution")
            double top0 = rows.Min(x => x.Cy), bottom0 = rows.Max(x => x.Cy), endX = rows.Max(x => x.EndX);
            rec.Add(
                "chart.distribution.cut",
                new Rect(area.MinX, top0 - h, endX + ProfileCut * d - area.MinX, bottom0 - top0 + 2 * h));
            rec.Add(
                "chart.distribution.dots",
                new Rect(left, top0 - ProfileR * d, endX - left, bottom0 - top0 + 2 * ProfileR * d));
        }
        ctx.EndTransparencyLayer();
        if (rows.Count > 0) rec.Add("chart.distribution", new Rect(left, top, sideW, plotBottom - top));
        foreach (var row in rows)
        {
            ctx.SetFillColor(row.Color);
            for (var k = 0; k < row.N; k++) Dot(left + ProfilePitch * d * (k + 0.5), row.Cy, ProfileR * d);
        }

        if (band && pump != null && pumpChart != null)
            PumpArea.Draw(
                ctx, card: pump, chart: pumpChart, from: (long)from, end: (long)end, left: left, right: right,
                plotBottom: plotBottom, valuesX: right + SideGap * d, areaRight: area.MaxX,
                axisBottom: values.Count == 0 ? null : values.Max(v => v.Y) + 10 * t / 3, pal, ground: over, d: d, t: t,
                under: under, line: st.PumpLine, words: st.Words, rec: rec, dentX: dent?.BandX);
        else if (pumpChart != null)
            rec.Add("chart.pump.band", null, "(no room)");

        // % per major band, centred on its band; a band too short for its label (often low, sometimes high) pushes
        // it outwards so the three never overlap, and it may hang a little past the plot.
        if (pctCol > 0)
        {
            var lh = 13 * t * 0.95;
            double[] c = [(top + Y(b.High)) / 2, (Y(b.High) + Y(b.Low)) / 2, (Y(b.Low) + plotBottom) / 2];
            c[0] = Math.Min(c[0], c[1] - lh);
            c[2] = Math.Max(c[2], c[1] + lh);
            c[0] = Math.Max(c[0], area.MinY + lh * 0.5);
            c[2] = Math.Min(c[2], area.MaxY - lh * 0.4);
            // over the badge stack the lowest label stays inside the plot (the others move up with it): none hangs
            // beside the stack's rows
            if (dent?.Rows.Count > 0)
            {
                var lim = plotBottom - 1 * d - 13 * t * 0.36;
                if (c[2] > lim)
                {
                    c[2] = lim;
                    c[1] = Math.Min(c[1], c[2] - lh);
                    c[0] = Math.Min(c[0], c[1] - lh);
                }
            }
            foreach (var (v, cy) in new[] { p.Above, p.In, p.Below }.Zip(c))
            {
                var s = $"{v}";
                var w = PctW(v);
                double x0 = left - SideGap * d - w, at = cy + 13 * t * 0.36;
                Ink.Draw(ctx, s, x0, at, pctBig, pal.Ink);
                Ink.Draw(ctx, "%", x0 + Ink.Width(s, pctBig), at, pctSmall, pal.InkSoft);
                // the drawn label's box (LayoutTests checks the column's gaps against it: layout/rules.json "gaps")
                rec.Add("chart.pct.label", new Rect(x0, at - 13 * t * 0.72, w, 13 * t * 0.72), s);
            }
            rec.Add(
                "chart.pct", new Rect(area.MinX, top, pctCol, plotBottom - top),
                $"{p.Below}/{p.In}/{p.Above} [w" + CardLayout.Dp(pctCol, d) + "]");
            // The crown over a perfect 100 (TirMark.Column), where it clears the label above.
            if (st.Crown && TirMarks.Column(tir))
            {
                double numW = Ink.Width("100", pctBig), cw = numW * 0.62;
                var foot = c[1] + 13 * t * (0.36 - 0.72) - 1.5 * d;
                if (foot - cw * Crown.H >= c[0] + 13 * t * 0.36 + 2 * d)
                {
                    Crown.Fill(
                        ctx, left - SideGap * d - Ink.Width("%", pctSmall) - numW / 2, foot, cw,
                        pal.Knockout ? Color.Hex(0xFFFFFF) : pal.Tight);
                    rec.Add("chart.pct.crown");
                }
                else rec.Add("chart.pct.crown", null, "(no room)");
            }
        }

        if (shownMarks.Count > 0)
        {
            var points = shownMarks.Count(
                m => m.K is "rapid" or "long" or "carbs" or "note" && show.Has(m.K, MarkShow.Point));
            rec.Add("chart.markers", null, $"{points}");
            // what each entry shows (layout/rules.json "marks": the same on every surface)
            rec.Add(
                "chart.marks", null,
                string.Join(' ', shownMarks.OrderBy(m => m.Id, StringComparer.Ordinal).Select(m =>
                    m.Id + ":" + string.Join('+', MarkShow.Parts(m.K).Where(part =>
                        show.Has(m.K, part) && (part != MarkShow.Line || MuteUntil(m) != null)
                        && (part != MarkShow.Amount && part != MarkShow.Time || TreatmentMarks.HasAmount(m)))))));
            foreach (var l in layout?.Labels ?? [])
            {
                var lb = l.Lane == 0 ? area.MaxY - lane1 : area.MaxY;
                rec.Add(
                    TreatmentMarks.Covered(l, badgeEnd) ? "chart.label.covered" : "chart.label",
                    new Rect(l.Left, lb - TextRow * t, l.W, TextRow * t), $"{l.Text} lane{l.Lane}");
            }
            TreatmentMarks.Draw(
                ctx, shownMarks, X, left, right, bottom, pal.Dark, d, layout, base0: area.MaxY - 2 * d - lane1,
                base1: area.MaxY - 2 * d, sep: pal.InkSoft, now: now, muteUntil: MuteUntil, show: show, textScale: ts,
                badgeEnd: badgeEnd, looks: looks, ride: pumpChart != null);
        }
        // the pump's alarm icons on the treatment row, clear of its markers (PumpMarks)
        if (alarms.Count > 0)
        {
            List<double> avoid =
            [
                .. shownMarks.Where(m => show.Has(m.K, MarkShow.Point) && !PumpMarks.Rides(m, shownMarks, looks))
                    .Select(m => X(m.T)),
            ];
            // an icon that would fall in the marker lane's dent is left out, like a marker there (PumpDent)
            var placed = PumpMarks.Place(alarms, s => X(s), left, right, avoid, d)
                .Where(a => dent?.ClearOfLane(a.X, d) ?? true).ToList();
            PumpMarks.Draw(ctx, placed, bottom - 5 * d, pal, d);
            rec.Add(
                "chart.pump.alarms", null,
                string.Join(' ', placed.Select(a => $"{a.Icon.Raw()}@{CardLayout.Dp(a.X - left, d)}")));
        }
        // The "Now" pill of a scrolled chart (the action pill, StatusBadge): top right in the plot, fading in and out
        // with `view.Now`; the surface makes its box (chart.now) clickable.
        if (view is { Now: > 0 })
        {
            var ph = NowPill * d;
            var look = StatusBadge.BackToNow(st.Words);
            var pw = StatusBadge.Width(look, ph);
            double px = right - pw - NowInset * d, py = top + NowInset * d;
            ctx.SaveGState();
            ctx.SetAlpha(Math.Min(Math.Max(view.Now, 0), 1));
            ctx.BeginTransparencyLayer(new Rect(px, py, pw, ph));
            StatusBadge.Draw(ctx, px, py, ph, maxW: pw, look, dark: pal.Dark, knockout: pal.Knockout);
            ctx.EndTransparencyLayer();
            ctx.RestoreGState();
            rec.Add("chart.now", new Rect(px, py, pw, ph), look.Text);
        }
        // The sensor life badge at the start of the hour labels' row, under the % column and the distribution (the
        // user, 2026-10-19/21), drawn last, over whatever passes under it: its outline is erased (`BadgeCut` around it)
        // from the treatment and hour labels, which are laid out as if it weren't there, so it never pushes a label
        // into a second row or makes anything jump while the chart scrolls (the user, 2026-10-22).
        if (sensor != null && labels && !hasRow)
            rec.Add("chart.sensor", null, $"{sensor.Label} (no room)");
        else if (sensor != null && labels)
        {
            var sy = SensorTop(area.MaxY, lane1, d, ts);
            var box = new Rect(area.MinX, sy, SensorWidth(sensor.Label, t), SensorDp * t);
            var cut = box.Inset(-BadgeCut * d, -BadgeCut * d);
            ctx.SaveGState();
            ctx.SetBlendMode(BlendMode.DestinationOut);
            ctx.SetFillColor(Color.Hex(0));
            ctx.Fill(DrawPath.RoundedRect(cut, cut.Height / 2, cut.Height / 2));
            ctx.RestoreGState();
            var drawnW = SensorBadge.Draw(ctx, area.MinX, sy, SensorDp * t, sensor, pal);
            rec.Add("chart.sensor", box, sensor.Label);
            // the badge as drawn (the font's width, not the room it keeps free): what an hour label may not touch
            rec.Add("chart.sensor.drawn", new Rect(area.MinX, sy, drawnW, SensorDp * t));
        }
        if (dent?.Rows.Count > 0)
            DrawStack(
                ctx, dent, area.MinX, lane1, plotBottom, laneTop: lane ? bottom - 12 * d : null, bottom, strip, pal,
                over, d, t, rec);
        ctx.EndTransparencyLayer();
    }

    /// <summary>The pump's badge stack (<see cref="PumpDent"/>), drawn last over the bottom part: the dent's notch in
    /// the band and the marker lane erased (whatever reached into it: grid lines, the floor line, a mute line), then
    /// each row with its erased outline. <c>chart.pump.badges</c> is the stack's box (the Pump page opens from it,
    /// S3).</summary>
    static void DrawStack(
        Canvas ctx, PumpDent dent, double minX, double lane1, double plotBottom, double? laneTop, double bottom,
        double strip, GraphPalette pal, PumpRgb ground, double d, double t, CardLayout rec)
    {
        double h = SensorDp * t, c = BadgeCut * d;
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.DestinationOut);
        ctx.SetFillColor(Color.Hex(0));
        if (dent.BandX is { } bx && strip > 0)
            ctx.Fill(new Rect(minX - 6 * d, plotBottom + 0.5 * d, bx - minX + 6 * d, strip));
        if (dent.LaneX is { } lx && laneTop is { } from)
            ctx.Fill(new Rect(minX - 6 * d, from, lx - minX + 6 * d, bottom - from));
        foreach (var row in dent.Rows)
        {
            var cut = new Rect(minX, row.Y - lane1, PumpBadges.Width(row.Item, h), h).Inset(-c, -c);
            ctx.Fill(DrawPath.RoundedRect(cut, cut.Height / 2, cut.Height / 2));
        }
        ctx.RestoreGState();
        Rect? all = null;
        foreach (var row in dent.Rows)
        {
            var y = row.Y - lane1;
            var box = new Rect(minX, y, PumpBadges.Draw(ctx, row.Item, minX, y, h, pal, ground), h);
            rec.Add("chart.pump.badge", box, row.Item.Text);
            all = all?.Union(box) ?? box;
        }
        string Part(string name, double? x) => x is { } v ? $" {name} {CardLayout.Dp(v - minX, d)}" : "";
        rec.Add(
            "chart.pump.badges", all,
            string.Join(" | ", dent.Rows.Select(r => r.Item.Text)) + $" [room {dent.Room}" + Part("band", dent.BandX)
            + Part("lane", dent.LaneX) + Part("hour", dent.HourX) + "]");
    }

    /// <summary>The longest window whose treatment marks get labels (layout/rules.json "treatmentLabels";
    /// GlucoseGraph.kt <c>LABELS_MAX_S</c>).</summary>
    public const double LabelsMaxS = 24 * 3600;

    /// <summary>Readings per pt of plot from which the line is drawn as columns (GlucoseGraph.kt <c>DENSE_PER_DP</c>).
    /// </summary>
    public const double DensePerDp = 6;

    /// <summary>The glucose line's strength between its dots (the whole line one layer).</summary>
    public const double LineAlpha = 0.75;

    /// <summary>The line between the dots: each segment (from, to, colour) round-capped, all in one layer at <see
    /// cref="LineAlpha"/>, opaque inside, so where two meet at a sharp peak or one crosses a dot nothing adds up to a
    /// darker spot.</summary>
    public static void DrawSegments(
        Canvas ctx, IReadOnlyList<(Point A, Point B, Color C)> segs, double width, Rect room)
    {
        if (segs.Count == 0) return;
        ctx.OneLayer(LineAlpha, room, () =>
        {
            ctx.SaveGState();
            ctx.SetLineWidth(width);
            ctx.SetLineCap(LineCap.Round);
            foreach (var (a, b, c) in segs)
            {
                ctx.SetStrokeColor(c);
                ctx.StrokeLineSegments(a, b);
            }
            ctx.RestoreGState();
        });
    }

    static readonly int[] Steps = [1, 2, 3, 4, 6, 12, 24, 48, 72, 168];

    /// <summary>The step (hours) between the vertical lines and their labels: the user's step at least, else the first
    /// whose labels are ≥ 44 pt apart: 1, 2, 3, 4, 6, 12 h, then 1, 2, 3 days, a week (GlucoseGraph.kt
    /// <c>gridStep</c>). </summary>
    public static int GridStep(double pxPerHour, int gridHours, double d)
    {
        foreach (var s in Steps)
            if (s >= gridHours && s * pxPerHour >= 44 * d) return s;
        return 168;
    }

    /// <summary>Is <paramref name="t"/> (on the hour) a line of <paramref name="step"/>? Hours: the hour divides by it;
    /// days: a midnight whose day number divides by the step in days, a Monday (a week).</summary>
    public static bool OnStep(DateTimeOffset t, int step, TimeZoneInfo zone)
    {
        var local = TimeZoneInfo.ConvertTime(t, zone);
        if (step < 24) return local.Hour % step == 0;
        if (local.Hour != 0) return false;
        if (step == 168) return local.DayOfWeek == DayOfWeek.Monday;
        if (step > 24)
        {
            var day = Math.Floor((local.ToUnixTimeSeconds() + local.Offset.TotalSeconds) / 86400);
            return (int)day % (step / 24) == 0;
        }
        return true;
    }

    /// <summary><paramref name="t"/> <paramref name="s"/> seconds later, on <paramref name="zone"/>'s clock.</summary>
    static DateTimeOffset Later(DateTimeOffset t, int s, TimeZoneInfo zone) =>
        TimeZoneInfo.ConvertTime(t.AddingTimeInterval(s), zone);

    /// <summary>The first whole hour of <paramref name="zone"/>'s clock after <paramref name="t"/> (epoch s).</summary>
    static DateTimeOffset NextHour(double t, TimeZoneInfo zone)
    {
        var local = TimeZoneInfo.ConvertTime(DateTimeOffset.FromTimeIntervalSince1970(t), zone);
        return Later(local.AddTicks(-(local.TimeOfDay.Ticks % TimeSpan.TicksPerHour)), 3600, zone);
    }

    /// <summary>The same clock time the next day.</summary>
    static DateTimeOffset NextDay(DateTimeOffset t, TimeZoneInfo zone) =>
        zone.Moments(TimeZoneInfo.ConvertTime(t, zone).DateTime.AddDays(1))[0];

    /// <summary>The outline erased around the sensor badge (pt; GlucoseGraph.kt <c>BADGE_CUT_DP</c>).</summary>
    public const double BadgeCut = 2;

    /// <summary>The Now pill's height and its distance from the plot's top-right corner (pt; GlucoseGraph.kt
    /// <c>NOW_PILL_DP</c>, <c>NOW_INSET_DP</c>).</summary>
    public const double NowPill = 22, NowInset = 4;

    /// <summary>The y range (mg/dL) of a window with the readings <paramref name="pts"/> in it: it always reaches the
    /// very low / very high limits, so their lines always show, and every reading with a margin. The user's own lines
    /// don't change it: one outside the range isn't drawn. GlucoseGraph.kt <c>yRange</c>.</summary>
    public static ClosedRange YRange(IReadOnlyList<GraphReading> pts, Bands b)
    {
        int lo = b.Low, hi = b.High;
        for (var i = 0; i < pts.Count; i++)
        {
            var v = pts[i].Sgv;
            lo = i == 0 ? v : Math.Min(lo, v);
            hi = i == 0 ? v : Math.Max(hi, v);
        }
        return new ClosedRange(
            Math.Max(GlucoseStats.MinMg, Math.Min(Math.Min(b.Low - 22, b.VeryLow - 6), lo - 6)),
            Math.Min(GlucoseStats.MaxMg, Math.Max(Math.Max(b.High + 40, b.VeryHigh + 8), hi + 8)));
    }

    /// <summary>Height of the sensor badge in the hour-label row (GlucoseGraph.kt <c>SENSOR_DP</c>).</summary>
    public const double SensorDp = 10;

    /// <summary>The top of the sensor badge (at the chart's left edge, <see cref="SensorDp"/> tall) in a chart ending
    /// at
    /// <paramref name="bottom"/> with <paramref name="lane1"/> of second label lane: centred on the hour labels'
    /// x-height (GlucoseGraph.kt <c>sensorTop</c>; contracts/graph/place). <paramref name="textScale"/> = the chart's
    /// text scale (<see cref="TextScale"/>).</summary>
    public static double SensorTop(double bottom, double lane1, double d, double textScale = 1) =>
        bottom - 2 * d - lane1 - (3.6 + SensorDp / 2) * d * textScale;

    /// <summary>The badge's width in the <see cref="TextModel"/>: the room kept free of treatment labels
    /// (GlucoseGraph.kt <c>sensorWidth</c>); <paramref name="d"/> = pt per dp of text.</summary>
    public static double SensorWidth(string label, double d) =>
        SensorDp * d * 1.3 + TextModel.Width(label, SensorDp * d * 0.95);

    /// <summary>The plot's left and right edge in <paramref name="areaLeft"/>…<paramref name="areaRight"/>
    /// (GlucoseGraph.kt <c>plotX</c>): the % column (<paramref name="pct"/>: time in range shown and with data; only
    /// from <see cref="PctMinWidth"/>) and the values on the right (<paramref name="labels"/>). Each column is its
    /// widest label actually drawn (<paramref name="pctW"/>, <paramref name="valW"/>: measured with the fonts that draw
    /// them) plus <see cref="SideGap"/> on each side, whatever the surface, size or font (the user, 2026-10-21: "it
    /// should depend on the longest text width"; the TextModel's worst-case widths had left extra margin beside the
    /// labels). </summary>
    public static (double Left, double Right) PlotX(
        double areaLeft, double areaRight, bool pct, bool labels, double d, double pctW, double valW)
    {
        var pctCol = pct && labels && areaRight - areaLeft >= PctMinWidth * d ? pctW + 2 * SideGap * d : 0;
        return (areaLeft + pctCol, areaRight - (labels ? valW + 2 * SideGap * d : 0));
    }

    /// <summary>The side columns' margin (pt) on each side of their widest label: one constant (layout/rules.json
    /// "gaps"; GlucoseGraph.kt <c>SIDE_GAP_DP</c>).</summary>
    public const double SideGap = 3;

    /// <summary>Treatment label lanes for a chart <paramref name="h"/> tall: a second one from
    /// <see cref="TreatmentMarks.TwoLanesH"/>.</summary>
    public static int Lanes(double h, double d) => h >= TreatmentMarks.TwoLanesH * d ? 2 : 1;

    /// <summary>The distribution's dots: rows <see cref="ProfilePitch"/> apart, dots of radius <see cref="ProfileR"/>;
    /// the outline erased around them is <see cref="ProfileCut"/> wider (the user, 2026-10-21: "more outline so it
    /// masks out more of the content behind"; was 1.6). The same numbers as layout/rules.json "distribution"
    /// (LayoutTests, Android CardLayoutTest).</summary>
    public const double ProfilePitch = 3.6, ProfileR = 1.35, ProfileCut = 3;

    /// <summary>One row of the distribution: <c>N</c> dots centred on <c>Cy</c>, the last one ending at <c>EndX</c>.
    /// </summary>
    readonly record struct ProfileRow(double Cy, int N, Color Color, double EndX);

    static List<ProfileRow> ProfileRows(
        IReadOnlyList<double> prof, Bands b, GraphPalette pal, double left, double sideW, double top, double bottom,
        double yMin, double yMax, double d)
    {
        var pxPerMg = (bottom - top) / (yMax - yMin);
        double MassBetween(double g0, double g1)
        {
            var s = 0.0;
            for (var g = (int)Math.Floor(g0); g < g1; g++)
            {
                var k = g - GlucoseStats.MinMg;
                var overlap = Math.Min(g + 1, g1) - Math.Max(g, g0);
                if (k >= 0 && k < prof.Count && overlap > 0) s += prof[k] * overlap;
            }
            return s;
        }
        // Rows of dots the size of the line's; dots per row ∝ the row's share of time.
        double pitch = ProfilePitch * d, r = ProfileR * d;
        var rows = (int)((bottom - top) / pitch);
        if (rows <= 0) return [];
        var mass = new double[rows];
        for (var i = 0; i < rows; i++)
        {
            var yb = bottom - i * pitch;
            mass[i] = MassBetween(yMin + (bottom - yb) / pxPerMg, yMin + (bottom - yb + pitch) / pxPerMg);
        }
        var peak = mass.Max();
        if (peak <= 0) return [];
        var maxDots = (int)Math.Floor(sideW * 0.9 / pitch);
        var made = new List<ProfileRow>();
        for (var i = 0; i < rows; i++)
        {
            var n = Num.Int(mass[i] / peak * maxDots);
            if (n == 0 && mass[i] > peak * 0.004) n = 1;
            if (n <= 0) continue;
            var cy = bottom - i * pitch - pitch / 2;
            made.Add(new ProfileRow(
                cy, n, pal.At(b, yMin + (bottom - cy) / pxPerMg), left + pitch / 2 + (n - 1) * pitch + r));
        }
        return made;
    }

    /// <summary>Three shares as whole percentages adding up to 100 (largest remainder). The middle one (in range) is
    /// 100 only when the others are nothing: that 100 wears the crown (<c>TirMark.Column</c>).</summary>
    public static (int Below, int In, int Above) Pct3(double a, double b, double c)
    {
        double[] raw = [a * 100, b * 100, c * 100];
        var total = raw.Sum();
        if (total <= 0) return (0, 0, 0);
        int[] whole = [.. raw.Select(x => (int)Math.Floor(x))];
        var rest = Num.Int(total) - whole.Sum();
        foreach (var i in Enumerable.Range(0, 3).OrderByDescending(i => raw[i] - whole[i]).ToArray())
        {
            if (rest <= 0) break;
            whole[i]++;
            rest--;
        }
        if (whole[1] == 100 && (a > 0 || c > 0))
        {
            whole[1]--;
            whole[a >= c ? 0 : 2]++;
        }
        return (whole[0], whole[1], whole[2]);
    }
}
