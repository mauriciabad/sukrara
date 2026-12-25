// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The words that Windows shows when the mouse rests on a window of ours which isn't WinUI's: its own tooltip, with
/// its delay, its place and its going away. Used on the UI thread.</summary>
sealed unsafe partial class HoverText : IDisposable
{
    const uint WS_POPUP = 0x80000000, WS_EX_TOPMOST = 8;
    /// <summary>Shown over a window that isn't the active one (ours never is), and <c>&amp;</c> is a character.</summary>
    const uint TTS_ALWAYSTIP = 1, TTS_NOPREFIX = 2;
    /// <summary>The whole window, whose mouse it follows by itself.</summary>
    const uint TTF_IDISHWND = 1, TTF_SUBCLASS = 0x10;
    const uint TTM_ADDTOOLW = 0x432, TTM_UPDATETIPTEXTW = 0x439, TTM_SETMAXTIPWIDTH = 0x418, TTM_SETDELAYTIME = 0x403,
        TTM_GETTEXTW = 0x438;
    /// <summary>How long it stays (ms): a sentence takes longer to read than a button's name. Windows' most is
    /// 32767.</summary>
    const nint Stays = 30_000;
    /// <summary>How wide it gets before it breaks the line, points.</summary>
    const double Widest = 320;
    /// <summary>What Windows tells the owner before it shows.</summary>
    const uint WM_NOTIFY = 0x4E, TTN_SHOW = unchecked((uint)-521);
    /// <summary>The longest text it is read back with (tests).</summary>
    const int Longest = 1024;

    /// <summary>TTTOOLINFOW without its last field, which only newer versions of the control know.</summary>
    [StructLayout(LayoutKind.Sequential)]
    struct TOOL
    {
        public uint Size, Flags;
        public nint Window, Id;
        public Native.RECT Rect;
        public nint Instance;
        public char* Text;
        public nint Param;
    }

    /// <summary>NMHDR.</summary>
    [StructLayout(LayoutKind.Sequential)] struct TOLD { public nint From, Id; public uint What; }

    [LibraryImport("user32")] private static partial nint SendMessageW(nint window, uint message, nint w, nint l);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool SetWindowPos(nint window, nint after, int x, int y, int w, int h, uint flags);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool GetWindowRect(nint window, out Native.RECT place);
    [LibraryImport("uxtheme", StringMarshalling = StringMarshalling.Utf16)]
    private static partial int SetWindowTheme(nint window, string? app, string? ids);

    readonly nint owner;
    readonly Func<Size, Point?> place;
    nint tip;
    string text = "";
    bool? dark;

    /// <param name="owner">The window; it ends after this, and passes on what it receives (<see cref="Received"/>).</param>
    /// <param name="place">Where words of this size go, screen pixels; null = where Windows puts them, at the
    /// mouse.</param>
    public HoverText(nint owner, Func<Size, Point?> place)
    {
        (this.owner, this.place) = (owner, place);
        tip = Native.CreateWindowExW(
            WS_EX_TOPMOST, "tooltips_class32", "", WS_POPUP | TTS_ALWAYSTIP | TTS_NOPREFIX, 0, 0, 0, 0, owner, 0, 0, 0);
        // without it the glucose is there all the same, and Narrator reads the window's name
        if (tip == 0) return;
        SendMessageW(tip, TTM_SETDELAYTIME, 2, Stays);
        Tell(TTM_ADDTOOLW, "");
    }

    /// <summary>What it says from now on, also while it shows.</summary>
    /// <param name="onDark">Whether it stands over a dark taskbar.</param>
    public void Set(string words, bool onDark)
    {
        if (tip == 0) return;
        if (dark != onDark)
        {
            dark = onDark;
            _ = SetWindowTheme(tip, onDark ? "DarkMode_Explorer" : null, null);
        }
        if (text == words) return;
        text = words;
        // the window may have moved to another screen since
        SendMessageW(tip, TTM_SETMAXTIPWIDTH, 0, (nint)(Widest * Native.GetDpiForWindow(owner) / 96));
        Tell(TTM_UPDATETIPTEXTW, words);
    }

    /// <summary>A message of the owner's; null = it isn't about this.</summary>
    public nint? Received(uint message, nint l)
    {
        if (message != WM_NOTIFY || tip == 0 || l == 0) return null;
        var told = *(TOLD*)l;
        if (told.From != tip || told.What != TTN_SHOW) return null;
        if (!GetWindowRect(tip, out var r) || place(new Size(r.Right - r.Left, r.Bottom - r.Top)) is not { } at) return null;
        // its size, its order and the focus stay
        SetWindowPos(tip, 0, (int)Math.Round(at.X), (int)Math.Round(at.Y), 0, 0, 0x1 | 0x4 | 0x10);
        return 1;
    }

    /// <summary>What Windows has of it.</summary>
    internal string Text
    {
        get
        {
            var buffer = stackalloc char[Longest];
            var tool = Tool(buffer);
            SendMessageW(tip, TTM_GETTEXTW, Longest, (nint)(&tool));
            return new string(buffer);
        }
    }

    void Tell(uint message, string words)
    {
        fixed (char* at = words)
        {
            var tool = Tool(at);
            SendMessageW(tip, message, 0, (nint)(&tool));
        }
    }

    TOOL Tool(char* words) => new()
    {
        Size = (uint)sizeof(TOOL),
        Flags = TTF_IDISHWND | TTF_SUBCLASS,
        Window = owner,
        Id = owner,
        Text = words,
    };

    public void Dispose()
    {
        if (tip != 0) Native.DestroyWindow(tip);
        tip = 0;
    }
}
