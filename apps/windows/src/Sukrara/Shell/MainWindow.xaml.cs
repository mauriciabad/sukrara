// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Sukrara.App;
using Sukrara.Graph;
using Windows.Graphics;
using Windows.System;

namespace Sukrara.Desktop;

/// <summary>The one window (docs/65, A5): Home, Treatments, Report and Insulin pump (with a pump), below Guides and Settings.
/// Closing it only puts it away: Sukrara goes on beside the clock. It comes back where it was left, on the page it
/// showed.</summary>
public sealed partial class MainWindow : Window
{
    readonly Desk desk;
    readonly string placePath;
    /// <summary>The pages opened so far, each made the first time.</summary>
    readonly Dictionary<PageId, Page> pages = [];
    readonly ValueTuple<PageId, NavigationViewItem>[] items;
    PageId? showing;
    /// <summary>Where it was left, as kept.</summary>
    WindowPlace place;
    bool quitting;

    /// <param name="placePath">The file its size and place are kept in.</param>
    internal MainWindow(Desk desk, string placePath)
    {
        (this.desk, this.placePath) = (desk, placePath);
        InitializeComponent();
        Root.IgnoreHeldEnter();
        // the longest page name, in Windows' text size
        Navigation.OpenPaneLength = Kit.Wide(220, fix: 100);
        items =
        [
            (PageId.Home, Home), (PageId.Treatments, Treatments), (PageId.Report, Report), (PageId.Pump, Pump),
            (PageId.Guides, Guides), (PageId.Settings, Settings),
        ];
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(Bar);
        Captions.Follow(this, Root);
        place = PutBack();
        AppWindow.Closing += (_, e) =>
        {
            KeepPlace();
            if (quitting) return;
            e.Cancel = true;
            // over a question that is open it isn't said: the next time
            if (place.Told || Dialogs.IsOpen(Root)) PutAway();
            else MainActor.Start(TellAndPutAway);
        };
        // Ctrl+, as in Windows' own apps
        var settings = new KeyboardAccelerator { Key = (VirtualKey)188, Modifiers = VirtualKeyModifiers.Control };
        settings.Invoked += (_, e) =>
        {
            e.Handled = true;
            Go(PageId.Settings, "");
        };
        Root.KeyboardAccelerators.Add(settings);
        Root.KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
        desk.Model.Changed += Update;
        Update();
    }

    /// <summary>Shows it on <paramref name="page"/>, at <paramref name="where"/> in it.</summary>
    internal void Go(PageId page, string? where)
    {
        Open(page, where);
        var was = AppWindow.Presenter as OverlappedPresenter;
        if (was?.State == OverlappedPresenterState.Minimized) was.Restore();
        AppWindow.Show(activateWindow: true);
        Activate();
        Native.SetForegroundWindow(WinRT.Interop.WindowNative.GetWindowHandle(this));
    }

    /// <summary>Sukrara quits: this time it closes.</summary>
    internal void Quit()
    {
        quitting = true;
        desk.Model.Changed -= Update;
        KeepPlace();
        Leave();
        Close();
    }

    void Open(PageId page, string? where)
    {
        if (page == PageId.Pump && !desk.Model.PumpLinked) page = PageId.Home;
        if (showing == page)
        {
            if (where != null) (pages.GetValueOrDefault(page) as IShown)?.Shown(where);
            return;
        }
        Leave();
        showing = page;
        foreach (var (id, item) in items) if (id == page) Navigation.SelectedItem = item;
        Safely.Show($"the page {page}", () =>
        {
            if (!pages.TryGetValue(page, out var shown)) pages[page] = shown = Make(page);
            Place.Child = shown;
            (shown as IShown)?.Shown(where);
        }, instead: () =>
        {
            // the next time it is made again
            pages.Remove(page);
            Place.Child = new Notice(new NoticeContent(L10n.T("This page couldn't be shown"), Tone: NoticeTone.Error))
            {
                Margin = new Thickness(24),
                VerticalAlignment = VerticalAlignment.Top,
            };
        });
    }

    Page Make(PageId page) => page switch
    {
        PageId.Home => new HomePage(desk),
        PageId.Treatments => new TreatmentsPage(desk),
        PageId.Report => new ReportPage(desk),
        PageId.Pump => new PumpPage(desk),
        PageId.Guides => new GuidesPage(desk),
        _ => new SettingsView(desk),
    };

    /// <summary>The page on screen stops working.</summary>
    void Leave()
    {
        if (showing is { } page && pages.TryGetValue(page, out var shown)) (shown as IShown)?.Hidden();
        showing = null;
    }

    void PutAway()
    {
        var page = showing;
        Leave();
        AppWindow.Hide();
        // what it opens on the next time without being told
        last = page ?? last;
    }

    /// <summary>The first time, says what closing the window doesn't do, and how to do it.</summary>
    async Task TellAndPutAway()
    {
        place = place with { Told = true };
        place.Save(placePath);
        await QuestionDialog.Ask(new Question(
            L10n.T("Sukrara goes on beside the clock"),
            L10n.T(
                "Open it again from its icon or the Start menu. To stop it, right-click the icon and choose Quit Sukrara: then there is no glucose and no alerts until you open it."),
            [])
        { Cancel = L10n.T("OK") }, Root);
        PutAway();
    }

    PageId last = PageId.Home;

    /// <summary>The page to open without being told: the one it showed last.</summary>
    internal PageId Last => showing ?? last;

    void Chosen(NavigationView sender, NavigationViewSelectionChangedEventArgs e)
    {
        foreach (var (id, item) in items)
            if (item == e.SelectedItem as NavigationViewItem) Open(id, null);
    }

    void Update() => Safely.Show("the window's frame", () =>
    {
        Pump.Show(desk.Model.PumpLinked);
        if (showing == PageId.Pump && !desk.Model.PumpLinked) Open(PageId.Home, null);
        var warning = Unreal;
        Warning.Show(warning != null);
        if (warning is null) return;
        if (Warning.Content is Notice notice) notice.Show(warning);
        else Warning.Content = new Notice(warning);
    }, instead: () => Warning.Show(false));

    /// <summary>What this run isn't: made-up readings, or a version that can't read any.</summary>
    NoticeContent? Unreal => desk.Model switch
    {
        { Plan.Mode: LaunchMode.Fixture } => new(L10n.T("Synthetic data (dev build)")),
        { NoDataReason: Core.NoDataReason.OfflineBuild, Reason: { } reason } => new(reason.Title, reason.Body),
        _ => null,
    };

    // MARK: where it was left

    WindowPlace PutBack()
    {
        var scale = Native.GetDpiForWindow(WinRT.Interop.WindowNative.GetWindowHandle(this)) / 96.0;
        // DisplayArea.FindAll can't be walked with foreach (WinRT gives a list that only counts)
        var all = DisplayArea.FindAll();
        var main = Pixels(DisplayArea.Primary.WorkArea);
        List<Rect> areas = [main];
        for (var i = 0; i < all.Count; i++) if (!all[i].IsPrimary) areas.Add(Pixels(all[i].WorkArea));
        var now = (WindowPlace.Load(placePath) ?? WindowPlace.First(main, scale)).On(areas);
        AppWindow.MoveAndResize(new RectInt32(now.X, now.Y, now.Width, now.Height));
        if (AppWindow.Presenter is not OverlappedPresenter frame) return now;
        (frame.PreferredMinimumWidth, frame.PreferredMinimumHeight) =
            ((int)(WindowPlace.LeastWidth * scale), (int)(WindowPlace.LeastHeight * scale));
        if (now.Maximized) frame.Maximize();
        return now;
    }

    /// <summary>A maximized or minimized window's own size isn't the one it was left at: that one stays.</summary>
    void KeepPlace()
    {
        var state = (AppWindow.Presenter as OverlappedPresenter)?.State;
        var (at, size) = (AppWindow.Position, AppWindow.Size);
        if (state == OverlappedPresenterState.Restored)
            place = place with { X = at.X, Y = at.Y, Width = size.Width, Height = size.Height, Maximized = false };
        else if (state == OverlappedPresenterState.Maximized) place = place with { Maximized = true };
        place.Save(placePath);
    }

    static Rect Pixels(RectInt32 r) => new(r.X, r.Y, r.Width, r.Height);
}
