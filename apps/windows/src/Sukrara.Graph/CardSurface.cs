// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.Graph;

// The surfaces that show the card (contracts/graph/surfaces/surfaces.json) and what one draw laid out
// (CardSurface.swift).

/// <summary>Which part of a card one <c>GlucoseCard.Draw</c> call paints (CardPart in GlucoseCard.kt): a surface that
/// puts parts of the card in boxes of its own draws each part with the SAME whole-card style, so the decisions that
/// depend on the whole card are still made once, in <c>GlucoseCard</c>. <c>Header</c> = value + slots, <c>Value</c> =
/// the value alone, <c>Slots</c> = the slots alone, <c>Graph</c> = the chart alone.</summary>
public enum CardPart { All, Header, Value, Slots, Graph }

/// <summary>Every place on the PC that shows the card or its value: the registry of
/// contracts/graph/surfaces/surfaces.json (<c>windows</c>), under the Mac's names. A card surface draws only through
/// <c>GlucoseCard.Draw</c> / <c>Image</c> and names itself; a glyph surface (the tray icon) takes its value from
/// <c>GlucoseCard.Face</c>. tools/check (card-surface, card-api) and the layout tests enforce it.</summary>
public enum CardSurface
{
    /// <summary>The panel that opens from the tray icon (the Mac's menu bar panel).</summary>
    [Raw("menubar-card")] MenubarCard,
    /// <summary>The tray icon and its tooltip (the Mac's menu bar title).</summary>
    [Raw("menubar-title")] MenubarTitle,
    [Raw("widget-value")] WidgetValue,
    [Raw("widget-graph")] WidgetGraph,
    [Raw("widget-combined")] WidgetCombined,
    /// <summary>An alert notification's body (#195): the newest reading's value and arrow, its time once
    /// late.</summary>
    [Raw("alert-notification")] AlertNotification,
    /// <summary>Settings › Readings › Trend arrow's live preview (#204): the newest value and its arrow as the card
    /// shows them.</summary>
    [Raw("trend-preview")] TrendPreview,
    /// <summary>The card guide (#303): each mark's example as the card draws it, one part per picture (<c>Guide</c>).
    /// </summary>
    [Raw("guide")] Guide,
    /// <summary>The settings pages' preview (#315): the example day, or the person's own card, with their settings
    /// (<c>ExampleCard</c>).</summary>
    [Raw("settings-example")] SettingsExample,
    /// <summary>Snapshots and tests that draw the card outside any registered surface.</summary>
    [Raw("test")] Test,
}

/// <summary>What one <c>GlucoseCard.Draw</c> call laid out (CardLayout in CardSurface.kt): every element, its box (in
/// the call's own coordinates) and what it shows. Read by the layout tests; ignored by the app.</summary>
sealed class CardLayout(CardSurface surface, CardPart part, CardStyle style, double w, double h, double d)
{
    public sealed record El(string Name, Rect? Box, string Info);

    public CardSurface Surface => surface;
    public CardPart Part => part;
    public CardStyle Style => style;
    public double W => w;
    public double H => h;
    public double D => d;
    public List<El> Elements { get; } = [];

    public void Add(string name, Rect? box = null, string info = "") => Elements.Add(new El(name, box, info));
    public El? First(string name) => Elements.Find(e => e.Name == name);
    public List<El> All(string name) => Elements.FindAll(e => e.Name == name);

    /// <summary><paramref name="px"/> in dp to the nearest 0.5, as the report writes it on both platforms ("33.5",
    /// "40"). </summary>
    public static string Dp(double px, double d) =>
        (Num.Rounded(px / d * 2) / 2).ToString("0.#", CultureInfo.InvariantCulture);
}

/// <summary>Where the sensor's time left goes on a card (<c>GlucoseCard.SensorSpot</c>; SensorSpot in GlucoseCard.kt).
/// </summary>
enum SensorSpot { Graph, None }

/// <summary>One placement's own choices over the app's graph settings (a widget's own options); null = follow the app.
/// </summary>
/// <param name="Slots">Its own <i>Metrics shown</i>: at most this many beside the glucose, temporary ones included (0 =
/// none).</param>
public sealed record PlaceOverrides(
    int? Hours = null, int? Slots = null, TirRange? RingRange = null, bool? Side = null, bool? Sensor = null);

/// <summary>What each surface shows (Swift keeps these in <c>CardSurface</c>).</summary>
public static class CardSurfaces
{
    public static string Raw(this CardSurface s) => s.RawValue;
    public static CardSurface? Of(string? raw) => CardSurface.FromRawValue(raw);

    internal static bool Glyph(this CardSurface s) =>
        s is CardSurface.MenubarTitle or CardSurface.AlertNotification or CardSurface.TrendPreview;

    /// <summary>What this surface's card shows with the app's graph settings <paramref name="cfg"/> and the placement's
    /// <paramref name="overrides"/>; <paramref name="sensor"/> = the sensor's state. The ONE place a surface's style is
    /// decided: the app, the widget and the layout tests ask it, so the tests render exactly what the surfaces show. A
    /// glyph surface has no card (its text is <c>GlucoseCard.Face</c>). <paramref name="words"/> = the language the
    /// card draws in (the app and the widget: the person's; the tests: each case's; null = English).</summary>
    internal static CardStyle Style(
        this CardSurface surface, GraphConfig cfg, PlaceOverrides? overrides, SensorInfo? sensor, CardPause? pause = null,
        PumpCard? pump = null, CardWords? words = null)
    {
        var o = overrides ?? new PlaceOverrides();
        var g = cfg.GraphStyle(o.Hours) with { Side = o.Side ?? cfg.Side };
        var rc = cfg with { RingRange = o.RingRange ?? cfg.RingRange, SensorTime = o.Sensor ?? cfg.SensorTime };
        var st = surface switch
        {
            CardSurface.WidgetValue => rc.CardStyle(null),
            CardSurface.WidgetGraph =>
                new CardStyle { Graph = g, Rings = [], Value = false, SensorTime = rc.SensorTime, Bands = cfg.Bands },
            CardSurface.WidgetCombined => rc.CardStyle(g),
            _ => cfg.CardStyle(cfg.GraphStyle()),
        };
        if (o.Slots is { } n) st = st with { MaxSlots = Math.Max(0, Math.Min(Slots.MaxCount, n)) };
        return (st with { Sensor = sensor, Pause = pause, Pump = pump, Arrows = cfg.DrawnArrows })
            .Speaking(words ?? CardWords.En);
    }
}
