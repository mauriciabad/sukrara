// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Reflection;
using System.Runtime.CompilerServices;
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
        Converters = { new RawValueJson(), new ValueListJson(), new ValueSetJson(), new ValueMapJson() },
        TypeInfoResolver = new DefaultJsonTypeInfoResolver { Modifiers = { NullMayBeMissing, KeptThoughPrivate } },
    };

    static void NullMayBeMissing(JsonTypeInfo type)
    {
        foreach (var p in type.Properties)
            if (p.IsSetNullable || Nullable.GetUnderlyingType(p.PropertyType) != null) p.IsRequired = false;
    }

    /// <summary>What only the type itself may set (<c>{ get; private init; }</c>) is part of the value like the rest: .NET
    /// would leave it out without a word, and a kept log would come back empty. What is worked out has no setter, and stays
    /// out.</summary>
    static void KeptThoughPrivate(JsonTypeInfo type)
    {
        foreach (var p in type.Properties)
            if (p.Set is null && p.AttributeProvider is PropertyInfo { SetMethod: { } set } own
                && set.ReturnParameter.GetRequiredCustomModifiers().Contains(typeof(IsExternalInit)))
                p.Set = own.SetValue;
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

/// <summary>A set as a list; texts in order, so the same set is always the same file.</summary>
sealed class ValueSetJson : JsonConverterFactory
{
    public override bool CanConvert(Type type) =>
        type.IsGenericType && type.GetGenericTypeDefinition() == typeof(ValueSet<>);

    public override JsonConverter CreateConverter(Type type, JsonSerializerOptions options) =>
        (JsonConverter)Activator.CreateInstance(typeof(Of<>).MakeGenericType(type.GetGenericArguments()))!;

    sealed class Of<T> : JsonConverter<ValueSet<T>>
    {
        public override ValueSet<T>? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            JsonSerializer.Deserialize<T[]>(ref reader, options)?.ToValueSet();

        public override void Write(Utf8JsonWriter writer, ValueSet<T> value, JsonSerializerOptions options)
        {
            writer.WriteStartArray();
            foreach (var x in value is ValueSet<string> texts ? texts.Order(StringComparer.Ordinal).Cast<T>() : value)
                JsonSerializer.Serialize(writer, x, options);
            writer.WriteEndArray();
        }
    }
}

/// <summary>A map as an object, its keys texts or an enum's stored names. Any other key has no such form: encoding one is
/// an error at once, not a file that can't be read back.</summary>
sealed class ValueMapJson : JsonConverterFactory
{
    public override bool CanConvert(Type type) =>
        type.IsGenericType && type.GetGenericTypeDefinition() == typeof(ValueMap<,>);

    public override JsonConverter CreateConverter(Type type, JsonSerializerOptions options)
    {
        var (key, value) = (type.GetGenericArguments()[0], type.GetGenericArguments()[1]);
        var converter =
            key == typeof(string) ? typeof(ByText<>).MakeGenericType(value)
            : key.IsEnum ? typeof(ByCase<,>).MakeGenericType(key, value)
            : throw new NotSupportedException($"a map by {key.Name} has no JSON form");
        return (JsonConverter)Activator.CreateInstance(converter)!;
    }

    abstract class Of<K, V> : JsonConverter<ValueMap<K, V>> where K : notnull
    {
        protected abstract string Name(K key);
        protected abstract K Key(string name);

        public override ValueMap<K, V>? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            JsonSerializer.Deserialize<Dictionary<string, V>>(ref reader, options)?
                .ToValueMap(p => Key(p.Key), p => p.Value);

        public override void Write(Utf8JsonWriter writer, ValueMap<K, V> value, JsonSerializerOptions options)
        {
            writer.WriteStartObject();
            foreach (var (k, v) in value)
            {
                writer.WritePropertyName(Name(k));
                JsonSerializer.Serialize(writer, v, options);
            }
            writer.WriteEndObject();
        }
    }

    sealed class ByText<V> : Of<string, V>
    {
        protected override string Name(string key) => key;
        protected override string Key(string name) => name;
    }

    sealed class ByCase<K, V> : Of<K, V> where K : struct, Enum
    {
        protected override string Name(K key) => key.RawValue;

        protected override K Key(string name) =>
            RawValues.FromRawValue<K>(name) ?? throw new JsonException($"no such {typeof(K).Name}");
    }
}
