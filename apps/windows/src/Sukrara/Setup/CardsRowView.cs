// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>Large answers side by side, one under the other where there is no room (SetupWindow.swift's <c>PhoneChoice</c>): a
/// click answers. The one so far has the accent's edge and a check, and Narrator says it.</summary>
sealed partial class CardsRowView : RowView
{
    /// <summary>A card needs so much width for its words.</summary>
    const double Least = 220, Gap = 12;

    readonly Grid grid = new() { ColumnSpacing = Gap, RowSpacing = Gap };
    readonly List<Card> cards = [];

    public CardsRowView()
    {
        Content = grid;
        SizeChanged += (_, _) => Lay();
    }

    public override void Show(SettingsRow now)
    {
        var row = (CardsRow)now;
        while (cards.Count < row.Cards.Count)
        {
            cards.Add(new Card());
            grid.Children.Add(cards[^1].Button);
            Lay();
        }
        for (var i = 0; i < row.Cards.Count; i++) cards[i].Show(row.Cards[i], i == row.Selected);
    }

    void Lay()
    {
        var beside = ActualWidth >= cards.Count * (Least + Gap) - Gap;
        var columns = beside ? cards.Count : 1;
        if (grid.ColumnDefinitions.Count == columns && grid.RowDefinitions.Count == (beside ? 1 : cards.Count)) return;
        grid.ColumnDefinitions.Clear();
        grid.RowDefinitions.Clear();
        for (var i = 0; i < columns; i++) grid.ColumnDefinitions.Add(new() { Width = new GridLength(1, GridUnitType.Star) });
        for (var i = 0; i < (beside ? 1 : cards.Count); i++) grid.RowDefinitions.Add(new() { Height = GridLength.Auto });
        for (var i = 0; i < cards.Count; i++)
        {
            Grid.SetColumn(cards[i].Button, beside ? i : 0);
            Grid.SetRow(cards[i].Button, beside ? 0 : i);
        }
    }

    sealed class Card
    {
        readonly FontIcon glyph = Kit.Glyph("", 28), check = Kit.Glyph("\uE73E");
        readonly TextBlock title = Kit.Text("KitStrong"), means = Kit.Text("KitDetail"), mark = Kit.Text("KitDetail");
        readonly Border marked;
        AnswerCard? card;

        public Card()
        {
            marked = new Border { Style = Kit.Look("KitMark"), Child = mark, HorizontalAlignment = HorizontalAlignment.Left };
            check.VerticalAlignment = VerticalAlignment.Top;
            glyph.HorizontalAlignment = HorizontalAlignment.Left;
            Button.Content = new StackPanel
            {
                Spacing = 10,
                Children = { Kit.Columns(8, (glyph, true), (check, false)), title, means, marked },
            };
            Button.Click += (_, _) => card!.Choose();
        }

        public Button Button { get; } = new();

        public void Show(AnswerCard now, bool selected)
        {
            card = now;
            glyph.Glyph = now.Glyph;
            title.Say(now.Title);
            means.Say(now.Means);
            mark.Say(now.Mark);
            marked.Show(now.Mark != null);
            check.Show(selected);
            Button.Style = Kit.Look(selected ? "KitCardChosen" : "KitCard");
            string?[] said = [now.Title, now.Mark, now.Means];
            AutomationProperties.SetName(Button, string.Join(", ", said.OfType<string>()));
            AutomationProperties.SetItemStatus(Button, selected ? L10n.T("Selected") : "");
        }
    }
}
