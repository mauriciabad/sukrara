// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices.WindowsRuntime;
using Microsoft.UI.System;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;
using Windows.System;
using Windows.UI.ViewManagement;
using Canvas = Microsoft.UI.Xaml.Controls.Canvas;

namespace Sukrara.Desktop;

/// <summary>The overview on its recessed module (PanelView.swift's <c>PanelCard</c>), as large as the room it gets: THE
/// renderer's picture at the screen's pixels, the gestures over its graph, buttons over its pills, and its sentence for
/// Narrator. What the graph shows and how it moves is <see cref="PanelCard"/>'s.</summary>
public sealed partial class CardView : UserControl
{
    static readonly UISettings windows = new();

    readonly PanelCard card = new(still: () => !windows.AnimationsEnabled);
    readonly CardPainter painter;
    AppModel? model;
    /// <summary>The ways to somewhere else; null = nothing in it can be pressed but the graph's own
    /// <i>Now</i>.</summary>
    Desk? desk;
    WriteableBitmap? bitmap;
    /// <summary>Where the graph is in the area; null = there is none.</summary>
    Rect? plot;
    PillAction? pill;
    /// <summary>Drawn on every frame of the screen, until nothing glides.</summary>
    bool eachFrame;
    /// <summary>The window it is in, whose scale and contrast it follows; null = it is in none.</summary>
    XamlRoot? root;
    ThemeSettings? theme;

    public CardView()
    {
        InitializeComponent();
        painter = new CardPainter(Show, lost: Blank);
        card.Changed += Moved;
        AutomationProperties.SetHelpText(
            this, L10n.T("Left and right arrows: earlier and later. Plus and minus: zoom."));
        PillSpot.Hint(L10n.T("Show what you can do"));
        NowSpot.Hint(L10n.T("Back to now"));
        ShapeSpot.Hint(L10n.T("Pump"));
        BadgesSpot.Hint(L10n.T("Pump"));
        ActualThemeChanged += (_, _) => Paint();
        Area.SizeChanged += (_, _) => Paint();
        ContextRequested += AskedForMenu;
        Loaded += (_, _) =>
        {
            root = XamlRoot;
            root.Changed += RootChanged;
            theme = ThemeSettings.CreateForWindowId(root.ContentIslandEnvironment.AppWindowId);
            Paint();
        };
        Unloaded += (_, _) =>
        {
            if (root is { } was) was.Changed -= RootChanged;
            (root, theme) = (null, null);
            card.Reset();
        };
    }

    /// <summary>Shows what <paramref name="from"/> has now; <paramref name="links"/> makes its pills buttons.</summary>
    internal void Show(AppModel from, Desk? links = null)
    {
        (model, desk) = (from, links);
        Safely.Show("the overview", () =>
        {
            AutomationProperties.SetName(
                this, GlucoseCard.AccessibilityLabel(from.PanelData, from.Unit, CardSurface.MenubarCard, from.Graph));
            card.Show(from.PanelData, from.Graph, from.Unit);
        }, Blank);
    }

    protected override AutomationPeer OnCreateAutomationPeer() => new Peer(this);

    /// <summary>One element with THE spoken sentence, and its buttons in it: Narrator reads the overview, not a
    /// picture.</summary>
    sealed partial class Peer(CardView owner) : FrameworkElementAutomationPeer(owner)
    {
        protected override AutomationControlType GetAutomationControlTypeCore() => AutomationControlType.Group;
        protected override string GetClassNameCore() => nameof(CardView);
    }

    // MARK: drawing

    /// <summary>The window went out of sight or came back, or moved to a screen of another scale.</summary>
    void RootChanged(XamlRoot now, XamlRootChangedEventArgs e)
    {
        // it opens at now again
        if (!now.IsHostVisible) card.Reset();
        else Paint();
    }

    void Moved()
    {
        Paint();
        if (eachFrame || !card.Gliding) return;
        eachFrame = true;
        CompositionTarget.Rendering += OnFrame;
    }

    void OnFrame(object? sender, object e)
    {
        // asked before the picture: the last one is the one at rest
        var more = card.Gliding;
        Paint();
        if (more) return;
        CompositionTarget.Rendering -= OnFrame;
        eachFrame = false;
    }

    void Paint()
    {
        if (root is not { } window || Area.ActualWidth < 1 || Area.ActualHeight < 1) return;
        var size = new Size(Area.ActualWidth, Area.ActualHeight);
        if (card.Drawing(
            size, window.RasterizationScale, ActualTheme == ElementTheme.Dark, theme?.HighContrast == true)
            is { } drawing)
            painter.Paint(drawing);
    }

    void Show(CardPicture picture)
    {
        var pixels = picture.Pixels;
        if (bitmap?.PixelWidth != pixels.Width || bitmap.PixelHeight != pixels.Height)
        {
            bitmap = new WriteableBitmap(pixels.Width, pixels.Height);
            Picture.Source = bitmap;
        }
        using (var to = bitmap.PixelBuffer.AsStream()) to.Write(pixels.GetPixelSpan());
        bitmap.Invalidate();
        // a pixel of the picture on a pixel of the screen
        (Picture.Width, Picture.Height) = (pixels.Width / picture.Scale, pixels.Height / picture.Scale);
        Canvas.SetLeft(Picture, -picture.Overflow);
        Canvas.SetTop(Picture, -picture.Overflow);
        plot = picture.Plot;
        ShowPill(picture);
        Over(ShapeSpot, desk is null ? null : picture.PumpShape);
        Over(BadgesSpot, desk is null ? null : picture.PumpBadges);
        Over(NowSpot, card.Scroll.Away ? picture.Now : null, round: true);
    }

    /// <summary>Nothing rather than what was there before.</summary>
    void Blank()
    {
        (Picture.Source, bitmap, plot, pill) = (null, null, null, null);
        AutomationProperties.SetName(this, L10n.T("Your glucose can't be shown here now"));
        foreach (var spot in new[] { PillSpot, ShapeSpot, BadgesSpot, NowSpot }) spot.Show(false);
    }

    /// <summary>Puts <paramref name="spot"/> over what the renderer drew at <paramref name="at"/>; null = it isn't
    /// there. </summary>
    static void Over(Button spot, Rect? at, bool round = false)
    {
        spot.Show(at != null);
        if (at is not { } r) return;
        Canvas.SetLeft(spot, r.X);
        Canvas.SetTop(spot, r.Y);
        (spot.Width, spot.Height) = (r.Width, r.Height);
        if (round) spot.CornerRadius = new CornerRadius(r.Height / 2);
    }

    // MARK: the pills

    /// <summary>The pill is a button where pressing it does something: the alert's whose pill was drawn
    /// (<c>PillStatus</c>), never over the pump's or the ended sensor's.</summary>
    void ShowPill(CardPicture picture)
    {
        pill = model is null || desk is null ? null : PillAction.Of(
            picture.PillStatus, canAdd: AddTreatmentAvailability.Of(model).IsAvailable,
            muteAll: model.Alerts?.Ui.MuteAllUntil != null);
        Over(PillSpot, pill is null ? null : picture.Pill, round: true);
        if (pill is null) return;
        AutomationProperties.SetName(PillSpot, pill switch
        {
            PillAction.Treat { Kind: Treatment.Kind.Carbs } => L10n.T("Eat carbs"),
            PillAction.Treat => L10n.T("Take insulin"),
            _ => L10n.T("Show alert options"),
        });
        AutomationProperties.SetHelpText(PillSpot, pill is PillAction.Treat ? L10n.T("Add treatment") : "");
    }

    void PillPressed(object sender, RoutedEventArgs e)
    {
        if (model is not { } from) return;
        var now = DateTimeOffset.Now;
        switch (pill)
        {
            case PillAction.Treat: desk?.AddTreatment.OpenAddTreatment(treatment: true); break;
            case PillAction.Quiet quiet: Menu(QuietMenu.Of(from, quiet.Side, now)).ShowAt(PillSpot); break;
            case PillAction.MuteAll:
                Menu([
                    new Act(L10n.T("Unmute"), () => from.Ask(new AlertAction.UnmuteAll())),
                    .. MuteAllLengths.Of(from, now),
                ]).ShowAt(PillSpot);
                break;
        }
    }

    void PumpPressed(object sender, RoutedEventArgs e) => desk?.Go(PageId.Pump, null);

    static MenuFlyout Menu(IEnumerable<Act?> acts)
    {
        var menu = new MenuFlyout();
        ActButton.Fill(menu.Items, acts);
        return menu;
    }

    // MARK: the graph's gestures

    void NowPressed(object sender, RoutedEventArgs e)
    {
        card.GoBack();
        // the pill goes away: the keyboard stays on the graph
        Focus(FocusState.Programmatic);
    }

    /// <summary>How far along the graph <paramref name="x"/> of the area is: 0 its left edge, 1 its right
    /// one.</summary>
    static double Along(Rect graph, double x) => (x - graph.X) / Math.Max(graph.Width, 1);

    void Wheeled(object sender, PointerRoutedEventArgs e)
    {
        if (plot is not { } graph) return;
        var at = e.GetCurrentPoint(Area);
        switch (ChartGestures.Of(
            at.Properties.MouseWheelDelta, at.Properties.IsHorizontalMouseWheel,
            ctrl: e.KeyModifiers.HasFlag(VirtualKeyModifiers.Control),
            shift: e.KeyModifiers.HasFlag(VirtualKeyModifiers.Shift)))
        {
            case ChartGestures.Wheel.Scroll scroll: card.MoveBy(scroll.Dx, graph.Width); break;
            case ChartGestures.Wheel.Zoom zoom: card.ZoomBy(zoom.Factor, Along(graph, at.Position.X)); break;
            default: return; // the page's
        }
        e.Handled = true;
    }

    /// <summary>A finger, a pen or the mouse drags the graph, and two fingers zoom it; let go, it runs on a little.
    /// </summary>
    void Dragged(object sender, ManipulationDeltaRoutedEventArgs e)
    {
        if (plot is not { } graph) return;
        e.Handled = true;
        if (e.Delta.Scale != 1) card.ZoomBy(e.Delta.Scale, Along(graph, e.Position.X));
        if (e.Delta.Translation.X != 0 && !card.MoveBy(e.Delta.Translation.X, graph.Width) && e.IsInertial)
            e.Complete();
    }

    void TappedTwice(object sender, DoubleTappedRoutedEventArgs e)
    {
        if (plot is { } graph) card.SmartZoom(Along(graph, e.GetPosition(Area).X));
    }

    // MARK: without a mouse: the keyboard, and a menu Narrator reaches too

    protected override void OnKeyDown(KeyRoutedEventArgs e)
    {
        // the "+" and "−" beside the digits have no name in Windows.System
        const VirtualKey plus = (VirtualKey)0xBB, minus = (VirtualKey)0xBD;
        base.OnKeyDown(e);
        // Alt+← is the window's way back
        if (e.Handled || plot is null || e.KeyStatus.IsMenuKeyDown) return;
        switch (e.Key)
        {
            case VirtualKey.Left: card.Page(forward: false); break;
            case VirtualKey.Right: card.Page(forward: true); break;
            case VirtualKey.Add or plus: card.Step(zoomOut: false); break;
            case VirtualKey.Subtract or minus: card.Step(zoomOut: true); break;
            case VirtualKey.End: card.GoBack(); break;
            default: return;
        }
        e.Handled = true;
    }

    void AskedForMenu(UIElement sender, ContextRequestedEventArgs e)
    {
        if (plot is null) return;
        var menu = Menu([
            new Act(L10n.T("Earlier"), () => card.Page(forward: false)),
            new Act(L10n.T("Later"), () => card.Page(forward: true)),
            null,
            new Act(L10n.T("Zoom in"), () => card.Step(zoomOut: false)),
            new Act(L10n.T("Zoom out"), () => card.Step(zoomOut: true)),
            null,
            new Act(L10n.T("Back to now"), card.GoBack),
        ]);
        e.Handled = true;
        // the keyboard's menu key gives no place
        if (e.TryGetPosition(this, out var at)) menu.ShowAt(this, at);
        else menu.ShowAt(this);
    }
}
