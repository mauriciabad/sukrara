// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Input;
using Sukrara.App;
using Sukrara.Graph;
using Windows.Graphics;

namespace Sukrara.Desktop;

/// <summary>The panel at the tray icon (PanelView.swift and StatusItemController's popover): the card and, under it, what
/// can be done. It opens on a click and closes on Esc, a click elsewhere or a second click.</summary>
public sealed partial class PanelWindow : Window
{
    /// <summary>The panel's distance from the taskbar and the screen's edge, as Windows' own flyouts keep.</summary>
    const int Gap = 12;

    readonly AppModel model;
    readonly TrayIcon tray;
    /// <summary>When it last closed: the click that closes it (by taking the focus) also reaches the icon, and must not
    /// open it again.</summary>
    long closedAt;
    /// <summary>What it opened from, the tray icon or the glucose, and stands beside (screen pixels).</summary>
    Rect? from;

    internal PanelWindow(AppModel model, TrayIcon tray)
    {
        (this.model, this.tray) = (model, tray);
        InitializeComponent();
        var frame = OverlappedPresenter.Create();
        (frame.IsResizable, frame.IsMaximizable, frame.IsMinimizable, frame.IsAlwaysOnTop) = (false, false, false, true);
        frame.SetBorderAndTitleBar(hasBorder: true, hasTitleBar: false);
        AppWindow.SetPresenter(frame);
        AppWindow.IsShownInSwitchers = false;
        Activated += (_, e) => { if (e.WindowActivationState == WindowActivationState.Deactivated) Hide(); };
        // the app ends with Quit, never with this window: Alt+F4 only puts it away
        AppWindow.Closing += (_, e) => { e.Cancel = true; Hide(); };
        Root.SizeChanged += (_, _) => { if (AppWindow.IsVisible) Place(); };
        model.Changed += Update;
        Update();
    }

    internal void Toggle(Rect? beside)
    {
        if (AppWindow.IsVisible) Hide();
        else if (Environment.TickCount64 - closedAt > 250) Open(beside);
    }

    internal void Open(Rect? beside)
    {
        from = beside;
        model.Tick(DateTimeOffset.Now);
        Place();
        AppWindow.Show(activateWindow: true);
        Activate();
        Native.SetForegroundWindow(WinRT.Interop.WindowNative.GetWindowHandle(this));
    }

    void Hide()
    {
        if (!AppWindow.IsVisible) return;
        closedAt = Environment.TickCount64;
        AppWindow.Hide();
    }

    void Escape(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs e)
    {
        e.Handled = true;
        Hide();
        tray.Focus();
    }

    void Update()
    {
        Strip.Visibility = Shown(model.Plan.Mode is LaunchMode.Fixture);
        var reason = model.NoDataReason;
        Reason.Visibility = Shown(reason != null);
        Card.Visibility = Shown(reason == null);
        ReasonTitle.Text = reason ?? "";
        ReasonText.Text = reason == null ? "" : L10n.T(
            "Sukrara for Windows is being built. It has no way to receive your readings, and it can't alert you.");
        Card.Show(model);
    }

    static Visibility Shown(bool yes) => yes ? Visibility.Visible : Visibility.Collapsed;

    /// <summary>Beside what it opened from, inside the screen that is on, wherever the taskbar is.</summary>
    void Place()
    {
        var at = from;
        var area = at is { } r
            ? DisplayArea.GetFromPoint(new PointInt32((int)r.MidX, (int)r.MidY), DisplayAreaFallback.Nearest)
            : DisplayArea.Primary;
        var hwnd = WinRT.Interop.WindowNative.GetWindowHandle(this);
        // first on that screen, so the window takes its scale
        AppWindow.Move(new PointInt32(area.WorkArea.X, area.WorkArea.Y));
        var scale = Native.GetDpiForWindow(hwnd) / 96.0;
        Root.Measure(new Windows.Foundation.Size(Root.Width, 4000));
        var (w, h) = ((int)Math.Ceiling(Root.DesiredSize.Width * scale), (int)Math.Ceiling(Root.DesiredSize.Height * scale));
        var p = PanelPlace.Of(
            at, new Rect(area.OuterBounds.X, area.OuterBounds.Y, area.OuterBounds.Width, area.OuterBounds.Height),
            new Rect(area.WorkArea.X, area.WorkArea.Y, area.WorkArea.Width, area.WorkArea.Height), new Size(w, h),
            Gap * scale);
        // the size is the content's: around it Windows keeps a frame nobody sees (ResizeClient counts a title bar too)
        var frame = Native.FrameOf(hwnd);
        AppWindow.MoveAndResize(new RectInt32(
            (int)Math.Round(p.X - frame.X), (int)Math.Round(p.Y - frame.Y), w + (int)frame.Width, h + (int)frame.Height));
    }
}
