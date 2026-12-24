// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Graph.Tests;

/// <summary>The sparkline (#219): Sukrara Aura's rules (contracts/watchface/aura/SPEC.md §6.5) at the menu bar's size:
/// the logarithmic axis, the fixed scale, the framed / panned window, the squeeze and fade, the gaps.</summary>
public class SparklineTests
{
    const double Now = 1_800_000_000;

    static List<GraphReading> Readings(IEnumerable<double?> values, double ageOfNewest = 1) =>
        [.. values.Select((v, i) => v is { } x ? new GraphReading(Now - (ageOfNewest + 5 * i) * 60, x) : null)
            .OfType<GraphReading>()];

    [Fact]
    public void TheAxisIsLogarithmicAndEndsAtNow()
    {
        Assert.Equal(Spark.W, Spark.X(0), 1e-9);
        Assert.Equal(0, Spark.X(180), 1e-9);
        // the last hour takes about two thirds of the box, the newest 10 min about a quarter
        Assert.Equal(Math.Log(7) / Math.Log(19), (Spark.W - Spark.X(60)) / Spark.W, 1e-9);
        Assert.Equal(Math.Log(2) / Math.Log(19), (Spark.W - Spark.X(10)) / Spark.W, 1e-9);
    }

    [Fact]
    public void AMissedReadingIsAGapAndTheSeriesStopsAt3Hours()
    {
        var s = Spark.Series(Readings([120, null, 118, 117]), Now);
        Assert.Equal(36, s.Count);  // ages 1, 6, … 176
        Assert.Equal([120, null, 118], s.Take(3).Select(p => p.V));
        Assert.True(s[^1].Age <= Spark.MaxAge);
    }

    [Fact]
    public void TheWindowFramesTheRangeWhenTheHourFits() =>
        Assert.Equal(125, Spark.Mid(Spark.Series(Readings(Enumerable.Repeat<double?>(110, 13)), Now), 70, 180));

    [Fact]
    public void TheWindowPansOnTheHourAndKeepsTheNewestInside()
    {
        // a rise to 300: the hour 240…300 doesn't fit with 70–180 in a 140 mg/dL window
        var s = Spark.Series(Readings(Enumerable.Range(0, 13).Select(i => (double?)(300 - 5 * i))), Now);
        var mid = Spark.Mid(s, 70, 180)!.Value;
        Assert.Equal(270, mid, 1e-9);
        Assert.InRange(Spark.Y0(300, mid), Spark.Top, Spark.Top + Spark.H);
    }

    /// <summary>A slope means the same speed whatever the values: the scale never changes.</summary>
    [Fact]
    public void TheScaleIsFixed()
    {
        Assert.Equal(10 * Spark.PerMgdl, Spark.Y0(100, 125) - Spark.Y0(110, 125), 1e-9);
        Assert.Equal(140, Spark.Span, 1e-9);
    }

    [Fact]
    public void OverflowFadesInsteadOfBeingCut()
    {
        Assert.Equal((Spark.Top + 3, 1), Spark.Squeeze(Spark.Top + 3));
        var far = Spark.Squeeze(Spark.Top - 100);
        Assert.InRange(far.Y, Spark.Top - Spark.Band, Spark.Top - 1);
        Assert.Equal(0.15, far.Alpha, 0.01);
        Assert.True(Spark.Squeeze(Spark.Top + Spark.H + 100).Y <= Spark.Top + Spark.H + Spark.Band);
        // the y0 whose squeeze lands halfway into the band: 0.45
        var half = Spark.Squeeze(Spark.Top + Spark.Band * Math.Log(1 - 0.5));
        Assert.Equal(Spark.Top - Spark.Band * 0.5, half.Y, 1e-9);
        Assert.Equal(0.45, half.Alpha, 1e-9);
    }

    [Fact]
    public void DrawsOnlyWithAReadingInTheLast3Hours()
    {
        var ink = Color.Hex(0);
        using var fresh = GlucoseCard.Sparkline(
            Readings([120, 118, null, 115]), Now, new Bands(), rate: 0.5, stale: false, ink, dot: ink);
        Assert.Equal((int)(GlucoseCard.SparkSize.Width * 2), fresh?.Width);
        // the end dot stands at the newest reading, near the box's right end
        Assert.InRange(fresh!.Ink(200)!.Value.MaxX / 2.0, Spark.X(1), Spark.Size.Width);
        Assert.Null(GlucoseCard.Sparkline(
            Readings([120], ageOfNewest: 200), Now, new Bands(), rate: null, stale: true, ink, dot: ink));
    }
}
