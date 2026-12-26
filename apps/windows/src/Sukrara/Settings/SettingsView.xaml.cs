// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Sukrara.App;
using Sukrara.Core;
using Windows.System;

namespace Sukrara.Desktop;

/// <summary>Settings in the window (SettingsWindow.swift, docs/65 "5 · The window"): a start page with a row per page, the
/// page's path as the way back, and a search over every setting. What each page shows is <see cref="SettingsForms"/>'s; a
/// change applies at once.</summary>
sealed partial class SettingsView : Page, IShown
{
    readonly SettingsModel settings;
    readonly SettingsHost host;
    SettingsFormView form = new();
    /// <summary>The path of the page on screen.</summary>
    ValueList<string> at = [];
    bool shown;

    internal SettingsView(Desk desk)
    {
        settings = desk.Settings;
        host = desk.Host(this);
        InitializeComponent();
        AutomationProperties.SetName(Path, L10n.T("Where this page is"));
        AutomationProperties.SetName(Search, L10n.T("Search settings"));
        Search.PlaceholderText = L10n.T("Search settings");
        Search.Width = Kit.Wide(260, fix: 60);
        Key(VirtualKey.Left, VirtualKeyModifiers.Menu);
        Key(VirtualKey.GoBack, VirtualKeyModifiers.None);
        Loaded += (_, _) =>
        {
            if (shown) Update();
        };
        PointerPressed += (_, e) =>
        {
            if (e.GetCurrentPoint(this).Properties.IsXButton1Pressed) e.Handled = settings.Back();
        };
    }

    public void Shown(string? where)
    {
        // told again where to go while it is on screen
        if (!shown) settings.Changed += Update;
        shown = true;
        form.Back();
        settings.CheckNotifications();
        if (where != null) settings.Go(where);
        else Update();
    }

    public void Hidden()
    {
        if (shown) settings.Changed -= Update;
        shown = false;
        // the window may only hide: then WinUI says nothing of the page
        form.Gone();
        if (host.Sources is { } left && left.Shown == host) left.Shown = null;
    }

    /// <summary>A key that goes back.</summary>
    void Key(VirtualKey key, VirtualKeyModifiers modifiers)
    {
        var pressed = new KeyboardAccelerator { Key = key, Modifiers = modifiers };
        pressed.Invoked += (_, e) => e.Handled = settings.Back();
        KeyboardAccelerators.Add(pressed);
        KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
    }

    void Update() => Safely.Show("a settings page", () =>
    {
        var another = settings.Path != at;
        if (another)
        {
            at = settings.Path;
            form = new SettingsFormView();
        }
        form.Show(SettingsForms.Shown(host));
        if (host.Sets is { Asked: { } sheet } sets)
        {
            sets.Asked = null;
            MainActor.Start(() => SetSheets.Show(sheet, sets, this));
        }
        // what the sources ask is asked over it, unless the setup is there
        if (shown && IsLoaded && host.Sources is { Shown: null } sources) sources.Shown = host;
        if (host.Leave is { } leave) LeaveLinkDialog.ShowNext(leave, LeaveOrigin.Settings, this);
        if (!another) return;
        Path.ItemsSource = at.ToList();
        Place.Child = form;
        Scroll.ChangeView(null, 0, null, disableAnimation: true);
        AutomationProperties.SetName(Scroll, at[^1]);
        // Narrator says the page's name, and Tab goes into its rows
        if (IsLoaded) Scroll.Focus(FocusState.Programmatic);
    }, instead: () =>
    {
        // the next change tries again
        at = [];
        Place.Child = Kit.Text("KitTitle", L10n.T("This page couldn't be shown"));
    });

    void PathClicked(BreadcrumbBar sender, BreadcrumbBarItemClickedEventArgs e) => settings.UpTo(e.Index);

    void SearchTyped(AutoSuggestBox sender, AutoSuggestBoxTextChangedEventArgs e)
    {
        if (e.Reason != AutoSuggestionBoxTextChangeReason.UserInput) return;
        var found = SettingsSearch.Find(host, sender.Text);
        sender.ItemsSource = found.Count > 0 || sender.Text.Trim().Length == 0
            ? found.ToList() : new List<object> { L10n.T("No setting has those words") };
    }

    /// <summary>Enter opens the first one found, a click the one clicked.</summary>
    void SearchSent(AutoSuggestBox sender, AutoSuggestBoxQuerySubmittedEventArgs e)
    {
        var found = e.ChosenSuggestion as SettingsSearch.Found
            ?? SettingsSearch.Find(host, e.QueryText).FirstOrDefault();
        if (found is null) return;
        sender.Text = "";
        sender.ItemsSource = null;
        found.Open();
    }
}
