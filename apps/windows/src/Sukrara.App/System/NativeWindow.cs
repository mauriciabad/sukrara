// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A top-level window of plain Win32 that nobody sees as one (the tray icon's, the glucose's): its class, its
/// window procedure and its end, once. Made and used on the UI thread, whose message loop it lives in.</summary>
abstract unsafe class NativeWindow : IDisposable
{
    static readonly Log log = new("windows");
    /// <summary>Windows calls back a plain function, not an object: which one is whose.</summary>
    static readonly Dictionary<nint, NativeWindow> live = [];
    /// <summary>The one being made: its first messages come before its handle is known.</summary>
    static NativeWindow? making;

    public nint Handle { get; private set; }

    protected NativeWindow(string className, uint exStyle, uint style)
    {
        var instance = Native.GetModuleHandleW(0);
        fixed (char* name = className)
        {
            var c = new Native.WNDCLASSEXW
            {
                cbSize = (uint)sizeof(Native.WNDCLASSEXW),
                lpfnWndProc = &Procedure,
                hInstance = instance,
                lpszClassName = name,
            };
            Native.RegisterClassExW(c); // the second window of a class finds it registered
        }
        making = this;
        try { Handle = Native.CreateWindowExW(exStyle, className, "Sukrara", style, 0, 0, 1, 1, 0, 0, instance, 0); }
        finally { making = null; }
        if (Handle == 0) throw new InvalidOperationException($"no window {className} ({Marshal.GetLastPInvokeError()})");
        live[Handle] = this;
    }

    /// <summary>A message; null = Windows does what it always does with it.</summary>
    protected abstract nint? Received(uint message, nint w, nint l);

    [UnmanagedCallersOnly]
    static nint Procedure(nint window, uint message, nint w, nint l)
    {
        try
        {
            if ((live.GetValueOrDefault(window) ?? making)?.Received(message, w, l) is { } done) return done;
        }
        catch (Exception e)
        {
            // an exception may not cross into Windows: it would end the app, and its alerts with it
            log.Error($"message 0x{message:X}", e);
        }
        return Native.DefWindowProcW(window, message, w, l);
    }

    public virtual void Dispose()
    {
        if (Handle == 0) return;
        live.Remove(Handle);
        Native.DestroyWindow(Handle);
        Handle = 0;
    }
}

/// <summary>A picture as Windows' own kind of bitmap; <see cref="Dispose"/> frees it.</summary>
readonly unsafe struct NativeBitmap : IDisposable
{
    public nint Handle { get; }

    /// <param name="picture">What it shows.</param>
    /// <param name="alpha">How its colours stand to their opacity: icons want them unmultiplied, layered windows
    /// multiplied.</param>
    public NativeBitmap(SKBitmap picture, SKAlphaType alpha)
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
        Handle = Native.CreateDIBSection(0, info, 0, out var bits, 0, 0);
        if (Handle == 0) throw new InvalidOperationException("no bitmap: Windows is out of them");
        using var pixels = picture.PeekPixels();
        pixels.ReadPixels(new SKImageInfo(w, h, SKColorType.Bgra8888, alpha), bits, w * 4);
    }

    public void Dispose() => Native.DeleteObject(Handle);
}
