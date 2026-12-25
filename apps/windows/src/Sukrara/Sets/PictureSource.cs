// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices.WindowsRuntime;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using SkiaSharp;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>What an <see cref="Image"/> shows of our pictures: the shared drawings and icons (<see cref="Picture"/>),
/// and what the renderer paints.</summary>
static class PictureSource
{
    static readonly Log log = new("windows");

    /// <summary>A drawing, sharp at any size, or an icon.</summary>
    public static ImageSource Of(Picture picture)
    {
        if (picture.Svg)
        {
            var drawing = new SvgImageSource();
            MainActor.Start(async () =>
            {
                using var stream = picture.Open();
                var status = await drawing.SetSourceAsync(stream.AsRandomAccessStream());
                // its place stays empty: a picture is never the only thing that says something
                if (status != SvgImageSourceLoadStatus.Success) log.Error($"{picture.Folder}/{picture.Name}: {status}");
            });
            return drawing;
        }
        var icon = new BitmapImage();
        MainActor.Start(async () =>
        {
            using var stream = picture.Open();
            await icon.SetSourceAsync(stream.AsRandomAccessStream());
        });
        return icon;
    }

    /// <summary>A picture of the renderer's, copied: the caller still disposes it.</summary>
    public static ImageSource Of(SKBitmap picture)
    {
        var bitmap = new WriteableBitmap(picture.Width, picture.Height);
        using var pixels = bitmap.PixelBuffer.AsStream();
        using var bgra = picture.Copy(SKColorType.Bgra8888);
        pixels.Write(bgra.GetPixelSpan());
        return bitmap;
    }

    /// <summary>An <see cref="Image"/> of <paramref name="picture"/> in a square of <paramref name="size"/>; null = the
    /// place stays empty. Narrator skips it: what stands beside it says it.</summary>
    public static Image Image(Picture? picture, double size)
    {
        var image = new Image { Width = size, Height = size, Source = picture == null ? null : Of(picture) };
        AutomationProperties.SetAccessibilityView(image, AccessibilityView.Raw);
        return image;
    }
}

/// <summary>A small picture the renderer paints (a treatment's badge, a set's time left, an arrow): at the screen's
/// pixels and in the window's theme, painted again when either changes.</summary>
public sealed partial class DrawnPicture : UserControl
{
    readonly Image image = new() { Stretch = Stretch.Fill };
    readonly Func<bool, double, SKBitmap?> paint;
    readonly double height;
    /// <summary>The window it is in, whose scale it follows.</summary>
    XamlRoot? root;
    /// <summary>The pixels per point it was last painted at.</summary>
    double painted;

    /// <param name="height">Its height; its width is the picture's.</param>
    /// <param name="paint">The picture for a dark window or not, at so many pixels per point; null = nothing to
    /// show.</param>
    internal DrawnPicture(double height, Func<bool, double, SKBitmap?> paint)
    {
        (this.height, this.paint) = (height, paint);
        IsTabStop = false;
        VerticalAlignment = VerticalAlignment.Center;
        Content = image;
        AutomationProperties.SetAccessibilityView(this, AccessibilityView.Raw);
        AutomationProperties.SetAccessibilityView(image, AccessibilityView.Raw);
        ActualThemeChanged += (_, _) => Paint();
        Loaded += (_, _) =>
        {
            if (root is { } before) before.Changed -= RootChanged;
            root = XamlRoot;
            root.Changed += RootChanged;
            Paint();
        };
        Unloaded += (_, _) =>
        {
            // put somewhere else: that place's Loaded may come before this one's end
            if (IsLoaded) return;
            if (root is { } was) was.Changed -= RootChanged;
            root = null;
        };
    }

    /// <summary>What it shows changed.</summary>
    public void Paint()
    {
        if (root is null) return;
        var scale = root.RasterizationScale;
        using var picture = paint(ActualTheme == ElementTheme.Dark, scale);
        this.Show(picture != null);
        if (picture == null) return;
        (image.Height, image.Width) = (height, height * picture.Width / picture.Height);
        image.Source = PictureSource.Of(picture);
        painted = scale;
    }

    void RootChanged(XamlRoot now, XamlRootChangedEventArgs e)
    {
        if (now.RasterizationScale != painted) Paint();
    }
}
