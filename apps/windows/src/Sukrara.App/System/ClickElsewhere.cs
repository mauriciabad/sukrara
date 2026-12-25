// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Tells of a click elsewhere, or of another window coming to the front, for a window that Windows didn't put in
/// front: one without the focus has none to lose, and would never hear of either.
/// <para>A click in the window that is in front already changes nothing Windows tells of, so only the mouse itself says it.
/// The hook is there only while such a window is open, and only looks at where a button goes down. Used on the UI
/// thread; one window at a time.</para></summary>
sealed unsafe partial class ClickElsewhere : IDisposable
{
    const uint EventForeground = 3, OutOfContext = 0;
    const int LowLevelMouse = 14;
    const nint LeftDown = 0x201, RightDown = 0x204, MiddleDown = 0x207;

    static readonly Log log = new("windows");
    /// <summary>The one Windows calls back.</summary>
    static ClickElsewhere? watching;

    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
    readonly nint window;
    readonly Action elsewhere, front;
    nint mouse, windows;

    /// <param name="elsewhere">A click outside <paramref name="window"/>, or another window came to the front.</param>
    /// <param name="front">It is in front after all: from here on it hears of losing the focus itself.</param>
    public ClickElsewhere(nint window, Action elsewhere, Action front)
    {
        watching?.Dispose();
        (this.window, this.elsewhere, this.front) = (window, elsewhere, front);
        watching = this;
        mouse = SetWindowsHookExW(LowLevelMouse, &Mouse, GetModuleHandleW(0), 0);
        if (mouse == 0) log.Error($"clicks elsewhere not heard: {Marshal.GetLastPInvokeError()}");
        windows = SetWinEventHook(EventForeground, EventForeground, 0, &CameToFront, 0, 0, OutOfContext);
        if (windows == 0) log.Error("windows coming to the front not heard");
    }

    public void Dispose()
    {
        if (watching == this) watching = null;
        if (mouse != 0) UnhookWindowsHookEx(mouse);
        if (windows != 0) UnhookWinEvent(windows);
        (mouse, windows) = (0, 0);
    }

    /// <summary>Later: Windows waits for its callbacks, and what they lead to takes them away.</summary>
    void Tell(Action what) => ui.Post(_ =>
    {
        if (watching == this) what();
    }, null);

    [UnmanagedCallersOnly(CallConvs = [typeof(CallConvStdcall)])]
    static nint Mouse(int code, nint message, nint data)
    {
        if (code >= 0 && message is LeftDown or RightDown or MiddleDown && watching is { } it
            && !FrontWindow.Belongs(WindowFromPoint(*(Native.POINT*)data), it.window))
            it.Tell(it.elsewhere);
        return CallNextHookEx(0, code, message, data);
    }

    [UnmanagedCallersOnly(CallConvs = [typeof(CallConvStdcall)])]
    static void CameToFront(nint hook, uint what, nint window, int part, int child, uint thread, uint time)
    {
        if (watching is { } it) it.Tell(FrontWindow.Belongs(window, it.window) ? it.front : it.elsewhere);
    }

    [LibraryImport("user32", SetLastError = true)]
    private static partial nint SetWindowsHookExW(
        int kind, delegate* unmanaged[Stdcall]<int, nint, nint, nint> call, nint module, uint thread);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool UnhookWindowsHookEx(nint hook);
    [LibraryImport("user32")] private static partial nint CallNextHookEx(nint hook, int code, nint message, nint data);
    [LibraryImport("user32")]
    private static partial nint SetWinEventHook(
        uint first, uint last, nint module,
        delegate* unmanaged[Stdcall]<nint, uint, nint, int, int, uint, uint, void> call, uint process, uint thread, uint flags);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool UnhookWinEvent(nint hook);
    [LibraryImport("user32")] private static partial nint WindowFromPoint(Native.POINT at);
    [LibraryImport("kernel32")] private static partial nint GetModuleHandleW(nint name);
}
