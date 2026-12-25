// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>A translucent element reads as one even layer: drawn on a transparent canvas, no pixel is more opaque than
/// the element's own strength (where two of its pieces overlap they would add up to a darker patch: double opacity).
/// And the symbols sit centred by their ink, not their padded box. (Android: OneLayerTest.)</summary>
public class OneLayerTests
{
    const double Scale = 3;
    static readonly Color Black = Color.Hex(0);

    static SKBitmap Drawn(double w, double h, Action<Canvas> draw) => Pixels.Canvas(w, h, Scale, draw);

    /// <summary>At most <paramref name="a"/> (0–1) plus rounding.</summary>
    static int Limit(double a) => Num.Int(a * 255) + 2;

    static GlucoseMetrics Metrics(double tir) => new(
        new TimeInRange(Tight: tir * 0.6, Target: tir * 0.4, High: 1 - tir, Coverage: 1), Mean: 150, Sd: 75,
        Readings: 2000);

    static SlotItem Ring(double tir, double emphasis) =>
        new SlotItem.Metric(new RingSpec(14 * 86400), Metrics(tir), emphasis);

    [Theory, InlineData(false), InlineData(true)]
    public void FadedGaugeIsOneLayer(bool dark)
    {
        var item = new SlotItem.Metric(new RingSpec(14 * 86400, Kind: SlotKind.Cv), Metrics(0.7), 0.55);
        using var img = Drawn(120, 120, ctx => Slots.Draw(
            ctx, item, center: new Point(60, 60), radius: 40, now: 0, GraphPalette.Of(dark), d: 1,
            unit: GlucoseUnit.Mgdl, words: CardWords.En));
        // the arc over the track, the goal tick over both
        Assert.InRange(img.MaxAlpha(), 1, Limit(0.55));
    }

    [Theory, InlineData(false), InlineData(true)]
    public void FadedLaurelsAndFlowersAreOneLayer(bool dark)
    {
        const double r = 30;
        // two laurelled rings 2.5 r apart: their merged sides' stems touch, the leaves cross
        int Max(params SlotItem[] items)
        {
            using var img = Drawn(260, 120, ctx => Slots.DrawUnder(
                ctx, items, cx: [90, 90 + 2.5 * r], cy: 60, radius: r, GraphPalette.Of(dark)));
            return img.MaxAlpha();
        }
        foreach (var tir in new[] { 0.92, 0.97, 0.95 })  // laurels alone; a flower (centre piece); lavender
            Assert.InRange(Max(Ring(tir, 0.55), Ring(tir, 0.55)), 1, Limit(0.55));
        // a 0.55 ring beside a 0.35 one: where they meet the stronger shows, never the two added
        Assert.InRange(Max(Ring(0.97, 0.55), Ring(0.97, 0.35)), 1, Limit(0.55));
    }

    [Theory, InlineData(false), InlineData(true)]
    public void MuteLinesAreOneLayer(bool dark)
    {
        const double now = 10_000;
        // two insulin mutes on one y, both still running (their chevrons on one another), a carbs mute that is over
        // (its tick crosses the insulin line's cap), all lines without the markers
        GraphMark[] marks = [new(now - 900, "rapid", 2), new(now - 600, "rapid", 1), new(now - 950, "carbs", 30)];
        var show = MarkShow.Kinds.Aggregate(MarkShow.All, (m, k) => m.With(k, MarkShow.Point, false));
        using var img = Drawn(200, 40, ctx => TreatmentMarks.Draw(
            ctx, marks, t => 10 + (t - (now - 1000)) / 1000 * 180, left: 10, right: 190, bottom: 30, dark: dark, d: 1,
            layout: null, base0: 0, base1: 0, sep: Black, now: now,
            muteUntil: m => m.K == "carbs" ? now - 100 : now + 600, show: show));
        Assert.InRange(img.MaxAlpha(), 1, Limit(TreatmentMarks.MuteAlpha));
    }

    [Fact]
    public void SparklineFadesAsOneLayer()
    {
        // a zigzag far above the window: its runs squeezed into the fading band, many joints there
        const double now = 100_000;
        var readings = Enumerable.Range(0, 36)
            .Select(i => new GraphReading(now - i * 300, i < 3 ? 140 : i % 2 == 0 ? 330 : 260)).ToList();
        using var img = GlucoseCard.Sparkline(
            readings, now, new Bands(), rate: null, stale: false, ink: Black.A(0.85), dot: Black.A(0.0), ray: false,
            scale: Scale);
        Assert.NotNull(img);
        static double Fade(double y)
        {
            var past = Math.Max(Math.Max(Spark.Top - y, y - (Spark.Top + Spark.H)), 0) / Spark.Band;
            return Math.Max(0.15, past <= 0 ? 1 : past <= 0.5 ? 1 - 1.1 * past : 0.45 - 0.6 * (past - 0.5));
        }
        // the rows past the box (no range band there): never more than the band's fade at that height
        var seen = 0;
        for (var row = 0; row < img.Height; row++)
        {
            double y0 = row / Scale, y1 = (row + 1) / Scale;
            if (y1 > Spark.Top && y0 < Spark.Top + Spark.H) continue;
            var a = Enumerable.Range(0, img.Width).Max(x => (int)img.Alpha(x, row));
            if (a == 0) continue;
            seen++;
            Assert.True(a <= Limit(0.85 * Math.Max(Fade(y0), Fade(y1))), $"row {row}: {a}");
        }
        Assert.True(seen > 0);
    }

    [Theory, InlineData(false), InlineData(true)]
    public void GlucoseLineIsOneLayer(bool dark)
    {
        var pal = GraphPalette.Of(dark);
        // a sharp peak (the round caps overlap past the dot) and a change of band (a segment over the previous one)
        Point[] p = [new(20, 100), new(30, 10), new(40, 100), new(80, 60)];
        using var img = Drawn(120, 120, ctx => GlucoseGraph.DrawSegments(
            ctx, [(p[0], p[1], pal.High), (p[1], p[2], pal.High), (p[2], p[3], pal.Tight)], 1.6 * 3,
            new Rect(0, 0, 120, 120)));
        Assert.InRange(img.MaxAlpha(), 1, Limit(GlucoseGraph.LineAlpha));
    }

    /// <summary>The middle of the box of what is drawn, in points: at (30, 30).</summary>
    static void Centred(string name, Action<Canvas> draw)
    {
        using var img = Drawn(60, 60, draw);
        var ink = img.Ink(96);
        Assert.True(ink != null, $"{name}: nothing drawn");
        var x = (ink.Value.MinX + ink.Value.MaxX + 1) / 2.0 / Scale;
        var y = (ink.Value.MinY + ink.Value.MaxY + 1) / 2.0 / Scale;
        Assert.True(Math.Abs(x - 30) <= 0.5 && Math.Abs(y - 30) <= 0.5, $"{name} at {x}, {y}");
    }

    [Fact]
    public void SymbolsAreCentredByTheirInk()
    {
        // the "Now" pill's arrow, a mark centred on its point
        Centred("now", ctx => TreatmentMarks.Marker(ctx, "now", 30, 30, 10, Black));
        // the mute pills' bells in their squares
        foreach (var off in new[] { false, true })
            Centred($"bell off {off}", ctx => StatusBadge.Bell(ctx, 10, 10, 40, Black, off: off));
        // the card's symbols in their boxes
        foreach (var name in new[] { GlucoseLook.NoReadingsSymbol, "flag.checkered", "arrow.right" })
            Centred(name, ctx => SensorBadge.Symbol(ctx, name, new Rect(10, 10, 40, 40), 24, Black));
    }

    [Fact]
    public void TranslucentSymbolIsOneEvenTint()
    {
        // a tint under full strength fades the symbol as a whole: no pixel stronger than the tint
        using var img = Drawn(60, 60, ctx => SensorBadge.Symbol(
            ctx, "flag.checkered", new Rect(10, 10, 40, 40), 30, new Color(0.9, 0.2, 0.2, 0.5)));
        Assert.InRange(img.MaxAlpha(), Limit(0.5) - 4, Limit(0.5));
    }
}
