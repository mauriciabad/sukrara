// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

namespace Sukrara.App;

/// <summary><i>Glucose only</i>: the value, trend, badge and time-in-range rings (ValueWidget.swift).</summary>
static class ValueWidget
{
    public static BoardWidget Widget { get; } = new(
        WidgetKind.Value, w => w.ValueName, w => w.ValueDescription, [WidgetSize.Medium]);
}
