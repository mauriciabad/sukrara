// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Where the person sees their glucose besides the tray icon (Settings › Taskbar; docs/65-windows-look.md).
/// </summary>
enum GlucosePlace
{
    /// <summary>On the taskbar, left of the ^, like the clock (A2; from the start).</summary>
    [Raw("taskbar")] Taskbar,
    /// <summary>Floating over the other windows, where they leave it (C2).</summary>
    [Raw("floating")] Floating,
    [Raw("icon")] IconOnly,
}

/// <summary>The floating glucose's size: its height in points.</summary>
enum FloatingSize { [Raw("small")] Small, [Raw("medium")] Medium, [Raw("large")] Large }

/// <summary>Where the taskbar is and what is on it, in screen pixels (<see cref="Taskbar.Read"/>).</summary>
/// <param name="Bar">The whole taskbar.</param>
/// <param name="Tray">The notification area: the ^, the icons and the clock.</param>
/// <param name="Apps">The room of the apps' buttons; null = unknown.</param>
/// <param name="Scale">Pixels per point there.</param>
/// <param name="Screen">The screen it is on.</param>
/// <param name="Widgets">The widgets' button where it stands before the apps (a taskbar with its apps in the middle).</param>
readonly record struct TaskbarInfo(Rect Bar, Rect? Tray, Rect? Apps, double Scale, Rect Screen, Rect? Widgets = null)
{
    /// <summary>With the widgets' button counted to the notification area where it stands beside it (a taskbar with its
    /// apps at the left): the glucose goes between it and the apps.</summary>
    public static TaskbarInfo Of(Rect bar, Rect? tray, Rect? apps, Rect? widgets, double scale, Rect screen)
    {
        var vertical = bar.Height > bar.Width;
        if (widgets is { } w && tray is { } t
            && (vertical ? w.MinY >= (apps?.MaxY ?? bar.MidY) : w.MinX >= (apps?.MaxX ?? bar.MidX)))
            return new TaskbarInfo(bar, t.Union(w), apps, scale, screen);
        return new TaskbarInfo(bar, tray, apps, scale, screen, widgets);
    }

    /// <summary>A taskbar at the left or right side.</summary>
    public bool Vertical => Bar.Height > Bar.Width;

    /// <summary>Slid away by itself: only an edge of it is on the screen.</summary>
    public bool Hidden => (Bar.Intersection(Screen) is { } seen ? Vertical ? seen.Width : seen.Height : 0)
        < (Vertical ? Bar.Width : Bar.Height) / 2;
}

/// <summary>A screen: all of it, and what taskbars leave free of it (screen pixels).</summary>
readonly record struct ScreenInfo(Rect Whole, Rect Work);

/// <summary>Where the glucose stands and how much of it. Pure, in screen pixels.</summary>
readonly record struct GlanceSpot(Rect At, MenubarRoom Room, bool Vertical);

static class GlancePlace
{
    /// <summary>The room between the glucose and what is beside it on the taskbar, points.</summary>
    const double Gap = 6;

    /// <summary>On <paramref name="bar"/>, left of the notification area, as tall as the taskbar (above it at a side
    /// taskbar). With little room first the sparkline goes, then the arrow, never the number: what the apps' buttons leave
    /// free decides. Windows 11 has the apps in the middle: where more of the glucose fits before Start than beside the clock, it
    /// stands there. null = not even the number fits, or the taskbar is hidden.</summary>
    /// <param name="bar">The taskbar.</param>
    /// <param name="sizeOf">The size of the glucose, pixels, for each amount of room.</param>
    /// <param name="first">It stands before Start now, and stays there while as much of it fits: apps come and go, and it
    /// shouldn't.</param>
    public static GlanceSpot? OnTaskbar(TaskbarInfo bar, Func<MenubarRoom, bool, Size> sizeOf, bool first = false)
    {
        if (bar.Hidden) return null;
        var gap = Gap * bar.Scale;
        if (bar.Vertical)
        {
            var end = (bar.Tray?.MinY ?? bar.Bar.MaxY) - gap;
            foreach (var room in new[] { MenubarRoom.NoSpark, MenubarRoom.ValueOnly })
            {
                var s = sizeOf(room, true);
                if (s.Width > bar.Bar.Width || end - s.Height < (bar.Apps?.MaxY ?? bar.Bar.MinY)) continue;
                return new GlanceSpot(new Rect(bar.Bar.MinX, end - s.Height, bar.Bar.Width, s.Height), room, true);
            }
            return null;
        }
        GlanceSpot? Between(double left, double right, bool atLeft)
        {
            foreach (var room in new[] { MenubarRoom.All, MenubarRoom.NoSpark, MenubarRoom.ValueOnly })
            {
                var w = sizeOf(room, false).Width;
                if (right - w >= left)
                    return new GlanceSpot(new Rect(atLeft ? left : right - w, bar.Bar.MinY, w, bar.Bar.Height), room, false);
            }
            return null;
        }
        var clock = Between(bar.Apps?.MaxX ?? bar.Bar.MinX, (bar.Tray?.MinX ?? bar.Bar.MaxX) - gap, atLeft: false);
        var start = bar.Apps is { } apps
            ? Between((bar.Widgets?.MaxX ?? bar.Bar.MinX) + gap, apps.MinX - gap, atLeft: true) : null;
        if (clock is not { } last || start is not { } before) return clock ?? start;
        return before.Room < last.Room || before.Room == last.Room && first ? before : last;
    }

    /// <summary>Whether <paramref name="spot"/> is the one before Start.</summary>
    public static bool IsFirst(GlanceSpot spot, TaskbarInfo bar) => bar.Apps is { } apps && spot.At.MaxX <= apps.MinX;

    /// <summary>Floating with its centre at <paramref name="centre"/>, always whole on a screen's work area: on the screen
    /// that has the centre (also over its taskbar), else (a screen that is gone) above the clock of the main one. null = Windows
    /// lists no screen (they are changing): stay where it is.</summary>
    /// <param name="centre">Where the person left it; null = nowhere yet.</param>
    /// <param name="size">Its size, pixels.</param>
    /// <param name="screens">Every screen, the main one first.</param>
    /// <param name="gap">Its distance from the corner when it has no place yet.</param>
    public static Rect? Floating(Point? centre, Size size, IReadOnlyList<ScreenInfo> screens, double gap)
    {
        if (screens.Count == 0) return null;
        var on = screens[0].Work;
        var known = false;
        if (centre is { } c)
            foreach (var s in screens)
                if (s.Whole.Contains(c)) { (on, known) = (s.Work, true); break; }
        var x = known ? centre!.Value.X - size.Width / 2 : on.MaxX - size.Width - gap;
        var y = known ? centre!.Value.Y - size.Height / 2 : on.MaxY - size.Height - gap;
        return new Rect(
            Math.Max(on.MinX, Math.Min(x, on.MaxX - size.Width)), Math.Max(on.MinY, Math.Min(y, on.MaxY - size.Height)),
            size.Width, size.Height);
    }

    /// <summary>Where the words of its size go while the mouse rests on it: in the middle above it, below it where the screen
    /// ends, never over it.</summary>
    public static Point Words(Rect glucose, Size words, ScreenInfo screen, double gap)
    {
        var above = glucose.MinY - gap - words.Height;
        return new Point(
            Math.Max(screen.Work.MinX, Math.Min(glucose.MidX - words.Width / 2, screen.Work.MaxX - words.Width)),
            above >= screen.Whole.MinY ? above : glucose.MaxY + gap);
    }

    /// <summary>Whether letting go of it at <paramref name="p"/> puts it back on the taskbar.</summary>
    public static bool Drops(Point p, TaskbarInfo? bar) => bar is { Hidden: false } b && b.Bar.Contains(p);

    /// <summary>A window that covers its whole screen without a frame: a film, a game, a presentation. The glucose hides
    /// under it. A maximized window isn't one, also where the taskbar hides by itself.</summary>
    public static bool FullScreen(Rect window, Rect screen, bool framed, string className) =>
        !framed && window.Contains(screen) && className is not ("Progman" or "WorkerW" or "Shell_TrayWnd"
            or "Shell_SecondaryTrayWnd" or "XamlExplorerHostIslandWindow" or "Windows.UI.Core.CoreWindow");
}
