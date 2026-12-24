// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>A <see cref="SettingsForm"/> on screen, in a settings page or a dialog: one column of groups, each of rows.
/// Given the form anew it changes in place.</summary>
sealed partial class SettingsFormView : UserControl
{
    readonly StackPanel sections = new() { Spacing = 24 };
    /// <summary>Who wants to know that the page is on screen, and who was told so.</summary>
    Action<bool>? onScreen, told;

    public SettingsFormView()
    {
        IsTabStop = false;
        Content = sections;
        Loaded += (_, _) => Tell();
        Unloaded += (_, _) => Tell();
    }

    public void Show(SettingsForm form)
    {
        Reconcile.Fill(
            sections, form.Sections, s => s.Id, _ => new SectionView(), (view, section) => view.Show(section));
        onScreen = form.OnScreen;
        Tell();
    }

    /// <summary>What it is told may change the page, which comes here again: whom to tell is settled before.</summary>
    void Tell()
    {
        var (before, now) = (told, IsLoaded ? onScreen : null);
        // the same page made anew is told once
        if (before == now) return;
        told = now;
        before?.Invoke(false);
        now?.Invoke(true);
    }

    /// <summary>Puts the cursor in the first number that isn't right; false = they all are.</summary>
    public bool FocusWrong() => sections.Children.Cast<SectionView>().Any(s => s.FocusWrong());
}

/// <summary>A group: its title with the one reason all of it is greyed for, its rows, what it means and its buttons.
/// </summary>
sealed partial class SectionView : UserControl
{
    readonly TextBlock title = Kit.Text("KitStrong"), reason = Kit.Text("KitDetail"), footer = Kit.Text("KitDetail");
    readonly TextBlock intro = Kit.Text("KitTitle");
    readonly StackPanel rows = new() { Spacing = 4 };
    readonly ActRow buttons = new() { Margin = new Thickness(0, 4, 0, 0) };

    public SectionView()
    {
        IsTabStop = false;
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level2);
        footer.Margin = new Thickness(4, 0, 4, 0);
        Content = new StackPanel { Spacing = 6, Children = { title, reason, intro, rows, footer, buttons } };
    }

    public bool FocusWrong() => rows.Children.Cast<RowView>().Any(r => r.FocusWrong());

    public void Show(SettingsSection section)
    {
        title.Say(section.Title);
        reason.Say(section.Greyed?.Reason);
        intro.Say(section.Intro);
        // a switch with a page of its own is another control than one without
        Reconcile.Fill(
            rows, section.Rows, r => r is SwitchRow { Open: not null } ? $"{r.Id}/door" : r.Id, RowView.Of,
            (view, row) => view.Show(row));
        footer.Say(section.Footer);
        buttons.Show(section.Buttons);
    }
}
