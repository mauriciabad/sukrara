// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.Json.Serialization.Metadata;

namespace Sukrara.Core;

/// <summary>JSON as Swift's <c>Codable</c> writes and reads it, for what the app keeps and hands to its other parts:
/// keys in camelCase, enums by their stored name (<see cref="RawValues"/>), a null left out, a missing key an error
/// unless it may be null or has a default.</summary>
public static class Coding
{
    public static readonly JsonSerializerOptions Options = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
        IgnoreReadOnlyProperties = true,
        RespectNullableAnnotations = true,
        RespectRequiredConstructorParameters = true,
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
        Converters = { new RawValueJson(), new ValueListJson(), new ValueMapJson() },
        TypeInfoResolver = new DefaultJsonTypeInfoResolver { Modifiers = { NullMayBeMissing } },
    };

    static void NullMayBeMissing(JsonTypeInfo type)
    {
        foreach (var p in type.Properties)
            if (p.IsSetNullable || Nullable.GetUnderlyingType(p.PropertyType) != null) p.IsRequired = false;
    }

    public static string Encode<T>(T value) => JsonSerializer.Serialize(value, Options);

    /// <summary>The value of <paramref name="json"/>; null when it isn't one.</summary>
    public static T? Decode<T>(string json) where T : class
    {
        try { return JsonSerializer.Deserialize<T>(json, Options); }
        catch (JsonException) { return null; }
    }
}

/// <summary>Any enum by its stored name; one nobody knows is an error.</summary>
sealed class RawValueJson : JsonConverterFactory
{
    public override bool CanConvert(Type type) => type.IsEnum;

    public override JsonConverter CreateConverter(Type type, JsonSerializerOptions options) =>
        (JsonConverter)Activator.CreateInstance(typeof(Of<>).MakeGenericType(type))!;

    sealed class Of<T> : JsonConverter<T> where T : struct, Enum
    {
        public override T Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            reader.TokenType == JsonTokenType.String && RawValues.FromRawValue<T>(reader.GetString()) is { } v
                ? v : throw new JsonException($"no such {typeof(T).Name}");

        public override void Write(Utf8JsonWriter writer, T value, JsonSerializerOptions options) =>
            writer.WriteStringValue(value.RawValue);
    }
}

sealed class ValueListJson : JsonConverterFactory
{
    public override bool CanConvert(Type type) =>
        type.IsGenericType && type.GetGenericTypeDefinition() == typeof(ValueList<>);

    public override JsonConverter CreateConverter(Type type, JsonSerializerOptions options) =>
        (JsonConverter)Activator.CreateInstance(typeof(Of<>).MakeGenericType(type.GetGenericArguments()))!;

    sealed class Of<T> : JsonConverter<ValueList<T>>
    {
        public override ValueList<T>? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            JsonSerializer.Deserialize<T[]>(ref reader, options)?.ToValueList();

        public override void Write(Utf8JsonWriter writer, ValueList<T> value, JsonSerializerOptions options)
        {
            writer.WriteStartArray();
            foreach (var x in value) JsonSerializer.Serialize(writer, x, options);
            writer.WriteEndArray();
        }
    }
}

sealed class ValueMapJson : JsonConverterFactory
{
    public override bool CanConvert(Type type) =>
        type.IsGenericType && type.GetGenericTypeDefinition() == typeof(ValueMap<,>)
        && type.GetGenericArguments()[0] == typeof(string);

    public override JsonConverter CreateConverter(Type type, JsonSerializerOptions options) =>
        (JsonConverter)Activator.CreateInstance(typeof(Of<>).MakeGenericType(type.GetGenericArguments()[1]))!;

    sealed class Of<V> : JsonConverter<ValueMap<string, V>>
    {
        public override ValueMap<string, V>? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            JsonSerializer.Deserialize<Dictionary<string, V>>(ref reader, options)?.ToValueMap();

        public override void Write(Utf8JsonWriter writer, ValueMap<string, V> value, JsonSerializerOptions options)
        {
            writer.WriteStartObject();
            foreach (var (k, v) in value)
            {
                writer.WritePropertyName(k);
                JsonSerializer.Serialize(writer, v, options);
            }
            writer.WriteEndObject();
        }
    }
}
