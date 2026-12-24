// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using static Sukrara.App.MenubarPicture;

namespace Sukrara.App.Tests;

/// <summary>Active insulin beside the glucose on the taskbar (the Mac's MenubarPumpTests; <c>pump.iobBeside</c>):
/// glucose alone by default; with the setting "124 2.4u", after the value, its arrow and its sparkline, struck while
/// the pump data is old, gone once lost; Narrator says it after the value's sentence.</summary>
public class MenubarPumpTests
{
    static readonly MenubarStyle withInsulin = new(PumpIob: true);

    static MenubarTitle Title(double mgdl = 124, long? pumpAge = 60, MenubarStyle? style = null) => Titles.Of(
        Titles.Hours(mgdl, rate: 0.2, pump: pumpAge is { } age
            ? new PumpCard { T = (long)Titles.T - age, Iob = 2.4, Rate = 0.85, Stale = 600, Lost = 3600 } : null),
        style ?? withInsulin);

    [Fact]
    public void GlucoseAloneByDefault()
    {
        var t = Title(style: new MenubarStyle());
        Assert.Null(t.Iob);
        Assert.DoesNotContain(Part.Iob, Parts(t));
        Assert.DoesNotContain("u", t.Text);
    }

    [Fact]
    public void ActiveInsulinAfterTheValueWhenChosen()
    {
        var t = Title();
        Assert.Equal(("2.4u", false), (t.Iob, t.IobStruck));
        Assert.EndsWith(" 2.4u", t.Text, StringComparison.Ordinal);
        Assert.EndsWith(". Active insulin 2.4 units", t.AccessibilityLabel, StringComparison.Ordinal);
        // last in the picture, after the arrow and the sparkline (they are the glucose's)
        Assert.Equal([Part.Value, Part.Mark, Part.Spark, Part.Iob], Parts(t));
        Assert.True(SizeOf(t, 24, MenubarRoom.All).Width > SizeOf(Title(style: new()), 24, MenubarRoom.All).Width);
    }

    [Fact]
    public void OldIsStruckAndLostIsGone()
    {
        var old = Title(pumpAge: 22 * 60);
        Assert.Equal(("2.4u", true), (old.Iob, old.IobStruck));
        Assert.Contains("old pump data", old.AccessibilityLabel);
        Assert.Null(Title(pumpAge: 2 * 3600).Iob);
        Assert.Null(Title(pumpAge: null).Iob);
    }

    [Fact]
    public void EveryLayoutPutsItLast()
    {
        foreach (var trend in MenubarTrend.AllCases)
            foreach (var value in MenubarValue.AllCases)
                Assert.Equal(Part.Iob, Parts(Title(50, style: new(value, Trend: trend, PumpIob: true)))[^1]);
    }

    [Fact]
    public void StyleReadsTheStoredSwitch()
    {
        var store = new InMemorySettingsStore();
        Assert.False(new MenubarStyle(store).PumpIob);
        foreach (var shown in new[] { "after", "first" })
        {
            store.Set(shown, WindowsSettings.MenubarPumpIob);
            Assert.True(new MenubarStyle(store).PumpIob);
        }
    }

    [Fact]
    public void GlanceFollowsThePumpCard()
    {
        var p = new PumpCard { T = 1000, Iob = -0.3, Stale = 600, Lost = 3600 };
        PumpGlance At(long now) => GlucoseCard.PumpGlance(p, now, CardWords.En)!;
        Assert.Equal(("−0.3u", PumpGlance.Age.Live), (At(1060).Beside, At(1060).Fresh));
        Assert.Equal("Active insulin -0.3 units", At(1060).Spoken);
        Assert.True(At(1700).Struck);
        Assert.Null(At(4700).Beside);
        Assert.Null(GlucoseCard.PumpGlance(null, 0));
    }
}
