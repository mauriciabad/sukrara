// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>Settings › Pump (<c>GraphConfig.Pump</c>, schema section <c>pump</c>): changing each setting changes the
/// drawn card or the rate the pump logic computes (docs/54 S1). The made-up day of
/// <see cref="PumpDayScene"/>.</summary>
public class PumpSettingsTests
{
    const long Now = PumpDayScene.Now;

    static byte[] Pixels(GraphConfig cfg)
    {
        var marks = PumpDayScene.Marks();
        var data = new CardData
        {
            Readings = PumpDayScene.Readings(),
            Marks = marks,
            Now = Now,
            // each bolus quiets highs for 3 h: its mute line, while her settings draw it
            Alerts = new CardAlerts { MuteEnds = marks.ToValueMap(m => m.Id, m => m.T + 3 * 3600) },
            Pump = PumpDayScene.Card("less", "temp") with
            {
                States = [new PumpCard.State(OverrideKind.Less, Now - 1800, Now + 3600)],
                Parts = [new PumpCard.Part(PartKind.Insulin, Units: 112, LeftS: 180_000)],
            },
        };
        using var img = GlucoseCard.Image(
            CardSurface.MenubarCard, new Size(380, 300), cfg with { Hours = 4 }, data, GlucoseUnit.Mgdl, dark: false,
            scale: 2, words: CardWords.En);
        return img.Bytes;
    }

    static readonly GraphConfig Base = new()
    {
        Pump = new PumpLook { Line = [.. PumpLook.LineDefaults, FloorKind.Holding] },
    };

    [Fact]
    public void EachLookSettingChangesTheCard()
    {
        var before = Pixels(Base);
        void Changes(string name, GraphConfig c) => Assert.False(before.AsSpan().SequenceEqual(Pixels(c)), name);
        void Look(string name, Func<PumpLook, PumpLook> edit) => Changes(name, Base with { Pump = edit(Base.Pump) });
        Assert.Contains(before, b => b != 0);
        Look("shape", p => p with { Shape = PumpShapeKind.Cookie });
        Look("the longest tip", p => p with { Scale = new PumpScale(Auto: false, TipTimes: 0, TipExtra: 0.6) });
        Look("the darkest colour", p => p with { Scale = new PumpScale(Auto: false, ColourTimes: 0, ColourExtra: 40) });
        Look("the reservoir's text", p => p with { Reservoir = BadgeFormat.Units });
        Changes("no reservoir", Base with { Reservoir = false });
        Changes("no active insulin graph", Base with { IobGraph = false });
        Changes("no status line", Base with { PumpLine = false });
        Look("mode names", p => p with { ModeNames = p.ModeNames.With(OverrideKind.Less, "Gym") });
        Look("one status on the line", p => p with { Line = [FloorKind.Stopped, FloorKind.Paused] });
        Look("bands", p => p with { Bands = [] });
        Changes("mute lines", Base with { Marks = PumpLook.Marks(Base.Marks, pump: true) });
    }

    [Fact]
    public void TheStoredFormsGoBothWays()
    {
        Assert.Equal(PumpBands.Defaults, PumpLook.Kinds(PumpLook.BandsText(PumpBands.Defaults)));
        Assert.Equal("less,more,paused,limited,manual,holding", PumpLook.BandsText(PumpBands.Defaults));
        Assert.Equal(PumpLook.LineDefaults, PumpLook.Kinds(PumpLook.KindsText(PumpLook.LineDefaults)));
        var none = ValueMap<OverrideKind, string>.Empty;
        var names = none.With(OverrideKind.Less, "Gym \"A\"").With(OverrideKind.Sleep, "Night");
        Assert.Equal(names, PumpLook.ModeNamesOf(PumpLook.ModeNamesText(names)));
        Assert.Equal("", PumpLook.ModeNamesText(none));
        Assert.Equal(none, PumpLook.ModeNamesOf("not json"));
        Assert.Equal(
            none.With(OverrideKind.Less, "Gym"), PumpLook.ModeNamesOf("""{"less":"Gym","more":" ","nope":"x"}"""));
        // a number beside the glucose reads as a glucose, a goal or insulin: never a name, also from a wearer's phone
        Assert.Equal(
            none.With(OverrideKind.Sleep, "2nd shift"),
            PumpLook.ModeNamesOf("""{"less":"120","more":"5.5","sleep":"2nd shift"}"""));
        Assert.Equal("", PumpLook.ModeNamesText(none.With(OverrideKind.Less, "120")));
        var m = PumpLook.Marks(MarkShow.Defaults, pump: true);
        Assert.False(PumpLook.MuteLines(m));
        Assert.True(m.Has("rapid", MarkShow.Point));
        Assert.Equal(MarkShow.Defaults, PumpLook.Marks(m, pump: false));
        ValueSet<OverrideKind> on = [OverrideKind.Sleep, OverrideKind.Paused];
        Assert.Equal("paused,sleep", PumpLook.StatusesText(on));
        Assert.Equal(on, PumpLook.StatusesOf("sleep, paused,nope"));
    }

    /// <summary>Two days of 0.05u auto basal every 5 min (0.6 u/h) and an automatic 0.3u correction every 3 h, the last
    /// one 20 min ago: in 30 min it counts, in 15 it doesn't; with corrections off nothing of it does.</summary>
    static PumpState State()
    {
        var doses = new List<AutoDose>();
        for (var t = Now - 2 * 86_400; t <= Now; t += 300)
        {
            doses.Add(new AutoDose(t, 0.05, false));
            if ((Now - 20 * 60 - t) % (3 * 3600) == 0) doses.Add(new AutoDose(t, 0.3, true));
        }
        return PumpDayScene.State() with
        {
            Source = new PumpSourceInfo(
                "test", "minimed_780g", PumpAlgorithm.Pump, PumpDayScene.DoseOnly, PumpRank.Pump, EveryS: 300,
                DelayS: 60),
            Doses = [.. doses],
            Slots = PumpRate.Slots(doses),
            Intervals = [],
            Modes = [],
        };
    }

    static PumpNow Rate(PumpLook l) => State().Now(Now, l.Params(420, TimeZoneInfo.Utc))!;

    [Fact]
    public void EachRateSettingChangesTheRate()
    {
        var still = Rate(new PumpLook());
        var plain = Rate(new PumpLook { Corrections = false });
        Assert.NotEqual(still.Usual, plain.Usual);
        Assert.NotEqual(still.Rate.Uh, plain.Rate.Uh);
        Assert.NotEqual(still.Rate.Uh, Rate(new PumpLook { WindowMin = 15 }).Rate.Uh);
        var l = new PumpLook { Scale = new PumpScale(Auto: false, TipTimes: 0, TipExtra: 3) };
        Assert.Equal(3, Rate(l).Full);
        Assert.Equal(2 * still.Usual!.Value, still.Full!.Value, 9);
        // the card the app builds reads the same params
        Assert.Equal(Rate(l).Rate.Uh, PumpCard.Of(State(), Now, l.Params(420, TimeZoneInfo.Utc))!.Rate);
    }

    /// <summary>The look compares by what it holds (it is part of <c>GraphConfig</c>, whose changes redraw).</summary>
    [Fact]
    public void TheLookComparesByContent()
    {
        var a = new PumpLook { Line = [FloorKind.Paused, FloorKind.Stopped] };
        Assert.Equal(a, new PumpLook { Line = [FloorKind.Stopped, FloorKind.Paused] });
        Assert.NotEqual(a, new PumpLook());
        Assert.Equal(new PumpLook(), new PumpLook { ModeNames = PumpLook.ModeNamesOf("{}") });
    }
}
