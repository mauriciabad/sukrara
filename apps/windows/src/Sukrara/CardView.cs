// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices.WindowsRuntime;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Imaging;
using SkiaSharp;
using Sukrara.App;
using Sukrara.Graph;

namespace Sukrara.Desktop;

/// <summary>The card on its recessed module (PanelCard.swift): THE renderer's picture at the screen's pixels, and its
/// sentence for Narrator.</summary>
public sealed partial class CardView : UserControl
{
    static readonly Size size = new(340, 196);

    readonly Image image = new() { Stretch = Microsoft.UI.Xaml.Media.Stretch.Fill };
    AppModel? model;

    public CardView()
    {
        // the picture is larger than the card by what overflows it (a ring's laurel): it lies over the module's edges
        var room = GlucoseCard.OverflowRoom;
        (image.Width, image.Height) = (size.Width + 2 * room, size.Height + 2 * room);
        image.Margin = new Thickness(-room);
        Content = new Border
        {
            CornerRadius = new CornerRadius(8),
            Padding = new Thickness(12),
            Child = new Grid { Width = size.Width, Height = size.Height, Children = { image } },
        };
        AutomationProperties.SetAccessibilityView(image, AccessibilityView.Raw);
        IsTabStop = true;
        UseSystemFocusVisuals = true;
        ActualThemeChanged += (_, _) => Draw();
        Loaded += (_, _) =>
        {
            Draw();
            XamlRoot.Changed += (_, _) => Draw();
        };
    }

    internal void Show(AppModel m)
    {
        model = m;
        Draw();
    }

    protected override AutomationPeer OnCreateAutomationPeer() => new Peer(this);

    /// <summary>One element with THE spoken sentence: Narrator reads the card, not a picture.</summary>
    sealed partial class Peer(CardView owner) : FrameworkElementAutomationPeer(owner)
    {
        protected override AutomationControlType GetAutomationControlTypeCore() => AutomationControlType.Text;
        protected override string GetClassNameCore() => nameof(CardView);
    }

    void Draw()
    {
        if (model is null || XamlRoot is null || Visibility == Visibility.Collapsed) return;
        var border = (Border)Content;
        border.Background = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["CardModuleBrush"];
        var dark = ActualTheme == ElementTheme.Dark;
        var scale = XamlRoot.RasterizationScale;
        var picture = GlucoseCard.PictureOf(
            CardSurface.MenubarCard, size, model.Graph, model.CardData, model.Unit, dark,
            scale: scale);
        if (picture.Image is not { } card) return;
        using (card)
        {
            var bitmap = new WriteableBitmap(card.Width, card.Height);
            using (var to = bitmap.PixelBuffer.AsStream())
            using (var bgra = card.Copy(SKColorType.Bgra8888))
                to.Write(bgra.GetPixelSpan());
            image.Source = bitmap;
        }
        AutomationProperties.SetName(
            this, GlucoseCard.AccessibilityLabel(model.CardData, model.Unit, CardSurface.MenubarCard, model.Graph));
    }
}
