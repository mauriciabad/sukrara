// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Sukrara.Core;
using Windows.ApplicationModel.DataTransfer;

namespace Sukrara.Desktop;

/// <summary>What stands between the overview and <i>Add treatment</i>, in the panel and on Home: why there is no value, what
/// needs attention and the alerts, each with its ways out (<see cref="AttentionContent"/>), and the field for a typed length
/// of <i>Mute all</i> while it is open.</summary>
public sealed partial class Attention : UserControl
{
    readonly StackPanel items = new() { Spacing = 8 };
    readonly StackPanel rows;
    CustomMute? custom;
    Desk? desk;

    public Attention()
    {
        IsTabStop = false;
        rows = new StackPanel { Spacing = 8, Children = { items } };
        Content = rows;
    }

    /// <summary>Shows what there is now; with nothing to say it takes no room.</summary>
    internal void Show(Desk now)
    {
        desk = now;
        var links = new AttentionLinks
        {
            Go = now.Go,
            OpenLink = now.OpenLink,
            CustomMute = OpenCustom,
            Copy = Copy,
            OpenSetup = SetupPages.Offered && now.Setup.Flow.NeedsFinishing ? now.OpenSetup : null,
        };
        var list = AttentionContent.Of(now.Model, links, DateTimeOffset.Now);
        Reconcile.Fill(items, list, i => i.Id, Make, (view, item) =>
        {
            if (view is Notice notice) notice.Show(((AttentionNotice)item).Content);
            else ((AttentionLine)view).Show((AttentionBlock)item);
        });
        items.Show(list.Count > 0);
        this.Show(list.Count > 0 || custom != null);
    }

    /// <summary>Opens the field for a typed length, the cursor in it.</summary>
    internal void OpenCustom()
    {
        if (custom is null && desk is { } to)
        {
            custom = new CustomMute(minutes =>
            {
                to.Model.Ask(new AlertAction.MuteAll(DateTimeOffset.Now.AddMinutes(minutes)));
                CloseCustom();
            }, CloseCustom);
            rows.Children.Add(custom);
            this.Show(true);
        }
        custom?.Focus();
    }

    /// <summary>Closes it, nothing muted. False = it wasn't open.</summary>
    internal bool CloseCustomIfOpen()
    {
        if (custom is null) return false;
        CloseCustom();
        return true;
    }

    void CloseCustom()
    {
        if (custom is null) return;
        rows.Children.Remove(custom);
        custom = null;
        this.Show(items.Children.Count > 0);
    }

    static FrameworkElement Make(AttentionItem item) => item switch
    {
        AttentionNotice n => new Notice(n.Content),
        _ => new AttentionLine(),
    };

    static void Copy(string text)
    {
        var data = new DataPackage();
        data.SetText(text);
        Clipboard.SetContent(data);
    }
}

/// <summary>A line with its symbol, what it means under it, and its buttons.</summary>
sealed partial class AttentionLine : UserControl
{
    readonly FontIcon glyph = Kit.Glyph("");
    readonly TextBlock title = Kit.Text("KitTitle"), text = Kit.Text("KitDetail");
    readonly ActRow buttons = new();

    public AttentionLine()
    {
        IsTabStop = false;
        glyph.VerticalAlignment = VerticalAlignment.Top;
        glyph.Margin = new Thickness(0, 2, 0, 0);
        var words = new StackPanel { Spacing = 4, Children = { title, text, buttons } };
        Grid.SetColumn(words, 1);
        Content = new Grid
        {
            Padding = new Thickness(4, 0, 4, 0),
            ColumnSpacing = 12,
            ColumnDefinitions = { new() { Width = GridLength.Auto }, new() { Width = new GridLength(1, GridUnitType.Star) } },
            Children = { glyph, words },
        };
        // a mute's end or a new reason is said by Narrator as it comes
        AutomationProperties.SetLiveSetting(title, AutomationLiveSetting.Polite);
    }

    internal void Show(AttentionBlock block)
    {
        glyph.Glyph = block.Glyph;
        title.Say(block.Title);
        text.Say(block.Text);
        buttons.Show(block.Buttons);
    }
}

/// <summary>Mute all for a typed length: Enter mutes, Esc closes it.</summary>
sealed partial class CustomMute : UserControl
{
    readonly TextInput length = new(L10n.T("Mute alerts for"));
    readonly TextBlock note = Kit.Text("KitDetail");
    readonly DialogButtons buttons;
    readonly Action<int> mute;

    /// <param name="mute">Mutes for so many minutes.</param>
    public CustomMute(Action<int> mute, Action cancel)
    {
        this.mute = mute;
        IsTabStop = false;
        buttons = new DialogButtons(L10n.T("Mute"), Commit, cancel);
        length.Edited += Typed;
        length.Submitted += buttons.Enter;
        AutomationProperties.SetHelpText(length, CustomMuteAll.Note);
        note.Text = CustomMuteAll.Note;
        Content = new StackPanel
        {
            Spacing = 4,
            Children = { Kit.Text("KitTitle", L10n.T("Mute alerts for")), length, note, buttons },
        };
        Typed();
    }

    public void Focus() => length.Focus();

    void Typed()
    {
        note.Style = Kit.Look("KitDetail");
        buttons.Greyed = Greyed.Unless(length.Text.Length > 0, L10n.T("Type for how long"));
    }

    void Commit()
    {
        if (CustomMuteAll.Minutes(length.Text) is { } minutes) mute(minutes);
        else note.Style = Kit.Look("KitWrong");
    }
}
