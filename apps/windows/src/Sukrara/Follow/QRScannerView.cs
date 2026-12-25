// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices.WindowsRuntime;
using Microsoft.UI.Input;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Sukrara.App;
using Windows.System;
using Path = Microsoft.UI.Xaml.Shapes.Path;

namespace Sukrara.Desktop;

/// <summary>The QR scanner (QRScannerView.swift): the live camera with a frame to fit the code in, or why it can't look and the
/// way on. The frame turns orange, with words, while another code is in view, and green with a check when the invite is read;
/// Narrator hears each. The camera runs only while this is on screen, in a window that isn't minimized.</summary>
sealed partial class ScannerRowView : RowView
{
    /// <summary>The viewfinder's height, and the frame's side.</summary>
    const double High = 260, Side = 170;

    readonly QRScanner scanner;
    readonly TextBlock title = Kit.Text("KitStrong"), text = Kit.Text("KitTitle"), caption = Kit.Text("KitTitle");
    readonly ComboBox cameras = new() { MinWidth = 160 };
    readonly Image image = new()
    {
        Stretch = Stretch.UniformToFill,
        HorizontalAlignment = HorizontalAlignment.Center,
        // like a mirror, so the phone moves the way the hand does
        RenderTransformOrigin = new(0.5, 0.5),
        RenderTransform = new ScaleTransform { ScaleX = -1 },
    };
    readonly Path frame = new()
    {
        Data = Corners(),
        Width = Side,
        Height = Side,
        StrokeThickness = 4,
        StrokeStartLineCap = PenLineCap.Round,
        StrokeEndLineCap = PenLineCap.Round,
        StrokeLineJoin = PenLineJoin.Round,
        HorizontalAlignment = HorizontalAlignment.Center,
        VerticalAlignment = VerticalAlignment.Center,
    };
    readonly FontIcon done = Kit.Glyph("\uEC61", 52);
    readonly Grid finder;
    readonly ActRow buttons = new();
    readonly SolidColorBrush looking = new(Microsoft.UI.Colors.White), wrong = new(Microsoft.UI.Colors.Orange),
        read = new(Microsoft.UI.Colors.LimeGreen);
    WriteableBitmap? picture;
    XamlRoot? root;
    InputActivationListener? activation;
    ScannerRow? row;
    /// <summary><see cref="showing"/>: the controls are being written, that isn't the person. <see cref="seen"/>: the scanner was
    /// told that this window shows it.</summary>
    bool showing, seen;

    public ScannerRowView(ScannerRow first)
    {
        scanner = first.Scanner;
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level2);
        AutomationProperties.SetLiveSetting(caption, AutomationLiveSetting.Assertive);
        AutomationProperties.SetName(cameras, L10n.T("Camera"));
        caption.Foreground = looking;
        done.Foreground = read;
        finder = new Grid
        {
            Height = High,
            CornerRadius = new CornerRadius(8),
            Background = new SolidColorBrush(Microsoft.UI.Colors.Black),
            Children =
            {
                image, frame, done,
                new Border
                {
                    Background = new SolidColorBrush(Microsoft.UI.ColorHelper.FromArgb(0xC0, 0, 0, 0)),
                    CornerRadius = new CornerRadius(14), Padding = new Thickness(12, 5, 12, 6), Margin = new Thickness(8, 0, 8, 10),
                    HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Bottom,
                    Child = caption,
                },
            },
        };
        AutomationProperties.SetName(finder, L10n.T("Camera view for the QR code"));
        AutomationProperties.SetAccessibilityView(image, AccessibilityView.Raw);
        AutomationProperties.SetAccessibilityView(frame, AccessibilityView.Raw);
        cameras.SelectionChanged += (_, _) =>
        {
            if (!showing && cameras.SelectedIndex is >= 0 and var i && i < scanner.Cameras.Count)
                scanner.Select(scanner.Cameras[i].Id);
        };
        var escape = new KeyboardAccelerator { Key = VirtualKey.Escape };
        escape.Invoked += (_, e) =>
        {
            e.Handled = true;
            row?.Escape.Do();
        };
        KeyboardAccelerators.Add(escape);
        KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
        Content = new Border
        {
            Style = Kit.Look("KitRow"),
            Child = new StackPanel { Spacing = 12, Children = { Kit.Columns(12, (title, true), (cameras, false)), finder, text, buttons } },
        };
        Loaded += (_, _) => Begin();
        Unloaded += (_, _) =>
        {
            if (!IsLoaded) End();
        };
    }

    void Begin()
    {
        End();
        scanner.Picture += Paint;
        root = XamlRoot;
        root.Changed += RootChanged;
        // back from Windows' settings: the camera may be allowed now
        activation = InputActivationListener.GetForWindowId(root.ContentIslandEnvironment.AppWindowId);
        activation.InputActivationChanged += Activated;
        Seen(root.IsHostVisible);
    }

    void End()
    {
        scanner.Picture -= Paint;
        if (root is { } was) was.Changed -= RootChanged;
        if (activation is { } listened) listened.InputActivationChanged -= Activated;
        (root, activation, picture, image.Source) = (null, null, null, null);
        Seen(false);
    }

    /// <summary>Minimized or hidden: the camera goes off until the window shows again.</summary>
    void RootChanged(XamlRoot now, XamlRootChangedEventArgs e) => Seen(now.IsHostVisible);

    /// <summary>Another window may show the same scanner: each says it once.</summary>
    void Seen(bool now)
    {
        if (now == seen) return;
        seen = now;
        if (now) scanner.Appear();
        else scanner.Disappear();
    }

    void Activated(InputActivationListener sender, InputActivationListenerActivationChangedEventArgs e)
    {
        if (sender.State == InputActivationState.Activated && scanner.Phase is ScanPhase.Denied or ScanPhase.NoCamera)
            scanner.Refresh();
    }

    void Paint(CameraPicture now)
    {
        if (picture is null || picture.PixelWidth != now.Width || picture.PixelHeight != now.Height)
            image.Source = picture = new WriteableBitmap(now.Width, now.Height);
        now.Bgra.CopyTo(picture.PixelBuffer);
        picture.Invalidate();
    }

    public override void Show(SettingsRow now)
    {
        row = (ScannerRow)now;
        showing = true;
        title.Say(row.Title);
        text.Say(row.Text);
        cameras.Show(scanner.Cameras.Count > 1 && scanner.Phase == ScanPhase.Scanning);
        List<string> names = [.. scanner.Cameras.Select(c => c.Name)];
        if (cameras.ItemsSource is not List<string> had || !had.SequenceEqual(names)) cameras.ItemsSource = names;
        cameras.SelectedIndex = scanner.Cameras.ToList().FindIndex(c => c.Id == scanner.Current);
        finder.Show(row.Caption != null);
        caption.Say(row.Caption);
        frame.Stroke = scanner.Phase == ScanPhase.Found ? read : scanner.WrongCode ? wrong : looking;
        done.Show(scanner.Phase == ScanPhase.Found);
        buttons.Show(row.Buttons);
        showing = false;
    }

    /// <summary>The four corners of a square: where the code goes.</summary>
    static PathGeometry Corners()
    {
        const double arm = Side * 0.22, edge = 2;
        var all = new PathGeometry();
        foreach (var (x, y, dx, dy) in new[]
        {
            (edge, edge, 1, 1), (Side - edge, edge, -1, 1), (edge, Side - edge, 1, -1), (Side - edge, Side - edge, -1, -1),
        })
            all.Figures.Add(new PathFigure
            {
                StartPoint = new(x, y + dy * arm),
                Segments = { new LineSegment { Point = new(x, y) }, new LineSegment { Point = new(x + dx * arm, y) } },
            });
        return all;
    }
}
