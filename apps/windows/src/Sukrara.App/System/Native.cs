// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>The Win32 calls more than one part of the app needs. One that a single file needs is declared there.
/// </summary>
static unsafe partial class Native
{
    public const uint WM_CLOSE = 0x0010, WM_ENDSESSION = 0x0016, WM_TIMECHANGE = 0x001E, WM_LBUTTONDOWN = 0x0201, WM_CONTEXTMENU = 0x007B, WM_SETTINGCHANGE = 0x001A, WM_DISPLAYCHANGE = 0x007E,
        WM_DPICHANGED = 0x02E0, WM_APP = 0x8000, WM_USER = 0x0400;
    public const nint ENDSESSION_CLOSEAPP = 1;
    public const uint NIN_SELECT = WM_USER, NIN_KEYSELECT = WM_USER + 1;
    public const uint NIM_ADD = 0, NIM_MODIFY = 1, NIM_DELETE = 2, NIM_SETFOCUS = 3, NIM_SETVERSION = 4;
    public const uint NIF_MESSAGE = 1, NIF_ICON = 2, NIF_TIP = 4, NIF_SHOWTIP = 0x80;
    public const uint NOTIFYICON_VERSION_4 = 4;
    public const int SM_CXSMICON = 49;

    [StructLayout(LayoutKind.Sequential)]
    public struct POINT { public int X, Y; }

    [StructLayout(LayoutKind.Sequential)]
    public struct RECT { public int Left, Top, Right, Bottom; }

    [StructLayout(LayoutKind.Sequential)]
    public struct WNDCLASSEXW
    {
        public uint cbSize, style;
        public delegate* unmanaged<nint, uint, nint, nint, nint> lpfnWndProc;
        public int cbClsExtra, cbWndExtra;
        public nint hInstance, hIcon, hCursor, hbrBackground;
        public char* lpszMenuName, lpszClassName;
        public nint hIconSm;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct NOTIFYICONDATAW
    {
        public uint cbSize;
        public nint hWnd;
        public uint uID, uFlags, uCallbackMessage;
        public nint hIcon;
        public fixed char szTip[128];
        public uint dwState, dwStateMask;
        public fixed char szInfo[256];
        public uint uVersion;
        public fixed char szInfoTitle[64];
        public uint dwInfoFlags;
        public Guid guidItem;
        public nint hBalloonIcon;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct NOTIFYICONIDENTIFIER
    {
        public uint cbSize;
        public nint hWnd;
        public uint uID;
        public Guid guidItem;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct ICONINFO
    {
        public int fIcon, xHotspot, yHotspot;
        public nint hbmMask, hbmColor;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct BITMAPINFOHEADER
    {
        public uint biSize;
        public int biWidth, biHeight;
        public ushort biPlanes, biBitCount;
        public uint biCompression, biSizeImage;
        public int biXPelsPerMeter, biYPelsPerMeter;
        public uint biClrUsed, biClrImportant;
    }

    [LibraryImport("user32", SetLastError = true)]
    public static partial ushort RegisterClassExW(in WNDCLASSEXW c);

    [LibraryImport("user32", SetLastError = true, StringMarshalling = StringMarshalling.Utf16)]
    public static partial nint CreateWindowExW(
        uint exStyle, string className, string windowName, uint style, int x, int y, int w, int h, nint parent,
        nint menu, nint instance, nint param);

    [LibraryImport("user32")]
    public static partial nint DefWindowProcW(nint hWnd, uint msg, nint w, nint l);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    public static partial bool DestroyWindow(nint hWnd);

    [LibraryImport("user32", StringMarshalling = StringMarshalling.Utf16)]
    public static partial uint RegisterWindowMessageW(string name);

    [LibraryImport("user32", StringMarshalling = StringMarshalling.Utf16)]
    public static partial nint FindWindowW(string className, string? windowName);

    [LibraryImport("user32")]
    public static partial uint GetDpiForWindow(nint hWnd);

    [LibraryImport("user32")]
    public static partial uint GetDpiForSystem();

    [LibraryImport("user32")]
    public static partial int GetSystemMetricsForDpi(int index, uint dpi);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    public static partial bool SetForegroundWindow(nint hWnd);

    /// <summary>Whether a shortcut started this process: the Start menu's, the taskbar's, one on the desktop. So a person did. What Windows
    /// starts from the <c>Run</c> key has none, nor what another program starts.</summary>
    public static bool StartedByShortcut
    {
        get
        {
            // the title Windows gave it is the shortcut's path, or the name of an app from the Start menu
            const uint titleIsLinkName = 0x800, titleIsAppID = 0x1000;
            GetStartupInfoW(out var info);
            return (info.dwFlags & (titleIsLinkName | titleIsAppID)) != 0;
        }
    }

    [StructLayout(LayoutKind.Sequential)]
    struct STARTUPINFOW
    {
        public uint cb;
        public nint lpReserved, lpDesktop, lpTitle;
        public uint dwX, dwY, dwXSize, dwYSize, dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags;
        public ushort wShowWindow, cbReserved2;
        public nint lpReserved2, hStdInput, hStdOutput, hStdError;
    }

    [LibraryImport("kernel32")]
    private static partial void GetStartupInfoW(out STARTUPINFOW info);

    /// <summary>Lets the process <paramref name="id"/> bring a window to the front in this one's place.</summary>
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    public static partial bool AllowSetForegroundWindow(uint id);

    [LibraryImport("user32", SetLastError = true)]
    public static partial nint CreateIconIndirect(in ICONINFO info);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    public static partial bool DestroyIcon(nint icon);

    /// <summary>As which app Windows groups this process: its windows, its notifications, its list on the taskbar
    /// button.</summary>
    [LibraryImport("shell32", StringMarshalling = StringMarshalling.Utf16)]
    public static partial int SetCurrentProcessExplicitAppUserModelID(string id);

    [LibraryImport("shell32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    public static partial bool Shell_NotifyIconW(uint message, in NOTIFYICONDATAW data);

    [LibraryImport("shell32")]
    public static partial int Shell_NotifyIconGetRect(in NOTIFYICONIDENTIFIER id, out RECT place);

    [LibraryImport("gdi32", SetLastError = true)]
    public static partial nint CreateDIBSection(
        nint dc, in BITMAPINFOHEADER info, uint usage, out nint bits, nint section, uint offset);

    [LibraryImport("gdi32")]
    public static partial nint CreateBitmap(int w, int h, uint planes, uint bitCount, nint bits);

    [LibraryImport("gdi32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    public static partial bool DeleteObject(nint o);

    [LibraryImport("kernel32")]
    public static partial nint GetModuleHandleW(nint name);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    public static partial bool GetWindowRect(nint hWnd, out RECT r);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool ClientToScreen(nint hWnd, ref POINT p);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool GetClientRect(nint hWnd, out RECT r);

    /// <summary>A window's frame, pixels: how far its content is from the window's own corner, and how much wider and
    /// taller the window is than its content.</summary>
    public static Graph.Rect FrameOf(nint hWnd)
    {
        var p = new POINT();
        return GetWindowRect(hWnd, out var r) && GetClientRect(hWnd, out var c) && ClientToScreen(hWnd, ref p)
            ? new(p.X - r.Left, p.Y - r.Top, r.Right - r.Left - c.Right, r.Bottom - r.Top - c.Bottom) : default;
    }
}
