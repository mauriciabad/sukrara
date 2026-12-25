// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;
using static Sukrara.Graph.Tests.GraphFixtures;

namespace Sukrara.Graph.Tests;

/// <summary>The card's badge decides the warm-up with THE rule (contracts/sensor/life.json), as the alerts
/// do.</summary>
public class GraphSensorTimingTests
{
    static readonly Json life = Contracts.Object("sensor/life.json");

    [Fact]
    public void BadgeWarmsUpLikeTheAlerts() => Each(life.Array("cases"), c =>
    {
        var start = Now + c.Number("start")!.Value;
        var info = new SensorInfo(start, start + SensorTiming.DefaultWear, Now + c.Number("warmupEnd")!.Value);
        Assert.Equal(c.Expect.Bool("warming"), SensorLife.Warming(info, Now + c.Number("latest"), Now));
    });

    /// <summary>Past its end while its readings come, ended once they stopped (<c>phases</c>), whatever the sensor's
    /// source. </summary>
    [Fact]
    public void BadgeEndsWhenTheReadingsStop() => Each(life.Array("phases"), c =>
    {
        var info = new SensorInfo(
            Now + c.Number("start")!.Value, Now + c.Number("end")!.Value, Now + c.Number("warmupEnd")!.Value,
            EndedAt: Now + c.Number("said"), SourceStart: Now + c.Number("sourceStart"));
        var look = SensorBadge.LookOf(info, Now, Now + c.Number("latest"), CardWords.En)!;
        var phase = c.String("expect");
        Assert.Equal(phase == "past_end", look.PastEnd);
        Assert.Equal(phase == "ended", look.Ended);
        Assert.Equal(phase == "warming", look.Warmup != null);
    });
}
