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

    public static readonly JsonSerializerOptions Options = new(Coding.Options)
    {
        DefaultIgnoreCondition = JsonIgnoreCondition.Never,
        Converters =
        {
            new LogicRowJson(), new OwnFieldsJson<FromLogic.Pump, PumpState>(p => p.State, s => new(s)),
            new OwnFieldsJson<FromLogic.Treatments, TreatmentsNow>(t => t.Log, t => new(t)),
        },
    };

    /// <summary>The same for what the logic says, its moments held within reason (<see cref="LogicTime"/>).</summary>
    static readonly JsonSerializerOptions heard = new(Options) { Converters = { new LogicTimeJson() } };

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
            using var json = JsonDocument.Parse(line);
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
