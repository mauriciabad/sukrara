// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>A card's pump input as the graph fixtures write it (contracts/graph/pump/slots.json <c>pump</c>;
/// status.json, scenes.json; the Mac's PumpFixture).</summary>
static class PumpFixture
{
    public static PumpCard Card(Json c, long now) => new()
    {
        // `iob` / `rate` absent = 2.4u / 0.8 u/h; null = none sent
        T = now - (long)(c.Number("age") ?? 60),
        Iob = c.Has("iob") ? c.Number("iob") : 2.4,
        SendsIob = c.Bool("sendsIob") ?? true,
        Rate = c.Has("rate") ? c.Number("rate") : 0.8,
        Flow = PumpFlow.FromRawValue(c.String("flow")) ?? PumpFlow.Flowing,
        Usual = 0.6,
        Bolus = Numbers(c["bolus"]) is [var delivered, var programmed]
            ? new PumpCard.BolusNow(delivered, programmed)
            : c.Number("bolusPercent") is { } pct ? new PumpCard.BolusNow(0, 0, pct) : null,
        Extended = Numbers(c["extended"]) is [var end, var length, .. var units]
            ? new PumpCard.ExtendedNow(now + (long)end, (long)length, units.Length > 0 ? units[0] : null) : null,
        States =
        [
            .. c.Array("states").Select(s => new PumpCard.State(
                OverrideKind.FromRawValue(s.String("kind"))!.Value, now + (long?)s.Number("since"),
                now + (long?)s.Number("end"), s.String("name"), s.Number("target"), s.Number("percent"))),
        ],
        Alarm = AlarmKind.FromRawValue(c.String("alarm")),
        Chart = c["chart"] is null ? null : Chart(c.Child("chart"), now),
        Automation = Automation.FromRawValue(c.String("automation")),
        AutomationT = now - (long?)c.Number("automationAge"),
        Parts =
        [
            .. c.Array("parts").Select(o => new PumpCard.Part(
                PartKind.FromRawValue(o.String("kind"))!.Value, SiteLook.FromRawValue(o.String("look")),
                (int?)o.Number("days"), o.Number("units"), Pct: o.Number("pct"), LeftS: (long?)o.Number("left"))),
        ],
        IobT = now - (long?)c.Number("iobAge"),
    };

    /// <summary>An array's numbers; null when it isn't one.</summary>
    public static double[]? Numbers(JsonElement? a) =>
        a is { ValueKind: JsonValueKind.Array } v ? [.. v.EnumerateArray().Select(x => x.GetDouble())] : null;

    /// <summary>scenes.json's <c>chart</c>: the stored active insulin every <c>every</c> s from <c>from</c> (s from
    /// now) to now, a triangle wave <c>lo</c>..<c>hi</c> over <c>period</c>; the floor line's segments and the mode
    /// bands' spans (<c>kind</c>, <c>start</c>, <c>end</c> s from now).</summary>
    static PumpChart Chart(Json c, long now)
    {
        var iob = c.Child("iob");
        var from = now + (long)iob.Number("from")!.Value;
        var every = (long)iob.Number("every")!.Value;
        double lo = iob.Number("lo")!.Value, hi = iob.Number("hi")!.Value;
        var period = (long)iob.Number("period")!.Value;
        var points = new List<IobPoint>();
        for (var t = from; t <= now; t += every)
        {
            var m = (t - from) % period;
            var k = (double)(m < 0 ? m + period : m) / period;
            points.Add(new IobPoint(t, lo + (hi - lo) * (k <= 0.5 ? 2 * k : 2 - 2 * k)));
        }
        return new PumpChart
        {
            Iob = [.. points],
            Floor =
            [
                .. c.Array("floor").Select(s => new FloorSegment(
                    FloorKinds.Of(s.String("kind"))!.Value, now + (long)s.Number("start")!.Value,
                    now + (long)s.Number("end")!.Value, s.Bool("icon") ?? true)),
            ],
            States =
            [
                .. c.Array("states").Select(s => new StateSpan(
                    FloorKinds.Of(s.String("kind"))!.Value, now + (long)s.Number("start")!.Value,
                    now + (long)s.Number("end")!.Value)),
            ],
        };
    }
}
