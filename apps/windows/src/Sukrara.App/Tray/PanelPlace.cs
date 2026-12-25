// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Where the panel opens: centred on the tray icon along the taskbar and clear of it, wherever the taskbar is,
/// always whole on its screen. Pure, in screen pixels.</summary>
static class PanelPlace
{
    /// <param name="icon">The tray icon; null = unknown: the corner Windows puts its own flyouts in.</param>
    /// <param name="screen">The whole screen.</param>
    /// <param name="work">The screen without the taskbar.</param>
    /// <param name="panel">The panel's size.</param>
    /// <param name="gap">Its distance from the taskbar and the screen's edges.</param>
    public static Point Of(Rect? icon, Rect screen, Rect work, Size panel, double gap)
    {
        // the taskbar is where the work area ends early; hidden by itself it leaves none: then it is at the edge
        // nearest to the icon
        double left = work.MinX - screen.MinX, top = work.MinY - screen.MinY;
        double right = screen.MaxX - work.MaxX, bottom = screen.MaxY - work.MaxY;
        if (left <= 0 && top <= 0 && right <= 0 && bottom <= 0 && icon is { } i)
        {
            double l = i.MidX - screen.MinX, t = i.MidY - screen.MinY, r = screen.MaxX - i.MidX, b = screen.MaxY - i.MidY;
            var near = Math.Min(Math.Min(l, r), Math.Min(t, b));
            // the hidden taskbar slides over the work area: keep clear of the icon's own room
            if (near == l) left = i.MaxX - screen.MinX;
            else if (near == t) top = i.MaxY - screen.MinY;
            else if (near == r) right = screen.MaxX - i.MinX;
            else bottom = screen.MaxY - i.MinY;
        }
        var x = icon?.MidX - panel.Width / 2 ?? double.MaxValue;
        var y = icon?.MidY - panel.Height / 2 ?? double.MaxValue;
        if (left > 0 && left >= right) x = screen.MinX + left + gap;
        else if (right > 0) x = screen.MaxX - right - panel.Width - gap;
        else if (top > 0) y = screen.MinY + top + gap;
        else y = screen.MaxY - bottom - panel.Height - gap;
        return new Point(
            Math.Max(work.MinX + gap, Math.Min(x, work.MaxX - panel.Width - gap)),
            Math.Max(work.MinY + gap, Math.Min(y, work.MaxY - panel.Height - gap)));
    }
}
