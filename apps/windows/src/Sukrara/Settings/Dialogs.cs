// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>THE place that shows a <c>ContentDialog</c>: a window has room for one at a time, and WinUI ends the app at a
/// second one (<see cref="DialogTurns"/>).</summary>
static class Dialogs
{
    /// <summary>The windows with a dialog now, by their id: WinUI's own objects for a window come and go.</summary>
    static readonly Dictionary<ulong, DialogTurns> windows = [];

    /// <summary>Shows <paramref name="dialog"/>, unless its window shows one already (a double click on what opens it); done
    /// when it is closed.</summary>
    /// <returns>Whether it was shown.</returns>
    public static Task<bool> ShowAlone(this ContentDialog dialog) => In(dialog, t => t.Alone(() => Show(dialog)));

    /// <summary>Shows a question once the dialog before it has closed; done when it is closed itself.</summary>
    /// <param name="question">Its words: the same one isn't asked twice.</param>
    /// <returns>Whether it was shown.</returns>
    public static Task<bool> ShowInTurn(this ContentDialog dialog, string question) =>
        In(dialog, t => t.InTurn(question, () => Show(dialog)));

    /// <summary>The window of <paramref name="element"/> shows a dialog.</summary>
    public static bool IsOpen(UIElement element) => windows.ContainsKey(Id(element.XamlRoot));

    static ulong Id(XamlRoot root) => root.ContentIslandEnvironment.AppWindowId.Value;

    static async Task<bool> In(ContentDialog dialog, Func<DialogTurns, Task<bool>> show)
    {
        var id = Id(dialog.XamlRoot);
        if (!windows.TryGetValue(id, out var turns)) windows[id] = turns = new DialogTurns();
        try { return await show(turns); }
        finally { if (!turns.Busy) windows.Remove(id); }
    }

    static async Task Show(ContentDialog dialog) => await dialog.ShowAsync();
}
