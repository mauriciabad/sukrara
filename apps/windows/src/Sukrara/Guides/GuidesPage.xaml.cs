// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using SkiaSharp;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;
using Windows.UI.ViewManagement;

namespace Sukrara.Desktop;

/// <summary><i>Graph and metrics</i> (#303, contracts/guide/guide.json; GuideView.swift), the one guide a computer has
/// so far, so the page is it: what every mark on the overview and the graph means, the rules first. Each item is a
/// made-up example drawn by the renderer itself (surface <c>guide</c>) in the person's unit, ranges, arrow style and
/// pump shape, on the overview's ground in the window's light or dark: a part of the overview beside its one sentence
/// (the graph's above it), or a symbol beside its name and what it means. Narrator reads an item as its words. The
/// pump's only for someone with a pump.</summary>
sealed partial class GuidesPage : Page, IShown
{
    static readonly Log log = new("windows");
    static readonly UISettings windows = new();

    readonly AppModel model;
    /// <summary>What the pictures were drawn with, so that they are drawn again only for something else.</summary>
    (GraphConfig Graph, GlucoseUnit Unit, bool Pump, bool Dark, double Scale)? drawn;
    MainTask? drawing;
    bool shown;

    internal GuidesPage(Desk desk)
    {
        model = desk.Model;
        InitializeComponent();
        Heading.Text = GuideText.Title;
        Intro.Text = GuideText.Intro;
        ActualThemeChanged += (_, _) => Update();
        // it is in the window by then, whose scale the pictures take
        Loaded += (_, _) => Update();
    }

    public void Shown(string? where)
    {
        if (!shown) model.Changed += Update;
        shown = true;
        Update();
    }

    public void Hidden()
    {
        if (shown) model.Changed -= Update;
        shown = false;
    }

    void Update() => Safely.Show("the guide", Lay, Sections.Children.Clear);

    void Lay()
    {
        if (!shown || XamlRoot is not { } root) return;
        var dark = ActualTheme == ElementTheme.Dark;
        var now = (model.Graph, model.Unit, model.PumpLinked, dark, root.RasterizationScale);
        if (drawn == now) return;
        drawn = now;
        drawing?.Cancel();
        Sections.Children.Clear();
        var pictures = new List<(Guide.Item Item, Image Place)>();
        foreach (var section in Guide.Sections(model.PumpLinked))
        {
            var heading = Kit.Text("KitStrong", GuideText.Section(section.Id));
            AutomationProperties.SetHeadingLevel(heading, AutomationHeadingLevel.Level2);
            var part = new StackPanel { Spacing = 12, Children = { heading } };
            foreach (var item in section.Items) part.Children.Add(Row(item, dark, pictures));
            Sections.Children.Add(part);
        }
        drawing = MainActor.Start(stop => Draw(pictures, stop));
    }

    /// <summary>The page is there at once, and its pictures come from another thread one after the other: there are
    /// about fifty.</summary>
    async Task Draw(List<(Guide.Item Item, Image Place)> pictures, CancellationToken stop)
    {
        if (drawn is not var (graph, unit, _, dark, scale)) return;
        foreach (var (item, place) in pictures)
        {
            SKBitmap Picture() => Guide.Image(item, graph, unit, dark, CardSurface.Guide, scale);
            try
            {
                using var picture = await Task.Run(Picture, stop);
                if (stop.IsCancellationRequested) return;
                (place.Width, place.Height) = (picture.Width / scale, picture.Height / scale);
                place.Source = PictureSource.Of(picture);
                place.Opacity = 1;
            }
            // its place stays empty, with its words beside it; the app goes on, and its alerts with it
            catch (Exception e) when (e is not OperationCanceledException)
            {
                log.Error($"{item.Id}'s example wasn't drawn", e);
            }
        }
    }

    // MARK: one item

    /// <summary>The widest picture beside its sentence (three metrics) with its margin: one column for them all, so
    /// every sentence starts at the same place.</summary>
    static readonly double pictureColumn = Guide.SlotsWidth(3) + 16;

    static SpokenRow Row(Guide.Item item, bool dark, List<(Guide.Item, Image)> pictures)
    {
        var picture = Picture(item, dark, pictures);
        var words = Words(GuideText.Name(item.Id), GuideText.Sentence(item.Id));
        // the graph's picture, and a symbol's row of several, take the whole width
        var above = item.Row || item.Part == Guide.Part.Graph;
        FrameworkElement line;
        if (above)
        {
            var column = new StackPanel { Spacing = 8 };
            column.Children.Add(item.Row ? words : picture);
            column.Children.Add(item.Row ? picture : words);
            line = column;
        }
        else
        {
            Grid.SetColumn(words, 1);
            words.VerticalAlignment = VerticalAlignment.Center;
            line = new Grid
            {
                ColumnSpacing = 16,
                ColumnDefinitions =
                {
                    new() { Width = item.Part.Symbol ? GridLength.Auto : new GridLength(pictureColumn) },
                    new() { Width = new GridLength(1, GridUnitType.Star) },
                },
                Children = { picture, words },
            };
        }
        return new SpokenRow(line, GuideText.Spoken(item.Id));
    }

    static StackPanel Words(string? name, string? sentence)
    {
        var words = new StackPanel { Spacing = 2 };
        if (name != null) words.Children.Add(Wrapping(Kit.Text("KitTitle", name)));
        if (sentence != null) words.Children.Add(Wrapping(Kit.Text(name == null ? "KitTitle" : "KitValue", sentence)));
        return words;
    }

    static TextBlock Wrapping(TextBlock text)
    {
        text.TextWrapping = TextWrapping.Wrap;
        return text;
    }

    /// <summary>The example's place on the overview's own ground, as large as it will be; it fades in when it is drawn.
    /// </summary>
    static Border Picture(Guide.Item item, bool dark, List<(Guide.Item, Image)> pictures)
    {
        const double pad = 8;
        var size = Guide.Size(item);
        var place = new Image { Stretch = Stretch.Fill, Opacity = 0 };
        if (windows.AnimationsEnabled)
            place.OpacityTransition = new ScalarTransition { Duration = TimeSpan.FromMilliseconds(200) };
        pictures.Add((item, place));
        return new Border
        {
            // opaque: the renderer erases around its marks with it
            Background = Guide.Ground(dark).Brush(),
            CornerRadius = new CornerRadius(8),
            Padding = new Thickness(pad),
            Width = size.Width + 2 * pad,
            Height = size.Height + 2 * pad,
            HorizontalAlignment = HorizontalAlignment.Left,
            Child = place,
        };
    }
}
