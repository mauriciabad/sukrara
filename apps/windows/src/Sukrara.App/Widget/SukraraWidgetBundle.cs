// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Sukrara's widgets (SukraraWidgetBundle.swift). On Windows they are a program of their own beside Sukrara.exe,
/// <c>Sukrara.Widget.exe</c>, in the package only: Windows starts it while its board has one of them. It reads nothing but what
/// the running Sukrara tells it (<see cref="SnapshotProvider"/>), draws only through the one card renderer
/// (<see cref="WidgetEntryView"/>), and whatever goes wrong in it can't touch the app that alerts.</summary>
static class SukraraWidgetBundle
{
    /// <summary>The package's manifest lists the same, for Windows' widget picker.</summary>
    public static ValueList<BoardWidget> Widgets { get; } =
        [CombinedWidget.Widget, ValueWidget.Widget, GraphWidget.Widget];
}
