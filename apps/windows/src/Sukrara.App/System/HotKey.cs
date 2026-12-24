// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>Ctrl+Alt+Shift+G asked of Windows for this app, whichever is in front. Used on the UI thread.</summary>
sealed partial class HotKey() : NativeWindow("app.mauri.sukrara.hotkey", exStyle: 0, style: 0), ShortcutKeys
{
    const int Id = 1;
    const uint WM_HOTKEY = 0x0312;
    /// <summary>Alt, Ctrl and Shift; held down it presses once.</summary>
    const uint Modifiers = 0x0001 | 0x0002 | 0x0004 | 0x4000;

    [LibraryImport("user32", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool RegisterHotKey(nint window, int id, uint modifiers, uint key);

    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool UnregisterHotKey(nint window, int id);

    Action? pressed;

    public bool Take(Action pressed)
    {
        this.pressed = pressed;
        return RegisterHotKey(Handle, Id, Modifiers, 'G');
    }

    public void Release()
    {
        pressed = null;
        UnregisterHotKey(Handle, Id);
    }

    protected override nint? Received(uint message, nint w, nint l)
    {
        if (message != WM_HOTKEY) return null;
        pressed?.Invoke();
        return 0;
    }
}
