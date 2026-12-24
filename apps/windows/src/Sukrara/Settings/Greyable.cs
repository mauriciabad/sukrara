// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Markup;
using Microsoft.UI.Xaml.Media;
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>THE way to grey a control or a group of them, in place of <c>IsEnabled</c> (Greyed.swift; docs/SETTINGS.md
/// §2): while <see cref="Why"/> isn't null what it holds can't be used, and it says why: in the tooltip, on a click or
/// Enter in a small flyout with the way to fix it, and to Narrator.</summary>
[ContentProperty(Name = nameof(Child))]
public sealed partial class Greyable : UserControl
{
    /// <summary>A WinUI control greys everything in it at once.</summary>
    readonly ContentControl holder = new()
    {
        IsTabStop = false,
        HorizontalContentAlignment = HorizontalAlignment.Stretch,
        VerticalContentAlignment = VerticalAlignment.Stretch,
    };
    readonly Button cover = new() { Style = Kit.Look("KitCover") };
    readonly TextBlock under = Kit.Text("KitDetail");
    Greyed? why;
    string help = "";

    public Greyable()
    {
        cover.Click += (_, _) =>
        {
            if (why?.Press?.Invoke() != true) Say();
        };
        Content = new StackPanel
        {
            // in a taller place it stands in the middle, as a control alone does
            Spacing = 4,
            VerticalAlignment = VerticalAlignment.Center,
            Children = { new Grid { Children = { holder, cover } }, under },
        };
        Show();
    }

    internal Greyable(FrameworkElement child, GreyedReason place = GreyedReason.OnClick) : this()
    {
        Child = child;
        Place = place;
    }

    /// <summary>What can be greyed.</summary>
    public FrameworkElement? Child
    {
        get => holder.Content as FrameworkElement;
        set => holder.Content = value;
    }

    /// <summary>Where the reason stands besides.</summary>
    internal GreyedReason Place
    {
        get;
        set
        {
            field = value;
            Show();
        }
    }

    /// <summary>Why it can't be used now; null = it can.</summary>
    internal Greyed? Why
    {
        get => why;
        set
        {
            if (Child is { } child)
            {
                // Narrator's explanation of the control itself comes back when it can be used again
                if (why is null && value is not null) help = AutomationProperties.GetHelpText(child);
                if (why is not null || value is not null)
                    AutomationProperties.SetHelpText(child, value?.Reason ?? help);
            }
            why = value;
            Show();
        }
    }

    void Show()
    {
        var (greyed, focused) = (why is not null, Focused());
        if (!greyed) holder.IsEnabled = true;
        cover.Show(why is not null && Place != GreyedReason.Written);
        cover.Hint(why?.Reason);
        AutomationProperties.SetName(cover, why?.Reason ?? "");
        under.Say(Place == GreyedReason.Under ? why?.Reason : null);
        // a button greyed by its own press keeps the keyboard, on the reason, and has it back afterwards: Windows would move it on
        // to the next control, where an arrow key changes something
        if (focused is { } how && (greyed ? cover : FocusManager.FindFirstFocusableElement(holder)) is Control next && next != Now())
        {
            UpdateLayout();
            next.Focus(how);
        }
        if (greyed) holder.IsEnabled = false;
    }

    DependencyObject? Now() =>
        XamlRoot is { } root && IsLoaded ? FocusManager.GetFocusedElement(root) as DependencyObject : null;

    /// <summary>How the control, or the reason over it, has the keyboard; null = it hasn't.</summary>
    FocusState? Focused()
    {
        var now = Now();
        if (now != cover && (now is null || !Within(now))) return null;
        return now is Control { FocusState: not FocusState.Unfocused and var how } ? how : FocusState.Programmatic;
    }

    bool Within(DependencyObject? element)
    {
        for (; element != null; element = VisualTreeHelper.GetParent(element)) if (element == holder) return true;
        return false;
    }

    void Say()
    {
        if (why is not { } now) return;
        var flyout = new Flyout();
        var words = new StackPanel { Spacing = 8, MaxWidth = 280, Children = { Kit.Text("KitTitle", now.Reason) } };
        if (now.Fix is { } fix)
        {
            var go = new Button { Content = fix.Label };
            go.Click += (_, _) =>
            {
                flyout.Hide();
                fix.Open();
            };
            words.Children.Add(go);
        }
        flyout.Content = words;
        flyout.ShowAt(cover);
    }
}
