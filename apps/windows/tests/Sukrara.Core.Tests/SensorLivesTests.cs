// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary><see cref="SensorLives"/> against contracts/sources/sensor-life.json.</summary>
public class SensorLivesTests
{
    static readonly Json file = Contracts.Object("sources/sensor-life.json");

    /// <summary>The source's <c>life</c> as sources.json declares it (Android's sources too: the rule is the
    /// same).</summary>
    static readonly Dictionary<string, SensorLives.Life> lives = Contracts.Object("sources/sources.json").Array("sources")
        .ToDictionary(s => s.Text("id"), s => s.Enum<SensorLives.Life>("life"));

    [Fact]
    public void EveryCase()
    {
        var check = new Check();
        var now = file.Int("now")!.Value;
        foreach (var c in file.Array("cases"))
        {
            var said = c.Object("said") is { } s
                ? new SensorLives.Said(s.Text("id"), now + s.Int("start"), now + s.Int("end")) : null;
            var got = SensorLives.Of(
                lives[c.Text("source")], c.Enum<Person>("person"), said, c.Number("wearMin")!.Value,
                now + c.Int("manualStart"), now);
            var want = c.Object("expect") is { } e
                ? new SensorLives.Sensor(
                    e.Text("id"), now + e.Int("start")!.Value, now + e.Int("warmupEnd")!.Value, now + e.Int("end")!.Value,
                    e.Enum<SensorLives.From>("from")) : null;
            check.Equal(want, got, c.Name);
            if (got != null)
                check.Equal(
                    c.Expect.String("state"), SensorLives.State(got, now + c.Int("latest"), now).RawValue, c.Name);
        }
        check.Done(atLeast: 20);
    }

    [Fact]
    public void TheSourcesDeclareTheirLife() =>
        Assert.All(SourceKind.AllCases, k => Assert.Equal(lives[k.RawValue], k.Life));

    [Fact]
    public void TheEarliestStartLeavesTheSensorRunning()
    {
        const double now = 1_792_000_000;
        var earliest = SensorLives.EarliestStart(20160, now);
        var s = SensorLives.Of(SensorLives.Life.MaybeStart, Person.Yours, null, 20160, (int)earliest, now);
        Assert.Equal(SensorPhase.Active, SensorLives.State(s!, now - 60, now));
    }

    [Fact]
    public void TheSettingsGiveTheWearLengthAndTheManualStart()
    {
        var store = new InMemorySettingsStore();
        Assert.True(store.SetNumber(14400, WindowsSettings.DexcomWear));
        store.Set(1_791_000_000.0, WindowsSettings.ManualStart);
        var settings = new SensorLifeSettings(store);
        var s = settings.Life(SourceKind.DexcomShare, null, 1_791_000_600);
        Assert.Equal(1_791_000_000 + 14400 * 60, s?.End);
        Assert.Null(settings.Life(SourceKind.Sukrara, null, 1_791_000_600));
    }
}
