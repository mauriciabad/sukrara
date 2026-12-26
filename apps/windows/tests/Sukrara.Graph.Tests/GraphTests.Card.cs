// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

// GraphTests.swift's suites about the drawn card and its chart, over the shared graph fixtures (contracts/graph, README
// there): the same files Android's GraphFixtureTest runs, so every renderer decides every case the same way.

public class GlucoseCardTests
{
    const double Now = GraphFixtures.Now;

    [Fact]
    public void NoValueIsADashNotANumber()
    {
        Assert.Equal("—", GlucoseCard.NoValueText);
        Assert.False(int.TryParse(GlucoseCard.NoValueText, out _));
    }

    [Fact]
    public void NoReadingDrawsNoValue()
    {
        var st = CardSurface.Test.Style(new GraphConfig(), null, sensor: null);
        var lay = GraphFixtures.Lay(ctx => GlucoseCard.Draw(
            ctx, new Size(340, 196), [], [], Now, st, GraphPalette.Of(false), CardSurface.Test, CardPart.All));
        Assert.Empty(lay.All("value.number"));
        Assert.Equal("NONE", lay.First("value.none")?.Info);
    }
}

/// <summary>freshness.json as the card draws it (what <c>Freshness.Look</c> decides: <c>FreshnessFixtureTests</c>).
/// </summary>
public class CardFreshnessTests
{
    const double Now = GraphFixtures.Now;

    /// <summary>An hour of steady readings every minute before the newest one, at <paramref name="last"/>.</summary>
    static ValueList<GraphReading> HourTo(GraphReading last) =>
        [.. Enumerable.Range(1, 60).Reverse().Select(i => new GraphReading(last.T - i * 60, 120, 0)), last];

    static ValueList<GraphReading> Readings(Json c) => c.Number("age") is { } age && c.Number("sgv") is { } sgv
        ? HourTo(new GraphReading(Now - age, sgv, c.Number("rate"), Stale: c.Number("stale_s"))) : [];

    static CardLayout Draw(
        ValueList<GraphReading> readings, Size size, bool value, SensorInfo? sensor = null, bool dark = false) =>
        GraphFixtures.Lay(ctx => GlucoseCard.Draw(
            ctx, size, readings, [], Now,
            new CardStyle
            {
                Rings = [],
                Value = value,
                Sensor = sensor,
                SensorTime = !value && sensor != null,
                Bands = new Bands(),
            },
            GraphPalette.Of(dark), value ? CardSurface.Test : CardSurface.WidgetGraph, CardPart.All));

    static string Spoken(ValueList<GraphReading> readings, SensorInfo? sensor = null) => GlucoseCard.AccessibilityLabel(
        new CardData { Readings = readings, Sensor = sensor, Now = Now }, GlucoseUnit.Mgdl, CardSurface.WidgetGraph,
        new GraphConfig(), words: CardWords.En);

    /// <summary>The card draws what <c>Look</c> decided: the value (struck), the no-trend ring, the time, the chart.
    /// </summary>
    [Fact]
    public void Card() => GraphFixtures.Each("freshness/freshness.json", c =>
    {
        var e = c.Expect;
        string state = e.String("state")!, strike = e.Bool("strike") == true ? " struck" : "";
        bool ended = c.Bool("ended") == true, pastEnd = c.Bool("past_end") == true;
        var sensor = !ended && !pastEnd ? null : new SensorInfo(
            Now - 15 * 86400 - 3600, Now - 3600, Now - 15 * 86400, EndedAt: ended ? Now : null);
        var lay = Draw(Readings(c), new Size(360, 200), value: true, sensor, dark: true);
        switch (state)
        {
            case "value":
                Assert.Equal([e.String("text") + strike], lay.All("value.number").Select(x => x.Info));
                Assert.Equal(e.String("trend") == "none", lay.First("value.trend")?.Info == "ring");
                // the late time; a fresh value shows none (no "now" either: the PoC's look, #181)
                Assert.Equal(e.Bool("time") ?? false, lay.First("value.time") != null);
                // a sensor past its end (#343) or just ended (#3): the value with its pill
                if (e.Bool("ended") == true || e.Bool("past_end") == true)
                    Assert.StartsWith("sensor", lay.First("value.status")?.Info);
                break;
            case "no_readings": Assert.Equal("NO_READINGS", lay.First("value.none")?.Info); break;
            case "none": Assert.Equal("NONE", lay.First("value.none")?.Info); break;
            case "ended": Assert.NotNull(lay.First("value.ended")); break;
            default: Assert.Fail($"unknown state {state}"); break;
        }
        if (state != "ended") Assert.Equal(e.Bool("graph") ?? false, lay.First("chart") != null);
    });

    /// <summary>A card without a value (the graph widget) shows its data's age: the time label, the dimmed chart, the
    /// icon. </summary>
    [Fact]
    public void GraphOnly() => GraphFixtures.Each("freshness/freshness.json", c =>
    {
        var want = c.Expect.String("graph_only");
        var fr = Freshness.Of(c.Number("age"), c.Number("stale_s") ?? Freshness.StaleS);
        Assert.Equal(want, fr.AgeMark.RawValue);
        var readings = Readings(c);
        var lay = Draw(readings, new Size(332, 138), value: false);
        Assert.Equal(want is "none" or "face" ? null : want, lay.First("graph.age")?.Info);
        if (want == "face") Assert.NotNull(lay.First("value.none"));
        else Assert.NotNull(lay.First("chart"));
        // a screen reader says the same age (the time at every age)
        var spoken = Spoken(readings);
        Assert.True(spoken.StartsWith("Glucose:", StringComparison.Ordinal) == (want != "none"), spoken);
        Assert.True(spoken.Contains("old reading") == (want == "dimmed"), spoken);
    });

    static readonly Size[] widgets = [new(138, 138), new(332, 138), new(60, 60)];

    /// <summary>An ended sensor on a card without a value says "Sensor ended" with the flag over the chart, never the
    /// last reading's time (a gap), at every graph widget size; a screen reader says it too
    /// (GraphOnlyAgeTest.endedIsNeverAGap). </summary>
    [Fact]
    public void AnEndedSensorIsNeverAGap()
    {
        const double age = 4200;
        var readings = HourTo(new GraphReading(Now - age, 118, 0.2));
        var sensor = new SensorInfo(Now - 15 * 86400 - 3600, Now - 3600, Now - 15 * 86400);
        var last = Freshness.TimeText(Now - age, Now);
        foreach (var size in widgets)
        {
            var lay = Draw(readings, size, value: false, sensor);
            Assert.Equal((size, "ended"), (size, lay.First("graph.age")?.Info));
            Assert.DoesNotContain(lay.All("time.text"), t => t.Info == last);
        }
        Assert.StartsWith("Sensor ended. Replace sensor", Spoken(readings, sensor));
    }

    /// <summary>A new sensor warming up says so in the pill over the chart ("Warming up · 40m", "Almost ready" past the
    /// warm-up's end), never the previous sensor's last reading time (a gap) nor the countdown at the value's size
    /// (#27), at every graph widget size; a screen reader says it too (GraphOnlyAgeTest.warmupIsNeverAGap).</summary>
    [Fact]
    public void AWarmingUpSensorIsNeverAGap()
    {
        const double age = 7500;  // off the hour: a 24-hour hour label never equals the reading's time
        var readings = HourTo(new GraphReading(Now - age, 110, 0));
        var last = Freshness.TimeText(Now - age, Now);
        (SensorInfo, string, string)[] cases =
        [
            (new(Now - 1200, Now + 1_208_400, Now + 2400), "Warming up · 40m", "Sensor warming up, 40 min left. "),
            (new(Now - 3900, Now + 1_205_700, Now - 300), "Almost ready",
                "Sensor almost ready, waiting for the first reading. "),
        ];
        foreach (var (sensor, want, said) in cases)
        {
            foreach (var size in widgets)
            {
                var lay = Draw(readings, size, value: false, sensor);
                Assert.Equal((size, "warmup", want),
                    (size, lay.First("graph.age")?.Info, lay.First("graph.age.text")?.Info));
                Assert.DoesNotContain(lay.All("time.text"), t => t.Info == last);
                Assert.Empty(lay.All("value.warmup"));
                Assert.True(lay.First("graph.age")!.Box!.Value.Height <= 16 * 1.7, $"{size}: the pill's size");
            }
            Assert.StartsWith(said, Spoken(readings, sensor));
        }
    }

    /// <summary>The age pill never grows past the chart, however narrow the widget
    /// (GraphOnlyAgeTest.pillStaysInsideTheChart).</summary>
    [Theory]
    [InlineData(40)]
    [InlineData(60)]
    [InlineData(90)]
    [InlineData(140)]
    [InlineData(332)]
    public void AgePillStaysInsideTheChart(double w)
    {
        foreach (var age in new[] { 10.0, 400, 1500 })
        {
            var lay = Draw(HourTo(new GraphReading(Now - age, 118, 0.2)), new Size(w, 60), value: false);
            Rect chart = lay.First("chart")!.Box!.Value, pill = lay.First("graph.age")!.Box!.Value;
            Assert.True(
                pill.MinX >= chart.MinX - 0.01 && pill.MaxX <= chart.MaxX + 0.01,
                $"w={w} age={age}: {pill} in {chart}");
        }
    }
}

public class PlaceFixtureTests
{
    const double Now = GraphFixtures.Now;

    [Fact]
    public void RoomsKeptFreeOfLabels() => GraphFixtures.Each(
        Contracts.Object("graph/place/place.json").Array("rooms"), r =>
        {
            var label = r.String("label")!;
            Assert.True(
                Math.Abs(r.Number("room")!.Value - Num.Rounded(GlucoseGraph.SensorWidth(label, 1) * 10) / 10) <= 0.05,
                $"room {label}");
        });

    [Fact]
    public void SensorSpot() => GraphFixtures.Each("place/place.json", c =>
    {
        var card = c.Child("card");
        var st = new CardStyle
        {
            Graph = card.Bool("graph") == true ? new GraphStyle { AxisLabels = card.Bool("axisLabels") ?? true } : null,
            Value = card.Bool("value") ?? true,
            SensorTime = card.Bool("sensorTime") ?? true,
            Bands = new Bands(),
        };
        var latest = Now - (c.Number("age") ?? 60);
        var kind = c.String("sensor") ?? "none";
        var info = kind switch
        {
            "live" => new SensorInfo(Now - 2 * 86400, Now + 13 * 86400, Now - 2 * 86400 + 3600),
            "warmup" => new SensorInfo(Now - 600, Now + 15 * 86400 - 600, Now + 3000),
            "ended" or "past_end" => new SensorInfo(Now - 15 * 86400 - 3600, Now - 3600, Now - 15 * 86400),
            _ => null,
        };
        var look = SensorBadge.LookOf(info, now: Now, latest: kind == "warmup" ? null : latest, words: CardWords.En);
        Assert.Equal(
            c.Expect.String("spot"), GlucoseCard.SensorSpot(st, look, Freshness.Of(Now - latest)).RawValue);
        if (c.Child("chart").Number("h") is not { } h) return;
        var box = PumpFixture.Numbers(c.Expect["box"])!;
        Assert.Equal(3, box.Length);
        Assert.Equal(0, box[0]);
        Assert.Equal(box[1], GlucoseGraph.SensorTop(h, lane1: 0, d: 1), 0.05);
        Assert.Equal(GlucoseGraph.SensorDp, box[2], 0.05);
    });
}

/// <summary>contracts/graph/metrics/stored.json: a metric beside the value counts the stored days before the panel's
/// own (Android <c>GraphFixtureTest.storedMetrics</c>).</summary>
public class StoredMetricsFixtureTests
{
    const double Now = GraphFixtures.Now;

    [Fact]
    public void Window()
    {
        var held = Contracts.Object("graph/metrics/stored.json").Number("held")!.Value;
        GraphFixtures.Each("metrics", c =>
        {
            var all = new List<GraphReading>();
            foreach (var run in c.Array("readings").Select(r => PumpFixture.Numbers(r.Element)!))
                for (var t = run[0]; t < run[1]; t += run[2]) all.Add(new GraphReading(Now + t, run[3]));
            var chart = all.Where(r => r.T >= Now - held).ToList();
            var window = c.Number("window")!.Value;
            var config = new GraphConfig { Slots = [new RingSpec(window)] };
            var slots = SlotNumbers.Of(chart, Now, [config], all: () => all);
            var m = slots.Metrics(window, config.Bands.Sane());
            Assert.NotNull(m);
            var e = c.Expect;
            Assert.Equal(e.String("inRange"), ShareText.Whole(m.Tir.InRange));
            Assert.Equal(e.Number("coverage") ?? 0, m.Tir.Coverage, 0.001);
            Assert.Equal(e.Number("mean"), Num.Int(m.Mean));
            // the panel drawing the chart's readings takes them as they are
            Assert.Equal(chart.Count, slots.Counted);
        });
    }
}

/// <summary>The treatment amounts of the status fixtures (the status, badge and slot: the app's tests).</summary>
public class AmountFixtureTests
{
    [Fact]
    public void Amounts() => GraphFixtures.Each("status.json", c =>
    {
        var marks = GraphFixtures.Marks(c).ToDictionary(m => m.Id);
        var amounts = c.Expect.Child("amounts");
        foreach (var id in amounts.Keys)
            Assert.Equal(
                (id, amounts.String(id)), (id, TreatmentMarks.Amount(marks[id], CultureInfo.GetCultureInfo("en"))));
    });
}

/// <summary>contracts/graph/labels: where the treatment labels go.</summary>
public class LabelFixtureTests
{
    const double Now = GraphFixtures.Now;

    static double Half(double v) => Num.Rounded(v * 2) / 2;
    static bool Near(double? a, double b) => a is { } x && Math.Abs(x - b) <= 0.5;

    static IEnumerable<string> Ids(JsonElement? a) => a!.Value.EnumerateArray().Select(x => x.GetString()!);

    [Fact]
    public void Layout() => GraphFixtures.Each("labels", c =>
    {
        // the fixtures' own widths of the side columns' widest labels
        var file = Contracts.Object(c.Name.Split(": ")[0]);
        var chart = c.Child("chart");
        double w = chart.Number("w")!.Value, h = chart.Number("h")!.Value;
        var window = (c.Number("hours") ?? 12) * 3600;
        // a large system font: the labels and the side columns' widest labels grow, the geometry doesn't
        var scale = GlucoseGraph.TextScale(c.Number("fontScale") ?? 1);
        var (left, right) = GlucoseGraph.PlotX(
            0, w, pct: c.Bool("pct") ?? true, labels: true, d: 1, pctW: file.Number("pctLabel")!.Value * scale,
            valW: file.Number("valueLabel")!.Value * scale);
        var from = Now - window;
        var lanes = GlucoseGraph.Lanes(h, 1);
        var lay = TreatmentMarks.Layout(
            [.. GraphFixtures.Marks(c).Where(m => m.T >= from && m.T <= Now)],
            t => left + (t - from) / window * (right - left), Now, minX: 0, maxX: w, lanes: lanes, d: 1,
            words: c.String("locale") == "es" ? CardWords.Es : CardWords.En, show: GraphFixtures.MarksShown(c),
            textScale: scale, reserve: c.Number("hourDent"),
            looks: c.Array("treatments").Where(m => m.String("look") != null)
                .ToDictionary(m => m.String("id")!, m => MarkLooks.Of(m.String("look"))!.Value));
        var got = lay.Labels.OrderBy(l => l.Left + l.W / 2).ToList();
        // the width model holds the real text (Segoe UI) of every label
        DrawFont bold = Ink.Font(TreatmentMarks.LabelSize * scale, FontWeight.Bold),
            medium = Ink.Font(TreatmentMarks.LabelSize * scale, FontWeight.Medium);
        foreach (var l in got)
        {
            var real = l.Amounts.Sum(a => Ink.Width(a, bold))
                + Math.Max(0, l.Amounts.Count - 1) * Ink.Width(TreatmentMarks.Sep, medium)
                + (l.Time is { } time ? Ink.Width((l.Amounts.Count == 0 ? "" : " ") + time, medium) : 0);
            Assert.True(real <= l.W + 0.01, $"\"{l.Text}\" is {real} wide, modelled {l.W}");
        }
        var e = c.Expect;
        var plot = PumpFixture.Numbers(e["plot"])!;
        Assert.True(Near(plot[0], Half(left)) && Near(plot[1], Half(right)), $"plot [{Half(left)}, {Half(right)}]");
        Assert.Equal(e.Number("lanes"), lanes);
        Assert.Equal(
            e["dropped"] is { } dropped ? dropped.EnumerateArray().Select(d => string.Join(",", Ids(d))) : [],
            lay.Dropped.Select(d => string.Join(",", d.Select(m => m.Id))));
        var want = e.Array("labels").ToList();
        var dump = string.Join("; ", got.Select(l =>
            $"{string.Join(",", l.Members.Select(m => m.Id))} \"{l.Text}\" lane {l.Lane} x {Half(l.Left + l.W / 2)}"));
        Assert.True(
            want.Count == got.Count && want.Zip(got).All(p =>
                Ids(p.First["ids"]).SequenceEqual(p.Second.Members.Select(m => m.Id))
                && p.First.String("text") == p.Second.Text && p.First.Number("lane") == p.Second.Lane
                && Near(p.First.Number("x"), Half(p.Second.Left + p.Second.W / 2))), $"labels {dump}");
    });
}
