// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using SkiaSharp;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The small window the glucose is drawn in, on the taskbar or floating (docs/65-windows-look.md, A2 and C2). A
/// layered window of our own: Windows 11 lets no app put anything in the taskbar, so it lies over it, follows it and
/// hides in full screen. It never takes the focus. Made and used on the UI thread.</summary>
sealed unsafe partial class GlanceWindow : IDisposable
{
    const uint WM_TIMER = 0x113, WM_MOUSEMOVE = 0x200, WM_LBUTTONDOWN = 0x201, WM_LBUTTONUP = 0x202, WM_RBUTTONUP = 0x205,
        WM_CAPTURECHANGED = 0x215, WM_MOUSELEAVE = 0x2A3, WM_MOUSEACTIVATE = 0x21, WM_SETCURSOR = 0x20;
    const uint WS_POPUP = 0x80000000, WS_EX_LAYERED = 0x80000, WS_EX_TOOLWINDOW = 0x80, WS_EX_TOPMOST = 8,
        WS_EX_NOACTIVATE = 0x08000000;
    const string ClassName = "app.mauri.sukrara.glance";
    /// <summary>How far the mouse moves before a click is a drag, points.</summary>
    const double DragFrom = 6;

    [StructLayout(LayoutKind.Sequential)] struct SIZE { public int W, H; }
    [StructLayout(LayoutKind.Sequential)] struct BLEND { public byte Op, Flags, Alpha, Format; }
    [StructLayout(LayoutKind.Sequential)] struct TRACK { public uint Size, Flags; public nint Window; public uint Time; }

    [LibraryImport("user32", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool UpdateLayeredWindow(
        nint window, nint screen, in Native.POINT at, in SIZE size, nint source, in Native.POINT from, uint key, in BLEND blend,
        uint flags);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool ShowWindow(nint window, int how);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool SetWindowPos(nint window, nint after, int x, int y, int w, int h, uint flags);
    [LibraryImport("user32", StringMarshalling = StringMarshalling.Utf16)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool SetWindowTextW(nint window, string text);
    [LibraryImport("user32")] private static partial nint SetCapture(nint window);
    [LibraryImport("user32")][return: MarshalAs(UnmanagedType.Bool)] private static partial bool ReleaseCapture();
    [LibraryImport("user32")][return: MarshalAs(UnmanagedType.Bool)] private static partial bool GetCursorPos(out Native.POINT p);
    [LibraryImport("user32")][return: MarshalAs(UnmanagedType.Bool)] private static partial bool TrackMouseEvent(ref TRACK t);
    [LibraryImport("user32")] private static partial nuint SetTimer(nint window, nuint id, uint ms, nint callback);
    [LibraryImport("user32")][return: MarshalAs(UnmanagedType.Bool)] private static partial bool KillTimer(nint window, nuint id);
    [LibraryImport("user32")] private static partial nint LoadCursorW(nint instance, nint name);
    [LibraryImport("user32")] private static partial nint SetCursor(nint cursor);
    [LibraryImport("gdi32")] private static partial nint CreateCompatibleDC(nint dc);
    [LibraryImport("gdi32")] private static partial nint SelectObject(nint dc, nint o);
    [LibraryImport("gdi32")][return: MarshalAs(UnmanagedType.Bool)] private static partial bool DeleteDC(nint dc);

    /// <summary>One per process: Windows calls back a plain function, not an object.</summary>
    static GlanceWindow? live;

    readonly nint window;
    Point? pressed;
    Point grabbed;

    /// <summary>A click (not the end of a drag).</summary>
    public event Action? Clicked;
    /// <summary>A right click: the menu goes at this point of the screen.</summary>
    public event Action<Point>? MenuAsked;
    /// <summary>Dragged: its centre now, while the button is down.</summary>
    public event Action<Point>? Dragged;
    /// <summary>Let go after a drag, with the mouse there.</summary>
    public event Action<Point>? Dropped;
    /// <summary>The mouse came over it or left: it is drawn lit, as the taskbar's own buttons.</summary>
    public event Action? HoverChanged;
    /// <summary>Twice a second: follow the taskbar, hide in full screen, stay on top.</summary>
    public event Action? Ticked;

    public nint Handle => window;
    public bool Hovered { get; private set; }
    public bool Dragging { get; private set; }
    public bool Visible { get; private set; }
    /// <summary>Where it is now, screen pixels.</summary>
    public Rect At { get; private set; }

    public GlanceWindow()
    {
        if (live != null) throw new InvalidOperationException("one glance window per process");
        live = this;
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
        window = Native.CreateWindowExW(
            WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_TOPMOST | WS_EX_NOACTIVATE, ClassName, "Sukrara", WS_POPUP, 0, 0, 1, 1, 0, 0,
            instance, 0);
        if (window == 0) throw new InvalidOperationException($"no glance window ({Marshal.GetLastPInvokeError()})");
        SetTimer(window, 1, 500, 0);
    }

    /// <summary>Shows <paramref name="picture"/> (premultiplied, at the screen's pixels) with its left top corner at
    /// <paramref name="at"/>; <paramref name="spoken"/> is what Narrator says of it.</summary>
    public void Show(SKBitmap picture, Point at, string spoken)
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
        var bitmap = Native.CreateDIBSection(0, info, 0, out var bits, 0, 0);
        var dc = CreateCompatibleDC(0);
        try
        {
            using (var pixels = picture.PeekPixels())
                pixels.ReadPixels(new SKImageInfo(w, h, SKColorType.Bgra8888, SKAlphaType.Premul), bits, w * 4);
            var old = SelectObject(dc, bitmap);
            var place = new Native.POINT { X = (int)Math.Round(at.X), Y = (int)Math.Round(at.Y) };
            UpdateLayeredWindow(
                window, 0, place, new SIZE { W = w, H = h }, dc, new Native.POINT(), 0,
                new BLEND { Alpha = 255, Format = 1 }, 2);
            SelectObject(dc, old);
            At = new Rect(place.X, place.Y, w, h);
        }
        finally
        {
            DeleteDC(dc);
            Native.DeleteObject(bitmap);
        }
        SetWindowTextW(window, spoken);
        // without taking the focus
        if (!Visible) ShowWindow(window, 4);
        Visible = true;
        StayOnTop();
    }

    /// <summary>Over the taskbar, which comes to the front by itself when it is clicked; without the focus, the size or
    /// the place.</summary>
    public void StayOnTop() => SetWindowPos(window, -1, 0, 0, 0, 0, 0x1 | 0x2 | 0x10 | 0x200);

    public void Hide()
    {
        if (Visible) ShowWindow(window, 0);
        Visible = false;
    }

    [UnmanagedCallersOnly]
    static nint WindowProc(nint hWnd, uint msg, nint w, nint l)
    {
        try
        {
            if (live is { } g && hWnd == g.window && g.Received(msg) is { } done) return done;
        }
        catch (Exception e)
        {
            // an exception may not cross into Windows: it would end the app, and its alerts with it
            System.Diagnostics.Trace.TraceError($"glance: {e}");
        }
        return Native.DefWindowProcW(hWnd, msg, w, l);
    }

    static Point Mouse => GetCursorPos(out var p) ? new Point(p.X, p.Y) : Point.Zero;

    nint? Received(uint msg)
    {
        switch (msg)
        {
            case WM_TIMER:
                Ticked?.Invoke();
                return 0;
            case WM_MOUSEACTIVATE:
                return 3; // the click counts, the app in front keeps the focus
            case WM_SETCURSOR:
                SetCursor(LoadCursorW(0, Dragging ? 32646 : 32512)); // the four arrows while dragging, else the arrow
                return 1;
            case WM_LBUTTONDOWN:
                (pressed, grabbed) = (Mouse, new Point(Mouse.X - At.MidX, Mouse.Y - At.MidY));
                SetCapture(window);
                return 0;
            case WM_MOUSEMOVE:
                Hover(true);
                if (pressed is { } from)
                {
                    var p = Mouse;
                    var far = Math.Max(Math.Abs(p.X - from.X), Math.Abs(p.Y - from.Y));
                    if (Dragging || far > DragFrom * Native.GetDpiForWindow(window) / 96)
                    {
                        Dragging = true;
                        Dragged?.Invoke(new Point(p.X - grabbed.X, p.Y - grabbed.Y));
                    }
                }
                return 0;
            case WM_LBUTTONUP:
                var (was, click) = (Dragging, pressed != null && !Dragging);
                (pressed, Dragging) = (null, false);
                ReleaseCapture();
                if (was) Dropped?.Invoke(Mouse);
                else if (click) Clicked?.Invoke();
                return 0;
            case WM_CAPTURECHANGED:
                // taken away in the middle of a drag (a system dialog): it stays where it is
                if (Dragging) { (pressed, Dragging) = (null, false); Dropped?.Invoke(At.Center); }
                return 0;
            case WM_RBUTTONUP:
                MenuAsked?.Invoke(Mouse);
                return 0;
            case WM_MOUSELEAVE:
                Hover(false);
                return 0;
            default:
                return null;
        }
    }

    void Hover(bool on)
    {
        if (Hovered == on) return;
        Hovered = on;
        if (on)
        {
            var t = new TRACK { Size = (uint)sizeof(TRACK), Flags = 2, Window = window };
            TrackMouseEvent(ref t);
        }
        HoverChanged?.Invoke();
    }

    public void Dispose()
    {
        if (live != this) return;
        live = null;
        KillTimer(window, 1);
        Native.DestroyWindow(window);
    }
}
