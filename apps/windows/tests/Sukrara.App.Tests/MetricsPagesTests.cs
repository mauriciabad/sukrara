// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The rules behind the Metrics and Graph pages (#315; Android <c>MetricsPagesTest</c>).</summary>
public class MetricsPagesTests
{
    const double Day = 86_400;

    static SettingsModel Model(string? pump = null)
    {
        var m = Scratch.Settings(own: true);
        if (pump != null)
        {
            var state = Scratch.Pump(pump);
            m.PumpState = () => state;
        }
        return m;
    }

    /// <summary>A metric is never there twice: another one's period gives way to the first usual one that is free.</summary>
    [Fact]
    public void AMetricIsNeverThereTwice()
    {
        var all = GraphConfig.DefaultSlots; // in range over 7, 30 and 1 days
        Assert.Equal(RingSpec.Insulin, all.Showing(SlotKind.Iob, MetricSlot.Second));
        Assert.Equal(
            GraphConfig.WindowSpec(SlotKind.Gmi).Default, all.Showing(SlotKind.Gmi, MetricSlot.Third).Window);
        ValueList<RingSpec> mixed =
            [RingSpec.Insulin, new RingSpec(7 * Day), new RingSpec(7 * Day, Kind: SlotKind.Average)];
        var third = mixed.Showing(SlotKind.Tir, MetricSlot.Third);
        Assert.True(third.Kind == SlotKind.Tir && third.Window != 7 * Day);
        Assert.Equal(MetricSlot.Second, mixed.Shows(SlotKind.Tir, 7 * Day, but: MetricSlot.Third));
        Assert.Null(mixed.Shows(SlotKind.Tir, 7 * Day, but: MetricSlot.Second));
    }

    /// <summary>#315: always three metrics, active insulin one of them once: choosing it where another metric has it swaps the
    /// two; not chosen, they start from the pump's defaults.</summary>
    [Fact]
    public void ChoosingActiveInsulinSwapsTheTwo()
    {
        static string Of(MetricSlot slot, RingSpec r) =>
            GraphConfig.SlotsText(new GraphConfig().WithMetric(slot, r, sendsIob: true).Slots!);
        Assert.Equal("TIR:604800:0,IOB:0:0,TIR:2592000:1", Of(MetricSlot.Second, RingSpec.Insulin));
        Assert.Equal("TIR:2592000:1,TIR:604800:0,IOB:0:0", Of(MetricSlot.Third, RingSpec.Insulin));
        Assert.Equal("IOB:0:0,TIR:604800:0,TIR:2592000:1", Of(MetricSlot.Main, RingSpec.Insulin));
        Assert.Equal(
            "GMI:1209600:0,TIR:604800:0,TIR:2592000:1",
            Of(MetricSlot.Main, GraphConfig.PumpSlots.Showing(SlotKind.Gmi, MetricSlot.Main)));
    }

    /// <summary>A metric with too few readings says why in Settings › Metrics, in hours up to three days, then days.</summary>
    [Fact]
    public void AMetricHiddenForWantOfReadingsSaysWhy()
    {
        Assert.Equal(
            "Needs more readings: 12 h of the last 7 days, 42 h needed", new MetricNeed(12 * 3600, 7 * Day, 42 * 3600).Text);
        Assert.Equal(
            "Needs more readings: 6 days of the last 30 days, 8 days needed",
            new MetricNeed(0.2 * 30 * Day, 30 * Day, 0.25 * 30 * Day).Text);
        Assert.Equal(
            "Needs more readings: 0 min of the last 12 h, 3 h needed", new MetricNeed(0, 43_200, 10_800).Text);
    }

    /// <summary>The example's treatments mute as long as the rules in use (#342).</summary>
    [Fact]
    public void TheExampleMutesByTheRulesInUse()
    {
        var m = Model();
        Assert.Equal((3600d, 900d), (m.ExampleQuiet.Rapid, m.ExampleQuiet.Carbs));
        m.Alerts.Update(s => s with
        {
            MuteAfterInsulin = s.MuteAfterInsulin with { Min = 90 },
            MuteAfterCarbs = s.MuteAfterCarbs with { On = false },
        });
        Assert.Equal((5400d, (double?)null), (m.ExampleQuiet.Rapid, m.ExampleQuiet.Carbs));
    }

    /// <summary>contracts/pump/words.json: the pumps' own words, and what each source sends.</summary>
    [Fact]
    public void EachPumpsWordsAreItsOwn()
    {
        var json = Contracts.Object("pump/words.json");
        foreach (var model in json.Array("models"))
        {
            var words = PumpWords.Of(model.String("id") + "_x");
            Assert.NotEqual(PumpWords.Plain, words);
            Assert.Contains(model.Child("auto").String("en")!, words.Status(OverrideKind.Manual).Detail);
            Assert.Equal(model.Child("less").String("en"), words.Less);
        }
        Assert.Equal(PumpWords.Plain, PumpWords.Of(null));
        Assert.Equal(PumpWords.Plain, PumpWords.Of("dana_i"));
        Assert.Null(PumpWords.Plain.Less);
        foreach (var source in json.Array("sources"))
        {
            var info = Scratch.Pump(source.String("id")!, system: null).Source!;
            Assert.Equal(
                source.Element.GetProperty("sends").EnumerateArray().Select(e => e.GetString()!).Order(),
                PumpWords.Sends(info).Select(k => k.RawValue).Order());
            Assert.Contains(FloorKind.Holding, PumpWords.OnLine(info));
        }
    }

    /// <summary>Without a pump everything of a pump's says what it needs; with one, nothing does.</summary>
    [Fact]
    public void WhatNeedsAPumpSaysSo()
    {
        var pen = Model();
        Assert.NotNull(pen.PumpNeeds);
        Assert.NotNull(pen.InsulinNeeds);
        // a pump is chosen with the source: the way there is offered only once that page exists
        Assert.Equal(SettingsPane.Source.Exists, pen.PumpNeeds.Fix != null);
        pen.UsePump(PumpSystem.MiniMed);
        Assert.True(pen.PumpNeeds is { Fix: null });
        var pump = Model("minimed");
        Assert.True(pump.PumpNeeds is null && pump.InsulinNeeds is null);
        Assert.Equal("MiniMed 780G", pump.PumpName);
    }

    /// <summary>An order goes one place at a time, and stops at its ends.</summary>
    [Fact]
    public void AnOrderMovesOnePlace()
    {
        var order = new GraphConfig().RingOrder;
        var moved = RingOrderList.Step(order, 0, 1);
        Assert.Equal((order[1], order[0]), (moved[0], moved[1]));
        Assert.Equal(order, RingOrderList.Step(moved, 1, -1));
        Assert.Equal(order, RingOrderList.Step(order, 0, -1));
        Assert.Equal(order, RingOrderList.Step(order, order.Count - 1, 1));
        Assert.Equal($"2 of {order.Count}", RingOrderList.Place(order, 1));
    }
}
