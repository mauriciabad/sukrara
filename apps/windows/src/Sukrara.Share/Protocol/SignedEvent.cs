// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>A NIP-01 event as it travels (relays, Bluetooth). Engines and stores pass these, never the library's types.
/// Nothing here is verified: <see cref="NostrCrypto.Verify"/> decides that.</summary>
[JsonConverter(typeof(SignedEventJson))]
public sealed record SignedEvent(
    string Id, string Pubkey, int CreatedAt, ushort Kind, ValueList<ValueList<string>> Tags, string Content, string Sig)
{
    /// <summary>The first value of the first tag named <paramref name="name"/>.</summary>
    public string? Tag(string name) => Tags.FirstOrDefault(t => t.Count > 1 && t[0] == name)?[1];

    /// <summary>NIP-40 expiration (unix s), null = none or unreadable.</summary>
    public int? Expiration => Tag("expiration") is { } t ? Text.Whole(t) : null;

    public bool IsExpired(int now) => Expiration <= now;

    /// <summary>Null when <paramref name="json"/> isn't an event.</summary>
    public static SignedEvent? Decode(string json) => LooseJson.Parse(json) is { } e ? Decode(e) : null;

    /// <summary>Null when <paramref name="e"/> isn't an event: every field there, each of its kind.</summary>
    internal static SignedEvent? Decode(JsonElement e) =>
        e.String("id") is { } id && e.String("pubkey") is { } pubkey && e.String("content") is { } content
        && e.String("sig") is { } sig && e.Number("created_at") is { } at && Text.Fits<int>(at) is { } createdAt
        && e.Number("kind") is { } k && Text.Fits<ushort>(k) is { } kind && e.List("tags") is { } list
        && All(list, t => t.AsList is { } tag ? All(tag, x => x.AsString) : null) is { } tags
            ? new(id, pubkey, createdAt, kind, tags, content, sig) : null;

    /// <summary>Every item read by <paramref name="read"/>; null when one isn't of that kind.</summary>
    static ValueList<T>? All<T>(ValueList<JsonElement> items, Func<JsonElement, T?> read) where T : class
    {
        var all = items.Select(read).ToArray();
        return all.Contains(null) ? null : [.. all.OfType<T>()];
    }

    public string Json() => JSONText.Write(Write);

    internal void Write(Utf8JsonWriter w)
    {
        // sorted by key, as JSONText
        w.WriteStartObject();
        w.WriteString("content", Content);
        w.WriteNumber("created_at", CreatedAt);
        w.WriteString("id", Id);
        w.WriteNumber("kind", Kind);
        w.WriteString("pubkey", Pubkey);
        w.WriteString("sig", Sig);
        w.WriteStartArray("tags");
        foreach (var tag in Tags)
        {
            w.WriteStartArray();
            foreach (var x in tag) w.WriteStringValue(x);
            w.WriteEndArray();
        }
        w.WriteEndArray();
        w.WriteEndObject();
    }
}

/// <summary>An event in a file has the shape it has on the wire.</summary>
sealed class SignedEventJson : JsonConverter<SignedEvent>
{
    public override SignedEvent Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        using var doc = JsonDocument.ParseValue(ref reader);
        return SignedEvent.Decode(doc.RootElement) ?? throw new JsonException("not an event");
    }

    public override void Write(Utf8JsonWriter writer, SignedEvent value, JsonSerializerOptions options) =>
        value.Write(writer);
}

/// <summary>A secret key in hex. Never printed: its text is redacted so it can't reach a log, an exception or a test's
/// output by accident.</summary>
[JsonConverter(typeof(SecretKeyHexJson))]
public sealed class SecretKeyHex : IEquatable<SecretKeyHex>
{
    public string Hex { get; }

    SecretKeyHex(string hex) => Hex = hex;

    /// <summary>Null unless <paramref name="hex"/> is 64 lowercase hex digits.</summary>
    public static SecretKeyHex? Of(string hex) => Share.Hex.IsKey(hex) ? new(hex) : null;

    internal static SecretKeyHex Unchecked(string hex) => new(hex);

    public bool Equals(SecretKeyHex? other) => other?.Hex == Hex;
    public override bool Equals(object? obj) => Equals(obj as SecretKeyHex);
    public override int GetHashCode() => Hex.GetHashCode(StringComparison.Ordinal);
    public static bool operator ==(SecretKeyHex? a, SecretKeyHex? b) => Equals(a, b);
    public static bool operator !=(SecretKeyHex? a, SecretKeyHex? b) => !(a == b);
    public override string ToString() => "SecretKeyHex(***)";
}

/// <summary>For the encrypted follower state alone.</summary>
sealed class SecretKeyHexJson : JsonConverter<SecretKeyHex>
{
    public override SecretKeyHex Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
        reader.TokenType == JsonTokenType.String && SecretKeyHex.Of(reader.GetString()!) is { } key
            ? key : throw new JsonException("not a key");

    public override void Write(Utf8JsonWriter writer, SecretKeyHex value, JsonSerializerOptions options) =>
        writer.WriteStringValue(value.Hex);
}
