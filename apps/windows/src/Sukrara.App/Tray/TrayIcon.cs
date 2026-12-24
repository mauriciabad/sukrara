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
/// or colour changes. Made and used on the UI thread, whose message loop it lives in.</summary>
sealed unsafe class TrayIcon : IDisposable
{
    const uint Message = Native.WM_APP + 1, Id = 1;
    const string ClassName = "app.mauri.sukrara.tray";

    /// <summary>One per process: Windows calls back a plain function, not an object.</summary>
    static TrayIcon? live;

    readonly nint window;
    readonly uint taskbarCreated = Native.RegisterWindowMessageW("TaskbarCreated");
    nint icon;
    string tip = "";
    bool shown;

    /// <summary>A click, or Enter / Space with the keyboard on it.</summary>
    public event Action? Selected;
    /// <summary>A right click, or the menu key: the menu goes at this point of the screen (pixels).</summary>
    public event Action<Point>? MenuAsked;
    /// <summary>The taskbar's size, colour or screen changed: draw the picture again (<see cref="PictureSize"/>,
    /// <see cref="TaskbarIsDark"/>).</summary>
    public event Action? PictureNeeded;

    /// <summary>The window its menu belongs to.</summary>
    public nint Window => window;

    public TrayIcon()
    {
        if (live != null) throw new InvalidOperationException("one tray icon per process");
        var instance = Native.GetModuleHandleW(0);
        fixed (char* name = ClassName)
        {
            var c = new Native.WNDCLASSEXW
            {
                cbSize = (uint)sizeof(Native.WNDCLASSEXW),
                lpfnWndProc = &WindowProc,
                hInstance = instance,
                lpszClassName = name,
            };
            Native.RegisterClassExW(c);
        }
        live = this;
        // a real (never shown) window, not a message-only one: only top-level windows hear that Explorer started again
        window = Native.CreateWindowExW(0, ClassName, "Sukrara", 0, 0, 0, 0, 0, 0, 0, instance, 0);
        if (window == 0) throw new InvalidOperationException($"no tray window ({Marshal.GetLastPInvokeError()})");
    }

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

    /// <summary>The taskbar has its own light / dark choice, apart from the apps'. Dark when Windows doesn't say.
    /// </summary>
    public static bool TaskbarIsDark => Registry.GetValue(
        @"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize", "SystemUsesLightTheme", 0)
        is not int light || light == 0;

    /// <summary>Shows <paramref name="picture"/> (<see cref="PictureSize"/> pixels square) with
    /// <paramref name="tooltip"/>, which is also what Narrator says.</summary>
    public void Show(SKBitmap picture, string tooltip)
    {
        var old = icon;
        icon = MakeIcon(picture);
        // Windows takes 127 characters
        tip = tooltip.Length <= 127 ? tooltip : tooltip[..126] + "…";
        shown = Send(shown ? Native.NIM_MODIFY : Native.NIM_ADD) || Send(Native.NIM_ADD);
        if (old != 0) Native.DestroyIcon(old);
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
                hWnd = window,
                uID = Id,
            };
            return Native.Shell_NotifyIconGetRect(id, out var r) == 0 && r.Right > r.Left
                ? new Rect(r.Left, r.Top, r.Right - r.Left, r.Bottom - r.Top) : null;
        }
    }

    /// <summary>Gives the keyboard back to the notification area (after Esc in the panel or the menu).</summary>
    public void Focus() => Send(Native.NIM_SETFOCUS);

    bool Send(uint what)
    {
        var data = new Native.NOTIFYICONDATAW
        {
            cbSize = (uint)sizeof(Native.NOTIFYICONDATAW),
            hWnd = window,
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

    [UnmanagedCallersOnly]
    static nint WindowProc(nint hWnd, uint msg, nint w, nint l)
    {
        try
        {
            if (live is { } t && hWnd == t.window && t.Handle(msg, w, l)) return 0;
        }
        catch (Exception e)
        {
            // an exception may not cross into Windows: it would end the app, and its alerts with it
            System.Diagnostics.Trace.TraceError($"tray: {e}");
        }
        return Native.DefWindowProcW(hWnd, msg, w, l);
    }

    bool Handle(uint msg, nint w, nint l)
    {
        if (msg == Message)
        {
            switch ((uint)l & 0xFFFF)
            {
                case Native.NIN_SELECT or Native.NIN_KEYSELECT:
                    Selected?.Invoke();
                    break;
                case Native.WM_CONTEXTMENU:
                    // the point comes in signed halves: a screen to the left has negative ones
                    MenuAsked?.Invoke(new Point((short)(w & 0xFFFF), (short)((w >> 16) & 0xFFFF)));
                    break;
            }
            return true;
        }
        if (msg == taskbarCreated)
        {
            shown = icon != 0 && Send(Native.NIM_ADD);
            PictureNeeded?.Invoke();
            return true;
        }
        if (msg is Native.WM_SETTINGCHANGE or Native.WM_DISPLAYCHANGE or Native.WM_DPICHANGED) PictureNeeded?.Invoke();
        return false;
    }

    static nint MakeIcon(SKBitmap picture)
    {
        int w = picture.Width, h = picture.Height;
        var info = new Native.BITMAPINFOHEADER
        {
            biSize = (uint)sizeof(Native.BITMAPINFOHEADER),
            biWidth = w,
            biHeight = -h,
            biPlanes = 1,
            biBitCount = 32,
        };
        var color = Native.CreateDIBSection(0, info, 0, out var bits, 0, 0);
        if (color == 0) throw new InvalidOperationException("no bitmap for the tray icon");
        // an icon's colours aren't multiplied by their opacity
        using (var pixels = picture.PeekPixels())
            pixels.ReadPixels(new SKImageInfo(w, h, SKColorType.Bgra8888, SKAlphaType.Unpremul), bits, w * 4);
        var mask = Native.CreateBitmap(w, h, 1, 1, 0);
        try
        {
            var made = Native.CreateIconIndirect(new Native.ICONINFO { fIcon = 1, hbmMask = mask, hbmColor = color });
            return made != 0 ? made : throw new InvalidOperationException("no tray icon");
        }
        finally
        {
            Native.DeleteObject(mask);
            Native.DeleteObject(color);
        }
    }

    public void Dispose()
    {
        if (live != this) return;
        live = null;
        if (shown) Send(Native.NIM_DELETE);
        if (icon != 0) Native.DestroyIcon(icon);
        Native.DestroyWindow(window);
    }
}
