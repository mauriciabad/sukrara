// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;

namespace Sukrara.Desktop;

/// <summary>A line of a page that Narrator reads as one sentence, whatever it is made of (SwiftUI's
/// <c>accessibilityElement(children: .combine)</c>): a name, its number and its goal said apart mean little. Only for
/// lines with nothing to press in them.</summary>
public sealed partial class SpokenRow : UserControl
{
    public SpokenRow(UIElement line, string says)
    {
        IsTabStop = false;
        HorizontalContentAlignment = HorizontalAlignment.Stretch;
        Content = line;
        AutomationProperties.SetName(this, says);
    }

    protected override AutomationPeer OnCreateAutomationPeer() => new Peer(this);

    sealed partial class Peer(SpokenRow owner) : FrameworkElementAutomationPeer(owner)
    {
        protected override AutomationControlType GetAutomationControlTypeCore() => AutomationControlType.Text;
        protected override string GetClassNameCore() => nameof(SpokenRow);
        protected override IList<AutomationPeer> GetChildrenCore() => [];
    }
}
