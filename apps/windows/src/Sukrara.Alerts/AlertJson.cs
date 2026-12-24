// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>What the alerts keep, as the Mac writes it (Swift's <c>Codable</c> with <c>.secondsSince1970</c> and
/// <c>.sortedKeys</c>): the same keys and shapes, a value of none left out. As there, a missing key, an unknown name or
/// a value of another kind fails the whole read, and the caller starts fresh: alerts on, nothing muted.</summary>
public static class AlertJson
{
    public static readonly JsonSerializerOptions Options = Own();

    static JsonSerializerOptions Own()
    {
        var o = new JsonSerializerOptions(Coding.Options);
        // before the general ones, which have a form of their own for a map by an enum: the first that can, does
        o.Converters.Insert(0, new EpochSecondsJson());
        o.Converters.Insert(1, new GroupMapJson());
        return o;
    }

    static readonly JsonWriterOptions plain = new() { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    public static byte[] Encode<T>(T value) => Canonical(JsonSerializer.SerializeToNode(value, Options));

    /// <summary>Null when unreadable, whatever is wrong with it (Swift's <c>try?</c>).</summary>
    public static T? Decode<T>(ReadOnlySpan<byte> json) where T : class
    {
        try
        {
            using var doc = Parse(json);
            return HasNullItem(doc.RootElement) ? null : doc.RootElement.Deserialize<T>(Options);
        }
        catch (Exception)
        {
            return null;
        }
    }

    /// <summary>A null in a list, which the serializer would take for an item.</summary>
    static bool HasNullItem(JsonElement e) => e.ValueKind switch
    {
        JsonValueKind.Array => e.EnumerateArray().Any(x => x.ValueKind == JsonValueKind.Null || HasNullItem(x)),
        JsonValueKind.Object => e.EnumerateObject().Any(p => HasNullItem(p.Value)),
        _ => false,
    };

    /// <summary>Canonical JSON: every object's keys sorted, slashes as they are.</summary>
    internal static byte[] Canonical(JsonNode? node)
    {
        using var bytes = new MemoryStream();
        using (var w = new Utf8JsonWriter(bytes, plain)) Write(w, node);
        return bytes.ToArray();
    }

    static void Write(Utf8JsonWriter w, JsonNode? node)
    {
        switch (node)
        {
            case JsonObject o:
                w.WriteStartObject();
                foreach (var (key, value) in o.OrderBy(p => p.Key, StringComparer.Ordinal))
                {
                    w.WritePropertyName(key);
                    Write(w, value);
                }
                w.WriteEndObject();
                break;
            case JsonArray a:
                w.WriteStartArray();
                foreach (var x in a) Write(w, x);
                w.WriteEndArray();
                break;
            case null: w.WriteNullValue(); break;
            default: node.WriteTo(w); break;
        }
    }

    /// <summary>JSON in UTF-8, also with the mark a Windows editor puts before it.</summary>
    internal static JsonDocument Parse(ReadOnlySpan<byte> json) =>
        JsonDocument.Parse(
            (json.StartsWith(Encoding.UTF8.Preamble) ? json[Encoding.UTF8.Preamble.Length..] : json).ToArray(),
            new JsonDocumentOptions { MaxDepth = 512 });
}

/// <summary>A moment as seconds since 1970, to the tick (a <c>double</c> of today loses some, and a kept moment must be
/// the same one again). One beyond what a <see cref="DateTimeOffset"/> holds is its nearest.</summary>
public sealed class EpochSecondsJson : JsonConverter<DateTimeOffset>
{
    public override DateTimeOffset Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        if (reader.TokenType != JsonTokenType.Number) throw new JsonException("not a time");
        if (reader.TryGetDecimal(out var s) && s is > -62_000_000_000m and < 253_000_000_000m)
            return DateTimeOffset.UnixEpoch.AddTicks((long)decimal.Round(s * TimeSpan.TicksPerSecond));
        var far = reader.GetDouble();
        return double.IsFinite(far) ? DateTimeOffset.UnixEpoch.Adding(far) : throw new JsonException("not a time");
    }

    public override void Write(Utf8JsonWriter writer, DateTimeOffset value, JsonSerializerOptions options) =>
        writer.WriteNumberValue((decimal)(value.UtcTicks - DateTimeOffset.UnixEpoch.Ticks) / TimeSpan.TicksPerSecond);
}

/// <summary>A map by alert group, as Swift writes one whose keys aren't strings: <c>["level", {…}, "rate", {…}]</c>.
/// </summary>
sealed class GroupMapJson : JsonConverterFactory
{
    public override bool CanConvert(Type type) =>
        type.IsGenericType && type.GetGenericTypeDefinition() == typeof(ValueMap<,>)
        && type.GetGenericArguments()[0] == typeof(AlertGroup);

    public override JsonConverter CreateConverter(Type type, JsonSerializerOptions options) =>
        (JsonConverter)Activator.CreateInstance(typeof(Of<>).MakeGenericType(type.GetGenericArguments()[1]))!;

    sealed class Of<V> : JsonConverter<ValueMap<AlertGroup, V>> where V : class
    {
        public override ValueMap<AlertGroup, V> Read(
            ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
        {
            if (reader.TokenType != JsonTokenType.StartArray) throw new JsonException("not a map");
            var all = ValueMap<AlertGroup, V>.Empty;
            while (reader.Read() && reader.TokenType != JsonTokenType.EndArray)
            {
                var g = JsonSerializer.Deserialize<AlertGroup>(ref reader, options);
                if (!reader.Read() || JsonSerializer.Deserialize<V>(ref reader, options) is not { } v)
                    throw new JsonException("a key alone");
                all = all.With(g, v);
            }
            return all;
        }

        public override void Write(Utf8JsonWriter writer, ValueMap<AlertGroup, V> value, JsonSerializerOptions options)
        {
            writer.WriteStartArray();
            foreach (var (g, x) in value.OrderBy(p => p.Key))
            {
                writer.WriteStringValue(g.RawValue);
                JsonSerializer.Serialize(writer, x, options);
            }
            writer.WriteEndArray();
        }
    }
}
