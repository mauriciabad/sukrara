// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using static Sukrara.App.RangeSpans;

namespace Sukrara.App.Tests;

/// <summary>The values a limit makes count, written under it (Android's RangeSpansTest has the same cases).</summary>
public class RangeSpansTests
{
    static void Same(IEnumerable<Span> expected, ValueList<Span> actual) => Assert.Equal(expected, actual);

    [Fact]
    public void TheRangesAtTheirDefaults()
    {
        var b = new Bands();
        Same([new(Name.VeryLow, null, 55)], OfBand(b, 0));
        Same([new(Name.Low, 56, 69), new(Name.InRange, 70, 179)], OfBand(b, 1));
        Same([new(Name.Tight, 70, 140)], OfBand(b, 2));
        Same([new(Name.High, 180, 249), new(Name.InRange, 70, 179)], OfBand(b, 3));
        Same([new(Name.VeryHigh, 250, 299)], OfBand(b, 4));
        Same([new(Name.ExtremelyHigh, 300, null)], OfBand(b, 5));
        Assert.Equal("Low: 56–69 mg/dL\nIn range: 70–179 mg/dL", Text(OfBand(b, 1), GlucoseUnit.Mgdl));
        Assert.Equal("Very low: up to 55 mg/dL", Text(OfBand(b, 0), GlucoseUnit.Mgdl));
        Assert.Equal("Extremely high: from 300 mg/dL", Text(OfBand(b, 5), GlucoseUnit.Mgdl));
        // the row being changed: its typed value
        Assert.Equal(new Span(Name.Low, 56, 74), OfBand(Replacing(b, 1, 75), 1)[0]);
    }

    /// <summary>The person's own limits: low is below theirs (79 is low, 80 in range), very low at or below theirs
    /// (60).</summary>
    [Fact]
    public void TheirOwnLimits()
    {
        var own = new Bands { VeryLow = 60, Low = 80, Tight = 150, High = 200, VeryHigh = 270, ExtremelyHigh = 320 };
        Same([new(Name.VeryLow, null, 60)], OfBand(own, 0));
        Same([new(Name.Low, 61, 79), new(Name.InRange, 80, 199)], OfBand(own, 1));
        Same([new(Name.Tight, 80, 150)], OfBand(own, 2));
        var s = new AlertSettings();
        s = s.With(AlertKind.Low, s[AlertKind.Low] with { Threshold = 80 });
        s = s.With(AlertKind.VeryLow, s[AlertKind.VeryLow] with { Threshold = 60 });
        Same([new(Name.VeryLow, null, 60)], OfAlert(AlertKind.VeryLow, k => s[k]));
        Same([new(Name.Low, 61, 79), new(Name.InRange, 80, 179)], OfAlert(AlertKind.Low, k => s[k]));
        // low off: in range starts just above very low's limit
        s = s.With(AlertKind.Low, s[AlertKind.Low] with { On = false });
        Assert.Equal(new Span(Name.InRange, 61, 179), OfAlert(AlertKind.High, k => s[k])[^1]);
    }

    [Fact]
    public void TheAlertsAtTheirDefaults()
    {
        var s = new AlertSettings();
        Same([new(Name.VeryLow, null, 55)], OfAlert(AlertKind.VeryLow, k => s[k]));
        Same([new(Name.Low, 56, 69), new(Name.InRange, 70, 179)], OfAlert(AlertKind.Low, k => s[k]));
        Same([new(Name.High, 180, 249), new(Name.InRange, 70, 179)], OfAlert(AlertKind.High, k => s[k]));
        Same([new(Name.VeryHigh, 250, 299)], OfAlert(AlertKind.VeryHigh, k => s[k]));
        Same([new(Name.ExtremelyHigh, 300, null)], OfAlert(AlertKind.ExtremelyHigh, k => s[k]));
        Assert.Empty(OfAlert(AlertKind.NoData, k => s[k]));
    }

    /// <summary>A kind turned off no longer bounds its neighbours: with very high off, high reaches extremely high.</summary>
    [Fact]
    public void OnlyTheKindsTurnedOnBoundEachOther()
    {
        var s = new AlertSettings();
        s = s.With(AlertKind.VeryHigh, s[AlertKind.VeryHigh] with { On = false });
        s = s.With(AlertKind.VeryLow, s[AlertKind.VeryLow] with { On = false });
        Assert.Equal(new Span(Name.High, 180, 299), OfAlert(AlertKind.High, k => s[k])[0]);
        Assert.Equal(new Span(Name.Low, null, 69), OfAlert(AlertKind.Low, k => s[k])[0]);
        // the kind being set counts as on: its own row shows what it would do
        Assert.Equal(new Span(Name.VeryHigh, 250, 299), OfAlert(AlertKind.VeryHigh, k => s[k])[0]);
    }

    [Fact]
    public void WrittenInTheUnit()
    {
        Assert.Equal(
            "Low: 3.1–3.8 mmol/L\nIn range: 3.9–9.9 mmol/L", Text(OfBand(new Bands(), 1), GlucoseUnit.Mmol));
        Assert.Null(Text([new(Name.Tight, 181, 179)], GlucoseUnit.Mgdl));
        Assert.Equal("Low: 69 mg/dL", Text([new(Name.Low, 69, 69)], GlucoseUnit.Mgdl));
    }
}
