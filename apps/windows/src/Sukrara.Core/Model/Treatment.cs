// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Sukrara.Core;

/// <summary>One treatment entry (insulin, carbs or a note) as SPEC §1 defines it, the same keys on every platform and
/// the wire.</summary>
/// <param name="K">What it is.</param>
/// <param name="A">Units (one decimal) or grams (whole); 0 for notes.</param>
/// <param name="T">When, epoch seconds.</param>
/// <param name="U">Last modified, epoch milliseconds: the last-writer-wins version.</param>
/// <param name="O">Who wrote it.</param>
/// <param name="N">Free text, at most <see cref="NoteBytes"/> UTF-8 bytes.</param>
/// <param name="Id">UUID v4, lowercase; null = a new one.</param>
/// <param name="Pr">Pen entries only: primed units (air shots, never injected).</param>
/// <param name="Pen">The pen's serial.</param>
/// <param name="Pd">The pen's doses for this injection.</param>
/// <param name="St">Site entries only: the set type's id (contracts/pump/sets.json).</param>
/// <param name="Sd">The set's length in whole days when it went in.</param>
[JsonConverter(typeof(TreatmentJson))]
public sealed record Treatment(
    Treatment.Kind K, double A, long T, long U, Treatment.Origin O, string N = "", bool Del = false, string? Id = null,
    double? Pr = null, string? Pen = null, ValueList<Treatment.PenDose>? Pd = null, string? St = null, int? Sd = null)
{
    /// <summary>What a treatment entry is (contracts/treatments, SPEC §1 <c>k</c>).</summary>
    public enum Kind
    {
        Rapid,
        Long,
        Carbs,
        Note,
        /// <summary><i>Set changed</i>: an infusion set, pod or patch went in (<c>A</c> 0; its type <c>St</c> and
        /// length <c>Sd</c>).</summary>
        Site,
    }

    /// <summary>Who wrote a treatment entry (SPEC §1 <c>o</c>): a follower, a computer, or the wearer's phone. The
    /// merge's tie-break on equal <c>U</c>: compared by raw value ("follower" &lt; "mac" &lt; "phone"), the order
    /// declared here. </summary>
    public enum Origin { Follower, Mac, Phone }

    /// <summary>One dose a pen recorded: when, units, and whether it was priming.</summary>
    public sealed record PenDose(long T, double A = 0, bool P = false);

    public const int NoteBytes = 100;
    public const int PenMaxBytes = 32;
    public const int PdMax = 20;
    public const int StMaxBytes = 32;
    /// <summary>A set's length, days: from, to.</summary>
    public const int SdMin = 1, SdMax = 30;

    public string Id { get; init; } = Id ?? Guid.NewGuid().ToString();
    public string N { get; init; } = Truncated(N);

    /// <summary>Read from an insulin pen, not typed by hand.</summary>
    public bool FromPen => Pen != null;

    /// <summary><paramref name="s"/> cut to whole characters within <paramref name="bytes"/> UTF-8 bytes: its beginning, never
    /// with a later character that would still fit.</summary>
    public static string Truncated(string s, int bytes = NoteBytes)
    {
        if (Encoding.UTF8.GetByteCount(s) <= bytes) return s;
        var o = new StringBuilder();
        var used = 0;
        var chars = StringInfo.GetTextElementEnumerator(s);
        while (chars.MoveNext())
        {
            var c = chars.GetTextElement();
            var n = Encoding.UTF8.GetByteCount(c);
            if (used + n > bytes) break;
            o.Append(c);
            used += n;
        }
        return o.ToString();
    }
}

/// <summary>Missing optional keys take their defaults; an entry that breaks the receiver rules (OGS D§6.1: negative
/// priming, an over-long pen serial, too many / negative / unordered doses, an unknown kind) fails to decode, so the
/// caller drops the whole entry.</summary>
sealed class TreatmentJson : JsonConverter<Treatment>
{
    public override Treatment Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        using var doc = JsonDocument.ParseValue(ref reader);
        var o = doc.RootElement;
        try { return Of(o); }
        catch (Exception e) when (e is KeyNotFoundException or InvalidOperationException or FormatException)
        {
            throw new JsonException("not a treatment", e);
        }
    }

    static Treatment Of(JsonElement o)
    {
        var t = new Treatment(
            Treatment.Kind.FromRawValue(o.GetProperty("k").GetString()) ?? throw new JsonException("unknown kind"),
            Get(o, "a")?.GetDouble() ?? 0, o.GetProperty("t").GetInt64(), o.GetProperty("u").GetInt64(),
            Treatment.Origin.FromRawValue(o.GetProperty("o").GetString()) ?? throw new JsonException("unknown origin"),
            Get(o, "n")?.GetString() ?? "", Get(o, "del")?.GetBoolean() ?? false,
            o.GetProperty("id").GetString() ?? throw new JsonException("no id"),
            Get(o, "pr")?.GetDouble(), Get(o, "pen")?.GetString(),
            Get(o, "pd")?.EnumerateArray().Select(d => new Treatment.PenDose(
                d.GetProperty("t").GetInt64(), Get(d, "a")?.GetDouble() ?? 0, Get(d, "p")?.GetBoolean() ?? false))
                .ToValueList(),
            Get(o, "st")?.GetString(), Get(o, "sd")?.GetInt32());
        if (t.Pr < 0) throw new JsonException("negative pr");
        if (Bytes(t.St) > Treatment.StMaxBytes) throw new JsonException($"st over {Treatment.StMaxBytes} bytes");
        if (t.Sd is < Treatment.SdMin or > Treatment.SdMax) throw new JsonException("sd out of 1–30");
        if (Bytes(t.Pen) > Treatment.PenMaxBytes) throw new JsonException($"pen over {Treatment.PenMaxBytes} bytes");
        if (t.Pd is { } pd)
        {
            if (pd.Count > Treatment.PdMax) throw new JsonException($"more than {Treatment.PdMax} doses");
            if (pd.Any(d => d.A < 0)) throw new JsonException("negative dose");
            if (pd.Zip(pd.Skip(1)).Any(p => p.First.T > p.Second.T)) throw new JsonException("doses out of time order");
        }
        return t;
    }

    static JsonElement? Get(JsonElement o, string key) =>
        o.TryGetProperty(key, out var v) && v.ValueKind != JsonValueKind.Null ? v : null;

    static int Bytes(string? s) => s == null ? 0 : Encoding.UTF8.GetByteCount(s);

    public override void Write(Utf8JsonWriter w, Treatment t, JsonSerializerOptions options)
    {
        w.WriteStartObject();
        w.WriteString("id", t.Id);
        w.WriteString("k", t.K.RawValue);
        w.WriteNumber("a", t.A);
        w.WriteNumber("t", t.T);
        w.WriteString("n", t.N);
        w.WriteNumber("u", t.U);
        w.WriteBoolean("del", t.Del);
        w.WriteString("o", t.O.RawValue);
        if (t.Pr is { } pr) w.WriteNumber("pr", pr);
        if (t.Pen != null) w.WriteString("pen", t.Pen);
        if (t.Pd != null)
        {
            w.WriteStartArray("pd");
            foreach (var d in t.Pd)
            {
                w.WriteStartObject();
                w.WriteNumber("t", d.T);
                w.WriteNumber("a", d.A);
                w.WriteBoolean("p", d.P);
                w.WriteEndObject();
            }
            w.WriteEndArray();
        }
        if (t.St != null) w.WriteString("st", t.St);
        if (t.Sd is { } sd) w.WriteNumber("sd", sd);
        w.WriteEndObject();
    }
}
