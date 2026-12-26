// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;

namespace Sukrara.Core;

/// <summary>The settings the wearer's phone mirrors to followers (PROTOCOL-v2 "Settings":
/// <c>{"graph":{…},"alerts":{…}}</c>), addressed by schema id through the entry's <c>Wire</c> path. A follower in
/// "Settings from: Wearer" shows these values read-only; an id that isn't mirrored or wasn't sent reads as null (the
/// follower's own value applies).</summary>
public sealed class WearerSettings : IEquatable<WearerSettings>
{
    /// <summary>The wearer's name for "From &lt;wearer&gt;".</summary>
    public string? Wearer { get; }
    readonly JsonElement root;

    WearerSettings(JsonElement root, string? wearer)
    {
        this.root = root;
        Wearer = wearer;
    }

    /// <summary>The settings of <paramref name="json"/>; null when it isn't an object (the Mac's failing <c>init</c>).
    /// </summary>
    public static WearerSettings? Of(string json, string? wearer)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            return doc.RootElement.ValueKind == JsonValueKind.Object ? new(doc.RootElement.Clone(), wearer) : null;
        }
        catch (JsonException) { return null; }
    }

    /// <summary>The mirrored number for a schema id (<c>graph.band.low</c>), coerced to its format;
    /// <paramref name="kind"/> fills <c>{kind}</c>.</summary>
    public double? Number(string id, string? kind = null)
    {
        if (Mirrored(id, kind) is not { } m || m.Value.ValueKind != JsonValueKind.Number) return null;
        var v = m.Value.GetDouble();
        // a time of day is a minute of it, or not sent: as this app reads its own (`AlertSettings`)
        if (m.Info.Type == "time") return v is >= 0 and < 1440 ? v : null;
        return m.Info.Number is { } n && SettingsSpec.Numbers.TryGetValue(n, out var format) ? format.Coerce(v) : v;
    }

    /// <summary>The mirrored bool for a schema id (<c>alerts.kind.on</c> with a kind, <c>graph.side</c>).</summary>
    public bool? Bool(string id, string? kind = null) =>
        Mirrored(id, kind) is { Value.ValueKind: JsonValueKind.True or JsonValueKind.False } m ? m.Value.GetBoolean() : null;

    /// <summary>The mirrored text for a schema id (<c>graph.slots</c>, <c>graph.ringOrder</c>, <c>graph.lastElse</c> …:
    /// the wire spellings).</summary>
    public string? String(string id) =>
        Mirrored(id, null) is { Value.ValueKind: JsonValueKind.String } m ? m.Value.GetString() : null;

    /// <summary>Only what the schema mirrors: a row's <c>MirrorExcept</c> kinds (no data) read as null even when a
    /// wearer sent them.</summary>
    (SettingInfo Info, JsonElement Value)? Mirrored(string id, string? kind)
    {
        if (SettingsSpec.Settings.FirstOrDefault(s => s.Id == id) is not { Wire: { } wire } info || !info.Mirrors(kind))
            return null;
        var node = root;
        foreach (var part in wire.Replace("{kind}", kind ?? "").Split('.', StringSplitOptions.RemoveEmptyEntries))
            if (node.ValueKind != JsonValueKind.Object || !node.TryGetProperty(part, out node)) return null;
        return (info, node);
    }

    public bool Equals(WearerSettings? other) =>
        other is not null && Wearer == other.Wearer && JsonElement.DeepEquals(root, other.root);

    public override bool Equals(object? obj) => Equals(obj as WearerSettings);
    public override int GetHashCode() => HashCode.Combine(Wearer, root.EnumerateObject().Count());
    public static bool operator ==(WearerSettings? a, WearerSettings? b) => Equals(a, b);
    public static bool operator !=(WearerSettings? a, WearerSettings? b) => !(a == b);
}
