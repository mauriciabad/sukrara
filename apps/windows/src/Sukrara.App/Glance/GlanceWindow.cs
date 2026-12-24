// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using SkiaSharp;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The small window the glucose is drawn in, on the taskbar or floating (docs/65-windows-look.md, A2 and C2). A
/// layered window of our own: Windows 11 lets no app put anything in the taskbar, so it lies over it, follows it and
/// hides in full screen. It never takes the focus.</summary>
sealed unsafe partial class GlanceWindow : NativeWindow
{
    const uint WM_TIMER = 0x113, WM_MOUSEMOVE = 0x200, WM_LBUTTONUP = 0x202, WM_RBUTTONUP = 0x205,
        WM_CAPTURECHANGED = 0x215, WM_MOUSELEAVE = 0x2A3, WM_MOUSEACTIVATE = 0x21, WM_SETCURSOR = 0x20;
    const uint WS_POPUP = 0x80000000, WS_EX_LAYERED = 0x80000, WS_EX_TOOLWINDOW = 0x80, WS_EX_TOPMOST = 8,
        WS_EX_NOACTIVATE = 0x08000000;
    /// <summary>Between the glucose and its words, points.</summary>
    const double WordsGap = 6;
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
    private static partial bool RegisterShellHookWindow(nint window);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool DeregisterShellHookWindow(nint window);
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

    /// <summary>Where the button went down; null while it is up.</summary>
    Point? pressed;
    Point grabbed;

    /// <summary>The button went down on it: what is open now may close before the click ends.</summary>
    public event Action? Pressed;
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

    /// <summary>Windows, an installer or <c>taskkill</c> asks the app to end: quit in order.</summary>
    public event Action? CloseAsked;
    /// <summary>An app's button came to the taskbar, left it or changed its text.</summary>
    public event Action? AppsChanged;

    /// <summary>What Windows tells its taskbar, and whoever asks to hear it too.</summary>
    readonly uint shell = Native.RegisterWindowMessageW("SHELLHOOK");

    public bool Hovered { get; private set; }
    public bool Dragging { get; private set; }
    public bool Visible { get; private set; }
    /// <summary>Where it is now, screen pixels.</summary>
    public Rect At { get; private set; }

    readonly HoverText? words;

    public GlanceWindow() : base(
        "app.mauri.sukrara.glance", WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_TOPMOST | WS_EX_NOACTIVATE, WS_POPUP)
    {
        words = new HoverText(Handle, size => Taskbar.Screens().FirstOrDefault(s => s.Whole.Contains(At.Center)) is
        { Whole.Width: > 0 } screen
            ? GlancePlace.Words(At, size, screen, WordsGap * Native.GetDpiForWindow(Handle) / 96.0) : null);
        SetTimer(Handle, 1, 500, 0);
        RegisterShellHookWindow(Handle);
    }

    /// <summary>Shows <paramref name="picture"/> (premultiplied, at the screen's pixels) with its left top corner at
    /// <paramref name="at"/>. False = Windows didn't take it, and the picture before is still there.</summary>
    /// <param name="spoken">What Narrator says of it.</param>
    /// <param name="hover">What it says when the mouse rests on it.</param>
    /// <param name="onDark">Whether it stands on a dark taskbar.</param>
    public bool Show(SKBitmap picture, Point at, string spoken, string hover, bool onDark)
    {
        using var bitmap = new NativeBitmap(picture, SKAlphaType.Premul);
        var dc = CreateCompatibleDC(0);
        var old = SelectObject(dc, bitmap.Handle);
        var place = new Native.POINT { X = (int)Math.Round(at.X), Y = (int)Math.Round(at.Y) };
        var taken = UpdateLayeredWindow(
            Handle, 0, place, new SIZE { W = picture.Width, H = picture.Height }, dc, new Native.POINT(), 0,
            new BLEND { Alpha = 255, Format = 1 }, 2);
        SelectObject(dc, old);
        DeleteDC(dc);
        if (!taken) return false;
        At = new Rect(place.X, place.Y, picture.Width, picture.Height);
        SetWindowTextW(Handle, spoken);
        words?.Set(hover, onDark);
        // without taking the focus
        if (!Visible) ShowWindow(Handle, 4);
        Visible = true;
        StayOnTop();
        return true;
    }

    /// <summary>Over the taskbar, which comes to the front by itself when it is clicked; without the focus, the size or
    /// the place.</summary>
    public void StayOnTop() => SetWindowPos(Handle, -1, 0, 0, 0, 0, 0x1 | 0x2 | 0x10 | 0x200);

    public void Hide()
    {
        if (Visible) ShowWindow(Handle, 0);
        Visible = false;
    }

    static Point Mouse => GetCursorPos(out var p) ? new Point(p.X, p.Y) : Point.Zero;

    protected override nint? Received(uint message, nint w, nint l)
    {
        // the first messages come before there are any words
        if (words?.Received(message, l) is { } done) return done;
        if (message == shell && shell != 0)
        {
            // 1 = a window was made, 2 = one went, 6 = its title changed
            if (((int)w & 0x7FFF) is 1 or 2 or 6) AppsChanged?.Invoke();
            return 0;
        }
        switch (message)
        {
            case WM_TIMER:
                Ticked?.Invoke();
                return 0;
            case WM_MOUSEACTIVATE:
                return 3; // the click counts, the app in front keeps the focus
            case WM_SETCURSOR:
                SetCursor(LoadCursorW(0, Dragging ? 32646 : 32512)); // the four arrows while dragging, else the arrow
                return 1;
            case Native.WM_CLOSE:
                // it goes with the app, not by itself; closing programs from outside find this window and no other
                CloseAsked?.Invoke();
                return 0;
            case Native.WM_LBUTTONDOWN:
                Pressed?.Invoke();
                (pressed, grabbed) = (Mouse, new Point(Mouse.X - At.MidX, Mouse.Y - At.MidY));
                SetCapture(Handle);
                return 0;
            case WM_MOUSEMOVE:
                Hover(true);
                if (pressed is { } from)
                {
                    var p = Mouse;
                    var far = Math.Max(Math.Abs(p.X - from.X), Math.Abs(p.Y - from.Y));
                    if (Dragging || far > DragFrom * Native.GetDpiForWindow(Handle) / 96)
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
                // taken away with the button down (a menu, a system dialog): the button's end won't come here. A drag
                // ends where it is
                var dragged = Dragging;
                (pressed, Dragging) = (null, false);
                if (dragged) Dropped?.Invoke(At.Center);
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
            var t = new TRACK { Size = (uint)sizeof(TRACK), Flags = 2, Window = Handle };
            TrackMouseEvent(ref t);
        }
        HoverChanged?.Invoke();
    }

    public override void Dispose()
    {
        if (Handle != 0)
        {
            DeregisterShellHookWindow(Handle);
            KillTimer(Handle, 1);
            words?.Dispose();
        }
        base.Dispose();
    }
}
