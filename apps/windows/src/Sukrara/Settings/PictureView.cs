// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.System;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>A <see cref="RowPicture"/> on screen: at the screen's pixels and in the window's theme, drawn again only when
/// what it shows, the theme or the scale changes. Narrator skips it unless it is given words.</summary>
public sealed partial class PictureView : UserControl
{
    static readonly Log log = new("windows");

    readonly Image image = new() { Stretch = Stretch.Fill };
    /// <summary>What it stands on and the text's colour, as the theme has them now.</summary>
    readonly Border light;
    RowPicture? picture;
    XamlRoot? root;
    /// <summary>What was last drawn, and for what.</summary>
    (RowPicture, PictureLight)? drawn;

    /// <param name="onGround">On a preview's ground; else on a row's.</param>
    public PictureView(bool onGround = false)
    {
        IsTabStop = false;
        light = new Border { Style = Kit.Look(onGround ? "KitGroundLight" : "KitLight"), Width = 0, Height = 0 };
        Content = new Grid { Children = { light, image } };
        VerticalAlignment = VerticalAlignment.Center;
        HorizontalAlignment = HorizontalAlignment.Left;
        ActualThemeChanged += (_, _) => Draw();
        Loaded += (_, _) =>
        {
            root = XamlRoot;
            root.Changed += RootChanged;
            Draw();
        };
        Unloaded += (_, _) =>
        {
            if (root is { } was) was.Changed -= RootChanged;
            root = null;
        };
        AutomationProperties.SetAccessibilityView(image, AccessibilityView.Raw);
        Say(null);
    }

    void RootChanged(XamlRoot now, XamlRootChangedEventArgs e) => Draw();

    /// <summary>What Narrator says of it; null = nothing, it is decoration.</summary>
    internal void Say(string? words)
    {
        AutomationProperties.SetName(this, words ?? "");
        AutomationProperties.SetAccessibilityView(
            this, words is null ? AccessibilityView.Raw : AccessibilityView.Content);
    }

    protected override AutomationPeer OnCreateAutomationPeer() => new Peer(this);

    sealed partial class Peer(PictureView owner) : FrameworkElementAutomationPeer(owner)
    {
        protected override AutomationControlType GetAutomationControlTypeCore() => AutomationControlType.Image;
        protected override string GetClassNameCore() => nameof(PictureView);
    }

    internal void Show(RowPicture? now)
    {
        picture = now;
        this.Show(now != null);
        if (now is null) return;
        // its room from the start: the page doesn't jump when it is drawn
        (Width, Height) = (now.Size.Width, now.Size.Height);
        Draw();
    }

    void Draw()
    {
        if (picture is not { } shown || root is null) return;
        var contrast = ThemeSettings.CreateForWindowId(root.ContentIslandEnvironment.AppWindowId).HighContrast;
        var lit = new PictureLight(
            root.RasterizationScale, ActualTheme == ElementTheme.Dark, contrast, Colours.Of(light.Background), Colours.Of(light.BorderBrush));
        if (drawn is var (was, then) && was == shown && then == lit) return;
        try
        {
            using var bitmap = shown.Draw(lit);
            if (bitmap is null) return;
            image.Source = PictureSource.Of(bitmap);
            var room = shown.Overflow;
            (image.Width, image.Height) = (shown.Size.Width + 2 * room, shown.Size.Height + 2 * room);
            image.Margin = new Thickness(-room);
            drawn = (shown, lit);
        }
        // a picture explains a row: it never takes the page, or the app, with it
        catch (Exception e) { log.Error($"{shown.GetType().Name} wasn't drawn", e); }
    }
}
