// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Sukrara.App;
using Windows.ApplicationModel.DataTransfer;
using Windows.Storage;
using Windows.System;

namespace Sukrara.Desktop;

// The rows of following someone (FollowStep.swift, FollowStatusViews.swift), in the setup and in the settings. What each says
// and does is in Sukrara.App/Windows/Follow.

/// <summary>Someone and what is between them and this PC, with its ways out.</summary>
sealed partial class PersonRowView : RowView
{
    readonly AvatarView picture = new(44);
    readonly Border check = new()
    {
        Style = Kit.Look("KitDone"),
        Child = Kit.Glyph("\uE73E", 10),
        Visibility = Visibility.Collapsed,
    };
    readonly ProgressRing ring = new() { Width = 16, Height = 16 };
    readonly TextBlock title = Kit.Text("KitStrong"), note = Kit.Text("KitDetail"), code = Kit.Text("TitleLargeTextBlockStyle");
    readonly StackPanel text = new() { Spacing = 4 };
    readonly ContentPresenter me = new();
    readonly WrapRow buttons = new();
    readonly KeyboardAccelerator escape = new() { Key = VirtualKey.Escape };
    IdentityDraft? draft;
    PersonRow? row;
    bool accented;

    public PersonRowView()
    {
        picture.VerticalAlignment = VerticalAlignment.Top;
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level2);
        // Narrator hears that they allowed, or that the code came
        AutomationProperties.SetLiveSetting(title, AutomationLiveSetting.Polite);
        code.HorizontalAlignment = HorizontalAlignment.Center;
        note.IsTextSelectionEnabled = true;
        escape.Invoked += (_, e) =>
        {
            if (row?.Escape is not { } act) return;
            e.Handled = true;
            act.Do();
        };
        KeyboardAccelerators.Add(escape);
        KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
        // the one that was asked for (Esc is its Cancel) takes the focus itself, on none of its buttons: the Enter that asked
        // for it answers nothing. A phone that comes near by itself takes it from nobody: they may be typing
        Loaded += (_, _) =>
        {
            if (row?.Escape != null) Focus(FocusState.Programmatic);
        };
        var words = new StackPanel
        {
            Spacing = 10,
            Children = { Kit.Line(ring, title), text, code, note, me, buttons },
        };
        Content = new Border
        {
            Style = Kit.Look("KitRow"),
            Child = Kit.Columns(16, (new Grid { Children = { picture, check } }, false), (words, true)),
        };
    }

    public override void Show(SettingsRow now)
    {
        row = (PersonRow)now;
        IsTabStop = row.Escape != null;
        AutomationProperties.SetName(this, string.Join(" ", row.Text.Prepend(row.Title)));
        picture.Show(row.Avatar, row.Name);
        check.Show(row.Check);
        ring.Show(row.Waits);
        ring.IsActive = row.Waits;
        title.Say(row.Title);
        code.Say(row.Code is { } digits ? PersonRow.Spaced(digits) : null);
        AutomationProperties.SetName(code, row.Code is { } spelled ? PersonRow.Spelled(spelled) : "");
        note.Say(row.Note);
        AutomationProperties.SetName(note, row.NoteSpoken ?? row.Note ?? "");
        while (text.Children.Count > row.Text.Count) text.Children.RemoveAt(text.Children.Count - 1);
        for (var i = 0; i < row.Text.Count; i++)
        {
            if (i == text.Children.Count) text.Children.Add(Kit.Text("KitTitle"));
            ((TextBlock)text.Children[i]).Say(row.Text[i]);
        }
        if (row.Me != draft)
        {
            draft = row.Me;
            // Enter in the name follows nobody: that takes the button
            me.Content = draft is null ? null : new StackPanel
            {
                Spacing = 8,
                Children =
                {
                    Kit.Text("KitStrong", L10n.F($"How {row.Name} will see this PC")), new IdentityEditor(draft, () => { }),
                },
            };
        }
        me.Show(draft != null);
        // the way on in the accent colour, where there is one beside the way out
        var accent = row.Suggests && row.Buttons.Count > 1;
        if (accent != accented) buttons.Children.Clear();
        accented = accent;
        for (var i = 0; i < row.Buttons.Count; i++)
        {
            if (i < buttons.Children.Count) ((ActButton)buttons.Children[i]).Act = row.Buttons[i];
            else buttons.Children.Add(new ActButton(row.Buttons[i], accent: i == 0 && accent));
        }
        while (buttons.Children.Count > row.Buttons.Count) buttons.Children.RemoveAt(buttons.Children.Count - 1);
        buttons.Show(row.Buttons.Count > 0);
    }
}

/// <summary>The field of the invite link: typed, pasted, or dropped on it, a picture of the code too.</summary>
sealed partial class LinkRowView : RowView
{
    readonly RowWords words = new();
    readonly TextInput field;
    readonly ActButton go;
    readonly Greyable greyable;
    LinkRow row;

    public LinkRowView(LinkRow first)
    {
        row = first;
        field = new TextInput(first.Title) { Words = false };
        go = new ActButton(first.Continue, accent: true) { VerticalAlignment = VerticalAlignment.Center };
        field.Edited += () => row.Set(field.Text);
        field.Submitted += () =>
        {
            if (row.Continue.Greyed is null) row.Continue.Do();
        };
        greyable = new Greyable(Kit.Columns(8, (field, true), (go, false)));
        Content = new Border
        {
            Style = Kit.Look("KitRow"),
            Child = new StackPanel { Spacing = 10, Children = { words, greyable } },
        };
        AllowDrop = true;
        DragOver += (_, e) =>
        {
            if (row.Greyed != null || !Takes(e.DataView)) return;
            e.AcceptedOperation = DataPackageOperation.Copy;
            e.DragUIOverride.Caption = row.Title;
            e.Handled = true;
        };
        Drop += Dropped;
    }

    static bool Takes(DataPackageView data) =>
        data.Contains(StandardDataFormats.Text) || data.Contains(StandardDataFormats.WebLink)
        || data.Contains(StandardDataFormats.StorageItems);

    async void Dropped(object sender, DragEventArgs e)
    {
        if (row.Greyed != null || !Takes(e.DataView)) return;
        e.Handled = true;
        var wait = e.GetDeferral();
        try
        {
            // a picture in a browser comes as its address too: the file says more
            if (e.DataView.Contains(StandardDataFormats.StorageItems)
                && (await e.DataView.GetStorageItemsAsync()).OfType<StorageFile>().FirstOrDefault() is { Path.Length: > 0 } file)
                row.DropPicture(file.Path);
            else if (e.DataView.Contains(StandardDataFormats.WebLink))
                row.DropText((await e.DataView.GetWebLinkAsync()).OriginalString);
            else if (e.DataView.Contains(StandardDataFormats.Text)) row.DropText(await e.DataView.GetTextAsync());
        }
        // whatever the other app gives, or takes back: it is as if nothing had been dropped, and pasting is still there
        catch (Exception error) { log.Error($"what was dropped wasn't read ({error.GetType().Name})"); }
        finally { wait.Complete(); }
    }

    static readonly Core.Log log = new("windows");

    public override void Show(SettingsRow now)
    {
        row = (LinkRow)now;
        words.Show(row);
        field.Text = row.Text;
        go.Act = row.Continue;
        greyable.Why = row.Greyed;
    }
}

/// <summary>Something that takes a moment.</summary>
sealed partial class WaitRowView : RowView
{
    readonly TextBlock title = Kit.Text("KitTitle");
    readonly ActButton cancel;

    public WaitRowView(WaitRow first)
    {
        cancel = new ActButton(first.Cancel);
        title.VerticalAlignment = VerticalAlignment.Center;
        AutomationProperties.SetLiveSetting(title, AutomationLiveSetting.Polite);
        Content = new Border
        {
            Style = Kit.Look("KitRow"),
            Child = Kit.Columns(12, (new ProgressRing { Width = 20, Height = 20 }, false), (title, true), (cancel, false)),
        };
    }

    public override void Show(SettingsRow now)
    {
        title.Say(now.Title);
        cancel.Act = ((WaitRow)now).Cancel;
    }
}
