// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>THE trend (<see cref="TrendRate"/>) against contracts/trend (rates within 1e-9).</summary>
public class TrendRateTests
{
    static readonly Json rate = Contracts.Object("trend/rate.json");
    static readonly Json bands = Contracts.Object("trend/bands.json");
    static readonly Json clear = Contracts.Object("trend/clear.json");

    static int? Int(System.Text.Json.JsonElement e) => e.Num is { } n ? (int)n : null;

    [Fact]
    public void TheConstantsAreTheContracts()
    {
        var c = rate.Child("constants");
        Assert.All(
            TrendSetting.AllCases.Where(s => s.Tau != null),
            s => Assert.Equal(c.Child("tauS").Number(s.RawValue), s.Tau));
        Assert.Equal(c.Strings("settings"), TrendSetting.Own.Select(s => s.RawValue));
        Assert.Equal(c.String("default"), TrendSetting.FromStored(null).RawValue);
        Assert.Equal(c.Strings("same"), TrendSame.AllCases.Select(s => s.RawValue));
        Assert.Equal(c.Number("windowTaus"), TrendRate.WindowTaus);
        Assert.Equal(c.Int("minReadings"), TrendRate.MinReadings);
        Assert.Equal(c.Number("minSpanS"), TrendRate.MinSpan);
        Assert.Equal(c.Number("maxStepS"), TrendRate.MaxStep);
        Assert.Equal(c.Number("hysteresis"), TrendRate.Hysteresis);
        Assert.Equal(c.Number("fullScale"), TrendRate.FullScale);
        Assert.Equal(c.Number("doubleHoldS"), TrendRate.DoubleHold);
        Assert.Equal(c.Number("alertHoldS"), TrendRate.AlertHold);
    }

    /// <summary>rate.json: at every reading, the rate, where it came from, the band and what the fast alerts
    /// judge.</summary>
    [Fact]
    public void Rate()
    {
        var check = new Check();
        var cases = rate.Array("cases").ToList();
        Assert.True(cases.Count > 30);
        foreach (var c in cases)
        {
            var own = c.Enum<TrendSetting>("trend");
            var same = TrendSame.FromStored(c.String("same") ?? "auto");
            var readings = c.Array("readings").Select(r => r.Items).Select(r => new Reading(
                DateTimeOffset.FromTimeIntervalSince1970(r[0].GetDouble()),
                r[1].Str switch { "LO" => GlucoseRange.Lo, "HI" => GlucoseRange.Hi, _ => (int)r[1].GetDouble() },
                r[2].Num)).ToList();
            var got = TrendRate.Annotate(readings, same.Use(own, c.Bool("pump") ?? false));
            check.Equal(readings.Count, got.Count, c.Name);
            check.True(got.Zip(got.Skip(1)).All(p => p.First.T <= p.Second.T), $"{c.Name}: in order");
            var byTime = got.DistinctBy(r => r.T).ToDictionary(r => r.T.TimeIntervalSince1970, r => r.Trend);
            var expect = c.Array("expect").Select(e => e.Items).ToList();
            check.Equal(expect.Count, byTime.Count, c.Name);
            foreach (var e in expect)
            {
                var tr = byTime[e[0].GetDouble()];
                var at = $"{c.Name} at {e[0]}";
                check.Near(e[1].Num, tr?.Rate, $"{at}: rate", 1e-9);
                check.Equal(e[2].Str, tr?.From.RawValue ?? "none", $"{at}: from");
                check.Equal(Int(e[3]), tr?.Band, $"{at}: band");
                check.Near(e[4].Num, tr?.Held, $"{at}: held", 1e-9);
            }
        }
        check.Done();
    }

    /// <summary>bands.json: a rate's plain band, the drawn angle, and the bands of a sequence (hysteresis, the doubled
    /// hold). </summary>
    [Fact]
    public void BandsAndAngles()
    {
        var check = new Check();
        foreach (var p in bands.Array("plain"))
        {
            var r = p.Number("rate")!.Value;
            check.Equal(p.Int("band"), TrendRate.PlainBand(r), $"rate {r}");
            check.Equal(TrendRate.PlainBand(r), Trend.FromRate(r).Step, $"rate {r}");
        }
        foreach (var a in bands.Array("angles"))
            check.Near(a.Number("deg"), TrendRate.Deg(a.Number("rate")!.Value), $"angle of {a.Number("rate")}");
        foreach (var a in bands.Array("arrows"))
            check.Equal(a.Child("words").String("en"), Trend.WordsOf(a.Int("band")), $"band {a.Int("band")}");
        var sequences = bands.Array("sequences").ToList();
        Assert.True(sequences.Count > 5);
        foreach (var c in sequences)
        {
            var points = c.Array("points").Select(p => p.Items).ToList();
            check.Same(
                c.Array("bands").Select(b => Int(b.Element)),
                TrendRate.Bands([.. points.Select(p => p[0].GetDouble())], [.. points.Select(p => p[1].Num)]), c.Name);
        }
        check.Done(atLeast: 20);
    }

    // the quiets' clear move (contracts/trend/clear.json)

    sealed record Sample(DateTimeOffset At, double Mgdl) : TrendSample;

    [Fact]
    public void Clear()
    {
        var check = new Check();
        foreach (var c in clear.Array("cases"))
        {
            var readings = c.Array("readings").Select(r => r.Items)
                .Select(r => new Sample(DateTimeOffset.FromTimeIntervalSince1970(r[0].GetDouble()), r[1].GetDouble()))
                .ToList();
            var now = DateTimeOffset.FromTimeIntervalSince1970(c.Number("now")!.Value);
            check.Near(c.Number("slope"), TrendRate.Clear(readings, now, c.Bool("up") ?? true), c.Name, 1e-9);
        }
        check.Done(atLeast: 40);
    }

    static readonly DateTimeOffset t0 = DateTimeOffset.FromUnixTimeSeconds(1_762_100_000);

    static List<Sample> Run(params double[] mgdl) => [.. mgdl.Select((v, i) => new Sample(t0.AddSeconds(i * 60), v))];

    [Fact]
    public void KeepHoldsTheWindowAscendingAndReplacesTheSameTime()
    {
        var all = Run(60, 61, 62, 63, 64, 65, 66);
        ValueList<Sample> kept = [];
        foreach (var r in all) kept = TrendRate.Keep(kept, r);
        // only the readings within 5 min of the newest: the one exactly 5 min before is out
        Assert.Equal(all.Skip(2), kept);
        // a late (backfilled) reading fills its place; one of the same time replaces it
        var late = t0.AddSeconds(240);
        kept = TrendRate.Keep(kept.Where(r => r.At != late), new Sample(late, 64));
        Assert.Equal(Enumerable.Range(2, 5).Select(m => t0.AddSeconds(m * 60)), kept.Select(r => r.At));
        kept = TrendRate.Keep(kept, new Sample(late, 70));
        Assert.Equal(70, kept.First(r => r.At == late).Mgdl);
        // a reading far older than the window is dropped at once
        Assert.Equal(kept, TrendRate.Keep(kept, new Sample(t0.AddSeconds(-3600), 50)));
    }

    [Fact]
    public void AWholeNumberSlopeIsExact()
    {
        Assert.Equal(1, TrendRate.Slope(Run(61, 62, 63, 64, 65)));
        Assert.Equal(0.5, TrendRate.Slope(Run(56, 56, 57, 57, 58)));
        Assert.Equal(0, TrendRate.Slope(Run(60)));
    }

    [Fact]
    public void AReadingKeepsItsSensorRateAndGetsTheTrend()
    {
        var rs = Enumerable.Range(0, 6).Select(i => new Reading(t0.AddSeconds(i * 60), 100 + 2 * i, 0.5)).ToList();
        var got = TrendRate.Annotate([.. Enumerable.Reverse(rs)], TrendSetting.Balanced);
        Assert.Equal(rs.Select(r => r.T), got.Select(r => r.T));
        Assert.All(got, r => Assert.Equal(0.5, r.SensorRate));
        // the first 3 min: too few readings, the sensor's rate; then the readings' +2
        Assert.Equal((TrendFrom.Sensor, 0.5), (got[0].Trend!.From, got[0].Rate));
        var last = got[^1].Trend!;
        Assert.Equal(TrendFrom.Readings, last.From);
        Assert.Equal(2, last.Rate, 1e-9);
        // from the sensor's → the band leaves ↗ for ↑ only past 2.2 (hysteresis): a steady 2 stays ↗
        Assert.Equal(1, last.Band);
        // From the sensor: its rate at once, the fast alerts judge it as it is
        Assert.Equal(new ReadingTrend(0.5, 0, TrendFrom.Sensor, 0.5), TrendRate.Annotate(rs, TrendSetting.Sensor)[^1].Trend);
        // the trend is never stored: the encoded reading carries the sensor's rate only
        var json = Coding.Encode(got[^1]);
        Assert.Contains("\"rate\":0.5", json);
        Assert.DoesNotContain("trend", json);
        Assert.Null(Coding.Decode<Reading>(json)!.Trend);
    }

    [Fact]
    public void TheSettingReadsAnyStoredValue()
    {
        Assert.Equal(TrendSetting.Quick, TrendSetting.FromStored("quick"));
        Assert.Equal(TrendSetting.Balanced, TrendSetting.FromStored("pump"));
        Assert.Equal(TrendSetting.Balanced, TrendSetting.FromStored("fast"));
        Assert.Equal(TrendSetting.Balanced, TrendSetting.FromStored(null));
        Assert.Equal(TrendSame.On, TrendSame.FromStored("on"));
        Assert.Equal(TrendSame.Auto, TrendSame.FromStored("maybe"));
    }

    /// <summary>#315: <i>Same as your sensor's app</i> can be chosen while the readings of the last hours bring a rate.
    /// </summary>
    [Fact]
    public void AnArrowArrivesWhenTheLastHoursBroughtOne()
    {
        static Reading At(double min, double? rate) => new(t0.AddSeconds(-min * 60), 120, rate);
        Assert.True(TrendRate.Arrives([], t0));
        Assert.True(TrendRate.Arrives([At(10, 1), At(5, null)], t0));
        Assert.False(TrendRate.Arrives([At(300, 1), At(5, null)], t0));
    }

    /// <summary>#289: the readings come from a pump that sends its own arrow on MiniMed, or following a wearer whose
    /// source is.</summary>
    [Fact]
    public void PumpArrowsComeFromAPumpSource()
    {
        Assert.True(PumpArrows.Of(true, null));
        Assert.True(PumpArrows.Of(false, "miniMed"));
        Assert.False(PumpArrows.Of(false, "sensor"));
        Assert.False(PumpArrows.Of(false, null));
    }

    /// <summary>#315: what every arrow uses, by <i>Same as…</i>, the person's own choice and whether a pump sends its
    /// arrow. While it is on, the person's own calculation stands in for a rate that doesn't arrive.</summary>
    [Theory]
    [InlineData(TrendSame.Auto, TrendSetting.Balanced, true, TrendSetting.Pump, TrendSetting.Balanced)]
    [InlineData(TrendSame.Auto, TrendSetting.Balanced, false, TrendSetting.Balanced, null)]
    [InlineData(TrendSame.Auto, TrendSetting.Sensor, false, TrendSetting.Sensor, null)]
    [InlineData(TrendSame.On, TrendSetting.Quick, true, TrendSetting.Pump, TrendSetting.Quick)]
    [InlineData(TrendSame.On, TrendSetting.Quick, false, TrendSetting.Sensor, TrendSetting.Quick)]
    [InlineData(TrendSame.On, TrendSetting.Sensor, false, TrendSetting.Sensor, TrendSetting.Balanced)]
    [InlineData(TrendSame.Off, TrendSetting.Quick, true, TrendSetting.Quick, null)]
    [InlineData(TrendSame.Off, TrendSetting.Sensor, true, TrendSetting.Pump, TrendSetting.Balanced)]
    [InlineData(TrendSame.Off, TrendSetting.Sensor, false, TrendSetting.Sensor, null)]
    public void WhatEveryArrowUses(
        TrendSame same, TrendSetting own, bool pump, TrendSetting setting, TrendSetting? otherwise) =>
        Assert.Equal(new TrendUse(setting, otherwise), same.Use(own, pump));
}
