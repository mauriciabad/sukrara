// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.Desktop;

/// <summary><i>Treatment</i> | <i>Set</i>, where a pen user's window has its title (QuickActions.swift): the set's half
/// has the overview's own badge.</summary>
public sealed partial class QuickSwitch : UserControl
{
    readonly SelectorBar bar = new();
    readonly SelectorBarItem treatment = new() { Text = L10n.T("Treatment") };
    readonly SelectorBarItem set = new();
    readonly TextBlock word = Kit.Text("KitTitle");
    readonly DrawnPicture badge;
    PumpCard.Part? part;

    internal QuickSwitch(Action<QuickSide> choose)
    {
        IsTabStop = false;
        badge = new DrawnPicture(13, (dark, scale) =>
            part is { } p ? PumpPartLine.Of([p]).FirstOrDefault()?.Image(13, dark, scale) : null);
        set.Child = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            Children = { word, badge },
            // on the same line as the text beside it, which the bar lays out itself
            Margin = new Thickness(12, 11, 12, 5),
        };
        bar.Items.Add(treatment);
        bar.Items.Add(set);
        bar.SelectionChanged += (_, _) =>
        {
            if (bar.SelectedItem is { } chosen) choose(chosen == set ? QuickSide.Set : QuickSide.Treatment);
        };
        AutomationProperties.SetName(bar, L10n.T("Add treatment"));
        Content = bar;
    }

    internal void Show(QuickSide side, SetNow now)
    {
        word.Text = SetChangeText.Word(now.Word);
        AutomationProperties.SetName(set, SetChangeText.Spoken(now.Word, now.Part?.Days));
        if (part != now.Part)
        {
            part = now.Part;
            badge.Paint();
        }
        var shown = side == QuickSide.Set ? set : treatment;
        if (bar.SelectedItem != shown) bar.SelectedItem = shown;
    }
}

/// <summary>The set that went in: its drawing, its name and when the next change is, in the amounts' place. With two or
/// more sets a press turns it into the cards (<see cref="SetCards"/>). With no set added the change still saves, and
/// the way to add one is here.</summary>
public sealed partial class SetChangeRow : UserControl
{
    readonly Button opens = new()
    {
        HorizontalAlignment = HorizontalAlignment.Stretch,
        HorizontalContentAlignment = HorizontalAlignment.Stretch,
        Padding = new Thickness(8),
    };
    readonly Border closed = new() { Style = Kit.Look("KitRow"), Padding = new Thickness(8), MinHeight = 0 };
    readonly ContentPresenter picture = new() { VerticalAlignment = VerticalAlignment.Center };
    readonly TextBlock name = Kit.Text("KitStrong");
    readonly TextBlock line = Kit.Text("KitDetail");
    readonly HyperlinkButton add = new() { Padding = new Thickness(0) };
    readonly FontIcon arrow = Kit.Glyph("\uE70D", 10);
    readonly Grid row;
    /// <summary>What <see cref="picture"/> shows: painted again only for another set.</summary>
    (string?, bool, ValueList<MySet>)? pictured;

    /// <param name="open">Turns it into the cards.</param>
    /// <param name="addSet"><i>Add a set…</i></param>
    internal SetChangeRow(Action open, Action addSet)
    {
        IsTabStop = false;
        add.Content = L10n.T("Add a set…");
        add.Click += (_, _) => addSet();
        opens.Click += (_, _) => open();
        opens.Hint(L10n.T("Choose another set"));
        var words = new StackPanel
        {
            Spacing = 2,
            VerticalAlignment = VerticalAlignment.Center,
            Children = { name, line, add },
        };
        row = new Grid
        {
            ColumnSpacing = 10,
            ColumnDefinitions =
            {
                new() { Width = GridLength.Auto }, new() { Width = new GridLength(1, GridUnitType.Star) },
                new() { Width = GridLength.Auto },
            },
            Children = { picture, words, arrow },
        };
        Grid.SetColumn(words, 1);
        Grid.SetColumn(arrow, 2);
        Content = new Grid { Children = { opens, closed } };
    }

    internal void Show(QuickActions quick, DateTimeOffset now)
    {
        var set = quick.Now();
        var (type, mine) = (quick.Records.Type, set.Offer.Sets);
        var none = type == null && quick.Stored == null && set.Adds;
        name.Text = none ? L10n.T("No set added yet") : SetTypeLook.Name(type, mine);
        line.Say(none ? null : SetChangeText.Line(quick, set, now));
        add.Show(none);
        var shows = (type, set.Word != SetWord.Set, mine);
        if (pictured != shows)
        {
            pictured = shows;
            picture.Content = SetPicture.Of(type, mine, 44, pod: set.Word != SetWord.Set);
        }
        // a button only when there is something to choose
        var several = quick.Options.Count > 1;
        arrow.Show(several);
        if (several && !ReferenceEquals(opens.Content, row))
        {
            closed.Child = null;
            opens.Content = row;
        }
        else if (!several && !ReferenceEquals(closed.Child, row))
        {
            opens.Content = null;
            closed.Child = row;
        }
        opens.Show(several);
        closed.Show(!several);
        AutomationProperties.SetName(opens, $"{name.Text}, {line.Text}");
        AutomationProperties.SetHelpText(opens, L10n.T("Choose another set"));
    }
}
