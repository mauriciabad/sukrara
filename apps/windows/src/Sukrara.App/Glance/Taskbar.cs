// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Reads the main taskbar and the screens from Windows. The names of its inner windows are Explorer's own, not
/// promised by Windows: without them the glucose still finds the taskbar, and without a taskbar it floats.</summary>
static unsafe partial class Taskbar
{
    [LibraryImport("user32", StringMarshalling = StringMarshalling.Utf16)]
    private static partial nint FindWindowExW(nint parent, nint after, string className, string? name);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool GetWindowRect(nint window, out Native.RECT r);
    [LibraryImport("user32")] private static partial nint MonitorFromWindow(nint window, uint flags);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool GetMonitorInfoW(nint monitor, ref MONITORINFO info);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool EnumDisplayMonitors(
        nint dc, nint clip, delegate* unmanaged<nint, nint, Native.RECT*, nint, int> each, nint data);
    [LibraryImport("user32")] private static partial nint GetForegroundWindow();
    [LibraryImport("user32")] private static partial int GetWindowLongW(nint window, int index);
    [LibraryImport("user32")] private static partial int GetClassNameW(nint window, char* name, int length);

    [StructLayout(LayoutKind.Sequential)]
    struct MONITORINFO { public uint Size; public Native.RECT Monitor, Work; public uint Flags; }

    public static Rect Of(Native.RECT r) => new(r.Left, r.Top, r.Right - r.Left, r.Bottom - r.Top);

    static Rect? RectOf(nint window) =>
        window != 0 && GetWindowRect(window, out var r) && r.Right > r.Left && r.Bottom > r.Top ? Of(r) : null;

    static MONITORINFO Info(nint monitor)
    {
        var info = new MONITORINFO { Size = (uint)sizeof(MONITORINFO) };
        GetMonitorInfoW(monitor, ref info);
        return info;
    }

    /// <summary>The main taskbar; null = there is none (Explorer is starting again, or another shell runs).</summary>
    /// <param name="buttons">Where its buttons are; null = as Windows 10's inner windows say.</param>
    public static TaskbarInfo? Read(TaskbarButtons.Found? buttons)
    {
        var bar = Native.FindWindowW("Shell_TrayWnd", null);
        if (RectOf(bar) is not { } at) return null;
        var apps = buttons?.Apps
            ?? RectOf(FindWindowExW(FindWindowExW(bar, 0, "ReBarWindow32", null), 0, "MSTaskSwWClass", null));
        return TaskbarInfo.Of(
            at, RectOf(FindWindowExW(bar, 0, "TrayNotifyWnd", null)), apps, buttons?.Widgets,
            Native.GetDpiForWindow(bar) / 96.0, Of(Info(MonitorFromWindow(bar, 2)).Monitor));
    }

    [ThreadStatic] static List<(Rect Work, bool Main)>? found;

    /// <summary>The work area of every screen, the main one first.</summary>
    public static IReadOnlyList<Rect> Screens()
    {
        found = [];
        EnumDisplayMonitors(0, 0, &Each, 0);
        return [.. found.OrderByDescending(s => s.Main).Select(s => s.Work)];
    }

    [UnmanagedCallersOnly]
    static int Each(nint monitor, nint dc, Native.RECT* r, nint data)
    {
        var info = Info(monitor);
        found?.Add((Of(info.Work), (info.Flags & 1) != 0));
        return 1;
    }

    /// <summary>Whether the window in front fills the screen <paramref name="window"/> is on.</summary>
    public static bool IsCovered(nint window)
    {
        var front = GetForegroundWindow();
        if (front == 0 || front == window || RectOf(front) is not { } at) return false;
        var screen = MonitorFromWindow(window, 2);
        if (MonitorFromWindow(front, 2) != screen) return false;
        var name = stackalloc char[64];
        var n = GetClassNameW(front, name, 64);
        const int style = -16, caption = 0x00C00000;
        return GlancePlace.FullScreen(
            at, Of(Info(screen).Monitor), (GetWindowLongW(front, style) & caption) == caption, new string(name, 0, n));
    }
}
