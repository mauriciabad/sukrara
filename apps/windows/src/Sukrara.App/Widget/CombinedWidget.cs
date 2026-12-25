// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

namespace Sukrara.App;

/// <summary><i>Glucose and graph</i>: the whole card, value, rings and chart (CombinedWidget.swift).</summary>
static class CombinedWidget
{
    public static BoardWidget Widget { get; } = new(
        WidgetKind.Combined, w => w.CombinedName, w => w.CombinedDescription, [WidgetSize.Medium, WidgetSize.Large]);
}
