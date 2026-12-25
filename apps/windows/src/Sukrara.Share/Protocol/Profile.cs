// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>A generated picture's numbers (PROTOCOL-v2 "Profiles"), kept as the received JSON so a newer renderer
/// version is stored and forwarded unchanged. Drawing is the UI's job; v1 normalisation and the editor ops live
/// here.</summary>
public sealed record Avatar
{
    public const int CurrentVersion = 1;
    public const int MaxWireBytes = 512;
    public static readonly ValueList<string> V1Shapes = ["cube", "drop", "dots", "rings", "letter"];
    public const int V1Palettes = 8;

    /// <summary>Canonical JSON (sorted keys) of the avatar object.</summary>
    [JsonInclude] // without a public setter Coding would leave it out, and a stored profile would lose its picture
    public string Json { get; private init; }

    [JsonConstructor]
    Avatar(string json) => Json = json;

    /// <summary>From the wire: any object with a positive integer <c>v</c> whose JSON is at most 512 bytes; null
    /// otherwise.</summary>
    public static Avatar? FromWire(JsonElement? wire)
    {
        if (wire?.AsObject is not { } o || !(Whole(o, "v") > 0)) return null;
        var json = JSONText.Encode(o);
        return Encoding.UTF8.GetByteCount(json) <= MaxWireBytes ? new(json) : null;
    }

    public JsonElement Object => LooseJson.Parse(Json)!.Value;

    public int Version => Whole(Object, "v") ?? 0;

    /// <summary>A version this build can draw and edit.</summary>
    public bool IsKnown => Version is >= 1 and <= CurrentVersion;

    static int? Whole(JsonElement o, string key) => o.Number(key) is { } n ? Text.Fits<int>(n) : null;

    /// <summary>A v1 picture, normalised: colours mod 8, unknown shape → cube, angle mod 360 down to a multiple of 15,
    /// the seed's low 31 bits (contracts/protocol/identity/profile-v1.json).</summary>
    public static Avatar V1(int c, string s, int a, long n) => new(JSONText.Encode(new JsonObject
    {
        ["v"] = 1,
        ["c"] = (c % V1Palettes + V1Palettes) % V1Palettes,
        ["s"] = V1Shapes.Contains(s) ? s : "cube",
        ["a"] = (a % 360 + 360) % 360 / 15 * 15,
        ["n"] = n & 0x7fff_ffff,
    }));

    /// <summary>A new random v1 picture (any shape but <c>letter</c>).</summary>
    public static Avatar Random() => V1(
        System.Random.Shared.Next(V1Palettes), V1Shapes[System.Random.Shared.Next(V1Shapes.Count - 1)],
        System.Random.Shared.Next(24) * 15, System.Random.Shared.NextInt64(1L << 31));

    /// <summary>This picture with one v1 field changed (the editor's shape and colour buttons).</summary>
    public Avatar With(int? colors = null, string? shape = null, int? angle = null, long? seed = null)
    {
        var o = Object;
        return V1(
            colors ?? Whole(o, "c") ?? 0, shape ?? o.String("s") ?? "cube", angle ?? Whole(o, "a") ?? 0,
            seed ?? Whole(o, "n") ?? 0);
    }

    /// <summary>"Turn the colours": the gradient 45° further and the next dots seed.</summary>
    public Avatar Turned() => With(angle: (Whole(Object, "a") ?? 0) + 45, seed: (Whole(Object, "n") ?? 0) + 1L);
}

/// <summary>A person's self-asserted name and picture. Authenticates nothing.</summary>
public sealed record Profile(string Name, Avatar? Avatar)
{
    public const int MaxName = 40;

    /// <summary>From a received <c>{"name","avatar"}</c> object: the name trimmed and cut to 40 (as Android's
    /// <c>Profile.of</c>); a missing name is "". Null when it isn't an object.</summary>
    public static Profile? FromWire(JsonElement? wire) =>
        wire?.AsObject is { } o
            ? new(NormalisedName(o.String("name") ?? "", ""), Avatar.FromWire(o.Get("avatar"))) : null;

    /// <summary>A name as shown: control and format characters removed, trimmed; null when nothing is left, so the caller
    /// shows its generic word (contracts/protocol/identity/profile-v1.json <c>shown</c>; Android
    /// <c>Profile.shownName</c>).</summary>
    public static string? ShownName(string? name)
    {
        var kept = string.Concat((name ?? "").EnumerateRunes().Where(r =>
            Rune.GetUnicodeCategory(r) is not (UnicodeCategory.Control or UnicodeCategory.Format)));
        return kept.Trim() is { Length: > 0 } shown ? shown : null;
    }

    public JsonObject WireObject() => new()
    {
        ["name"] = Name,
        ["avatar"] = Avatar is { } a ? JsonNode.Parse(a.Json) : null,
    };

    /// <summary>A typed name trimmed and cut to 40 UTF-16 units (as Android's <c>take</c>), whole characters only; a blank
    /// one keeps <paramref name="previous"/>.</summary>
    public static string NormalisedName(string typed, string previous)
    {
        var name = typed.Trim() is { Length: > 0 } t ? t : previous;
        var end = 0;
        while (end < name.Length && end + StringInfo.GetNextTextElementLength(name, end) is var next && next <= MaxName)
            end = next;
        return name[..end];
    }
}
