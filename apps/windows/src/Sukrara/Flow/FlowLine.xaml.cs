// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.System;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using SkiaSharp;
using Sukrara.App;
using Sukrara.Core;
using Windows.UI.ViewManagement;
using Size = Windows.Foundation.Size;

namespace Sukrara.Desktop;

/// <summary>How the glucose and the pump reach Sukrara, as a small map (FlowLine.swift; what it draws and when is
/// <c>Sukrara.App/Windows/Flow</c>'s): as wide as it may be from 240 to 900, as high as that needs.
///
/// Narrator reads one element, the map's sentences. When it appears a drop leaves each device, again after a rest
/// (<c>FlowBeat</c>) while the map can be seen; a change slides and redraws only what changed. With Windows' animation
/// effects off it does neither.</summary>
public sealed partial class FlowLine : UserControl
{
    static readonly UISettings windows = new();
    /// <summary>A drop's size.</summary>
    const double Dot = 8;

    FlowPicture? picture;
    /// <summary>The map it is changing from, and how far; null = it stands still.</summary>
    (FlowPicture From, Glide Way)? change;
    /// <summary>Only what changed since has a drop; null = every way has.</summary>
    FlowPicture? since;
    /// <summary>The drops on their way, and when they left (s); null = the map rests.</summary>
    (ValueList<FlowRun> Runs, FlowPlan Plan, double Left)? drops;
    MainTask? loop;
    XamlRoot? root;
    ThemeSettings? theme;
    /// <summary>Not scrolled away.</summary>
    bool inSight = true;
    bool moved;
    bool eachFrame;

    public FlowLine()
    {
        InitializeComponent();
        foreach (var part in new UIElement[] { Map, Drops, Meeting })
            AutomationProperties.SetAccessibilityView(part, AccessibilityView.Raw);
        SizeChanged += (_, _) => Begin();
        ActualThemeChanged += (_, _) => Draw();
        EffectiveViewportChanged += (_, e) =>
        {
            inSight = e.EffectiveViewport is { Width: > 0, Height: > 0 } v
                && v.Bottom > 0 && v.Top < ActualHeight && v.Right > 0 && v.Left < ActualWidth;
            SeenOrNot();
        };
        Loaded += (_, _) =>
        {
            root = XamlRoot;
            root.Changed += RootChanged;
            theme = ThemeSettings.CreateForWindowId(root.ContentIslandEnvironment.AppWindowId);
            Begin();
        };
        Unloaded += (_, _) =>
        {
            if (root is { } was) was.Changed -= RootChanged;
            (root, theme) = (null, null);
            Rest();
        };
    }

    /// <summary>The map; another one slides there from it.</summary>
    internal FlowPicture? Picture
    {
        get => picture;
        set
        {
            if (value == picture) return;
            var before = picture;
            picture = value;
            AutomationProperties.SetName(this, value is null ? "" : FlowTexts.Says(value));
            since = Moves ? before : null;
            change = since is { } from ? (from, new Glide(0).To(1, Seconds, instant: false)) : null;
            InvalidateMeasure();
            Begin();
        }
    }

    /// <summary>One element with the map's sentences: Narrator reads them, not a picture.</summary>
    protected override AutomationPeer OnCreateAutomationPeer() => new Peer(this);

    sealed partial class Peer(FlowLine owner) : FrameworkElementAutomationPeer(owner)
    {
        protected override AutomationControlType GetAutomationControlTypeCore() => AutomationControlType.Image;
        protected override string GetClassNameCore() => nameof(FlowLine);
    }

    // MARK: its size

    static FlowFont Font => new(12 * windows.TextScaleFactor);

    static FlowPlan Plan(FlowPicture picture, double width) => FlowLayout.Of(picture, width, Font, FlowTexts.Name);

    protected override Size MeasureOverride(Size room)
    {
        var width = Math.Clamp(double.IsFinite(room.Width) ? room.Width : 420, 240, 900);
        var height = 0.0;
        if (picture is { } map) Safely.Show("the map's size", () => height = Plan(map, width).Height, () => { });
        var size = new Size(width, height);
        base.MeasureOverride(size);
        return size;
    }

    // MARK: when it moves

    static double Seconds => Glide.Seconds();

    bool Moves => windows.AnimationsEnabled && inSight && root?.IsHostVisible == true && ActualWidth > 0;

    void RootChanged(XamlRoot now, XamlRootChangedEventArgs e)
    {
        SeenOrNot();
        Draw(); // its scale may be another
    }

    void SeenOrNot()
    {
        if (moved == Moves) return;
        // back in sight, every drop runs
        (since, change) = (null, null);
        Begin();
    }

    void Rest()
    {
        loop?.Cancel();
        (loop, drops) = (null, null);
        MoveDrops();
    }

    /// <summary>What it does from now on: slides to the map it became, then its drops, or stands still.</summary>
    void Begin() => Safely.Show("the map", Start, Blank);

    /// <summary>Nothing rather than a map that isn't true any more; Narrator still has its sentences.</summary>
    void Blank()
    {
        change = null;
        Rest();
        (Map.Source, Meeting.Source) = (null, null);
    }

    void Start()
    {
        Rest();
        moved = Moves;
        if (!moved) (since, change) = (null, null);
        Draw();
        if (!moved || picture is not { } to) return;
        if (change != null)
        {
            EachFrame();
            return;
        }
        var plan = Plan(to, ActualWidth);
        var all = FlowRuns.Of(plan, since: null);
        var fresh = since is { } old ? FlowRuns.Of(plan, Plan(old, ActualWidth)) : null;
        loop = MainActor.Start(stop => FlowRuns.Loop(
            fresh is null ? null : FlowRuns.End(plan, fresh), FlowRuns.End(plan, all),
            (ms, over) => Task.Delay(TimeSpan.FromMilliseconds(ms), over), step =>
            {
                if (step == FlowRuns.Step.All) since = null;
                drops = step == FlowRuns.Step.Rest ? null
                    : (step == FlowRuns.Step.New ? fresh! : all, plan, Seconds);
                MoveDrops();
                if (drops != null) EachFrame();
            }, stop));
    }

    void EachFrame()
    {
        if (eachFrame) return;
        eachFrame = true;
        CompositionTarget.Rendering += OnFrame;
    }

    void OnFrame(object? sender, object e)
    {
        if (change is { } now)
        {
            if (now.Way.Settled(Seconds))
            {
                change = null;
                Begin();
            }
            else Draw();
        }
        MoveDrops();
        if (change != null || drops != null) return;
        CompositionTarget.Rendering -= OnFrame;
        eachFrame = false;
    }

    // MARK: what it draws

    void Draw() => Safely.Show("the map", Paint, Blank);

    void Paint()
    {
        if (picture is not { } to || root is null || ActualWidth <= 0) return;
        var inks = new FlowInks(
            Colours.Of(this.Ink.Foreground), Colours.Of(Soft.Foreground), Colours.Of(Inks.BorderBrush),
            Colours.Of(Inks.Background), theme?.HighContrast == true);
        var canvas = new FlowCanvas(
            Plan(to, ActualWidth), change is { } c ? Plan(c.From, ActualWidth) : null,
            change?.Way.Value(Seconds) ?? 1, Font, inks);
        var scale = root.RasterizationScale;
        using (var map = canvas.Picture(scale)) Put(Map, map, scale);
        using (var sukrara = canvas.Sukrara(scale)) Put(Meeting, sukrara, scale);
        var at = canvas.SukraraAt;
        Canvas.SetLeft(Meeting, at.X - Meeting.Width / 2);
        Canvas.SetTop(Meeting, at.Y - Meeting.Height / 2);
    }

    static void Put(Image place, SKBitmap picture, double scale)
    {
        (place.Width, place.Height) = (picture.Width / scale, picture.Height / scale);
        place.Source = PictureSource.Of(picture);
    }

    /// <summary>The drops where they are now, and Sukrara as large as it is; while they run nothing is drawn
    /// anew.</summary>
    void MoveDrops()
    {
        var runs = drops?.Runs ?? [];
        while (Drops.Children.Count > runs.Count) Drops.Children.RemoveAt(Drops.Children.Count - 1);
        while (Drops.Children.Count < runs.Count)
            Drops.Children.Add(new Ellipse
            {
                Width = Dot,
                Height = Dot,
                Style = (Style)Resources["Drop"],
                Visibility = Visibility.Collapsed,
            });
        if (drops is not { } now)
        {
            (Pop.ScaleX, Pop.ScaleY) = (1, 1);
            return;
        }
        var clock = (Seconds - now.Left) * 1000;
        for (var i = 0; i < runs.Count; i++)
        {
            var dot = (Ellipse)Drops.Children[i];
            var at = FlowRuns.Drop(runs[i], now.Plan, clock);
            dot.Show(at != null);
            if (at is not { } p) continue;
            Canvas.SetLeft(dot, p.X - Dot / 2);
            Canvas.SetTop(dot, p.Y - Dot / 2);
        }
        Pop.ScaleX = Pop.ScaleY = FlowRuns.Popped(runs, now.Plan, clock);
    }
}
