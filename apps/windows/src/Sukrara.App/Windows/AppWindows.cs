// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The pages of the one window (docs/65-windows-look.md, A5), top to bottom; Guides and Settings at the end.
/// </summary>
enum PageId { Home, Treatments, Report, Pump, Guides, Settings }

/// <summary>Where the window was left (AppWindows.swift's remembered frame; AppKit keeps the Mac's), in screen pixels.
/// </summary>
/// <param name="Told">The person was told that Sukrara goes on when the window closes.</param>
sealed record WindowPlace(int X, int Y, int Width, int Height, bool Maximized = false, bool Told = false)
{
    static readonly Log log = new("windows");

    /// <summary>The size of the first opening and the least it can be, at 100 %.</summary>
    public const int FirstWidth = 1080, FirstHeight = 720, LeastWidth = 480, LeastHeight = 400;

    /// <summary>The place kept in <paramref name="path"/>; null = none, or one that can't be read: the window opens as the
    /// first time.</summary>
    public static WindowPlace? Load(string path) =>
        StoreFiles.ReadIfPossible(path) is { } kept && StoreFiles.Decode<WindowPlace>(kept) is { Width: > 0, Height: > 0 } p
            ? p : null;

    public void Save(string path) =>
        StoreFiles.Attempt("the window's place wasn't kept", () => StoreFiles.Write(StoreFiles.Encode(this), path));

    /// <summary>Whole on one of the screens there are now (<paramref name="areas"/>: without their taskbars): the screen it was
    /// on may be gone, or smaller.</summary>
    public WindowPlace On(IReadOnlyList<Rect> areas)
    {
        if (areas.Count == 0) return this;
        var mine = new Rect(X, Y, Width, Height);
        // the screen with most of it; one that is on none goes to the first, Windows' main one
        var area = areas.MaxBy(a => a.Intersection(mine) is { } i ? i.Width * i.Height : 0);
        var (w, h) = (Math.Min(Width, (int)area.Width), Math.Min(Height, (int)area.Height));
        return this with
        {
            Width = w,
            Height = h,
            X = Math.Clamp(X, (int)area.MinX, (int)area.MaxX - w),
            Y = Math.Clamp(Y, (int)area.MinY, (int)area.MaxY - h),
        };
    }

    /// <summary>The first time: in the middle of <paramref name="area"/>, at the scale of its screen.</summary>
    /// <param name="width">Its size at 100 %.</param>
    public static WindowPlace First(Rect area, double scale, int width = FirstWidth, int height = FirstHeight)
    {
        var (w, h) = ((int)Math.Min(width * scale, area.Width), (int)Math.Min(height * scale, area.Height));
        return new WindowPlace((int)(area.MidX - w / 2.0), (int)(area.MidY - h / 2.0), w, h);
    }
}
