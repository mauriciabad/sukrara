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

/// <summary>What opens over Settings › Infusion set (SetSheets.swift): the catalogue to add from, one of its sets, a
/// custom one. Each is a dialog of the window.</summary>
static class SetSheets
{
    /// <summary>Opens <paramref name="sheet"/>; done when it is closed.</summary>
    /// <param name="over">Any element of the window it opens over.</param>
    public static Task Show(InfusionSetModel.Sheet sheet, InfusionSetModel sets, UIElement over) => sheet switch
    {
        InfusionSetModel.Sheet.Add => Add(sets, over),
        InfusionSetModel.Sheet.Custom custom => Custom(custom.Of, sets, over),
        InfusionSetModel.Sheet.Known known => Known(known.Id, sets, over),
        _ => throw new NotSupportedException($"{sheet}"),
    };

    static ContentDialog Dialog(UIElement over, string name)
    {
        var dialog = new ContentDialog { XamlRoot = over.XamlRoot };
        AutomationProperties.SetName(dialog, name);
        return dialog;
    }

    /// <summary>A set's drawing over its name, on top of its dialog.</summary>
    static StackPanel Heading(FrameworkElement picture, string title, string? detail)
    {
        var name = Kit.Text("SubtitleTextBlockStyle", title);
        AutomationProperties.SetHeadingLevel(name, AutomationHeadingLevel.Level1);
        var line = Kit.Text("KitValue");
        line.Say(detail);
        foreach (var part in new[] { picture, name, line }) part.HorizontalAlignment = HorizontalAlignment.Center;
        return new StackPanel { Spacing = 2, Children = { picture, name, line } };
    }

    static async Task Known(string id, InfusionSetModel sets, UIElement over)
    {
        if (PumpSets.Set(id) is not { } known) return;
        var dialog = Dialog(over, known.Name);
        var form = new SettingsFormView();
        void Update()
        {
            // it can leave her list from another window while the dialog is open
            if (SetSheet.Form(sets, id, dialog.Hide) is { } now) form.Show(now);
            else dialog.Hide();
        }
        Update();
        dialog.Content = new StackPanel
        {
            Width = 440,
            Spacing = 16,
            Children =
            {
                Heading(PictureSource.Image(SetTypeLook.Picture(id, []), 112), known.Name, known.Brand), form,
                new DialogButtons(L10n.T("Done"), dialog.Hide, cancel: null),
            },
        };
        await While(dialog, sets, Update);
    }

    static async Task Custom(MySet? set, InfusionSetModel sets, UIElement over)
    {
        var draft = new CustomSetDraft(set);
        var dialog = Dialog(over, L10n.T("Custom set"));
        var picture = new ContentPresenter { Width = 112, Height = 112 };
        var name = new TextInput(L10n.T("Name")) { Accepts = CustomSetDraft.Fits, Text = draft.Name };
        name.Edited += () => { if (name.Text != draft.Name) draft.Type(name.Text); };
        var form = new SettingsFormView();
        var looks = new WrapRow();
        foreach (var look in SetCatalog.CustomLooks)
        {
            var button = new Button
            {
                Tag = look,
                Style = Kit.Look("SetLook"),
                Content = PictureSource.Image(SetTypeLook.PictureOf(look), 48),
            };
            button.Click += (_, _) => draft.Pick(look);
            AutomationProperties.SetName(button, SetWords.Look(look));
            looks.Children.Add(button);
        }
        var closing = new DialogButtons(L10n.T("Save"), () =>
        {
            MainActor.Start(() => sets.Put(draft.Saved));
            dialog.Hide();
        }, dialog.Hide);
        name.Submitted += closing.Enter;
        string? pictured = null;
        void Update()
        {
            if (pictured != draft.Look)
            {
                pictured = draft.Look;
                picture.Content = PictureSource.Image(SetTypeLook.PictureOf(draft.Look), 112);
            }
            foreach (var button in looks.Children.Cast<Button>())
            {
                var on = (string)button.Tag == draft.Look;
                button.Style = Kit.Look(on ? "SetLookChosen" : "SetLook");
                AutomationProperties.SetItemStatus(button, on ? L10n.T("Selected") : "");
            }
            form.Show(draft.Form(sets, dialog.Hide));
            closing.Greyed = draft.Greyed is { } why ? why with { Press = form.FocusWrong } : null;
        }
        Update();
        draft.Changed += Update;
        dialog.Content = new ScrollViewer
        {
            Content = new StackPanel
            {
                Width = 440,
                Spacing = 16,
                Children =
                {
                    Heading(picture, L10n.T("Custom set"), null),
                    new StackPanel { Spacing = 4, Children = { Kit.Text("KitDetail", L10n.T("Name")), name } },
                    form,
                    new StackPanel { Spacing = 8, Children = { Kit.Text("KitStrong", L10n.T("Look")), looks } },
                    closing,
                },
            },
        };
        await dialog.ShowAlone();
    }

    static async Task Add(InfusionSetModel sets, UIElement over)
    {
        var dialog = Dialog(over, L10n.T("Add infusion set"));
        var search = new AutoSuggestBox
        {
            PlaceholderText = L10n.T("Search by name or brand"),
            QueryIcon = new SymbolIcon(Symbol.Find),
        };
        AutomationProperties.SetName(search, L10n.T("Search by name or brand"));
        var list = new StackPanel { Spacing = 4 };
        void Update()
        {
            var groups = AddSetList.Of(sets, search.Text);
            Reconcile.Fill(
                list, groups, g => g.Title ?? "", _ => new SetGroupView(line => MainActor.Start(() => Toggle(sets, line))),
                (view, group) => view.Show(group));
            if (groups.Count > 0) return;
            var nothing = Kit.Text("KitValue", L10n.F($"No set matches “{search.Text}”"));
            AutomationProperties.SetLiveSetting(nothing, AutomationLiveSetting.Polite);
            list.Children.Add(nothing);
        }
        Update();
        search.TextChanged += (_, _) => Update();
        var custom = false;
        var other = new Button { Content = L10n.T("Custom set…") };
        other.Hint(L10n.T("If yours isn't here: its name, days and look"));
        other.Click += (_, _) =>
        {
            custom = true;
            dialog.Hide();
        };
        dialog.Content = new StackPanel
        {
            Width = 460,
            Spacing = 12,
            Children =
            {
                Kit.Text("SubtitleTextBlockStyle", L10n.T("Add infusion set")), search,
                new ScrollViewer { Height = 420, Content = list },
                new DialogButtons(L10n.T("Done"), dialog.Hide, cancel: null, enterConfirms: false) { Leading = other },
            },
        };
        await While(dialog, sets, Update);
        // one dialog at a time: the custom set's opens in this one's place, and closing it comes back to the list
        if (!custom) return;
        await Custom(null, sets, over);
        await Add(sets, over);
    }

    static Task Toggle(InfusionSetModel sets, AddSetList.Line line) =>
        line.Of is { } known ? sets.Toggle(known) : sets.Remove(line.Id);

    /// <summary>Shows <paramref name="dialog"/>, drawn again whenever her list changes.</summary>
    static async Task While(ContentDialog dialog, InfusionSetModel sets, Action update)
    {
        sets.Changed += update;
        try { await dialog.ShowAlone(); }
        finally { sets.Changed -= update; }
    }
}

/// <summary>A group of the catalogue: its title and its sets.</summary>
sealed partial class SetGroupView : UserControl
{
    readonly TextBlock title = Kit.Text("KitStrong");
    readonly StackPanel lines = new() { Spacing = 4 };
    readonly Action<AddSetList.Line> press;

    public SetGroupView(Action<AddSetList.Line> press)
    {
        this.press = press;
        IsTabStop = false;
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level2);
        Content = new StackPanel { Spacing = 6, Margin = new Thickness(0, 8, 0, 0), Children = { title, lines } };
    }

    public void Show(AddSetList.Group group)
    {
        title.Say(group.Title);
        Reconcile.Fill(lines, group.Lines, l => l.Id, _ => new SetLineView(press), (view, line) => view.Show(line));
    }
}

/// <summary>A set in the list: its drawing, its name, its days and kind, and + or <i>Added</i>. A press adds it,
/// another takes it out.</summary>
sealed partial class SetLineView : UserControl
{
    readonly Button button = new() { Style = Kit.Look("KitRowButton") };
    readonly ContentPresenter picture = new() { Width = 40, Height = 40 };
    readonly TextBlock name = Kit.Text("KitTitle");
    readonly TextBlock detail = Kit.Text("KitDetail");
    readonly TextBlock added = Kit.Text("KitTitle", L10n.T("Added"));
    readonly FontIcon mark = Kit.Glyph("\uE710", 14);
    AddSetList.Line? line;

    public SetLineView(Action<AddSetList.Line> press)
    {
        IsTabStop = false;
        var words = new StackPanel { VerticalAlignment = VerticalAlignment.Center, Children = { name, detail } };
        added.VerticalAlignment = VerticalAlignment.Center;
        var end = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, Children = { mark, added } };
        Grid.SetColumn(words, 1);
        Grid.SetColumn(end, 2);
        button.Content = new Grid
        {
            ColumnSpacing = 12,
            Children = { picture, words, end },
            ColumnDefinitions =
            {
                new() { Width = GridLength.Auto }, new() { Width = new GridLength(1, GridUnitType.Star) },
                new() { Width = GridLength.Auto },
            },
        };
        button.Click += (_, _) => { if (line is { } l) press(l); };
        Content = button;
    }

    public void Show(AddSetList.Line next)
    {
        if (line?.Picture != next.Picture) picture.Content = PictureSource.Image(next.Picture, 40);
        line = next;
        (name.Text, detail.Text) = (next.Title, next.Detail);
        added.Show(next.Added);
        mark.Glyph = next.Added ? "\uE73E" : "\uE710"; // a tick, or a plus
        AutomationProperties.SetName(button, $"{next.Title}, {next.Detail}");
        AutomationProperties.SetItemStatus(button, next.Added ? L10n.T("Added") : "");
        AutomationProperties.SetHelpText(
            button, next.Added ? L10n.T("Removes it from My infusion sets") : L10n.T("Adds it to My infusion sets"));
    }
}
