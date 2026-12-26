// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>The widgets' program's only window, which nobody sees: how it hears that it is to end. Windows tells the programs of a
/// package that it is to be updated through their windows. One without any hears nothing, is ended by force after half a minute, and
/// keeps the update, with Sukrara closed, waiting for as long
/// (<see href="https://github.com/microsoft/WindowsAppSDK/issues/6797">WindowsAppSDK 6797</see>, 2026-09-24). Sukrara closes it the same way
/// when it quits for an update by the Store, which wants none of the package's programs running.</summary>
sealed unsafe partial class WidgetsWindow : NativeWindow
{
    const string Name = "app.mauri.sukrara.widgets";

    readonly Action end;

    WidgetsWindow(Action end) : base(Name, 0, 0) => this.end = end;

    /// <summary>Listens from now on, on a thread of its own, which Windows needs for a window.</summary>
    /// <param name="end">The program is to end: nothing of it is left to do when this returns.</param>
    public static void Listen(Action end)
    {
        var thread = new Thread(() =>
        {
            using var window = new WidgetsWindow(end);
            while (GetMessageW(out var message, 0, 0, 0) > 0) DispatchMessageW(message);
        })
        { IsBackground = true, Name = "widgets: end" };
        thread.Start();
    }

    /// <summary>Asks the widgets' program to end, if it runs.</summary>
    public static void Close()
    {
        if (Native.FindWindowW(Name, null) is not 0 and var window) PostMessageW(window, Native.WM_CLOSE, 0, 0);
    }

    protected override nint? Received(uint message, nint w, nint l)
    {
        if (message == Native.WM_CLOSE || message == Native.WM_ENDSESSION && w != 0)
        {
            end();
            return 0;
        }
        return null;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct MSG
    {
        public nint Window;
        public uint Message;
        public nint W, L;
        public uint Time;
        public int X, Y;
    }

    [LibraryImport("user32")]
    private static partial int GetMessageW(out MSG message, nint window, uint first, uint last);

    [LibraryImport("user32")]
    private static partial nint DispatchMessageW(in MSG message);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool PostMessageW(nint window, uint message, nint w, nint l);
}
