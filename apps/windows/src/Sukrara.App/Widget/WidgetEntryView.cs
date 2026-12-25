// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The three widget kinds and the registered card surface each one draws (contracts/graph/surfaces/surfaces.json).
/// Their names are what the board calls them, in the manifest and for a widget somebody has: they never change.</summary>
enum WidgetKind { Value, Graph, Combined }

static class WidgetKinds
{
    extension(WidgetKind kind)
    {
        public CardSurface Surface => kind switch
        {
            WidgetKind.Value => CardSurface.WidgetValue,
            WidgetKind.Graph => CardSurface.WidgetGraph,
            _ => CardSurface.WidgetCombined,
        };
    }
}

/// <summary>One widget's card (WidgetEntryView.swift): the picture of its kind's surface, drawn by the one renderer on the card's
/// own opaque background, light and dark (the board takes the one of its theme), and under it when its reading is from.
/// Narrator reads the card's sentence and chart summary (<c>GlucoseCard.AccessibilityLabel</c>). A click opens the
/// panel.</summary>
static class WidgetEntryView
{
    /// <summary>The verb of a click (<see cref="WidgetsOnBoard.Clicked"/>).</summary>
    public const string Open = "open";

    /// <summary>px per point: sharp on every screen the board is shown on.</summary>
    const double Scale = 2;
    /// <summary>The round corners of the picture's background (px at 100 %).</summary>
    const float Corner = 8;

    /// <summary>The card of <paramref name="entry"/>; null = the board is closed, or Sukrara hasn't said anything yet: no
    /// number.</summary>
    public static WidgetCard Card(WidgetKind kind, WidgetSize size, SnapshotEntry? entry)
    {
        var words = new WidgetWords();
        if (entry is null) return Words(null, words.Resting, words);
        if (entry is not { Snapshot: { } snapshot, Data: { } data })
            // no snapshot (the app isn't running or set up, or speaks another format): no number at all, and where to go
            return Words(words.NoData, (words.OpenApp, null), words);
        // nothing to draw yet: why, and where to go, instead of a bare "No readings yet" (#72)
        if (snapshot.Reason is { } reason && GlucoseCard.Face(data, snapshot.Unit, surface: kind.Surface).State == LookState.None)
            return Words(words.NoData, words.Reason(reason), words);
        return new WidgetCard(Picture, JsonSerializer.Serialize(new Dictionary<string, string>
        {
            ["light"] = Drawn(kind, size, snapshot, data, dark: false),
            ["dark"] = Drawn(kind, size, snapshot, data, dark: true),
            ["width"] = $"{size.Picture.Width:0}px",
            ["height"] = $"{size.Picture.Height:0}px",
            ["spoken"] = GlucoseCard.AccessibilityLabel(data, snapshot.Unit, surface: kind.Surface, snapshot.Config),
            // written as whoever sees it tomorrow has to read it: with its day
            ["from"] = data.Latest is { } latest
                ? words.LastReading(Freshness.TimeText(latest.T, Math.Max(data.Now, latest.T + 13 * 3600))) : "",
            ["click"] = words.Click,
        }));
    }

    static WidgetCard Words(string? noData, (string Title, string? Next) says, WidgetWords words) =>
        new(Text, JsonSerializer.Serialize(new Dictionary<string, string>
        {
            ["noData"] = noData ?? "",
            ["title"] = says.Title,
            ["next"] = says.Next ?? "",
            ["click"] = words.Click,
        }));

    /// <summary>The picture as the address of an image: the board gets it with the card, no file and no server.</summary>
    static string Drawn(WidgetKind kind, WidgetSize size, WidgetSnapshot snapshot, CardData data, bool dark)
    {
        // the room for what the card draws past its edges is inside the board's margins
        const double Room = GlucoseCard.OverflowRoom;
        var card = new Size(size.Picture.Width - 2 * Room, size.Picture.Height - 2 * Room);
        using var drawn = GlucoseCard.WidgetImage(
            kind.Surface, card, snapshot.Config, data, snapshot.Unit, dark, tinted: false, Scale, overflow: Room);
        using var rounded = new SKBitmap(drawn.Info);
        using (var canvas = new SKCanvas(rounded))
        {
            canvas.Clear(SKColors.Transparent);
            var edge = new SKRect(0, 0, drawn.Width, drawn.Height);
            var corner = (float)(Corner * Scale);
            canvas.ClipRoundRect(new SKRoundRect(edge, corner, corner), antialias: true);
            canvas.DrawBitmap(drawn, 0, 0, SKSamplingOptions.Default);
        }
        using var png = rounded.Encode(SKEncodedImageFormat.Png, 100);
        return "data:image/png;base64," + Convert.ToBase64String(png.AsSpan());
    }

    // The two layouts (Adaptive Cards 1.6, docs/66 "The Widgets board"). `$host` is the board's own; the rest is in the data.

    const string Picture = """
        {
          "type": "AdaptiveCard",
          "$schema": "https://adaptivecards.io/schemas/adaptive-card.json",
          "version": "1.6",
          "body": [
            {
              "type": "Image", "$when": "${$host.hostTheme==\"dark\"}", "url": "${dark}", "altText": "${spoken}",
              "width": "${width}", "height": "${height}"
            },
            {
              "type": "Image", "$when": "${$host.hostTheme!=\"dark\"}", "url": "${light}", "altText": "${spoken}",
              "width": "${width}", "height": "${height}"
            },
            { "type": "TextBlock", "text": "${from}", "size": "small", "isSubtle": true, "wrap": true, "spacing": "small" }
          ],
          "selectAction": { "type": "Action.Execute", "verb": "open", "title": "${click}" }
        }
        """;

    const string Text = """
        {
          "type": "AdaptiveCard",
          "$schema": "https://adaptivecards.io/schemas/adaptive-card.json",
          "version": "1.6",
          "body": [
            { "type": "TextBlock", "text": "${noData}", "size": "small", "isSubtle": true, "wrap": true },
            { "type": "TextBlock", "text": "${title}", "size": "medium", "weight": "bolder", "wrap": true },
            { "type": "TextBlock", "text": "${next}", "isSubtle": true, "wrap": true, "spacing": "small" }
          ],
          "selectAction": { "type": "Action.Execute", "verb": "open", "title": "${click}" }
        }
        """;
}
