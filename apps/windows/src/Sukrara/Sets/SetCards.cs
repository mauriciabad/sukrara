// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Shapes;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.Desktop;

/// <summary>Her infusion sets as picture cards, one chosen (SetCards.swift; Android's <c>SetCards</c>): they go on
/// under each other once there are more than fit. A press on the chosen one is told too, so what opened them can
/// fold.</summary>
public sealed partial class SetCards : UserControl
{
    readonly WrapRow row = new();

    public SetCards()
    {
        IsTabStop = false;
        Content = row;
        AutomationProperties.SetName(this, L10n.T("Infusion set"));
    }

    /// <param name="add">The + after them; null where her list isn't (a PC that follows someone).</param>
    internal void Show(ValueList<MySet> sets, string? chosen, Action<string> choose, Action? add)
    {
        row.Children.Clear();
        foreach (var set in sets) row.Children.Add(Card(set, sets, set.Id == chosen, choose));
        if (add == null) return;
        var plus = new Button { Content = Kit.Glyph("\uE710"), VerticalAlignment = VerticalAlignment.Center };
        plus.Click += (_, _) => add();
        plus.Hint(L10n.T("Add a set…"));
        AutomationProperties.SetName(plus, L10n.T("Add a set…"));
        row.Children.Add(plus);
    }

    /// <summary>Puts the keyboard's focus on the chosen card.</summary>
    internal void Focus(string? chosen) =>
        (row.Children.OfType<Button>().FirstOrDefault(b => (string?)b.Tag == chosen)
            ?? row.Children.OfType<Button>().FirstOrDefault())?.Focus(FocusState.Programmatic);

    static Button Card(MySet set, ValueList<MySet> sets, bool on, Action<string> choose)
    {
        var name = SetTypeLook.Name(set.Id, sets);
        var length = SetTypeLook.Days(set.Days);
        var words = new StackPanel { Spacing = 2 };
        words.Children.Add(PictureSource.Image(SetTypeLook.Picture(set.Id, sets), 48));
        foreach (var text in new[] { Kit.Text("KitStrong", name), Kit.Text("KitDetail", length) })
        {
            text.HorizontalAlignment = HorizontalAlignment.Center;
            words.Children.Add(text);
        }
        var card = new Button { Content = words, Tag = set.Id, Style = Kit.Look(on ? "SetCardChosen" : "SetCard") };
        card.Click += (_, _) => choose(set.Id);
        AutomationProperties.SetName(card, $"{name}, {length}");
        // not by its colour alone
        AutomationProperties.SetItemStatus(card, on ? L10n.T("Selected") : "");
        return card;
    }
}

/// <summary>A set's drawing; one nobody can name here has the overview's own mark.</summary>
static class SetPicture
{
    public static FrameworkElement Of(string? id, IReadOnlyList<MySet> mine, double size, bool pod = false)
    {
        if (SetTypeLook.Picture(id, mine) is { } picture) return PictureSource.Image(picture, size);
        var mark = KindBadge.Of(pod ? "pod" : Treatment.Kind.Site.RawValue, size * 0.75);
        (mark.Width, mark.Height) = (size, size);
        return mark;
    }
}

/// <summary>A treatment kind's badge: THE graph's marker in the kind's ink on its tint
/// (<c>GlucoseCard.TreatmentBadge</c>).</summary>
static class KindBadge
{
    /// <param name="look">The kind, or a look of its own ("pod", the unconfirmed bolus's).</param>
    public static DrawnPicture Of(string look, double size = 22) =>
        new(size, (dark, scale) => GlucoseCard.TreatmentBadge(look, size, dark, scale));

    /// <summary>A treatment row's, the same wherever the row is shown.</summary>
    public static FrameworkElement For(TreatmentRow row) => row.Badge is { } look ? Of(look) : Neutral();

    /// <summary>The automatic doses' badge: the rapid marker without its colour, never a bolus she gave.</summary>
    static Border Neutral() => new()
    {
        Width = 22,
        Height = 22,
        Style = Kit.Look("TreatmentNeutralBadge"),
        Child = new Polygon
        {
            Points = { new(6.5, 8), new(15.5, 8), new(11, 15) },
            Style = Kit.Look("TreatmentNeutralMark"),
        },
    };
}
