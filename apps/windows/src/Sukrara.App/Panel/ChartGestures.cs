// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>The touchpad and the mouse wheel over the overview's graph (ChartGestures.swift): a sideways scroll or
/// Shift+wheel moves through time, a pinch or Ctrl+wheel zooms (Windows sends a touchpad's pinch as Ctrl+wheel), and a
/// plain wheel is the page's. Drags and pinches on the glass or with the mouse are WinUI's manipulations
/// (<c>CardView</c>).</summary>
static class ChartGestures
{
    /// <summary>One click of a wheel, and how far Windows' own lists scroll for it (pt).</summary>
    const double Notch = 120, NotchPt = 48;
    /// <summary>How much a wheel's click zooms: e^0.15, about 16 %.</summary>
    const double NotchZoom = 0.15;

    /// <summary>What the wheel does to the graph.</summary>
    public abstract record Wheel
    {
        Wheel() { }
        /// <summary>Moves the content by so many pt (positive = to the right = earlier).</summary>
        public sealed record Scroll(double Dx) : Wheel;
        /// <summary>Zooms by a factor (> 1 = in).</summary>
        public sealed record Zoom(double Factor) : Wheel;
    }

    /// <summary>What a wheel message does; null = it isn't the graph's.</summary>
    /// <param name="delta">Its turn, 120 a click: up or away from the person, or to the right when
    /// <paramref name="sideways"/>.</param>
    public static Wheel? Of(int delta, bool sideways, bool ctrl, bool shift) =>
        delta == 0 ? null
        : ctrl ? sideways ? null : new Wheel.Zoom(Math.Exp(delta / Notch * NotchZoom))
        // a turn to the right looks later, as in any list: the content goes to the left
        : sideways ? new Wheel.Scroll(-delta / Notch * NotchPt)
        : shift ? new Wheel.Scroll(delta / Notch * NotchPt)
        : null;
}
