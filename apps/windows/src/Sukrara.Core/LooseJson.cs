// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text;
using System.Text.Json;

namespace Sukrara.Core;

/// <summary>JSON from a service nobody promised the shape of (Swift's <c>JSONSerialization</c> and <c>[String: Any]</c>):
/// each member gives the value when it is there and of that kind, else null, and never throws. The app's own files and
/// messages go through <see cref="Coding"/>.</summary>
public static class LooseJson
{
    static readonly JsonDocumentOptions options = new() { MaxDepth = 512 };
    static readonly UTF8Encoding utf8 = new(encoderShouldEmitUTF8Identifier: false, throwOnInvalidBytes: true);

    /// <summary>The JSON in <paramref name="body"/>; null when it isn't JSON.</summary>
    public static JsonElement? Parse(ReadOnlySpan<byte> body)
    {
        if (body.StartsWith(Encoding.UTF8.Preamble)) body = body[Encoding.UTF8.Preamble.Length..];
        try { return Parse(utf8.GetString(body)); }
        catch (DecoderFallbackException) { return null; }
    }

    /// <summary>The JSON in <paramref name="text"/>; null when it isn't JSON.</summary>
    public static JsonElement? Parse(string text)
    {
        try
        {
            using var doc = JsonDocument.Parse(text, options);
            // half a surrogate pair passes the parser and throws later, wherever the text is read
            if (text.Contains("\\ud", StringComparison.OrdinalIgnoreCase)) ReadEveryText(doc.RootElement);
            return doc.RootElement.Clone();
        }
        catch (Exception e) when (e is JsonException or InvalidOperationException) { return null; }
    }

    static void ReadEveryText(JsonElement e)
    {
        switch (e.ValueKind)
        {
            case JsonValueKind.String:
                e.GetString();
                break;
            case JsonValueKind.Array:
                foreach (var x in e.EnumerateArray()) ReadEveryText(x);
                break;
            case JsonValueKind.Object:
                foreach (var p in e.EnumerateObject())
                {
                    _ = p.Name;
                    ReadEveryText(p.Value);
                }
                break;
        }
    }

    extension(JsonElement e)
    {
        /// <summary>The value itself when it is an object (<c>as? [String: Any]</c>).</summary>
        public JsonElement? AsObject => e.ValueKind == JsonValueKind.Object ? e : null;

        /// <summary>The value's items when it is a list (<c>as? [Any]</c>).</summary>
        public ValueList<JsonElement>? AsList => e.ValueKind == JsonValueKind.Array ? [.. e.EnumerateArray()] : null;

        /// <summary>The value's items when it is a list of objects only (<c>as? [[String: Any]]</c>).</summary>
        public ValueList<JsonElement>? AsObjects =>
            e.AsList is { } l && l.All(x => x.ValueKind == JsonValueKind.Object) ? l : null;

        /// <summary>The value's text when it is a string.</summary>
        public string? AsString => e.ValueKind == JsonValueKind.String ? e.GetString() : null;

        public bool? AsBool => e.ValueKind switch
        {
            JsonValueKind.True => true,
            JsonValueKind.False => false,
            _ => null,
        };

        /// <summary>The value when it is a number (not text, not a bool, not too large for a double).</summary>
        public double? AsNumber =>
            e.ValueKind == JsonValueKind.Number && e.GetDouble() is var n && double.IsFinite(n) ? n : null;

        /// <summary>A number as Swift's <c>NSNumber.stringValue</c> writes it: "120", "5.5".</summary>
        public string? NumberText =>
            e.ValueKind != JsonValueKind.Number ? null
            : e.TryGetInt64(out var n) ? n.ToString(CultureInfo.InvariantCulture)
            : e.AsNumber?.ToString(CultureInfo.InvariantCulture);

        /// <summary>What is under <paramref name="key"/>; null when the value isn't an object, has no such key or holds
        /// null there.</summary>
        public JsonElement? Get(string key) =>
            e.ValueKind == JsonValueKind.Object && e.TryGetProperty(key, out var v) && v.ValueKind != JsonValueKind.Null
                ? v : null;

        public JsonElement? Object(string key) => e.Get(key)?.AsObject;
        public ValueList<JsonElement>? List(string key) => e.Get(key)?.AsList;
        public string? String(string key) => e.Get(key)?.AsString;
        public bool? Bool(string key) => e.Get(key)?.AsBool;
        public double? Number(string key) => e.Get(key)?.AsNumber;
    }

    /// <summary>A number written in a text, as Swift's <c>Double(_:)</c> reads it: the whole text, a point for the
    /// decimals, no spaces or thousands; null for anything else (infinite or not a number too).</summary>
    public static double? NumberIn(string text) =>
        double.TryParse(
            text, NumberStyles.AllowLeadingSign | NumberStyles.AllowDecimalPoint | NumberStyles.AllowExponent,
            CultureInfo.InvariantCulture, out var n) && double.IsFinite(n) ? n : null;
}
