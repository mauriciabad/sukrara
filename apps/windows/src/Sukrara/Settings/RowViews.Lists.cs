// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.ObjectModel;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;
using Windows.System;

namespace Sukrara.Desktop;

// The rows with a list, a choice in sight or a table (RowViews.cs has the rest).

/// <summary>A combo box that tells a choice only when the person makes it.</summary>
sealed partial class Picker : UserControl
{
    readonly ComboBox box = new() { MinWidth = 160, MaxWidth = 320 };
    readonly SettingControl<int> setting;
    /// <summary>What the list holds, and what it is to hold.</summary>
    ValueList<string> choices = [], next = [];

    public Picker()
    {
        IsTabStop = false;
        setting = new SettingControl<int>(Put, Kit.Later(this));
        box.SelectionChanged += (_, _) =>
        {
            if (box.SelectedIndex >= 0) setting.Changed(box.SelectedIndex);
        };
        Content = box;
    }

    void Put(int selected)
    {
        if (next != choices)
        {
            choices = next;
            box.ItemsSource = next.ToList();
        }
        box.SelectedIndex = selected;
    }

    public event Action<int>? Picked;

    /// <param name="name">What it chooses, for Narrator.</param>
    /// <param name="spoken">What Narrator says of the choice in use, where its name isn't enough.</param>
    public void Show(ValueList<string> now, int selected, string name, string? spoken)
    {
        next = now;
        setting.Show(selected, i => Picked?.Invoke(i));
        AutomationProperties.SetName(box, name);
        AutomationProperties.SetItemStatus(box, spoken ?? "");
    }
}

sealed partial class PickerRowView : RowView
{
    readonly Picker picker = new();
    readonly TextBlock value = Kit.Text("KitTitle");
    readonly ActRow button = new();
    readonly RowCard card;
    PickerRow? row;

    public PickerRowView()
    {
        value.VerticalAlignment = VerticalAlignment.Center;
        picker.Picked += i => row!.Pick(i);
        Content = card = new RowCard(Kit.Line(value, picker, button));
    }

    public override void Show(SettingsRow now)
    {
        row = (PickerRow)now;
        card.Show(row);
        var mine = row.From is null;
        picker.Show(mine);
        if (mine) picker.Show(row.Choices, row.Selected, row.Title, row.Spoken);
        value.Say(mine || row.Selected < 0 ? null : NumberSettingRow.ReadOnly(row.Choices[row.Selected], row.From));
        button.Show(row.Button is { } b ? [b] : []);
    }
}

/// <summary>THE number input: a list of the usual values, and for another one a field with its unit and its range under it.
/// What it accepts and says is <see cref="NumberEntry"/>'s.</summary>
sealed partial class NumberRowView : RowView
{
    readonly NumberEntry entry;
    readonly Picker picker = new();
    readonly NumberField field;
    readonly TextBlock value = Kit.Text("KitTitle"), note = Kit.Text("KitDetail"), span = Kit.Text("KitDetail");
    readonly TextBlock refused = Kit.Text("KitWrong");
    readonly StackPanel custom;
    readonly ActRow button = new();
    readonly RowCard card;

    public NumberRowView(NumberRow row)
    {
        entry = new NumberEntry(row);
        field = new NumberField(row.Title, Step);
        field.Edited += () =>
        {
            // written by Draw, not typed
            if (field.Text == entry.Text) return;
            entry.Type(field.Text);
            Draw();
        };
        field.Submitted += () =>
        {
            Commit();
            // a wrong one is written again, not left
            FocusWrong();
        };
        field.Left += Commit;
        picker.Picked += i =>
        {
            var open = entry.IsCustom;
            Do(() => entry.Pick(i));
            if (entry.IsCustom && !open) field.Focus();
        };
        value.VerticalAlignment = VerticalAlignment.Center;
        note.HorizontalAlignment = refused.HorizontalAlignment = HorizontalAlignment.Right;
        custom = new StackPanel
        {
            Spacing = 4,
            HorizontalAlignment = HorizontalAlignment.Right,
            Children = { field, note },
        };
        Content = card = new RowCard(Kit.Line(value, picker, button));
        card.Under(custom, refused, span);
    }

    public override void Show(SettingsRow now)
    {
        entry.Row = (NumberRow)now;
        card.Show(now);
        Draw();
    }

    public override bool FocusWrong()
    {
        if (entry.Row.From != null || !entry.IsCustom || !entry.Invalid) return false;
        field.Focus();
        return true;
    }

    /// <summary>Sets what the field shows, whatever changed elsewhere since it was typed: never a number the person doesn't
    /// see.</summary>
    void Commit() => Do(() =>
    {
        entry.Type(field.Text);
        entry.Commit();
    });

    void Step(int by) => Do(() =>
    {
        entry.Type(field.Text);
        entry.Step(by);
    });

    /// <summary>Does what the person asked, then shows it: a value that wasn't taken changes nothing in the model, and only
    /// this row says why.</summary>
    void Do(Action change)
    {
        change();
        Draw();
    }

    void Draw()
    {
        var row = entry.Row;
        var mine = row.From is null;
        picker.Show(mine);
        if (mine) picker.Show(entry.Choices, entry.Selected, row.Title, entry.Spoken);
        value.Say(mine ? null
            : NumberSettingRow.ReadOnly(NumberSettingRow.Word(row.Format, row.Number, row.Unit), row.From));
        custom.Show(mine && entry.IsCustom);
        field.Text = entry.Text;
        field.Unit = entry.Unit;
        field.Invalid = entry.Invalid;
        note.Text = entry.Note;
        note.Style = Kit.Look(entry.Invalid ? "KitWrong" : "KitDetail");
        refused.Say(entry.Refused);
        span.Say(entry.Span);
        // it would act on the number set, not on the wrong one in sight
        var waits = entry.IsCustom && entry.Invalid ? new Greyed(entry.Note) { Press = FocusWrong } : null;
        button.Show(row.Button is { } b ? [b with { Greyed = b.Greyed ?? waits }] : []);
    }
}

/// <summary>THE single choice whose options are all in sight.</summary>
sealed partial class OptionsRowView : RowView
{
    readonly TextBlock title = Kit.Text("KitStrong"), detail = Kit.Text("KitDetail"), reason = Kit.Text("KitDetail");
    readonly StackPanel options = new() { Spacing = 4 };
    readonly Greyable greyable;
    /// <summary>What makes one group of its buttons.</summary>
    readonly string group = Guid.NewGuid().ToString();
    readonly SettingControl<int> setting;

    public OptionsRowView()
    {
        setting = new SettingControl<int>(chosen =>
        {
            for (var i = 0; i < options.Children.Count; i++) ((ChoiceOption)options.Children[i]).IsChosen = i == chosen;
        }, Kit.Later(this));
        greyable = new Greyable(new StackPanel { Spacing = 8, Children = { title, detail, reason, options } });
        Content = new Border { Style = Kit.Look("KitRow"), Child = greyable };
    }

    public override void Show(SettingsRow now)
    {
        var row = (OptionsRow)now;
        title.Say(row.Titled ? row.Title : null);
        detail.Say(row.Detail);
        reason.Say(row.Reason);
        greyable.Why = row.Greyed;
        AutomationProperties.SetName(options, row.Title);
        while (options.Children.Count > row.Options.Count) options.Children.RemoveAt(options.Children.Count - 1);
        for (var i = 0; i < row.Options.Count; i++)
        {
            if (i == options.Children.Count) options.Children.Add(Option(i));
            ((ChoiceOption)options.Children[i]).Show(row.Options[i], row.Before, dimmed: row.Greyed != null);
        }
        setting.Show(row.Selected, row.Pick);
    }

    ChoiceOption Option(int i)
    {
        var option = new ChoiceOption(group);
        option.Chosen += () => setting.Changed(i);
        return option;
    }
}

/// <summary>One option of a <see cref="OptionsRowView"/>: a radio button with its words and its look.</summary>
sealed partial class ChoiceOption : UserControl
{
    readonly RadioButton button;
    readonly RowWords words = new();
    readonly StackPanel before = Kit.Line();
    readonly WrapRow under = new();
    readonly Greyable greyable;

    public ChoiceOption(string group)
    {
        IsTabStop = false;
        button = new RadioButton
        {
            GroupName = group,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
            VerticalContentAlignment = VerticalAlignment.Center,
            Content = Kit.Columns(12, (before, false), (new StackPanel { Spacing = 6, Children = { words, under } }, true)),
        };
        button.Checked += (_, _) => Chosen?.Invoke();
        Content = greyable = new Greyable(button);
    }

    public event Action? Chosen;

    public bool IsChosen { set => button.IsChecked = value; }

    public void Show(RowOption option, bool picturesBefore, bool dimmed)
    {
        dimmed |= option.Greyed != null;
        words.Show(option.Title, option.Detail, option.Greyed?.Reason, dimmed, marked: option.Mark);
        Fill(before, picturesBefore ? option.Pictures : []);
        Fill(under, picturesBefore ? [] : option.Pictures);
        before.Dimmed(dimmed);
        under.Dimmed(dimmed);
        greyable.Why = option.Greyed;
        string?[] said = [option.Title, option.Mark, option.Detail];
        AutomationProperties.SetName(button, string.Join(", ", said.OfType<string>()));
    }

    static void Fill(Panel panel, ValueList<RowPicture> pictures)
    {
        while (panel.Children.Count > pictures.Count) panel.Children.RemoveAt(panel.Children.Count - 1);
        while (panel.Children.Count < pictures.Count) panel.Children.Add(new PicturePlace());
        for (var i = 0; i < pictures.Count; i++) ((PicturePlace)panel.Children[i]).Show(pictures[i]);
        panel.Show(pictures.Count > 0);
    }
}

/// <summary>The table of the marks under the graph: a line per kind of treatment, a column per part of its mark.</summary>
sealed partial class MarksRowView : RowView
{
    readonly Dictionary<(string Kind, string Part), SettingControl<bool>> boxes = [];
    readonly Greyable greyable;

    public MarksRowView()
    {
        var (kinds, parts) = (MarkShow.KindIds, MarkShow.PartIds);
        var table = new Grid { ColumnSpacing = 12, RowSpacing = 4 };
        table.ColumnDefinitions.Add(new() { Width = new GridLength(1, GridUnitType.Star) });
        table.RowDefinitions.Add(new() { Height = GridLength.Auto });
        for (var p = 0; p < parts.Count; p++)
        {
            table.ColumnDefinitions.Add(new() { Width = GridLength.Auto });
            Put(table, Kit.Text("KitDetail", TreatmentsOnGraphPage.PartName(parts[p])), 0, p + 1);
        }
        for (var k = 0; k < kinds.Count; k++)
        {
            table.RowDefinitions.Add(new() { Height = GridLength.Auto });
            Put(table, Kit.Text("KitTitle", TreatmentsOnGraphPage.KindName(kinds[k])), k + 1, 0);
            for (var p = 0; p < parts.Count; p++)
                if (MarkShow.PartsOf(kinds[k]).Contains(parts[p])) Put(table, Box(kinds[k], parts[p]), k + 1, p + 1);
        }
        greyable = new Greyable(table);
        Content = new Border { Style = Kit.Look("KitRow"), Child = greyable };
    }

    static void Put(Grid table, FrameworkElement what, int line, int column)
    {
        if (column > 0) what.HorizontalAlignment = HorizontalAlignment.Center;
        what.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetRow(what, line);
        Grid.SetColumn(what, column);
        table.Children.Add(what);
    }

    CheckBox Box(string kind, string part)
    {
        var box = new CheckBox { MinWidth = 0 };
        AutomationProperties.SetName(
            box, L10n.F($"{TreatmentsOnGraphPage.KindName(kind)}: {TreatmentsOnGraphPage.PartName(part)}"));
        var setting = boxes[(kind, part)] = new SettingControl<bool>(on => box.IsChecked = on, Kit.Later(this));
        box.Checked += (_, _) => setting.Changed(true);
        box.Unchecked += (_, _) => setting.Changed(false);
        return box;
    }

    public override void Show(SettingsRow now)
    {
        var row = (MarksRow)now;
        foreach (var ((kind, part), setting) in boxes)
            setting.Show(row.Marks.Shows(kind, part), on => row.Set(kind, part, on));
        greyable.Why = row.Greyed;
    }
}

/// <summary>An order: dragged with the mouse, or with a row's menu or Alt+Up and Alt+Down.</summary>
sealed partial class OrderRowView : RowView
{
    readonly ObservableCollection<OrderItem> items = [];
    readonly ListView list;
    readonly Greyable greyable;
    readonly SettingControl<ValueList<Band>> setting;
    OrderRow? row;

    public OrderRowView()
    {
        list = new ListView
        {
            ItemsSource = items,
            CanReorderItems = true,
            AllowDrop = true,
            CanDragItems = true,
            SelectionMode = ListViewSelectionMode.Single,
        };
        setting = new SettingControl<ValueList<Band>>(Put, Kit.Later(this));
        // once dropped, the list is in its new order
        list.DragItemsCompleted += (_, _) => Take([.. items.Select(i => i.Band)]);
        list.ContextRequested += (_, e) =>
        {
            // the row under the mouse, or with the menu key the one selected
            var at = e.TryGetPosition(list, out Windows.Foundation.Point _) && Under(e.OriginalSource as DependencyObject) is { } item
                ? items.IndexOf(item) : list.SelectedIndex;
            if (at < 0 || row is null) return;
            var menu = new MenuFlyout();
            ActButton.Fill(menu.Items, RingOrderList.Menu(row, at));
            menu.ShowAt(items[at]);
            e.Handled = true;
        };
        Move(VirtualKey.Up, -1);
        Move(VirtualKey.Down, 1);
        greyable = new Greyable(list);
        Content = new Border { Style = Kit.Look("KitRow"), Padding = new Thickness(4), Child = greyable };
    }

    static OrderItem? Under(DependencyObject? element)
    {
        for (; element != null; element = VisualTreeHelper.GetParent(element))
        {
            if (element is OrderItem item) return item;
            if (element is ListViewItem { Content: OrderItem held }) return held;
        }
        return null;
    }

    void Move(VirtualKey key, int by)
    {
        var pressed = new KeyboardAccelerator { Key = key, Modifiers = VirtualKeyModifiers.Menu };
        pressed.Invoked += (_, e) =>
        {
            if (row is null || list.SelectedIndex < 0) return;
            e.Handled = true;
            Take(RingOrderList.Step(row.Order, list.SelectedIndex, by));
        };
        list.KeyboardAccelerators.Add(pressed);
    }

    void Take(ValueList<Band> order)
    {
        if (row is { } now && order != now.Order) setting.Changed(order);
    }

    public override void Show(SettingsRow now)
    {
        row = (OrderRow)now;
        greyable.Why = row.Greyed;
        AutomationProperties.SetName(list, row.Title);
        setting.Show(row.Order, row.Set);
    }

    void Put(ValueList<Band> order)
    {
        for (var i = 0; i < order.Count; i++)
        {
            var at = i;
            while (at < items.Count && items[at].Band != order[i]) at++;
            if (at == items.Count) items.Insert(i, new OrderItem(order[i]));
            // moved, not made anew: the row selected stays selected
            else if (at != i) items.Move(at, i);
            items[i].Place(RingOrderList.Place(order, i));
        }
    }
}

/// <summary>A row of an order: its colour on the card and its name.</summary>
sealed partial class OrderItem : UserControl
{
    readonly Border dot = new() { Width = 12, Height = 12, CornerRadius = new CornerRadius(6) };

    public OrderItem(Band band)
    {
        Band = band;
        IsTabStop = false;
        dot.VerticalAlignment = VerticalAlignment.Center;
        Content = Kit.Line(Kit.Glyph("\uE76F", 12), dot, Kit.Text("KitTitle", RingOrderList.Name(band)));
        ActualThemeChanged += (_, _) => Paint();
        Loaded += (_, _) => Paint();
    }

    public Band Band { get; }

    /// <summary>"2 of 6", said by Narrator after its name.</summary>
    public void Place(string place) => AutomationProperties.SetName(this, $"{RingOrderList.Name(Band)}, {place}");

    void Paint() => dot.Background = Band.Color(ActualTheme == ElementTheme.Dark).Brush();
}
