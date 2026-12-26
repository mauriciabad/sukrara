// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Graph;

namespace Sukrara.App.Tests;

public class GlancePlaceTests
{
    /// <summary>A 1920 × 1080 screen at 125 % with Windows 11's taskbar, as read on a real PC.</summary>
    static readonly TaskbarInfo Bar = new(
        new Rect(0, 1020, 1920, 60), new Rect(1484, 1020, 436, 60), new Rect(469, 1020, 721, 60), 1.25, new Rect(0, 0, 1920, 1080));

    static Size SizeOf(MenubarRoom room, bool vertical) => vertical ? new(50, room == MenubarRoom.NoSpark ? 80 : 40)
        : new(room switch { MenubarRoom.All => 150, MenubarRoom.NoSpark => 90, _ => 60 }, 60);

    [Fact]
    public void ItStandsLeftOfTheNotificationAreaAsTallAsTheTaskbar()
    {
        var s = GlancePlace.OnTaskbar(Bar, SizeOf);
        Assert.Equal(new GlanceSpot(new Rect(1484 - 7.5 - 150, 1020, 150, 60), MenubarRoom.All, false), s);
    }

    [Theory]
    [InlineData(1326, nameof(MenubarRoom.All))]
    [InlineData(1327, nameof(MenubarRoom.NoSpark))]
    [InlineData(1387, nameof(MenubarRoom.ValueOnly))]
    [InlineData(1417, null)]
    public void WithLittleRoomTheSparklineGoesThenTheArrowNeverTheNumber(double appsEnd, string? room)
    {
        var s = GlancePlace.OnTaskbar(Bar with { Apps = new Rect(0, 1020, appsEnd, 60) }, SizeOf);
        Assert.Equal(room, s?.Room.ToString());
        if (s is { } spot) Assert.True(spot.At.MinX >= appsEnd, "it covers no app's button");
    }

    [Fact]
    public void WithoutExplorersInnerWindowsItGoesToTheTaskbarsEnd()
    {
        var s = GlancePlace.OnTaskbar(Bar with { Tray = null, Apps = null }, SizeOf);
        Assert.Equal(1920 - 7.5, s!.Value.At.MaxX);
    }

    /// <summary>With the apps at the left, Windows puts the widgets beside the clock.</summary>
    [Fact]
    public void TheWidgetsButtonBesideTheClockIsKeptClear()
    {
        Rect bar = new(0, 1020, 1920, 60), tray = new(1484, 1020, 436, 60), screen = new(0, 0, 1920, 1080);
        var beside = TaskbarInfo.Of(bar, tray, new Rect(0, 1020, 700, 60), new Rect(1290, 1020, 190, 60), 1.25, screen);
        Assert.Equal(1290 - 7.5, GlancePlace.OnTaskbar(beside, SizeOf)!.Value.At.MaxX);
        // centred apps: the widgets are at the far left, out of the way
        var centred = TaskbarInfo.Of(bar, tray, new Rect(469, 1020, 700, 60), new Rect(8, 1020, 190, 60), 1.25, screen);
        Assert.Equal(1484 - 7.5, GlancePlace.OnTaskbar(centred, SizeOf)!.Value.At.MaxX);
    }

    /// <summary>Windows 11 with many apps: 74 pixels are left beside the clock, and 236 between the widgets' button and Start (measured on
    /// a laptop, 2026-12-25). It goes where more of it fits, and comes back only when it no longer fits there.</summary>
    [Fact]
    public void WithManyAppsItStandsBeforeStart()
    {
        TaskbarInfo With(double start, double end) => TaskbarInfo.Of(
            new Rect(0, 1020, 1920, 60), new Rect(1484, 1020, 436, 60), new Rect(start, 1020, end - start, 60), new Rect(13, 1020, 55, 60),
            1.25, new Rect(0, 0, 1920, 1080));
        var few = GlancePlace.OnTaskbar(With(500, 1200), SizeOf)!.Value;
        Assert.Equal((MenubarRoom.All, 1484 - 7.5), (few.Room, few.At.MaxX));
        var many = GlancePlace.OnTaskbar(With(304, 1410), SizeOf)!.Value;
        Assert.Equal((MenubarRoom.All, 68 + 7.5), (many.Room, many.At.MinX));
        Assert.True(GlancePlace.IsFirst(many, With(304, 1410)));
        // an app is closed: there is room beside the clock again, and it stays
        Assert.Equal(many.At, GlancePlace.OnTaskbar(With(500, 1200), SizeOf, first: true)!.Value.At);
        // Start comes too near for all of it: back to the clock if more fits there
        Assert.Equal(1484 - 7.5, GlancePlace.OnTaskbar(With(90, 1200), SizeOf, first: true)!.Value.At.MaxX);
        // the apps at the left: nothing is before them
        Assert.Equal(1484 - 7.5, GlancePlace.OnTaskbar(With(68, 1410), SizeOf)!.Value.At.MaxX);
    }

    /// <summary>A taskbar that hides by itself says of its widgets' button only while it is there: the glucose stood on it for a moment
    /// as the taskbar came back (seen on a PC, 2026-12-26).</summary>
    [Fact]
    public void WhatStoodOnATaskbarThatSlidAwayIsKept()
    {
        TaskbarButtons.Found before = new(new Rect(304, 1020, 1106, 60), new Rect(13, 1020, 55, 60)), away = new(new Rect(304, 1078, 1106, 60), null);
        Assert.Equal(before, TaskbarButtons.Seen(null, () => before, () => false));
        Assert.Equal(before, TaskbarButtons.Seen(before, () => away, () => true));
        // nothing was read, or it is really gone: the widgets were turned off
        Assert.Equal(before, TaskbarButtons.Seen(before, () => null, () => false));
        Assert.Equal(away, TaskbarButtons.Seen(before, () => away, () => false));
    }

    [Fact]
    public void AtASideTaskbarItStandsAboveTheClock()
    {
        var side = new TaskbarInfo(
            new Rect(0, 0, 62, 1080), new Rect(0, 800, 62, 280), new Rect(0, 60, 62, 400), 1.25, new Rect(0, 0, 1920, 1080));
        var s = GlancePlace.OnTaskbar(side, SizeOf);
        Assert.Equal(new GlanceSpot(new Rect(0, 800 - 7.5 - 80, 62, 80), MenubarRoom.NoSpark, true), s);
    }

    [Fact]
    public void ItGoesWithATaskbarThatHidesByItself()
    {
        var away = Bar with { Bar = new Rect(0, 1078, 1920, 60) };
        Assert.True(away.Hidden);
        Assert.Null(GlancePlace.OnTaskbar(away, SizeOf));
        Assert.False(GlancePlace.Drops(new Point(900, 1079), away));
        Assert.False(Bar.Hidden);
    }

    static readonly ScreenInfo[] Screens =
    [
        new(new Rect(0, 0, 1920, 1080), new Rect(0, 0, 1920, 1020)),
        new(new Rect(-1280, 0, 1280, 1024), new Rect(-1280, 0, 1280, 984)),
    ];

    [Fact]
    public void ItFloatsWhereItWasLeftWholeOnThatScreen()
    {
        var size = new Size(200, 60);
        Assert.Equal(new Rect(400, 270, 200, 60), GlancePlace.Floating(new Point(500, 300), size, Screens, 15));
        // half out of the second screen: pushed in
        Assert.Equal(new Rect(-1280, 0, 200, 60), GlancePlace.Floating(new Point(-1279, 1), size, Screens, 15));
    }

    [Fact]
    public void OnAScreenThatIsGoneItComesBackOverTheClock()
    {
        var size = new Size(200, 60);
        var home = new Rect(1920 - 200 - 15, 1020 - 60 - 15, 200, 60);
        Assert.Equal(home, GlancePlace.Floating(new Point(3000, 500), size, Screens, 15));
        Assert.Equal(home, GlancePlace.Floating(null, size, Screens, 15));
    }

    /// <summary>A drag begins over the taskbar, and may end over the second screen's: it stays under the mouse's screen,
    /// above that taskbar, and never leaps to the clock.</summary>
    [Fact]
    public void OverATaskbarItStaysOnThatScreen()
    {
        var size = new Size(200, 60);
        Assert.Equal(new Rect(500, 960, 200, 60), GlancePlace.Floating(new Point(600, 1050), size, Screens, 15));
        Assert.Equal(new Rect(-740, 924, 200, 60), GlancePlace.Floating(new Point(-640, 1010), size, Screens, 15));
    }

    [Fact]
    public void WhileTheScreensChangeItHasNoPlace() =>
        Assert.Null(GlancePlace.Floating(new Point(500, 300), new Size(200, 60), [], 15));

    /// <summary>The mouse rests on it: the words never cover the number they are about, and stay whole on its
    /// screen.</summary>
    [Fact]
    public void ItsWordsStandBesideIt()
    {
        var screen = new ScreenInfo(new Rect(0, 0, 1920, 1080), new Rect(0, 0, 1920, 1020));
        var words = new Size(240, 25);
        Assert.Equal(new Point(1330, 987), GlancePlace.Words(new Rect(1400, 1020, 100, 60), words, screen, 8));
        // at the clock's end, and floating at the top
        Assert.Equal(new Point(1680, 987), GlancePlace.Words(new Rect(1850, 1020, 60, 60), words, screen, 8));
        Assert.Equal(new Point(0, 68), GlancePlace.Words(new Rect(0, 0, 100, 60), words, screen, 8));
        // beside a taskbar at the left
        var side = screen with { Work = new Rect(80, 0, 1840, 1080) };
        Assert.Equal(new Point(80, 667), GlancePlace.Words(new Rect(0, 700, 80, 40), words, side, 8));
    }

    [Fact]
    public void LettingGoOfItOverTheTaskbarPutsItBack()
    {
        Assert.True(GlancePlace.Drops(new Point(800, 1050), Bar));
        Assert.False(GlancePlace.Drops(new Point(800, 900), Bar));
        Assert.False(GlancePlace.Drops(new Point(800, 1050), null));
    }

    [Fact]
    public void ItHidesUnderAFilmNotUnderAMaximizedWindowOrTheDesktop()
    {
        var screen = new Rect(0, 0, 1920, 1080);
        Assert.True(GlancePlace.FullScreen(screen, screen, framed: false, "Chrome_WidgetWin_1"));
        Assert.False(GlancePlace.FullScreen(new Rect(-8, -8, 1936, 1096), screen, framed: true, "Notepad"));
        Assert.False(GlancePlace.FullScreen(new Rect(0, 0, 1920, 1020), screen, framed: false, "Game"));
        Assert.False(GlancePlace.FullScreen(screen, screen, framed: false, "WorkerW"));
    }

    [Theory]
    [InlineData("2026-12-24T23:50:00+01:00", "2026-12-25T06:00:00+01:00")]
    [InlineData("2026-12-25T01:00:00+01:00", "2026-12-26T06:00:00+01:00")]
    [InlineData("2027-03-27T22:00:00+01:00", "2027-03-28T06:00:00+02:00")] // the clocks change that night
    public void UntilTomorrowIsTheNextMorning(string now, string until) => Assert.Equal(
        DateTimeOffset.Parse(until, null),
        Glance.Tomorrow(DateTimeOffset.Parse(now, null), TimeZoneInfo.FindSystemTimeZoneById("Europe/Madrid")));
}
