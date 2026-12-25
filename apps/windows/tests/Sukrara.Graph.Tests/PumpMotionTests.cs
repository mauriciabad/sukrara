// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>The panel's pump motion (docs/54 G7, <see cref="CardMotion"/>): paint only, the two ends drawn by the usual
/// rules and blended.</summary>
public class PumpMotionTests
{
    const long Now = 1_800_000_000;

    static readonly ValueList<GraphReading> Readings =
        [.. Enumerable.Range(0, 36).Select(i => new GraphReading(Now - (35 - i) * 300.0, 124, 0.3))];

    static PumpCard Pump(double iob, PumpFlow flow = PumpFlow.Flowing, params PumpCard.State[] states) => new()
    {
        T = Now - 60,
        Iob = iob,
        Rate = flow == PumpFlow.Flowing ? 0.8 : 0,
        Flow = flow,
        Usual = 0.6,
        States = [.. states],
    };

    static CardLayout Layout(PumpCard p, CardMotion? motion)
    {
        var st = CardSurface.MenubarCard.Style(new GraphConfig(), null, null, pump: p) with { Motion = motion };
        var (image, layout) = GlucoseCard.Render(
            new Size(332, 220), Readings, [], Now, st, GraphPalette.Of(false), CardSurface.MenubarCard);
        image.Dispose();
        return layout;
    }

    static readonly PumpCard Paused = Pump(
        2.4, PumpFlow.Paused, new PumpCard.State(OverrideKind.Paused, Now - 600, Now + 600));

    [Fact]
    public void TheNumberCountsFromTheOneBefore()
    {
        var p = Pump(2.4);
        string? Info(CardMotion? m) => Layout(p, m).First("slot.pump")?.Info;
        Assert.Contains("1.2", Info(new CardMotion(Pump(1.2), 0)));
        Assert.Contains("1.8", Info(new CardMotion(Pump(1.2), 0.5)));
        Assert.Equal(Info(null), Info(new CardMotion(Pump(1.2), 1)));
    }

    /// <summary>G7's gap: a slot leaving gives its room back with the motion, so the value grows with it instead of
    /// keeping the narrower room and snapping to full size at the end; the two ends are the still cards'.</summary>
    [Fact]
    public void TheValuesRoomMovesWithTheSlots()
    {
        var plain = Pump(2.4);
        static double Width(PumpCard p, CardMotion? m) => Layout(p, m).First("value.number")?.Box?.Width ?? 0;
        double Value(double t) => Width(plain, new CardMotion(Paused, t));
        double narrow = Width(Paused, null), wide = Width(plain, null);
        Assert.True(narrow < wide, $"{narrow} {wide}");
        Assert.True(Math.Abs(Value(0) - narrow) < 0.5);
        var steps = Enumerable.Range(0, 11).Select(i => Value(i / 10.0)).ToArray();
        Assert.True(steps.Zip(steps.Skip(1)).All(x => x.First <= x.Second + 0.01), string.Join(" ", steps));
        var half = Value(0.5);
        Assert.True(half > narrow + 0.5 && half < wide - 0.5, $"{narrow} {half} {wide}");
        Assert.True(Math.Abs(Value(0.99) - wide) < (wide - narrow) * 0.05);
        // a slot growing in: the value gives way first, then the slot comes
        var entering = Enumerable.Range(0, 11).Select(i => Width(Paused, new CardMotion(plain, i / 10.0))).ToArray();
        var all = string.Join(" ", entering);
        Assert.True(Math.Abs(entering[0] - wide) < 0.5 && Math.Abs(entering[10] - narrow) < 0.5, all);
        Assert.True(entering[5] < (wide + narrow) / 2, all);
    }

    /// <summary>The slots' layout is the card's own at every moment of the motion: the record never moves (the layout
    /// rules hold), only the paint does; every frame draws.</summary>
    [Fact]
    public void SlotsEnterLeaveAndMorphOnTheirOwnLayout()
    {
        var over = Pump(2.4, PumpFlow.PauseOver, new PumpCard.State(OverrideKind.PauseOver, Now - 60));
        static IEnumerable<string> Slot(PumpCard p, CardMotion? m) => Layout(p, m).All("slot").Select(e => e.Info);
        var still = Slot(over, null).ToArray();
        foreach (var k in new[] { 0, 0.25, 0.5, 0.75, 1 })
        {
            Assert.Equal(still, Slot(over, new CardMotion(Paused, k)));
            // a state entering and leaving
            Assert.NotEmpty(Slot(Paused, new CardMotion(Pump(2.4), k)));
            Assert.NotEmpty(Slot(Pump(2.4), new CardMotion(Paused, k)));
            // the pump card coming and going
            Assert.NotEmpty(Slot(Paused, new CardMotion(null, k)));
        }
        static string Key(PumpCard p, OverrideKind kind)
        {
            var pal = GraphPalette.Of(false);
            return Slots.Key(new SlotItem.State(
                PumpSlots.Of(p, Now, GlucoseUnit.Mgdl, CardWords.En)[0],
                PumpSlots.Inks(kind, pal, new PumpRgb(pal.Bg))));
        }
        Assert.Equal(Key(Paused, OverrideKind.Paused), Key(over, OverrideKind.PauseOver));
    }
}
