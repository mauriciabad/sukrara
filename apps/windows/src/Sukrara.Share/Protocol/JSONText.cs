// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Numerics;
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace Sukrara.Share;

/// <summary>Compact JSON with sorted keys and unescaped slashes, as every app writes it (the Mac's is in
/// <c>FollowerMessages.swift</c>).</summary>
public static class JSONText
{
    static readonly JsonWriterOptions options = new() { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    public static string Encode(JsonNode? node) => Encode(JsonSerializer.SerializeToElement(node));

    public static string Encode(JsonElement value) => Write(w => Write(w, value));

    /// <summary>What <paramref name="body"/> writes, as text.</summary>
    internal static string Write(Action<Utf8JsonWriter> body)
    {
        using var bytes = new MemoryStream();
        using (var w = new Utf8JsonWriter(bytes, options)) body(w);
        return Encoding.UTF8.GetString(bytes.GetBuffer().AsSpan(0, (int)bytes.Length));
    }

    static void Write(Utf8JsonWriter w, JsonElement value)
    {
        switch (value.ValueKind)
        {
            case JsonValueKind.Object:
                w.WriteStartObject();
                // the last of two with one name, as a dictionary keeps it
                foreach (var p in value.EnumerateObject().GroupBy(p => p.Name).OrderBy(g => g.Key, StringComparer.Ordinal))
                {
                    w.WritePropertyName(p.Key);
                    Write(w, p.Last().Value);
                }
                w.WriteEndObject();
                break;
            case JsonValueKind.Array:
                w.WriteStartArray();
                foreach (var x in value.EnumerateArray()) Write(w, x);
                w.WriteEndArray();
                break;
            // by value, not as it was typed: 5.0 is written 5
            case JsonValueKind.Number when value.TryGetInt64(out var whole): w.WriteNumberValue(whole); break;
            case JsonValueKind.Number when double.IsFinite(value.GetDouble()): w.WriteNumberValue(value.GetDouble()); break;
            default: value.WriteTo(w); break;
        }
    }
}

/// <summary>Numbers in the protocol's texts never depend on the PC's language.</summary>
static class Text
{
    public static readonly CultureInfo Culture = CultureInfo.InvariantCulture;

    public static string Of(FormattableString text) => text.ToString(Culture);

    /// <summary>A whole number and nothing else (no spaces, no sign but a minus), as Swift's <c>Int(_:)</c>; null when it
    /// isn't one or doesn't fit.</summary>
    public static int? Whole(string text) =>
        int.TryParse(text, NumberStyles.AllowLeadingSign, Culture, out var n) ? n : null;

    /// <summary><paramref name="n"/> when it is a whole number a <typeparamref name="T"/> holds and a double tells from
    /// its neighbours, else null: what comes over the wire must never wrap around into another time.</summary>
    public static T? Fits<T>(double n) where T : struct, IBinaryInteger<T>, IMinMaxValue<T> =>
        Math.Floor(n) == n && Math.Abs(n) < 9e15
        && n >= double.CreateChecked(T.MinValue) && n <= double.CreateChecked(T.MaxValue) ? T.CreateChecked(n) : null;
}
