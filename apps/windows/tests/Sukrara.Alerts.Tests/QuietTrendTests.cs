// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts.Tests;

/// <summary>The two trend quiets (SPEC §2 "Clear move in the readings", #193) in the engine; the rule's own cases are
/// contracts/trend/clear.json (Core's <c>TrendRateTests</c>).</summary>
public sealed class QuietTrendTests
{
    static readonly DateTimeOffset t0 = DateTimeOffset.FromUnixTimeSeconds(1_762_100_000);

    static ValueList<GlucoseSample> Readings(params double[] mgdl) =>
        [.. mgdl.Select((v, i) => new GlucoseSample(t0.AddMinutes(i), v))];

    static AlertEngine Engine(IEnumerable<GlucoseSample> readings, AlertContext? context = null)
    {
        var e = new AlertEngine(context ?? new());
        foreach (var r in readings) e.Handle(new AlertInput.Reading(r), r.At);
        return e;
    }

    static QuietReason? LevelQuiet(AlertEngine e, DateTimeOffset at) =>
        e.UIState(at).Active.GetValueOrDefault(AlertGroup.Level)?.Quiet;

    /// <summary>The engine on readings <paramref name="mgdl"/> (a minute apart) with <paramref name="s"/>: the level
    /// episode's quiet after the last one.</summary>
    static QuietReason? Quiet(double[] mgdl, AlertSettings? s = null, bool wearersOwn = false) =>
        LevelQuiet(
            Engine(Readings(mgdl), new AlertContext { Settings = s ?? new(), WearersOwn = wearersOwn }),
            Readings(mgdl)[^1].At);

    static readonly double[] rise = [61, 62, 63, 64, 65];

    [Fact]
    public void ALowRisingBackIntoRangeIsQuietWithTheMinutesItNeeds()
    {
        // 65 + 1 × 20 = 85: back by 70 in 5 min
        Assert.Equal(new QuietReason.RisingBack(5), Quiet(rise));
        // exactly at the low threshold is in range (low is strictly below it): 65 + 5 = 70 quiets, + 4 = 69 doesn't
        Assert.Equal(new QuietReason.RisingBack(5), Quiet(rise, new() { MuteRisingLow = new(On: true, Min: 5) }));
        Assert.Null(Quiet(rise, new() { MuteRisingLow = new(On: true, Min: 4) }));
        Assert.Null(Quiet(rise, new() { MuteRisingLow = new(On: false, Min: 20) }));
    }

    [Fact]
    public void ThisPCNeverHoldsAVeryLowAndTheWearersPhoneOnlyItsRepeats()
    {
        // the first very low of the episode alerts here (and on the wearer's phone: the episode's first alert)
        Assert.Null(Quiet([46, 47, 48, 49, 50]));
        Assert.Equal(new QuietReason.RisingBack(20), Quiet([46, 47, 48, 49, 50], wearersOwn: true));
    }

    [Fact]
    public void AHighFallingBackIsQuietFromTheReadingsNotTheRate()
    {
        foreach (var rate in new double?[] { null, 2.0 })
        {
            var falling = Readings(200, 199, 198, 197, 196).Select(r => r with { Rate = rate }).ToValueList();
            Assert.Equal(new QuietReason.FallingBack(16), LevelQuiet(Engine(falling), falling[^1].At));
        }
        // flat at 200 with the sensor's rate saying −3: no fall, the high stays up
        var flat = Readings(200, 200, 200, 200, 200).Select(r => r with { Rate = -3 });
        var e = Engine(flat);
        Assert.True(e.UIState(t0.AddMinutes(4)).IsAlerting);
        Assert.Null(LevelQuiet(e, t0.AddMinutes(4)));
    }

    [Fact]
    public void TheReadingsSurviveARelaunch()
    {
        var readings = Readings(60, 61, 62, 63);
        var saved = AlertEngine.Snapshot.Decode(Engine(readings).TakeSnapshot().Encoded());
        Assert.Equal(readings, saved?.Recent);
        var (back, _) = AlertEngine.Restore(saved, new AlertContext(), t0.AddSeconds(200));
        Assert.Equal(readings, back.Recent);
    }
}
