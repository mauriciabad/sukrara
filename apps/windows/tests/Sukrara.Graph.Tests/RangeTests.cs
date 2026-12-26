// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;
using static Sukrara.Graph.Tests.GraphFixtures;

namespace Sukrara.Graph.Tests;

/// <summary>contracts/graph/range: the range word under an out-of-range value (#26; Android
/// GraphFixtureTest.range).</summary>
public class RangeFixtureTests
{
    [Fact]
    public void Word() => Each("range/range.json", c =>
    {
        var sgv = (int)c.Number("sgv")!.Value;
        var b = c.Child("bands");
        var defaults = new Bands();
        var bands = defaults with
        {
            Low = (int?)b.Number("low") ?? defaults.Low,
            High = (int?)b.Number("high") ?? defaults.High,
        };
        var p = c.Child("pill");
        var pill = p.String("kind") is { } kind
            ? new StatusBadge.Look(kind, "x", "x", Tonal: p.Bool("tonal") ?? false) : null;
        var face = Freshness.Look(sgv, Now - (c.Number("age") ?? 60), rate: 0, Now);
        var got = RangeState.Shown(face, sgv, bands, pill);
        Assert.Equal(c.Expect.String("range"), got?.Raw());
        if (got is { } r) Assert.Equal(c.Expect.String("text"), CardWords.En.RangeWord(r));
    });
}

/// <summary>contracts/graph/range/bands.json: the ranges at their limits, a limit in the range beyond it (#181; Android
/// GraphFixtureTest.bands): the band, the value's colour, the report's spans and time in range.</summary>
public class BandsFixtureTests
{
    static readonly Json file = GraphFixtures.Object("range/bands.json");

    static Bands BandsOf(Json c)
    {
        var o = c.Child("bands");
        var d = new Bands();
        int V(string key, int otherwise) => (int?)o.Number(key) ?? otherwise;
        return new Bands(
            V("veryLow", d.VeryLow), V("low", d.Low), V("tight", d.Tight), V("high", d.High), V("veryHigh", d.VeryHigh),
            V("extremelyHigh", d.ExtremelyHigh));
    }

    [Fact]
    public void BandAndColour()
    {
        var pal = GraphPalette.Of(dark: false);
        var colours = new Dictionary<string, Color>
        {
            ["veryLow"] = pal.VeryLow,
            ["low"] = pal.Low,
            ["tight"] = pal.Tight,
            ["target"] = pal.Target,
            ["high"] = pal.High,
            ["veryHigh"] = pal.VeryHigh,
            ["extremelyHigh"] = pal.ExtremelyHigh,
        };
        Each("range/bands.json", c =>
        {
            var b = BandsOf(c);
            var sgv = c.Number("sgv")!.Value;
            Assert.Equal(c.Expect.String("band"), b.Of(sgv).Name());
            Assert.Equal(colours[c.Expect.String("colour")!], pal.At(b, sgv));
        });
    }

    [Fact]
    public void Spans() => Each(file.Array("spans"), c =>
    {
        foreach (var band in Band.AllCases)
        {
            var want = c.Expect.Array(band.Name())
                .Select(x => x.Element.ValueKind == JsonValueKind.Null ? null : (int?)x.Element.GetInt32());
            var (lo, hi) = BandsOf(c).Span(band);
            Assert.Equal(want, [lo, hi]);
        }
    });

    [Fact]
    public void TimeInRange() => Each(file.Array("tir"), c =>
    {
        // one reading every 5 minutes, the last 5 minutes before now: each counts the same
        var values = c.Array("sgv").Select(x => x.Element.GetDouble()).ToList();
        var readings = values.Select((v, i) => new GraphReading(Now - (values.Count - i) * 300, v)).ToList();
        var tir = GlucoseStats.TimeInRange(readings, Now - values.Count * 300, Now, new Bands());
        foreach (var band in Band.AllCases)
            Assert.Equal(c.Expect.Number(band.Name())!.Value, tir.Share(band), 1e-9);
    });
}

/// <summary>The tray icon's colour range at the limits: the value as written, a limit in the range beyond it (#181,
/// #257; the Mac's <c>menuBarRangeAtTheLimits</c>).</summary>
public class TrayRangeTests
{
    [Fact]
    public void AtTheLimits()
    {
        static RangeState? Range(double v) => GlucoseCard.Range(
            new CardData { Readings = [new GraphReading(Now - 60, v)], Now = Now }, new GraphConfig());
        Assert.Equal(RangeState.High, Range(180));
        Assert.Equal(RangeState.High, Range(179.6));  // written 180
        Assert.Null(Range(179));
        Assert.Null(Range(70));
        Assert.Equal(RangeState.Low, Range(69));
        Assert.Equal(RangeState.VeryLow, Range(55));
        Assert.Equal(RangeState.VeryHigh, Range(276));
        Assert.Equal(RangeState.ExtremelyHigh, Range(300));
    }
}

/// <summary>An out-of-range value says its range in words on the card, never by colour alone (Android RangeWordTest).
/// </summary>
public class RangeWordTests
{
    static readonly AlertStatus mutedLow = new AlertStatus.Paused(AlertStatus.Side.Low, Now + 600);

    internal static List<GraphReading> Readings(double v, double age = 60) =>
    [
        .. Enumerable.Range(1, 24).Reverse().Select(i => new GraphReading(Now - age - i * 300, v, Rate: 0)),
        new GraphReading(Now - age, v, Rate: -0.4),
    ];

    internal static CardLayout Draw(
        double v, AlertStatus? status = null, double age = 60, bool rangeSaid = false, double w = 332, double h = 138,
        CardPart part = CardPart.All) =>
        Card(
            w, h, Readings(v, age),
            CardSurface.WidgetValue.Style(new GraphConfig(), null, sensor: null) with { RangeSaid = rangeSaid }, part: part,
            alerts: new CardAlerts { Status = status ?? AlertStatus.None });

    /// <summary>The word without its placement: under the value, or beside it where the number keeps its size that way
    /// (contracts/graph "The value with a pill").</summary>
    static string? Word(CardLayout lay) => lay.First("value.range")?.Info.Split(" [")[0];

    [Fact]
    public void ALowWithoutAPillSaysLowWithTheValue()
    {
        var lay = Draw(64);
        Assert.Equal("low", Word(lay));
        Assert.Null(lay.First("value.status"));
    }

    [Fact]
    public void EatCarbsSaysTheSideAlreadyAMutePillDoesnt()
    {
        Assert.Null(Draw(64, new AlertStatus.Needed(AlertStatus.Side.Low)).First("value.range"));
        Assert.Equal("low", Word(Draw(64, mutedLow)));
    }

    [Fact]
    public void InRangeAndStruckValuesSayNothing()
    {
        Assert.Null(Draw(125).First("value.range"));
        Assert.Null(Draw(64, age: 360).First("value.range"));
    }

    [Fact]
    public void VeryHighIsSaidApartFromLow() => Assert.Equal("very_high", Word(Draw(262)));

    /// <summary>A title around the card that names the level alert (Android's notification) says the range: no word,
    /// the pill stays (Android RangeWordTest).</summary>
    [Fact]
    public void ATitleThatNamesTheRangeDropsTheWordAndKeepsThePill()
    {
        var lay = Draw(64, mutedLow, rangeSaid: true);
        Assert.Null(lay.First("value.range"));
        Assert.StartsWith("carbs", lay.First("value.status")?.Info);
    }
}

/// <summary>contracts/graph README "The value with a pill" (round 3 of #36; the owner: "it's fine to decrease it a
/// little"): with a pill or the range word the number keeps at least 85 % of its height without one (Android
/// PillValueSizeTest). </summary>
public class PillValueSizeTests
{
    // the notification's value box, then the widgets
    [Theory]
    [InlineData(151, 48, 64, true), InlineData(171, 40, 64, true)]
    [InlineData(170, 80, 64, false), InlineData(250, 80, 64, false), InlineData(250, 80, 262, false)]
    public void TheNumberStaysLarge(double w, double h, double v, bool valueAlone)
    {
        double NumberH(AlertStatus? status, bool rangeSaid) => RangeWordTests.Draw(
            v, status, rangeSaid: rangeSaid, w: w, h: h, part: valueAlone ? CardPart.Value : CardPart.All)
            .First("value.number")?.Box?.Height ?? 0;
        var bare = NumberH(null, rangeSaid: true);
        Assert.True(bare > 0);
        var side = v < 100 ? AlertStatus.Side.Low : AlertStatus.Side.High;
        foreach (var status in new AlertStatus?[]
            { new AlertStatus.Needed(side), new AlertStatus.Paused(side, Now + 1800), null })
        {
            var with = NumberH(status, rangeSaid: false);
            Assert.True(with >= bare * GlucoseCard.PillKeep - 0.5, $"{status?.ToString() ?? "range word"}: {with / bare}");
        }
    }
}
