// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Every state of contracts/pump/synthetic.json through the hub's rules (the Mac's and Android's tests the
/// same).</summary>
public class SyntheticPumpTests
{
    static readonly Json doc = Contracts.Object("pump/synthetic.json");
    static readonly long now = doc.Long("now")!.Value;
    static readonly PumpParams parameters = new()
    {
        DayStartMin = doc.Int("dayStartMin")!.Value,
        Zone = TimeZoneInfo.FindSystemTimeZoneById(doc.Text("zone")),
    };

    static PumpFeed Feed(SyntheticPump.Kind kind, params IEnumerable<string> states) =>
        new PumpFeed(SyntheticPump.InfoOf(kind)).Apply(SyntheticPump.Day(now, kind, states.ToValueSet()), now);

    static void Check(Check check, string name, PumpFeed feed, Json e)
    {
        var state = PumpState.Of(now, [feed]);
        var why = $"{name}: {SyntheticPump.Describe(state, now, parameters)}";
        var n = state.Now(now, parameters)!;
        check.Equal(e.String("flow"), n.Rate.Flow.RawValue, why);
        check.Equal(e.String("override"), n.Overrides.Select(o => o.Kind.RawValue).FirstOrDefault(), why);
        check.Equal(e.String("link"), n.Link.RawValue, why);
        if (e["rate"] is { ValueKind: JsonValueKind.String }) check.True(n.Rate.Uh > 0, why);
        else check.Near(e.Number("rate"), n.Rate.Uh, why, by: 1e-9);
        if (e.Int("siteLeft") is { } left)
        {
            var site = state.Parts.Where(p => p.Kind == PartKind.Site).MaxBy(p => p.Start)!;
            var days = PumpDays.Left(site.Start, site.LifeDays!.Value, now, parameters.DayStartMin, parameters.Zone);
            check.Equal(left, days, why);
        }
        if (e.String("alarm") is { } alarm) check.Equal(alarm, n.Alarm?.Kind.RawValue, why);
        if (e.Bool("uncertain") is { } uncertain) check.Equal(uncertain, state.Status!.Uncertain, why);
    }

    [Fact]
    public void EveryStateOfTheContractIsDrivenAndReadByTheHub()
    {
        var states = doc.Array("states").ToList();
        Assert.Equal(states.Select(s => s.Text("id")), SyntheticPump.States);
        var check = new Check();
        foreach (var s in states) Check(check, s.Text("id"), Feed(SyntheticPump.Kind.Pump, s.Text("id")), s.Expect);
        foreach (var c in doc.Array("loop"))
            Check(check, $"loop {c.Strings("states")}", Feed(SyntheticPump.Kind.Loop, c.Strings("states")), c.Expect);
        check.Done(atLeast: 4 * states.Count);
    }

    [Fact]
    public void TheMadeUpDayIsAHistoryForTheCharts()
    {
        var feed = Feed(SyntheticPump.Kind.Pump);
        var n = PumpState.Of(now, [feed]).Now(now, parameters)!;
        Assert.True(feed.Iob.Count >= SyntheticPump.Days * 288);
        Assert.InRange(n.Usual!.Value, 0.3, 1.0);
        Assert.Equal(n.Usual.Value * 2, n.Full!.Value, 1e-9);
        Assert.True(n.Peak >= 2);
        Assert.Contains(feed.Modes, m => m is { Kind: ModeKind.Less, End: not null });
        Assert.Contains(feed.Modes, m => m is { Kind: ModeKind.Pause, End: not null });
        long[] basal = [.. feed.Doses.Where(d => !d.Bolus).Select(d => d.T).Distinct().Order()];
        Assert.Contains(basal.Zip(basal.Skip(1)), p => p.Second - p.First >= 20 * 60);
        Assert.Contains(feed.Doses, d => d.Bolus);
        var loop = Feed(SyntheticPump.Kind.Loop);
        Assert.Contains(loop.Iob, p => p.Units < 0);
        Assert.Contains(loop.Intervals, i => i.Rate > 0);
        Assert.Equal(3, loop.MaxBasal);
    }

    [Fact]
    public void TheEnvironmentNamesStatesAndAKind()
    {
        Assert.True(SyntheticPump.Of("bolus,set-late")!.Asked.SetEquals(["bolus", "set-late"]));
        Assert.Equal(SyntheticPump.Kind.Loop, SyntheticPump.Of("pause@loop")!.Pump);
        Assert.Empty(SyntheticPump.Of("")!.Asked);
        Assert.Null(SyntheticPump.Of("nonsense"));
        Assert.Null(SyntheticPump.Of("auto@watch"));
    }
}
#endif
