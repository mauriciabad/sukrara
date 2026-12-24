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
    MenubarTitle title;
    /// <summary>What was drawn last: nothing is drawn again twice a second for nothing.</summary>
    (MenubarTitle, GlanceSpot, double, bool, bool, bool)? drawn;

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
        title = model.MenubarTitle;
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
        title = model.MenubarTitle;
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
        // judged where it is going to be, not where it last was: a film on one screen hides nothing on the other
        if (asked && Target() is { } t && (dragging || !Taskbar.IsCovered(t.Spot.At.Center))) Draw(t);
        else Hide();
    }

    /// <summary>What to draw and where.</summary>
    readonly record struct Shown(GlanceSpot Spot, double Height, double Scale, bool Floating);

    /// <summary>null = nowhere now: with a taskbar that hid by itself, or while the screens change.</summary>
    Shown? Target()
    {
        if (dragged == null && Settings.Place == GlucosePlace.Taskbar && Taskbar.Read(buttons.Last) is { } bar)
        {
            // it slides away with a taskbar that hides by itself
            if (bar.Hidden) return null;
            var height = GlancePicture.OnTaskbar((bar.Vertical ? bar.Bar.Width : bar.Bar.Height) / bar.Scale);
            var spot = GlancePlace.OnTaskbar(
                bar, (room, vertical) => GlancePicture.SizeOf(title, height, bar.Scale, room, vertical, floating: false));
            // a taskbar full of apps: the number doesn't go, it floats over the clock
            if (spot is { } s) return new Shown(s, height, bar.Scale, Floating: false);
        }
        var scale = Native.GetDpiForWindow(window.Handle) / 96.0;
        var tall = GlancePicture.Height(Settings.Size);
        var size = GlancePicture.SizeOf(title, tall, scale, MenubarRoom.All, vertical: false, floating: true);
        var centre = dragged ?? (Settings.Place == GlucosePlace.Floating ? Settings.At : null);
        return GlancePlace.Floating(centre, size, Taskbar.Screens(), 12 * scale) is { } at
            ? new Shown(new GlanceSpot(at, MenubarRoom.All, false), tall, scale, Floating: true) : null;
    }

    void Draw(Shown shown)
    {
        var (spot, height, scale, floating) = shown;
        var dark = TrayIcon.TaskbarIsDark;
        var now = (title, spot, scale, dark, floating, window.Hovered);
        if (drawn == now && window.Visible) { window.StayOnTop(); return; }
        drawn = now;
        using var picture = GlancePicture.Draw(
            title, height, spot.At.Size, scale, dark, spot.Room, spot.Vertical, floating, window.Hovered);
        window.Show(picture, spot.At.Origin, title.AccessibilityLabel);
    }

    void Hide()
    {
        drawn = null;
        window.Hide();
    }

    public void Dispose()
    {
        model.Changed -= Changed;
        buttons.Dispose();
        window.Dispose();
    }
}
