// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary><i>Make them smaller</i>: how many metrics stand beside the glucose and at what size
/// (contracts/graph/layout/rules.json <c>smaller</c>; the Mac's MetricRoomTests, Android's MetricRoomTest).</summary>
public class MetricRoomTests
{
    static readonly Json rule = GraphFixtures.Object("layout/rules.json").Child("smaller");

    [Fact]
    public void TheRulesNumbers()
    {
        Assert.True(rule.Array("cases").Count() >= 10);
        Assert.Equal(rule.Number("min"), MetricRoom.Min);
        Assert.Equal(rule.Number("share"), MetricRoom.Share);
        Assert.Equal(rule.Number("slot"), MetricRoom.MinSize);
    }

    [Fact]
    public void Room() => GraphFixtures.Each(rule.Array("cases"), c =>
    {
        double w = c.Number("w")!.Value, h = c.Number("h")!.Value;
        var size = Math.Min(h * 0.96, 84);
        var extra = c.Array("extra").Select(x => x.Element.GetDouble()).ToList();
        (int Count, double Scale) Of(bool smaller) => MetricRoom.Of(
            w, h, size, gap: size * 0.14, d: 1, want: (int)c.Number("want")!.Value, alone: c.Bool("alone") == true, smaller,
            extra: n => n >= 1 && n <= extra.Count ? extra[n - 1] * size / 2 : 0);
        var got = Of(smaller: true);
        Assert.Equal((int)c.Number("count")!.Value, got.Count);
        Assert.Equal(c.Number("scale")!.Value, got.Scale, 0.005);
        var fewer = Of(smaller: false);
        Assert.Equal(1, fewer.Scale);
        Assert.True(got.Count >= fewer.Count);
    });
}
