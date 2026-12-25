// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The sparkline (#219): Sukrara Aura's rules (contracts/watchface/aura/SPEC.md §6.5) at the menu bar's size:
/// the logarithmic axis, the fixed scale, the framed / panned window, the squeeze and fade, the gaps. The rules themselves
/// are contracts/graph/mini/mini.json, the file the Mac's and Android's tests run too.</summary>
public class SparklineTests
{
    const double Now = 1_800_000_000;
    /// <summary>How near the file's numbers are.</summary>
    const double Near = 0.0002;

    static readonly Json file = GraphFixtures.Object("mini/mini.json");

    static List<double[]> Rows(Json o, string key) =>
        [.. o[key]!.Value.EnumerateArray().Select(r => r.EnumerateArray().Select(n => n.GetDouble()).ToArray())];

    /// <summary><paramref name="y"/> (in the box's shares, 0 = its top) squeezed, and the strength there.</summary>
    static (double Y, double Strength) Squeezed(double y)
    {
        var (at, alpha) = Spark.Squeeze(Spark.Top + y * Spark.H);
        return ((at - Spark.Top) / Spark.H, alpha);
    }

    [Fact]
    public void TheBoxIsTheContracts()
    {
        var box = file.Child("box");
        Assert.Equal(Spark.Span, box.Number("span")!.Value, 1e-9);
        Assert.Equal(Spark.MaxAge, box.Number("maxAge"));
        Assert.Equal(Spark.Step, box.Number("step"));
        Assert.Equal(Spark.Tolerance, box.Number("tolerance"));
        Assert.Equal([Spark.Band, Spark.H], PumpFixture.Numbers(box["band"])!);
    }

    [Fact]
    public void TheAxisAndTheSqueezeAreTheContracts()
    {
        var (axis, squeeze) = (Rows(file, "axis"), Rows(file, "squeeze"));
        Assert.True(axis.Count >= 6 && squeeze.Count >= 9);
        foreach (var r in axis) Assert.Equal(r[1], Spark.X(r[0]) / Spark.W, Near);
        foreach (var r in squeeze)
        {
            var (y, strength) = Squeezed(r[0]);
            Assert.Equal(r[1], y, Near);
            Assert.Equal(r[2], strength, Near);
        }
    }

    [Fact]
    public void TheCasesAreTheContracts() => GraphFixtures.Each("mini/mini.json", c =>
    {
        var (age, every) = (c.Number("age")!.Value, c.Number("every") ?? 5);
        List<GraphReading> readings =
        [
            .. c["values"]!.Value.EnumerateArray()
                .Select((v, i) => (V: v, T: Now - (age + i * every) * 60))
                .Where(x => x.V.ValueKind == JsonValueKind.Number)
                .Select(x => new GraphReading(x.T, x.V.GetDouble())),
        ];
        var series = Spark.Series(readings, Now);
        var mid = Spark.Mid(series, c.Number("low") ?? 70, c.Number("high") ?? 180);
        if (c["expect"] is not { ValueKind: JsonValueKind.Object })
        {
            Assert.Null(mid);
            return;
        }
        Assert.Equal(c.Expect.Number("steps"), series.Count);
        var oldest = (Now - readings.Min(r => r.T)) / 60;
        Assert.Equal(
            PumpFixture.Numbers(c.Expect["missed"])!, series.Where(p => p.V == null && p.Age <= oldest).Select(p => p.Age));
        Assert.NotNull(mid);
        Assert.Equal(c.Expect.Number("mid")!.Value, mid.Value, Near);
        var points = Rows(c.Expect, "points");
        Assert.NotEmpty(points);
        foreach (var p in points)
        {
            Assert.Equal(p[1], series.First(s => s.Age == p[0]).V);
            Assert.Equal(p[2], Spark.X(p[0]) / Spark.W, Near);
            var (y, strength) = Squeezed((Spark.Y0(p[1], mid.Value) - Spark.Top) / Spark.H);
            Assert.Equal(p[3], y, Near);
            Assert.Equal(p[4], strength, Near);
        }
    });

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
