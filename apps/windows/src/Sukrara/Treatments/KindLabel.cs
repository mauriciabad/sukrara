// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>A field's kind over it (Add treatment, Edit treatment; TreatmentRow.swift): its small badge and its name.
/// Narrator skips it: the field says it.</summary>
public sealed partial class KindLabel : UserControl
{
    public KindLabel(Treatment.Kind kind)
    {
        IsTabStop = false;
        var name = Kit.Text("KitDetail", TreatmentKindLook.Name(kind));
        name.VerticalAlignment = VerticalAlignment.Center;
        AutomationProperties.SetAccessibilityView(name, AccessibilityView.Raw);
        Content = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 5,
            Children = { KindBadge.Of(kind.RawValue, 15), name },
        };
    }
}
