// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary><see cref="SensorTiming"/> against contracts/sensor/life.json.</summary>
public class SensorTimingTests
{
    static readonly Json root = Contracts.Object("sensor/life.json");
    const double Now = 1_800_000_000;

    [Fact]
    public void NumbersAreTheContracts()
    {
        Assert.Equal(root.Number("warmupGraceS"), SensorTiming.WarmupGrace);
        Assert.Equal(root.Number("stoppedAfterS"), SensorTiming.StoppedAfter);
        Assert.Equal(root.Number("defaultWarmupMin") * 60, SensorTiming.DefaultWarmup);
        Assert.Equal(root.Number("defaultWearMin") * 60, SensorTiming.DefaultWear);
    }

    [Fact]
    public void WarmUpCases()
    {
        var check = new Check();
        foreach (var c in root.Array("cases"))
            check.Equal(
                c.Expect.Bool("warming"),
                SensorTiming.Warming(
                    Now + c.Number("start")!.Value, Now + c.Number("warmupEnd")!.Value, Now + c.Number("latest"), Now),
                c.Name);
        check.Done();
    }

    [Fact]
    public void PhaseCases()
    {
        var check = new Check();
        foreach (var c in root.Array("phases"))
            check.Equal(
                c.String("expect"),
                SensorTiming.Phase(
                    Now + c.Number("start")!.Value, Now + c.Number("warmupEnd")!.Value, Now + c.Number("end")!.Value,
                    Now + c.Number("latest"), Now, Now + c.Number("said"), Now + c.Number("sourceStart")).RawValue,
                c.Name);
        check.Done(atLeast: 20);
    }
}
