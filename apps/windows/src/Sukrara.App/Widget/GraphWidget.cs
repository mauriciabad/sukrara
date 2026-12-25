// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

namespace Sukrara.App;

/// <summary><i>Graph only</i>: the chart with time in range beside it (GraphWidget.swift).</summary>
static class GraphWidget
{
    public static BoardWidget Widget { get; } = new(
        WidgetKind.Graph, w => w.GraphName, w => w.GraphDescription, [WidgetSize.Medium, WidgetSize.Large]);
}
