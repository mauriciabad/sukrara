// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>One line of a menu; <c>Children</c> makes it a submenu. A line without a text separates.</summary>
sealed record MenuItem(string Text = "", Action? Do = null)
{
    public bool Checked { get; init; }
    /// <summary>One of several choices: its mark is a dot.</summary>
    public bool Choice { get; init; }
    /// <summary>What a click on the icon does: written bold.</summary>
    public bool Default { get; init; }
    /// <summary>The keys that do the same from any app, at the line's right edge.</summary>
    public string? Keys { get; init; }
    /// <summary>Why it can't be used now: written at the line's right edge, where Narrator reads it too.</summary>
    public Greyed? Greyed { get; init; }
    public IReadOnlyList<MenuItem> Children { get; init; } = [];
}

/// <summary>A right-click menu, the system's own: Windows places it, it follows the person's theme and settings, and
/// Narrator and the keyboard know it.</summary>
static partial class SystemMenu
{
    const uint MF_SEPARATOR = 0x800, MF_GRAYED = 1, MF_CHECKED = 8, MF_POPUP = 0x10, MFT_RADIOCHECK = 0x200,
        TPM_RETURNCMD = 0x100, TPM_RIGHTBUTTON = 2;

    [LibraryImport("user32")] private static partial nint CreatePopupMenu();
    [LibraryImport("user32")][return: MarshalAs(UnmanagedType.Bool)] private static partial bool DestroyMenu(nint menu);
    [LibraryImport("user32", StringMarshalling = StringMarshalling.Utf16)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool AppendMenuW(nint menu, uint flags, nuint id, string? text);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool SetMenuDefaultItem(nint menu, uint item, uint byPosition);
    [LibraryImport("user32")]
    private static partial uint TrackPopupMenuEx(nint menu, uint flags, int x, int y, nint window, nint area);
    [LibraryImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool PostMessageW(nint window, uint message, nint w, nint l);

    /// <summary>Opens <paramref name="items"/> at <paramref name="at"/> (screen pixels) for the window
    /// <paramref name="owner"/>, and does what is chosen once it has closed.</summary>
    public static void Show(nint owner, Point at, IReadOnlyList<MenuItem> items)
    {
        var actions = new List<Action?> { null }; // 0 = nothing chosen
        var menu = Build(items, actions);
        // Windows' rule for menus of an icon: without the foreground a click elsewhere doesn't close it
        Native.SetForegroundWindow(owner);
        var chosen = TrackPopupMenuEx(menu, TPM_RETURNCMD | TPM_RIGHTBUTTON, (int)at.X, (int)at.Y, owner, 0);
        PostMessageW(owner, 0, 0, 0);
        DestroyMenu(menu); // its submenus too
        if (chosen < actions.Count) actions[(int)chosen]?.Invoke();
    }

    static nint Build(IReadOnlyList<MenuItem> items, List<Action?> actions)
    {
        var menu = CreatePopupMenu();
        foreach (var item in items)
        {
            // "&" marks a key in Windows' menus
            var text = item.Text.Replace("&", "&&", StringComparison.Ordinal);
            if (item is { Keys: { } keys, Greyed: null }) text = $"{text}\t{keys}";
            if (item.Text.Length == 0) AppendMenuW(menu, MF_SEPARATOR, 0, null);
            else if (item.Greyed is { } why) AppendMenuW(menu, MF_GRAYED, 0, $"{text}\t{why.Reason}");
            else if (item.Children.Count > 0) AppendMenuW(menu, MF_POPUP, (nuint)Build(item.Children, actions), text);
            else
            {
                actions.Add(item.Do);
                var id = (uint)actions.Count - 1;
                AppendMenuW(menu, (item.Checked ? MF_CHECKED : 0) | (item.Choice ? MFT_RADIOCHECK : 0), id, text);
                if (item.Default) SetMenuDefaultItem(menu, id, 0);
            }
        }
        return menu;
    }
}
