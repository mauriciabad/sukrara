// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>What the reservoir's or the battery's time left says (<c>pump.reservoirFormat</c>,
/// <c>pump.batteryFormat</c>, options <c>pumpBadges</c>; docs/50 "Badges and parts"): the amount and the time left (the
/// amount first, the default), both with the time first, the amount, or the time left. One with only one of them says
/// that one whatever the format.</summary>
public enum BadgeFormat { Both, TimeFirst, Units, Time }

public static class BadgeFormats
{
    public static string Raw(this BadgeFormat f) => f.RawValue;
    public static BadgeFormat? Of(string? raw) => BadgeFormat.FromRawValue(raw);

    /// <summary>A stored name; unknown = <see cref="BadgeFormat.Both"/> (<c>BadgeFormat(stored:)</c>).</summary>
    public static BadgeFormat Stored(string? raw) => Of(raw) ?? BadgeFormat.Both;

    /// <summary>The badge's text from its <paramref name="amount"/> and <paramref name="time"/> (either may be
    /// missing). </summary>
    internal static string Text(this BadgeFormat f, string? amount, string? time)
    {
        string?[] parts = f switch
        {
            BadgeFormat.Units => [amount ?? time],
            BadgeFormat.Time => [time ?? amount],
            BadgeFormat.TimeFirst => [time, amount],
            _ => [amount, time],
        };
        return string.Join(" · ", parts.Where(p => p != null));
    }
}

/// <summary>Everything the pump's settings decide (contracts/settings/settings.json <c>pump.*</c>): the shape's body,
/// how the rate counts (automatic corrections, the time averaged), its scale, what the reservoir's and the battery's
/// time left say, her names for the modes, the statuses on the line and which of them shade the graph.
/// <c>GraphConfig.Pump</c> carries it to every card's style and to the pump logic (<see cref="Params"/>).</summary>
public sealed record PumpLook
{
    public PumpShapeKind Shape { get; init; } = PumpShapeKind.Drop;
    /// <summary><i>Automatic corrections</i> counted in the rate and her usual (<c>pump.rateCorrections</c>).</summary>
    public bool Corrections { get; init; } = true;
    /// <summary><i>Time averaged</i>, minutes (<c>pump.rateWindow</c>).</summary>
    public int WindowMin { get; init; } = 30;
    /// <summary><i>Scale</i>: what the darkest colour and the longest tip mean (<c>pump.scaleAuto</c> and its six
    /// values).</summary>
    public PumpScale Scale { get; init; } = new();
    /// <summary>What the reservoir's and the battery's time left say (<c>pump.reservoirFormat</c>,
    /// <c>pump.batteryFormat</c>).</summary>
    public BadgeFormat Reservoir { get; init; } = BadgeFormat.Both;
    public BadgeFormat Battery { get; init; } = BadgeFormat.Both;
    /// <summary>Her names for the modes (<c>pump.modeNames</c>), by the slot's kind.</summary>
    public ValueMap<OverrideKind, string> ModeNames { get; init; } = ValueMap<OverrideKind, string>.Empty;
    /// <summary>The statuses on the pump status line (<c>pump.lineKinds</c>); insulin stopped always is.</summary>
    public ValueSet<FloorKind> Line { get; init; } = LineDefaults;
    /// <summary>Those that also shade the graph while they're on the line (<c>pump.bands</c>); insulin stopped always
    /// does.</summary>
    public ValueSet<FloorKind> Bands { get; init; } = PumpBands.Defaults;
    /// <summary>The statuses that show beside the glucose while they last (<c>pump.statusMetrics</c>); insulin stopped
    /// always does.</summary>
    public ValueSet<OverrideKind> Statuses { get; init; } = AllStatuses;

    /// <summary>The pump logic's settings: the rate's window, corrections, the scale; the day starts at
    /// <paramref name="dayStartMin"/>; <paramref name="zone"/> null = this PC's.</summary>
    public PumpParams Params(int dayStartMin, TimeZoneInfo? zone = null) => new()
    {
        WindowMin = WindowMin,
        Corrections = Corrections,
        Scale = Scale,
        DayStartMin = dayStartMin,
        Zone = zone ?? TimeZoneInfo.Local,
    };

    /// <summary>The line's statuses in the page's order (schema options <c>pumpLine</c>).</summary>
    public static IReadOnlyList<FloorKind> LineOptions { get; } =
    [
        FloorKind.Paused, FloorKind.Limited, FloorKind.Manual, FloorKind.Less, FloorKind.More, FloorKind.Sleep,
        FloorKind.Holding,
    ];

    /// <summary>The line as it starts: all but <i>Basal at 0</i>, which an automatic pump does all day.</summary>
    public static ValueSet<FloorKind> LineDefaults { get; } =
        [.. LineOptions.Where(k => k != FloorKind.Holding), FloorKind.Stopped];

    /// <summary>The statuses she can show or hide beside the glucose, in the page's order (schema options
    /// <c>pumpMetric</c>; the Mac's <c>PumpLook.statuses</c>).</summary>
    public static IReadOnlyList<OverrideKind> StatusOptions { get; } =
    [
        OverrideKind.Paused, OverrideKind.Limited, OverrideKind.Manual, OverrideKind.Less, OverrideKind.Bolus,
        OverrideKind.Extended, OverrideKind.More, OverrideKind.Sleep,
    ];

    static readonly ValueSet<OverrideKind> AllStatuses = StatusOptions.ToValueSet();

    static HashSet<string> Ids(string text) =>
        [.. text.Split(',', StringSplitOptions.RemoveEmptyEntries).Select(x => x.Trim())];

    /// <summary><c>pump.statusMetrics</c> as kinds; an unknown id is left out.</summary>
    public static ValueSet<OverrideKind> StatusesOf(string text)
    {
        var ids = Ids(text);
        return StatusOptions.Where(k => ids.Contains(k.RawValue)).ToValueSet();
    }

    public static string StatusesText(IReadOnlySet<OverrideKind> on) =>
        string.Join(",", StatusOptions.Where(on.Contains).Select(k => k.RawValue));

    /// <summary>The modes she can rename (schema options <c>pumpMode</c>), by their stored id, in order.</summary>
    public static IReadOnlyList<(string Id, OverrideKind Kind)> Modes { get; } =
        [("less", OverrideKind.Less), ("more", OverrideKind.More), ("sleep", OverrideKind.Sleep)];

    /// <summary>A stored list (<c>holding,paused</c>) as the line's kinds, insulin stopped always among them; an
    /// unknown id is left out.</summary>
    public static ValueSet<FloorKind> Kinds(string text)
    {
        var ids = Ids(text);
        return [.. LineOptions.Where(k => ids.Contains(k.Raw())), FloorKind.Stopped];
    }

    /// <summary>The bands as stored (schema options <c>pumpBand</c>).</summary>
    public static IReadOnlyList<FloorKind> BandOptions { get; } =
    [
        FloorKind.Less, FloorKind.More, FloorKind.Paused, FloorKind.Limited, FloorKind.Manual, FloorKind.Sleep,
        FloorKind.Holding,
    ];

    /// <summary>The line's kinds as stored, in the options' order (insulin stopped isn't stored).</summary>
    public static string KindsText(IReadOnlySet<FloorKind> kinds) =>
        string.Join(",", LineOptions.Where(kinds.Contains).Select(k => k.Raw()));

    /// <summary>The renderer's bands as stored.</summary>
    public static string BandsText(IReadOnlySet<FloorKind> bands) =>
        string.Join(",", BandOptions.Where(bands.Contains).Select(k => k.Raw()));

    /// <summary>Whether <paramref name="text"/> can be a mode's name: it has a letter. "120" or "5.5" beside the
    /// glucose reads as a glucose, a goal or insulin.</summary>
    public static bool IsModeName(string text) => text.EnumerateRunes().Any(Rune.IsLetter);

    /// <summary><c>pump.modeNames</c> (<c>{"less":"Gym"}</c>) as names by kind; what is no name
    /// (<see cref="IsModeName"/>) and unknown modes are left out.</summary>
    public static ValueMap<OverrideKind, string> ModeNamesOf(string text)
    {
        var names = new Dictionary<OverrideKind, string>();
        try
        {
            using var doc = JsonDocument.Parse(text);
            if (doc.RootElement.ValueKind != JsonValueKind.Object) return names.ToValueMap();
            foreach (var (id, kind) in Modes)
            {
                if (!doc.RootElement.TryGetProperty(id, out var v) || v.ValueKind != JsonValueKind.String) continue;
                var name = v.GetString()!.Trim();
                if (IsModeName(name)) names[kind] = name;
            }
        }
        catch (JsonException) { }
        return names.ToValueMap();
    }

    static readonly JsonSerializerOptions plain = new() { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    /// <summary>Names by kind as stored, in the options' order; "" = none.</summary>
    public static string ModeNamesText(IReadOnlyDictionary<OverrideKind, string> names)
    {
        var o = new SortedDictionary<string, string>(StringComparer.Ordinal);
        foreach (var (id, kind) in Modes)
            if (names.GetValueOrDefault(kind)?.Trim() is { } n && IsModeName(n)) o[id] = n;
        return o.Count == 0 ? "" : JsonSerializer.Serialize(o, plain);
    }

    /// <summary>Whether <paramref name="m"/> draws any kind's mute line (Settings › Pump's <i>Mute
    /// lines</i>).</summary>
    public static bool MuteLines(MarkShow m) => MarkShow.Kinds.Any(k => m.Has(k, MarkShow.Line));

    /// <summary><paramref name="m"/> with every kind's mute line as a pump user's (<paramref name="pump"/>: off) or as
    /// Sukrara starts them: the pump defaults (<i>Do you use an insulin pump?</i>, the Pump page's switch).</summary>
    public static MarkShow Marks(MarkShow m, bool pump) =>
        MarkShow.Kinds.Where(k => MarkShow.Parts(k).Contains(MarkShow.Line)).Aggregate(
            m, (x, k) => x.With(k, MarkShow.Line, !pump && MarkShow.Defaults.Has(k, MarkShow.Line)));
}
