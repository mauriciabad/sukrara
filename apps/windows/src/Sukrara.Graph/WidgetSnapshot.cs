// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.Json.Serialization.Metadata;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>What the app hands the widget through a file of its own: the card's whole input, so the widget draws
/// exactly what the app's card shows. Versioned: a snapshot of another version reads as none (the widget then shows its
/// "open Sukrara" state, never a guessed value), and the app rewrites it on its next reading. It lives with the
/// renderer (not Sukrara.Core) because it carries the card's types.</summary>
public sealed record WidgetSnapshot
{
    /// <summary>The format this build writes and reads (2: with the no-data reason; 4: the wearer's reason says which
    /// side is quiet, #265; 5: the metrics, #315).</summary>
    public const int Version = 5;

    public int V { get; init; } = Version;

    /// <summary>When the app wrote it (epoch s): the widget's "updated" time, never the reading's.</summary>
    public required double WrittenAt { get; init; }

    public required CardData Data { get; init; }
    public required GraphConfig Config { get; init; }
    public required GlucoseUnit Unit { get; init; }

    /// <summary>Why the app has no value to show (the app model's reason): the widget says it instead of a bare "No
    /// readings yet" (#72). Null while a value can be shown.</summary>
    public NoDataReason? Reason { get; init; }

    public string Encoded() => JsonSerializer.Serialize(this, SnapshotJson.Options);

    /// <summary>The snapshot in <paramref name="json"/>, or null when it is unreadable or of another version.</summary>
    public static WidgetSnapshot? Decode(string json)
    {
        try
        {
            var s = JsonSerializer.Deserialize<WidgetSnapshot>(json, SnapshotJson.Options);
            return s?.V == Version ? s : null;
        }
        catch (JsonException) { return null; }
    }

    /// <summary>The card data as it looks at <paramref name="date"/>: the same readings, aged to the entry's
    /// time.</summary>
    public CardData DataAt(DateTimeOffset date) => Data with { Now = date.TimeIntervalSince1970 };
}

/// <summary><see cref="Coding"/> with what only a snapshot holds: readings by the thousand (each a short list), sets,
/// names by an enum, and the types of several cases (Swift's enums with values), each written with its case.</summary>
static class SnapshotJson
{
    public static readonly JsonSerializerOptions Options = new(Coding.Options)
    {
        // a case's own null is said ("no end known"), as its constructor asks for it
        DefaultIgnoreCondition = JsonIgnoreCondition.Never,
        Converters = { new GraphReadingJson(), new SetJson(), new NamesJson() },
        TypeInfoResolver = new DefaultJsonTypeInfoResolver { Modifiers = { Cases } },
    };

    static void Cases(JsonTypeInfo info)
    {
        if (!info.Type.IsAbstract || info.PolymorphismOptions != null) return;
        var cases = info.Type.GetNestedTypes().Where(t => t.BaseType == info.Type).ToList();
        if (cases.Count == 0) return;
        info.PolymorphismOptions = new JsonPolymorphismOptions { TypeDiscriminatorPropertyName = "case" };
        foreach (var t in cases)
            info.PolymorphismOptions.DerivedTypes.Add(
                new JsonDerivedType(t, JsonNamingPolicy.CamelCase.ConvertName(t.Name)));
    }

    /// <summary><c>[t, v, rate, band, stale]</c>.</summary>
    sealed class GraphReadingJson : JsonConverter<GraphReading>
    {
        public override GraphReading Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            JsonSerializer.Deserialize<double?[]>(ref reader, options) is [{ } t, { } v, var rate, var band, var stale]
                ? new GraphReading(t, v, rate, (int?)band, stale) : throw new JsonException("no reading");

        public override void Write(Utf8JsonWriter writer, GraphReading r, JsonSerializerOptions options) =>
            JsonSerializer.Serialize(writer, (double?[])[r.T, r.V, r.Rate, r.Band, r.Stale], options);
    }

    sealed class SetJson : JsonConverterFactory
    {
        public override bool CanConvert(Type type) =>
            type.IsGenericType && type.GetGenericTypeDefinition() == typeof(ValueSet<>);

        public override JsonConverter CreateConverter(Type type, JsonSerializerOptions options) =>
            (JsonConverter)Activator.CreateInstance(typeof(Of<>).MakeGenericType(type.GetGenericArguments()))!;

        sealed class Of<T> : JsonConverter<ValueSet<T>>
        {
            public override ValueSet<T>? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
                JsonSerializer.Deserialize<T[]>(ref reader, options)?.ToValueSet();

            public override void Write(Utf8JsonWriter writer, ValueSet<T> value, JsonSerializerOptions options) =>
                JsonSerializer.Serialize(writer, value.Order().ToArray(), options);
        }
    }

    /// <summary>Her names for the modes (<c>PumpLook.ModeNames</c>), as the setting stores them.</summary>
    sealed class NamesJson : JsonConverter<ValueMap<OverrideKind, string>>
    {
        public override ValueMap<OverrideKind, string> Read(
            ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            PumpLook.ModeNamesOf(reader.GetString() ?? "");

        public override void Write(
            Utf8JsonWriter writer, ValueMap<OverrideKind, string> value, JsonSerializerOptions options) =>
            writer.WriteStringValue(PumpLook.ModeNamesText(value));
    }
}
