// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>A plain message box, for the moments before (or without) any window of ours.</summary>
static partial class Message
{
    [LibraryImport("user32", StringMarshalling = StringMarshalling.Utf16)]
    private static partial int MessageBoxW(nint owner, string text, string caption, uint type);

    [LibraryImport("kernel32", SetLastError = true)]
    private static partial uint GetFileType(nint handle);

    [LibraryImport("kernel32")]
    private static partial nint GetStdHandle(int which);

    /// <summary>Whether someone reads this process's stderr (a terminal, a script).</summary>
    public static bool HasConsole => GetFileType(GetStdHandle(-12)) != 0;

    /// <summary>An error with one button, <i>OK</i>; it returns once the person closes it.</summary>
    public static void Show(string title, string text) => MessageBoxW(0, text, title, 0x10 | 0x10000);

    /// <summary>Something to know, with one button, <i>OK</i>, in front of all: nobody may be looking at Sukrara. It returns once the person
    /// has closed it, or the box goes with the process.</summary>
    public static void Tell((string Title, string Text) news) => MessageBoxW(0, news.Text, news.Title, 0x40 | 0x10000 | 0x40000);

    /// <summary>The same question, for <paramref name="time"/> at most, with <i>No</i> chosen: Enter, closing it and no
    /// answer are all no. The box goes with the process.</summary>
    public static bool Ask(string title, string text, TimeSpan time)
    {
        var yes = false;
        var asks = new Thread(() => yes = MessageBoxW(0, text, title, 0x4 | 0x30 | 0x100 | 0x10000 | 0x40000) == 6)
        {
            IsBackground = true,
        };
        asks.Start();
        return asks.Join(time) && yes;
    }

    /// <summary>A warning that asks, with Windows' <i>Yes</i> and <i>No</i>; true = yes.</summary>
    /// <param name="no"><i>No</i> is chosen, so Enter takes nothing away, and it is in front of all.</param>
    public static bool Ask(string title, string text, bool no = false) =>
        MessageBoxW(0, text, title, 0x4 | 0x30 | 0x10000 | (no ? 0x100u | 0x40000 : 0)) == 6;
}
