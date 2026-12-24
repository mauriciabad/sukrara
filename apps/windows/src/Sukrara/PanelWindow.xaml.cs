// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;
using DispatcherQueuePriority = Microsoft.UI.Dispatching.DispatcherQueuePriority;
using DispatcherQueueTimer = Microsoft.UI.Dispatching.DispatcherQueueTimer;
using VirtualKey = Windows.System.VirtualKey;

namespace Sukrara.Desktop;

/// <summary>The panel beside the taskbar (PanelView.swift and StatusItemController's popover): the overview, what needs
/// attention and, under it, what can be done. It opens on a click and closes on Esc, a click elsewhere or a second click.
/// What it shows is <see cref="PanelContent"/>'s.</summary>
public sealed partial class PanelWindow : Window
{
    /// <summary>How soon after the panel closed by itself a press on the icon still counts as the one that closed it (ms):
    /// Windows takes the focus away before it tells of the press.</summary>
    const long SamePress = 250;

    readonly Desk desk;
    readonly AppModel model;
    readonly TrayIcon tray;
    readonly DispatcherQueueTimer clock;
    readonly List<PanelTileView> tiles = [];
    /// <summary>What it opened from, the tray icon or the glucose, and stands beside (screen pixels).</summary>
    Rect? from;
    /// <summary>It opened from the icon: Esc gives the keyboard back to it.</summary>
    bool fromIcon;
    long closedAt;
    /// <summary>It was open as the mouse went down on what opens it; null = no press: the keyboard.</summary>
    bool? openAtPress;
    /// <summary>It got the focus since it opened.</summary>
    bool inFront;
    /// <summary>Windows didn't give it the focus: closes it at a click elsewhere.</summary>
    ClickElsewhere? watch;
    bool quitting;

    internal PanelWindow(Desk desk, TrayIcon tray)
    {
        (this.desk, model, this.tray) = (desk, desk.Model, tray);
        InitializeComponent();
        Root.IgnoreHeldEnter();
        var frame = OverlappedPresenter.Create();
        (frame.IsResizable, frame.IsMaximizable, frame.IsMinimizable, frame.IsAlwaysOnTop) = (false, false, false, true);
        frame.SetBorderAndTitleBar(hasBorder: true, hasTitleBar: false);
        AppWindow.SetPresenter(frame);
        AppWindow.IsShownInSwitchers = false;
        Name(OpenButton, L10n.T("Open the window"));
        Name(SettingsButton, L10n.T("Settings"));
        // the panel itself has the focus as it opens, without a mark on anything
        AutomationProperties.SetName(Scroll, "Sukrara");
        AddPart.Place = SetPart.Place = GreyedReason.Written;
        Key(VirtualKey.Escape, Escape);
        Key(VirtualKey.Enter, Enter);
        // the ages and the countdowns go on without new readings
        clock = DispatcherQueue.CreateTimer();
        clock.Interval = TimeSpan.FromSeconds(30);
        clock.Tick += (_, _) => Update();
        Activated += (_, e) =>
        {
            // a menu of its own that closes takes the focus with it for a moment: who is in front once that is over
            if (e.WindowActivationState == WindowActivationState.Deactivated)
                DispatcherQueue.TryEnqueue(DispatcherQueuePriority.Low, () =>
                {
                    // one that never got the focus didn't lose it either: its watch closes it
                    if (inFront && !FrontWindow.Is(Handle)) Hide();
                });
        };
        // the app ends with Quit, never with this window: Alt+F4 only puts it away
        AppWindow.Closing += (_, e) =>
        {
            e.Cancel = !quitting;
            Hide();
        };
        // as tall as what it holds: a notice or a mute that comes or goes, until the screen is full and it scrolls
        Rows.SizeChanged += (_, _) =>
        {
            if (AppWindow.IsVisible) Place();
        };
        Update();
    }

    nint Handle => WinRT.Interop.WindowNative.GetWindowHandle(this);

    static void Name(Button button, string name)
    {
        AutomationProperties.SetName(button, name);
        button.Hint(name);
    }

    // MARK: opening and closing

    /// <summary>The mouse went down on the icon or the glucose: whether the click that follows opens or closes is decided
    /// now, however long it takes.</summary>
    internal void Pressed() =>
        openAtPress = AppWindow.IsVisible || Environment.TickCount64 - closedAt < SamePress;

    /// <summary>A click, or Enter, on what opens it.</summary>
    /// <param name="icon">On the tray icon; else on the glucose.</param>
    internal void Toggle(Rect? beside, bool icon)
    {
        var (open, keyboard) = (openAtPress ?? AppWindow.IsVisible, openAtPress is null);
        openAtPress = null;
        if (open) Hide();
        else Open(beside, icon, keyboard);
    }

    /// <summary>A person asked for it, on the icon, the glucose, a notification or a link: nothing else opens it.</summary>
    /// <param name="keyboard">Opened with the keyboard: the first thing to use shows that it has the focus.</param>
    internal void Open(Rect? beside, bool icon = false, bool keyboard = false)
    {
        (from, fromIcon) = (beside, icon);
        if (!AppWindow.IsVisible)
        {
            model.Changed += Update;
            clock.Start();
        }
        model.Opened();
        Update();
        Place();
        AppWindow.Show(activateWindow: true);
        Activate();
        Native.SetForegroundWindow(Handle);
        if (!keyboard || !Add.Focus(FocusState.Keyboard)) Scroll.Focus(FocusState.Programmatic);
        DispatcherQueue.TryEnqueue(DispatcherQueuePriority.Low, SeeWhoIsInFront);
    }

    /// <summary>Windows may refuse the focus to a window nobody clicked for: then the panel hears nothing of a click
    /// elsewhere, and would stay over everything.</summary>
    void SeeWhoIsInFront()
    {
        if (!AppWindow.IsVisible) return;
        inFront = FrontWindow.Is(Handle);
        if (inFront) StopWatching();
        else watch ??= new ClickElsewhere(Handle, elsewhere: Hide, front: SeeWhoIsInFront);
    }

    void StopWatching()
    {
        watch?.Dispose();
        watch = null;
    }

    /// <summary>Sukrara quits: this time it closes.</summary>
    internal void Quit()
    {
        quitting = true;
        Hide();
        Close();
    }

    void Hide()
    {
        if (!AppWindow.IsVisible) return;
        closedAt = Environment.TickCount64;
        inFront = false;
        StopWatching();
        model.Changed -= Update;
        clock.Stop();
        Attention.CloseCustomIfOpen();
        Scroll.ChangeView(null, 0, null, disableAnimation: true);
        AppWindow.Hide();
    }

    void Key(VirtualKey key, Func<bool> act)
    {
        var pressed = new KeyboardAccelerator { Key = key };
        pressed.Invoked += (_, e) => e.Handled = act();
        Root.KeyboardAccelerators.Add(pressed);
        Root.KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
    }

    /// <summary>Closes the field for a typed length first, then the panel.</summary>
    bool Escape()
    {
        if (Attention.CloseCustomIfOpen()) return true;
        Hide();
        if (fromIcon) tray.Focus();
        return true;
    }

    /// <summary><i>Add treatment</i>, while nothing in the panel has the focus: what has it takes Enter itself.</summary>
    bool Enter()
    {
        if (FocusManager.GetFocusedElement(Root.XamlRoot) as ScrollViewer != Scroll || AddPart.Why != null) return false;
        desk.AddTreatment.OpenAddTreatment();
        return true;
    }

    void Place() => BesideTaskbar.Place(this, Root, from);

    // MARK: what it shows

    void Update() => Safely.Show("the panel", () =>
    {
        var content = PanelContent.Of(
            model, DateTimeOffset.Now, desk.Go, () => desk.AddTreatment.OpenAddTreatment(),
            LogSetChange, Attention.OpenCustom);
        MadeUp.Show(content.MadeUp);
        Card.Show(!model.ReasonReplacesCard);
        Card.Show(model, desk);
        Attention.Show(desk);
        AddPart.Why = content.Add.Greyed;
        CantAdd.Say(content.Add.Greyed?.Reason);
        SetPart.Show(content.SetChange != null);
        if (content.SetChange is { } set)
        {
            SetPart.Why = set.Greyed;
            SetChange.Hint(set.Hint);
            SetDays.Say(content.SetDays?.Text);
            AutomationProperties.SetName(
                SetChange, string.Join(", ", new[] { set.Title, content.SetDays?.Spoken }.OfType<string>()));
        }
        ShowTiles(content.Tiles);
        Whose.Say(content.Whose);
        PathButton.Show(content.Path != null);
        if (content.Path is not { } path) return;
        PathGlyph.Glyph = path.Glyph;
        PathWord.Text = path.Word;
        Name(PathButton, path.Help);
    }, instead: () =>
    {
        // nothing of before may stay as if it were now's
        Card.Show(false);
        CantAdd.Say(L10n.T("The panel couldn't be shown. Open the window."));
    });

    void ShowTiles(ValueList<PanelTile> now)
    {
        while (tiles.Count > now.Count)
        {
            Tiles.Children.RemoveAt(tiles.Count - 1);
            Tiles.ColumnDefinitions.RemoveAt(tiles.Count - 1);
            tiles.RemoveAt(tiles.Count - 1);
        }
        for (var i = 0; i < now.Count; i++)
        {
            if (i == tiles.Count)
            {
                var tile = new PanelTileView();
                Grid.SetColumn(tile, i);
                Tiles.ColumnDefinitions.Add(new() { Width = new GridLength(1, GridUnitType.Star) });
                Tiles.Children.Add(tile);
                tiles.Add(tile);
            }
            tiles[i].Show(now[i]);
        }
    }

    void AddPressed(object sender, RoutedEventArgs e) => desk.AddTreatment.OpenAddTreatment();
    void SetPressed(object sender, RoutedEventArgs e) => LogSetChange();

    /// <summary>The panel closes first: there is nothing in it to press a second time.</summary>
    void LogSetChange()
    {
        Hide();
        MainActor.Start(desk.AddTreatment.LogSetChange);
    }

    void OpenPressed(object sender, RoutedEventArgs e) => desk.Go(PageId.Home, null);
    void SettingsPressed(object sender, RoutedEventArgs e) => desk.Go(PageId.Settings, "");
    void PathPressed(object sender, RoutedEventArgs e) => desk.Go(PageId.Settings, SettingsPane.Source.RawValue);
}

/// <summary>One of the panel's tiles: a button with a symbol, its word under it.</summary>
sealed partial class PanelTileView : UserControl
{
    readonly Button button = new() { HorizontalAlignment = HorizontalAlignment.Stretch, Height = 48 };
    readonly FontIcon glyph = Kit.Glyph(""), chevron = Kit.Glyph("\uE70D", 10);
    readonly TextBlock word = Kit.Text("KitDetail");
    readonly Greyable greyable;
    Act? act;

    public PanelTileView()
    {
        IsTabStop = false;
        button.Content = Kit.Line(glyph, chevron);
        button.Click += (_, _) => Press();
        greyable = new Greyable(button);
        word.HorizontalAlignment = HorizontalAlignment.Center;
        word.TextAlignment = TextAlignment.Center;
        // the button says it
        AutomationProperties.SetAccessibilityView(word, AccessibilityView.Raw);
        Content = new StackPanel { Spacing = 4, Children = { greyable, word } };
    }

    void Press()
    {
        if (act is not { } now) return;
        if (now.Menu.Count == 0)
        {
            now.Do();
            return;
        }
        var menu = new MenuFlyout();
        ActButton.Fill(menu.Items, now.Menu);
        menu.ShowAt(button);
    }

    internal void Show(PanelTile tile)
    {
        act = tile.Act;
        glyph.Glyph = tile.Glyph;
        chevron.Show(act.Menu.Count > 0);
        word.Text = act.Title;
        word.Dimmed(act.Greyed != null);
        AutomationProperties.SetName(button, act.Spoken ?? act.Title);
        greyable.Why = act.Greyed;
    }
}
