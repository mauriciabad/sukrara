// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Microsoft.Win32;
using SkiaSharp;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Sukrara's icon in the notification area (the Mac's status item): a picture and a tooltip, and what the person
/// does with it. It comes back by itself when Explorer starts again, and asks for a new picture when the taskbar's size
/// or colour changes. Its window also hears what Windows tells every app: the time, the settings, the end.</summary>
sealed unsafe partial class TrayIcon() : NativeWindow(ClassName, 0, 0)
{
    const string ClassName = "app.mauri.sukrara.tray";

    const uint Message = Native.WM_APP + 1;
    /// <summary>Which of the program's icons it is, to Windows.</summary>
    internal const int Id = 1;

    // a real (never shown) window, not a message-only one: only top-level windows hear that Explorer started again
    readonly uint taskbarCreated = Native.RegisterWindowMessageW("TaskbarCreated");
    nint icon;
    string tip = "";

    /// <summary>The button went down on it: what is open now may close before the click ends.</summary>
    public event Action? Pressed;
    /// <summary>A click, or Enter / Space with the keyboard on it.</summary>
    public event Action? Selected;
    /// <summary>A right click, or the menu key: the menu goes at this point of the screen (pixels).</summary>
    public event Action<Point>? MenuAsked;
    /// <summary>The taskbar's size, colour or screen changed: draw the picture again (<see cref="PictureSize"/>,
    /// <see cref="TaskbarIsDark"/>).</summary>
    public event Action? PictureNeeded;
    /// <summary>The clock, the time zone or a regional setting changed: nothing read from them before holds.</summary>
    public event Action? SystemChanged;
    /// <summary>Windows or an installer asks the app to end: quit in order.</summary>
    public event Action? CloseAsked;
    /// <summary>The person signs out or the PC shuts down: Windows ends the app as soon as this returns, so what must be
    /// kept is on the disk by then, without waiting for anything that needs this thread.</summary>
    public event Action? SessionEnds;
    /// <summary>After <see cref="SessionEnds"/>, when it is an installer that closes the apps in its way: Windows
    /// doesn't end this one, which has to end by itself. Not a quit: nobody has asked for one, so the notice that
    /// nobody is watching stays.</summary>
    public event Action? InstallerCloses;

    /// <summary>How many pixels wide and tall the picture must be: 16 at 100 %, 20 at 125 %, 24 at 150 %, 32 at 200 %.
    /// </summary>
    public static int PictureSize
    {
        get
        {
            var taskbar = Native.FindWindowW("Shell_TrayWnd", null);
            var dpi = taskbar != 0 ? Native.GetDpiForWindow(taskbar) : 0;
            return Native.GetSystemMetricsForDpi(Native.SM_CXSMICON, dpi != 0 ? dpi : Native.GetDpiForSystem());
        }
    }

    /// <summary>The taskbar has its own light / dark choice, apart from the apps', and a contrast theme's ground is both's. Dark when
    /// Windows doesn't say.
    /// </summary>
    public static bool TaskbarIsDark => Contrast.IsDark ?? Registry.GetValue(
        @"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize", "SystemUsesLightTheme", 0)
        is not (int and not 0);

    /// <summary>Shows <paramref name="picture"/> (<see cref="PictureSize"/> pixels square) with
    /// <paramref name="tooltip"/>, which is also what Narrator says. False = Windows didn't take it (Explorer is busy or
    /// starting): ask again soon, or an old number stays.</summary>
    public bool Show(SKBitmap picture, string tooltip)
    {
        var old = icon;
        icon = MakeIcon(picture);
        // Windows takes 127 characters
        tip = tooltip.Length <= 127 ? tooltip : tooltip[..126] + "…";
        var shown = Put();
        if (old != 0) Native.DestroyIcon(old);
        return shown;
    }

    /// <summary>Changes the icon there is, or adds it. Whether there is one is asked of Windows each time and never
    /// remembered: it can go (Explorer ended) or stay (a new "taskbar created" for a new scale) without a word.
    /// </summary>
    bool Put()
    {
        if (Send(Native.NIM_MODIFY)) return true;
        // none there, or one that no longer answers: away with it, or adding fails
        Send(Native.NIM_DELETE);
        return Send(Native.NIM_ADD);
    }

    /// <summary>Where the icon is on the screen (pixels); null while Windows keeps it in the overflow or says nothing.
    /// </summary>
    public Rect? Place
    {
        get
        {
            var id = new Native.NOTIFYICONIDENTIFIER
            {
                cbSize = (uint)sizeof(Native.NOTIFYICONIDENTIFIER),
                hWnd = Handle,
                uID = Id,
            };
            return Native.Shell_NotifyIconGetRect(id, out var r) == 0 && r.Right > r.Left ? Taskbar.Of(r) : null;
        }
    }

    /// <summary>Gives the keyboard back to the notification area, after Esc in what was opened from the icon.</summary>
    public void Focus() => Send(Native.NIM_SETFOCUS);

    bool Send(uint what)
    {
        var data = new Native.NOTIFYICONDATAW
        {
            cbSize = (uint)sizeof(Native.NOTIFYICONDATAW),
            hWnd = Handle,
            uID = Id,
            uFlags = Native.NIF_MESSAGE | Native.NIF_ICON | Native.NIF_TIP | Native.NIF_SHOWTIP,
            uCallbackMessage = Message,
            hIcon = icon,
            uVersion = Native.NOTIFYICON_VERSION_4,
        };
        tip.CopyTo(new Span<char>(data.szTip, 128));
        var ok = Native.Shell_NotifyIconW(what, data);
        if (ok && what == Native.NIM_ADD) Native.Shell_NotifyIconW(Native.NIM_SETVERSION, data);
        return ok;
    }

    protected override nint? Received(uint message, nint w, nint l)
    {
        if (message == Message)
        {
            switch ((uint)l & 0xFFFF)
            {
                case Native.WM_LBUTTONDOWN:
                    Pressed?.Invoke();
                    break;
                case Native.NIN_SELECT or Native.NIN_KEYSELECT:
                    Selected?.Invoke();
                    break;
                case Native.WM_CONTEXTMENU:
                    // the point comes in signed halves: a screen to the left has negative ones
                    MenuAsked?.Invoke(new Point((short)(w & 0xFFFF), (short)((w >> 16) & 0xFFFF)));
                    break;
            }
            return 0;
        }
        if (message == taskbarCreated)
        {
            PictureNeeded?.Invoke();
            return 0;
        }
        switch (message)
        {
            case Native.WM_CLOSE:
                // Windows would destroy the window and leave the app running with no icon and no way out
                CloseAsked?.Invoke();
                return 0;
            // w = 0: it was called off, another app refused
            case Native.WM_ENDSESSION:
                if (w == 0) return 0;
                SessionEnds?.Invoke();
                if ((l & Native.ENDSESSION_CLOSEAPP) != 0) InstallerCloses?.Invoke();
                return 0;
            case Native.WM_TIMECHANGE:
                SystemChanged?.Invoke();
                break;
            case Native.WM_SETTINGCHANGE:
                SystemChanged?.Invoke();
                PictureNeeded?.Invoke();
                break;
            case Native.WM_DISPLAYCHANGE or Native.WM_DPICHANGED:
                PictureNeeded?.Invoke();
                break;
        }
        return null;
    }

    /// <summary>Quits the Sukrara that runs as <paramref name="process"/> in order, as its own menu does.</summary>
    public static void Close(int process)
    {
        for (nint window = 0; (window = FindWindowExW(0, window, ClassName, null)) != 0;)
        {
            GetWindowThreadProcessId(window, out var whose);
            if (whose == process) PostMessageW(window, Native.WM_CLOSE, 0, 0);
        }
    }

    [LibraryImport("user32", StringMarshalling = StringMarshalling.Utf16)]
    private static partial nint FindWindowExW(nint parent, nint after, string className, string? name);

    [LibraryImport("user32")]
    private static partial uint GetWindowThreadProcessId(nint window, out int process);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool PostMessageW(nint window, uint message, nint w, nint l);

    static nint MakeIcon(SKBitmap picture)
    {
        using var color = new NativeBitmap(picture, SKAlphaType.Unpremul);
        var mask = Native.CreateBitmap(picture.Width, picture.Height, 1, 1, 0);
        try
        {
            var made = Native.CreateIconIndirect(new Native.ICONINFO { fIcon = 1, hbmMask = mask, hbmColor = color.Handle });
            return made != 0 ? made : throw new InvalidOperationException("no tray icon: Windows is out of them");
        }
        finally { Native.DeleteObject(mask); }
    }

    public override void Dispose()
    {
        if (Handle == 0) return;
        Send(Native.NIM_DELETE);
        if (icon != 0) Native.DestroyIcon(icon);
        icon = 0;
        base.Dispose();
    }
}
