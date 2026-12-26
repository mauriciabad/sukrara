// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Animation;
using Sukrara.App;
using Sukrara.Core;
using Windows.Graphics;
using Rect = Sukrara.Graph.Rect;

namespace Sukrara.Desktop;

/// <summary>The first-run setup (SetupWindow.swift): a step at a time, each with <i>Back</i> and <i>Skip</i>. Closing it leaves
/// <i>Finish setup</i> in the panel. What a step shows is <see cref="SetupPages"/>'.</summary>
public sealed partial class SetupWindow : Window
{
    /// <summary>Its size at 100 %, and how far a step slides in: enough to read the direction, short enough to stay
    /// quick.</summary>
    const int Wide = 600, High = 720, Slide = 40;

    readonly SetupModel model;
    readonly SettingsHost host;
    StepView? step;
    /// <summary>The step <see cref="step"/> shows; <c>Over</c> = the Done page.</summary>
    (SetupFlow.Step? Step, bool Over) showing;

    internal SetupWindow(SetupModel model, Desk desk)
    {
        this.model = model;
        InitializeComponent();
        Root.IgnoreHeldEnter();
        host = desk.Host(Root);
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(Bar);
        Captions.Follow(this, Root);
        var scale = Native.GetDpiForWindow(WinRT.Interop.WindowNative.GetWindowHandle(this)) / 96.0;
        var area = DisplayArea.Primary.WorkArea;
        var place = WindowPlace.First(new Rect(area.X, area.Y, area.Width, area.Height), scale, Wide, High);
        AppWindow.MoveAndResize(new RectInt32(place.X, place.Y, place.Width, place.Height));
        model.Changed += Update;
        // what the sources ask is asked over it
        if (host.Sources is { } sources) sources.Shown = host;
        Closed += (_, _) =>
        {
            model.Changed -= Update;
            step?.Gone();
            Place.Content = null;
            model.Closed();
            if (host.Sources is { } left && left.Shown == host) left.Shown = null;
        };
        // back from Windows' settings: what was turned on there is seen
        Activated += (_, e) =>
        {
            if (e.WindowActivationState != WindowActivationState.Deactivated) model.Settings.CheckNotifications();
        };
        Update();
    }

    internal void Front()
    {
        AppWindow.Show(activateWindow: true);
        Activate();
        Native.SetForegroundWindow(WinRT.Interop.WindowNative.GetWindowHandle(this));
    }

    void Update() => Safely.Show("a setup step", () =>
    {
        var page = model.Page(host, Close);
        var now = (model.Flow.Current, model.Flow.Current is null);
        var another = step is null || now != showing;
        if (another)
        {
            // no password stays behind a step that was left
            if (showing.Step == SetupFlow.Step.Follow) host.Sources?.ForgetTyped();
            showing = now;
            step = new StepView();
            // no movement when Windows' animations are off: the transition itself looks
            Place.ContentTransitions =
            [
                new EntranceThemeTransition { FromHorizontalOffset = model.Flow.WentBack ? -Slide : Slide, FromVerticalOffset = 0 },
            ];
        }
        step!.Show(page);
        Show(BackPlace, page.Back, accent: false);
        Show(SkipPlace, page.Skip, accent: false);
        // greyed, it goes to the number that is wrong
        Show(NextPlace, page.Next is { Greyed: { } why } next
            ? next with { Greyed = why with { Press = step.FocusWrong } } : page.Next, accent: true);
        Why.Say(page.Next?.Greyed?.Reason);
        if (host.Leave is { } leave) LeaveLinkDialog.ShowNext(leave, LeaveOrigin.Setup, Root);
        if (!another) return;
        Place.Content = step;
        Scroll.ChangeView(null, 0, null, disableAnimation: true);
        AutomationProperties.SetName(Root, page.Title);
        // Enter goes on, as the way on has the focus; a step that can't yet starts at its first control
        if (page.Next is { Greyed: null }) Front(NextPlace);
    }, instead: () =>
    {
        step = null;
        Place.Content = Kit.Text("KitTitle", L10n.T("This page couldn't be shown"));
    });

    /// <summary>The focus on the button in <paramref name="place"/>, without a mark until the keyboard is used.</summary>
    static void Front(ContentPresenter place)
    {
        if (place.Content is not ActButton button) return;
        if (button.IsLoaded) button.TakeFocus();
        else button.Loaded += Once;

        void Once(object sender, RoutedEventArgs e)
        {
            button.Loaded -= Once;
            button.TakeFocus();
        }
    }

    static void Show(ContentPresenter place, Act? act, bool accent)
    {
        place.Show(act != null);
        if (act is null) return;
        if (place.Content is ActButton button) button.Act = act;
        else place.Content = new ActButton(act, accent);
    }
}

/// <summary>A step's question, its words and its rows.</summary>
sealed partial class StepView : UserControl
{
    readonly TextBlock title = new() { Style = Kit.Look("TitleTextBlockStyle"), TextWrapping = TextWrapping.Wrap };
    readonly StackPanel text = new() { Spacing = 8 };
    readonly TextBlock note = Kit.Text("KitDetail");
    readonly SettingsFormView form = new();

    public StepView()
    {
        IsTabStop = false;
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level1);
        Content = new StackPanel { Spacing = 16, Children = { title, text, note, form } };
    }

    /// <summary>Puts the cursor in the first number that isn't right; false = they all are.</summary>
    public bool FocusWrong() => form.FocusWrong();

    /// <summary>The window closes.</summary>
    public void Gone() => form.Gone();

    public void Show(SetupPage page)
    {
        title.Text = page.Title;
        while (text.Children.Count > page.Text.Count) text.Children.RemoveAt(text.Children.Count - 1);
        for (var i = 0; i < page.Text.Count; i++)
        {
            if (i == text.Children.Count) text.Children.Add(Kit.Text("KitTitle"));
            ((TextBlock)text.Children[i]).Text = page.Text[i];
        }
        note.Say(page.Note);
        form.Show(page.Form != null);
        if (page.Form is { } rows) form.Show(rows);
    }
}
