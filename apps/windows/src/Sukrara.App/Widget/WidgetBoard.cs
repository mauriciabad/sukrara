// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Windows' Widgets board, as far as Sukrara needs it: the only thing of the widgets that needs a package. The widgets'
/// program has the real one; the tests make one up.</summary>
interface WidgetBoard
{
    /// <summary>Sukrara's widgets on the board now, also those from before this process started.</summary>
    IReadOnlyList<PlacedWidget> Placed { get; }

    /// <summary>From now on the widget <paramref name="id"/> shows <paramref name="card"/>, whether or not the board is open. It
    /// goes on showing it after this process has ended.</summary>
    void Show(string id, WidgetCard card);
}

/// <summary>One of Sukrara's widgets on the board.</summary>
/// <param name="Id">The board's own name for it.</param>
/// <param name="Active">The board is open and shows it.</param>
sealed record PlacedWidget(string Id, WidgetKind Kind, WidgetSize Size, bool Active);

/// <summary>An Adaptive Card: its layout, and the texts and pictures in it.</summary>
sealed record WidgetCard(string Template, string Data);

/// <summary>One of Sukrara's widgets as Windows' picker offers it.</summary>
sealed record BoardWidget(
    WidgetKind Kind, Func<WidgetWords, string> Name, Func<WidgetWords, string> Description, ValueList<WidgetSize> Sizes);

/// <summary>The board's sizes that Sukrara offers. Not its small one: that is the one Windows also puts on the lock screen, where
/// nobody has seen yet how long an old card stays (docs/66, "The Widgets board").</summary>
enum WidgetSize { Medium, Large }

static class WidgetSizes
{
    extension(WidgetSize size)
    {
        /// <summary>The picture's size (px at 100 %): what the board leaves inside its margins (268 wide), with a line of text
        /// under it, at 150 % text size too.</summary>
        public Size Picture => size == WidgetSize.Medium ? new Size(268, 208) : new Size(268, 364);
    }
}
