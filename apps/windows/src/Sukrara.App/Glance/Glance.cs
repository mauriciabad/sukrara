// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The glucose that is always in sight, on the taskbar or floating (docs/65-windows-look.md; the Mac's menu bar
/// item): what to show, where, and every way to move it, hide it and get it back.</summary>
sealed class Glance : IDisposable
{
    readonly AppModel model;
    readonly GlanceWindow window = new();
    readonly TaskbarButtons buttons = new();
    /// <summary>Hidden by <i>Hide for…</i> until then; it comes back by itself.</summary>
    DateTimeOffset? hiddenUntil;
    /// <summary>Its centre while it is being dragged.</summary>
    Point? dragged;
    /// <summary>What it says, worked out when the data or a setting changes: following the taskbar twice a second costs
    /// nothing.</summary>
    MenubarTitle? title;
    readonly OnScreen<Picture> screen;

    /// <summary>The button went down on it: what is open now may close before the click ends.</summary>
    public event Action? Pressed;
    public event Action? Clicked;
    public event Action<Point>? MenuAsked;
    /// <summary>Windows or an installer asks the app to end.</summary>
    public event Action? CloseAsked;

    /// <summary>Where the person wants it.</summary>
    public GlanceSettings Settings { get; }

    public Glance(AppModel model)
    {
        this.model = model;
        Settings = new GlanceSettings(model);
        screen = new OnScreen<Picture>("the glucose on the taskbar", Draw, window.Hide);
        model.Changed += Changed;
        window.Pressed += () => Pressed?.Invoke();
        window.Clicked += () => Clicked?.Invoke();
        window.CloseAsked += () => CloseAsked?.Invoke();
        window.MenuAsked += p => MenuAsked?.Invoke(p);
        window.HoverChanged += Update;
        window.Ticked += Update;
        window.AppsChanged += buttons.Look;
        window.Dragged += p => { dragged = p; Update(); };
        window.Dropped += Drop;
        Update();
    }

    /// <summary>The window its menu belongs to.</summary>
    public nint Handle => window.Handle;

    /// <summary>Where it is, for the panel to open beside it; null = hidden.</summary>
    public Rect? Place => window.Visible ? window.At : null;

    public bool Hidden => hiddenUntil is { } until && until > DateTimeOffset.Now;

    public void HideFor(TimeSpan time) => HideUntil(DateTimeOffset.Now + time);

    /// <summary>Until the next morning.</summary>
    public void HideUntilTomorrow() => HideUntil(Tomorrow(DateTimeOffset.Now, TimeZoneInfo.Local));

    void HideUntil(DateTimeOffset until) { hiddenUntil = until; Update(); }

    public void ShowAgain() { hiddenUntil = null; Update(); }

    /// <summary>6:00 of the day after <paramref name="now"/>, in the person's time zone (also the night the clocks change).
    /// </summary>
    internal static DateTimeOffset Tomorrow(DateTimeOffset now, TimeZoneInfo zone)
    {
        var morning = TimeZoneInfo.ConvertTime(now, zone).Date.AddDays(1).AddHours(6);
        return new DateTimeOffset(morning, zone.GetUtcOffset(morning));
    }

    void Changed()
    {
        title = null; // worked out with the picture: if it can't be, the old one goes
        Update();
    }

    void Drop(Point mouse)
    {
        var back = GlancePlace.Drops(mouse, Taskbar.Read(buttons.Last));
        if (!back && dragged is { } at) Settings.At = at;
        dragged = null;
        Settings.Place = back ? GlucosePlace.Taskbar : GlucosePlace.Floating;
        Update();
    }

    void Update()
    {
        if (hiddenUntil is { } until && until <= DateTimeOffset.Now) hiddenUntil = null;
        var dragging = dragged != null;
        var asked = (dragging || !Hidden) && Settings.Place != GlucosePlace.IconOnly;
        buttons.Wanted = dragging || asked && Settings.Place == GlucosePlace.Taskbar;
        screen.Show(() =>
        {
            if (!asked) return null;
            title ??= model.MenubarTitle;
            // judged where it is going to be, not where it last was: a film on one screen hides nothing on the other
            return Target(title) is { } t && (dragging || !Taskbar.IsCovered(t.Spot.At.Center)) ? t : null;
        });
        if (window.Visible) window.StayOnTop();
    }

    /// <summary>It stands before Start, not beside the clock.</summary>
    bool first;

    /// <summary>What to draw and where.</summary>
    readonly record struct Picture(
        MenubarTitle Title, GlanceSpot Spot, double Height, double Scale, bool Floating, bool Dark, bool Lit);

    /// <summary>null = nowhere now: with a taskbar that hid by itself, or while the screens change.</summary>
    Picture? Target(MenubarTitle title)
    {
        var (dark, lit) = (TrayIcon.TaskbarIsDark, window.Hovered);
        if (dragged == null && Settings.Place == GlucosePlace.Taskbar && Taskbar.Read(buttons.Last) is { } bar)
        {
            // it slides away with a taskbar that hides by itself
            if (bar.Hidden) return null;
            var height = GlancePicture.OnTaskbar((bar.Vertical ? bar.Bar.Width : bar.Bar.Height) / bar.Scale);
            var spot = GlancePlace.OnTaskbar(
                bar, (room, vertical) => GlancePicture.SizeOf(title, height, bar.Scale, room, vertical, floating: false), first);
            // a taskbar full of apps: the number doesn't go, it floats over the clock
            if (spot is { } s)
            {
                first = GlancePlace.IsFirst(s, bar);
                return new Picture(title, s, height, bar.Scale, Floating: false, dark, lit);
            }
        }
        var scale = Native.GetDpiForWindow(window.Handle) / 96.0;
        var tall = GlancePicture.Height(Settings.Size);
        var size = GlancePicture.SizeOf(title, tall, scale, MenubarRoom.All, vertical: false, floating: true);
        var centre = dragged ?? (Settings.Place == GlucosePlace.Floating ? Settings.At : null);
        return GlancePlace.Floating(centre, size, Taskbar.Screens(), 12 * scale) is { } at
            ? new Picture(title, new GlanceSpot(at, MenubarRoom.All, false), tall, scale, Floating: true, dark, lit) : null;
    }

    bool Draw(Picture p)
    {
        using var picture = GlancePicture.Draw(
            p.Title, p.Height, p.Spot.At.Size, p.Scale, p.Dark, p.Spot.Room, p.Spot.Vertical, p.Floating, p.Lit);
        return window.Show(picture, p.Spot.At.Origin, p.Title.AccessibilityLabel, p.Title.Tooltip, p.Dark);
    }

    public void Dispose()
    {
        model.Changed -= Changed;
        buttons.Dispose();
        window.Dispose();
    }
}
