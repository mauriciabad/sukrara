// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The lines of the pipe with the logic: a JSON object each, its message's name in <c>m</c>. Every field is
/// always written, a null when there is none; a missing one is read as a null, and one nobody knows is left out.</summary>
static class LogicJson
{
    /// <summary>The interface's, one number for both sides.</summary>
    public const int Version = 1;

    /// <summary>How deep a line may be: a picture comes from anybody's phone nearby, and may not cost the line it is in.</summary>
    const int Deepest = 1024;

    public static readonly JsonSerializerOptions Options = new(Coding.Options)
    {
        MaxDepth = Deepest,
        DefaultIgnoreCondition = JsonIgnoreCondition.Never,
        Converters =
        {
            new LogicRowJson(), new LogicPumpJson(),
            new OwnFieldsJson<FromLogic.Treatments, TreatmentsNow>(t => t.Log, t => new(t)),
        },
    };

    /// <summary>The same for what the logic says, its moments held within reason (<see cref="LogicTime"/>), and an entry that
    /// can't be read costs that entry, never the list (<see cref="ReadableOnlyJson"/>).</summary>
    static readonly JsonSerializerOptions heard = Heard();

    static JsonSerializerOptions Heard()
    {
        var o = new JsonSerializerOptions(Options) { Converters = { new LogicTimeJson() } };
        // before the ones that take a list whole or not at all
        o.Converters.Insert(0, new ReadableOnlyJson());
        return o;
    }

    static readonly UTF8Encoding utf8 = new(encoderShouldEmitUTF8Identifier: false, throwOnInvalidBytes: false);

    /// <summary>The messages of <typeparamref name="T"/> by their name.</summary>
    static class Names<T>
    {
        public static readonly Dictionary<string, Type> All = typeof(T).GetNestedTypes()
            .Where(t => t.IsAssignableTo(typeof(T)) && !t.IsAbstract)
            .ToDictionary(t => JsonNamingPolicy.CamelCase.ConvertName(t.Name), StringComparer.Ordinal);
    }

    /// <summary>The messages' names, for the test that asks for an example of each.</summary>
    internal static IReadOnlyDictionary<string, Type> Messages<T>() => Names<T>.All;

    /// <summary><paramref name="message"/> as its line, the end of line with it.</summary>
    public static byte[] Line<T>(T message) where T : notnull => utf8.GetBytes(Object(message).ToJsonString(Options) + "\n");

    internal static JsonObject Object<T>(T message) where T : notnull
    {
        var type = message.GetType();
        var o = JsonSerializer.SerializeToNode(message, type, Options)!.AsObject();
        o.Insert(0, "m", JsonNamingPolicy.CamelCase.ConvertName(type.Name));
        return o;
    }

    /// <summary>What a line is: a message of <typeparamref name="T"/>, or why it is none with its name and question as far
    /// as it has them.</summary>
    public readonly record struct Read<T>(T? Message, string? Name = null, int? Q = null, string? Wrong = null)
        where T : class;

    /// <param name="line">Kept by the answer that has more to read, so it must be the caller's no longer.</param>
    public static Read<T> Of<T>(ReadOnlyMemory<byte> line) where T : class
    {
        string? name = null;
        int? q = null;
        try
        {
            using var json = JsonDocument.Parse(line, new JsonDocumentOptions { MaxDepth = Deepest });
            var o = json.RootElement;
            (name, q) = (o.String("m"), o.Number("q") is { } n ? (int)n : null);
            if (name == null) return new(null, Q: q, Wrong: "not a message");
            if (!Names<T>.All.TryGetValue(name, out var type)) return new(null, name, q, "a message nobody knows");
            var message = o.Deserialize(type, typeof(T) == typeof(FromLogic) ? heard : Options);
            return new((message is FromLogic.Ok ok ? ok with { Line = line } : message) as T, name, q);
        }
        // whatever is wrong with it, it is one line of many: an error's own words may hold a value of it, so only its kind is
        // told
        catch (Exception e)
        {
            return new(null, name, q, $"it can't be read ({e.GetType().Name})");
        }
    }

    /// <summary>What <paramref name="ok"/> brings; null when it can't be read. It can be years of readings: not for the UI
    /// thread.</summary>
    public static T? Answer<T>(this FromLogic.Ok ok) where T : class
    {
        try { return JsonSerializer.Deserialize<T>(ok.Line.Span, heard); }
        catch (JsonException) { return null; }
    }
}

/// <summary>A moment as the logic says it, whole seconds since 1970, held between 1970 and the year 9000. A mistake of the
/// logic's must cost no more than a wrong time: one that no date can hold would end whatever makes a date of it, here or in a
/// window much later.</summary>
static class LogicTime
{
    const long Latest = 221_845_392_000;

    public static long Of(long t) => Math.Clamp(t, 0, Latest);

    public static bool Holds(long t) => t == Of(t);
}

/// <summary>Every <c>long</c> of its messages is such a moment, or a length in seconds. (A treatment, whose <c>u</c> is in
/// milliseconds, reads itself.)</summary>
sealed class LogicTimeJson : JsonConverter<long>
{
    public override long Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
        reader.TokenType == JsonTokenType.Number && reader.TryGetInt64(out var t)
            ? LogicTime.Of(t) : throw new JsonException("not a moment");

    public override void Write(Utf8JsonWriter writer, long t, JsonSerializerOptions options) => writer.WriteNumberValue(t);
}

/// <summary>A message that is one value of the app's: the value's members are the message's own fields.</summary>
sealed class OwnFieldsJson<M, V>(Func<M, V> value, Func<V, M> message) : JsonConverter<M> where M : class
{
    public override M Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
        message(JsonSerializer.Deserialize<V>(ref reader, options) ?? throw new JsonException("null"));

    public override void Write(Utf8JsonWriter writer, M m, JsonSerializerOptions options) =>
        JsonSerializer.Serialize(writer, value(m), options);
}

/// <summary>The pump's state and, only when it is so, <c>unheard</c>.</summary>
sealed class LogicPumpJson : JsonConverter<FromLogic.Pump>
{
    public override FromLogic.Pump Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        var o = JsonElement.ParseValue(ref reader);
        return new(
            o.Deserialize<PumpState>(options) ?? throw new JsonException("null"),
            Unheard: o.TryGetProperty("unheard", out var unheard) && unheard.ValueKind == JsonValueKind.True);
    }

    public override void Write(Utf8JsonWriter writer, FromLogic.Pump m, JsonSerializerOptions options)
    {
        var o = JsonSerializer.SerializeToNode(m.State, options)!.AsObject();
        if (m.Unheard) o["unheard"] = true;
        o.WriteTo(writer, options);
    }
}

/// <summary><c>[t, mgdl, rate, band]</c>: 90 days of readings are 130,000 of them.</summary>
sealed class LogicRowJson : JsonConverter<LogicRow>
{
    public override LogicRow Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        if (reader.TokenType != JsonTokenType.StartArray) throw new JsonException("not a reading");
        reader.Read();
        var t = LogicTime.Of(reader.GetInt64());
        reader.Read();
        var mgdl = reader.GetInt32();
        reader.Read();
        var rate = reader.TokenType == JsonTokenType.Null ? (double?)null : reader.GetDouble();
        reader.Read();
        var band = reader.TokenType == JsonTokenType.Null ? (int?)null : reader.GetInt32();
        reader.Read();
        return reader.TokenType == JsonTokenType.EndArray ? new(t, mgdl, rate, band) : throw new JsonException("not a reading");
    }

    public override void Write(Utf8JsonWriter writer, LogicRow r, JsonSerializerOptions options)
    {
        writer.WriteStartArray();
        writer.WriteNumberValue(r.T);
        writer.WriteNumberValue(r.Mgdl);
        if (r.Rate is { } rate) writer.WriteNumberValue(rate);
        else writer.WriteNullValue();
        if (r.Band is { } band) writer.WriteNumberValue(band);
        else writer.WriteNullValue();
        writer.WriteEndArray();
    }
}

/// <summary>Lists and maps of what the logic says, without the entries this version can't read: a word that only the other
/// side has must not empty the treatments, the sources or the readings on screen. How many were left out is logged, never
/// what they held.</summary>
sealed class ReadableOnlyJson : JsonConverterFactory
{
    static readonly Log log = new("logic");

    public override bool CanConvert(Type type) => type.IsGenericType && type.GetGenericTypeDefinition() is var kind
        && (kind == typeof(ValueList<>) || kind == typeof(ValueSet<>) || kind == typeof(ValueMap<,>));

    public override JsonConverter CreateConverter(Type type, JsonSerializerOptions options)
    {
        var of = type.GetGenericArguments();
        var converter = type.GetGenericTypeDefinition() == typeof(ValueList<>) ? typeof(Lists<>).MakeGenericType(of)
            : of.Length == 1 ? typeof(Sets<>).MakeGenericType(of)
            : of[0] == typeof(string) ? typeof(ByText<>).MakeGenericType(of[1]) : typeof(ByCase<,>).MakeGenericType(of);
        return (JsonConverter)Activator.CreateInstance(converter)!;
    }

    /// <summary>Whole, as nearly always; only if that fails, each by itself.</summary>
    static W Taken<E, W, T>(
        ref Utf8JsonReader reader, JsonSerializerOptions options, Func<E, W> whole, Func<JsonElement, List<T>, int> each,
        Func<List<T>, W> some) where E : class where W : class?
    {
        var before = reader;
        try { return JsonSerializer.Deserialize<E>(ref reader, options) is { } all ? whole(all) : null!; }
        catch (JsonException) { reader = before; }
        using var json = JsonDocument.ParseValue(ref reader);
        var read = new List<T>();
        if (each(json.RootElement, read) is > 0 and var lost)
            log.Error($"{lost} of {lost + read.Count} {typeof(T).Name} can't be read: left out");
        return some(read);
    }

    static bool Readable<T>(JsonElement e, JsonSerializerOptions options, out T value)
    {
        value = default!;
        try
        {
            if (e.Deserialize<T>(options) is not { } v) return false;
            value = v;
            return true;
        }
        catch (JsonException) { return false; }
    }

    static int Entries<T>(JsonElement json, List<T> read, JsonSerializerOptions options)
    {
        if (json.ValueKind != JsonValueKind.Array) throw new JsonException("not a list");
        var lost = 0;
        foreach (var e in json.EnumerateArray())
            if (Readable<T>(e, options, out var v)) read.Add(v);
            else lost++;
        // a history of which nothing can be read isn't an empty one
        if (lost > 0 && read.Count == 0 && typeof(T) == typeof(LogicRow)) throw new JsonException("no reading in it");
        return lost;
    }

    sealed class Lists<T> : JsonConverter<ValueList<T>>
    {
        public override ValueList<T>? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            Taken<T[], ValueList<T>, T>(
                ref reader, options, all => all.ToValueList(), (json, read) => Entries(json, read, options), read => read.ToValueList());

        public override void Write(Utf8JsonWriter writer, ValueList<T> value, JsonSerializerOptions options) =>
            throw new NotSupportedException("only what is heard");
    }

    sealed class Sets<T> : JsonConverter<ValueSet<T>>
    {
        public override ValueSet<T>? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            Taken<T[], ValueSet<T>, T>(
                ref reader, options, all => all.ToValueSet(), (json, read) => Entries(json, read, options), read => read.ToValueSet());

        public override void Write(Utf8JsonWriter writer, ValueSet<T> value, JsonSerializerOptions options) =>
            throw new NotSupportedException("only what is heard");
    }

    abstract class Maps<K, V> : JsonConverter<ValueMap<K, V>> where K : notnull
    {
        protected abstract bool Key(string name, out K key);

        public override ValueMap<K, V>? Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            Taken<Dictionary<string, V>, ValueMap<K, V>, KeyValuePair<K, V>>(ref reader, options, all => all.ToValueMap(
                p => Key(p.Key, out var k) ? k : throw new JsonException("a name nobody knows"), p => p.Value), (json, read) =>
            {
                if (json.ValueKind != JsonValueKind.Object) throw new JsonException("not a map");
                var lost = 0;
                foreach (var e in json.EnumerateObject())
                    if (Key(e.Name, out var k) && Readable<V>(e.Value, options, out var v)) read.Add(new(k, v));
                    else lost++;
                return lost;
            }, read => read.ToValueMap(p => p.Key, p => p.Value));

        public override void Write(Utf8JsonWriter writer, ValueMap<K, V> value, JsonSerializerOptions options) =>
            throw new NotSupportedException("only what is heard");
    }

    sealed class ByText<V> : Maps<string, V>
    {
        protected override bool Key(string name, out string key)
        {
            key = name;
            return true;
        }
    }

    sealed class ByCase<K, V> : Maps<K, V> where K : struct, Enum
    {
        protected override bool Key(string name, out K key)
        {
            var known = RawValues.FromRawValue<K>(name);
            key = known ?? default;
            return known != null;
        }
    }
}
