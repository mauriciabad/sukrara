// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Sukrara.App;
using Sukrara.Graph;
using Windows.Graphics;

namespace Sukrara.Desktop;

/// <summary>Puts a window as large as its content beside the taskbar, where the panel opens (AppWindows.swift's
/// <c>underMenuBar</c>): the panel and <i>Add treatment</i>, which takes the panel's place.</summary>
static class BesideTaskbar
{
    /// <summary>A small window's distance from the taskbar and the screen's edge, as Windows' own flyouts keep.
    /// </summary>
    public const double Gap = 12;

    /// <summary>Sizes <paramref name="window"/> to <paramref name="root"/>, its content, and moves it beside
    /// <paramref name="beside"/>.</summary>
    /// <param name="root">The window's content, with its <c>Width</c> set.</param>
    /// <param name="beside">What it opens from, the tray icon or the glucose, in screen pixels; null = the corner
    /// Windows puts its own flyouts in.</param>
    /// <param name="gap">Its distance from the taskbar and the screen's edge, at 100 %.</param>
    public static void Place(Window window, FrameworkElement root, Rect? beside, double gap = Gap)
    {
        var area = beside is { } r
            ? DisplayArea.GetFromPoint(new PointInt32((int)r.MidX, (int)r.MidY), DisplayAreaFallback.Nearest)
            : DisplayArea.Primary;
        // first on that screen, so the window takes its scale
        window.AppWindow.Move(new PointInt32(area.WorkArea.X, area.WorkArea.Y));
        var (size, frame, scale) = Needs(window, root);
        var at = PanelPlace.Of(beside, Pixels(area.OuterBounds), Pixels(area.WorkArea), size, gap * scale);
        window.AppWindow.MoveAndResize(new RectInt32(
            (int)Math.Round(at.X - frame.X), (int)Math.Round(at.Y - frame.Y),
            (int)size.Width + (int)frame.Width, (int)size.Height + (int)frame.Height));
    }

    /// <summary>Sizes a window the person has moved to its content, which grew or shrank: it keeps its top, and goes up
    /// only where it would pass the end of its screen (AppWindows.swift's <c>keptWhole</c>).</summary>
    public static void Fit(Window window, FrameworkElement root)
    {
        var (size, frame, _) = Needs(window, root);
        var work = DisplayArea.GetFromWindowId(window.AppWindow.Id, DisplayAreaFallback.Nearest).WorkArea;
        var at = window.AppWindow.Position;
        var (w, h) = ((int)size.Width + (int)frame.Width, (int)size.Height + (int)frame.Height);
        var y = Math.Max(Math.Min(at.Y, work.Y), Math.Min(at.Y, work.Y + work.Height - h));
        window.AppWindow.MoveAndResize(new RectInt32(at.X, y, w, h));
    }

    /// <summary>The content's size in pixels, the frame nobody sees that Windows keeps around it (ResizeClient counts a
    /// title bar too), and the window's scale.</summary>
    static (Size Size, Rect Frame, double Scale) Needs(Window window, FrameworkElement root)
    {
        var hwnd = WinRT.Interop.WindowNative.GetWindowHandle(window);
        var scale = Native.GetDpiForWindow(hwnd) / 96.0;
        root.Measure(new Windows.Foundation.Size(root.Width, 4000));
        return (
            new Size(Math.Ceiling(root.DesiredSize.Width * scale), Math.Ceiling(root.DesiredSize.Height * scale)),
            Native.FrameOf(hwnd), scale);
    }

    static Rect Pixels(RectInt32 r) => new(r.X, r.Y, r.Width, r.Height);
}
