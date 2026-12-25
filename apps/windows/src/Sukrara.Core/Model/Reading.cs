// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Sukrara.Core;

/// <summary>One glucose reading as the sensor (or the wearer's phone) reported it. In JSON always <c>{"t": &lt;Unix
/// epoch milliseconds&gt;, "mgdl": &lt;int&gt;, "rate": &lt;the sensor's mg/dL per minute&gt;?}</c>.</summary>
/// <param name="T">When the sensor measured it.</param>
/// <param name="Mgdl">Glucose in mg/dL (the stored unit; mmol/L is a display choice).</param>
/// <param name="SensorRate">The sensor's own rate of change in <b>mg/dL per minute</b>, when it sends one: stored and
/// sent as it came, and THE trend's fallback. Read only by <see cref="TrendRate"/>, the stores, the wire codecs and the
/// device records (the CSV); everything else reads <see cref="Trend"/>.</param>
[JsonConverter(typeof(ReadingJson))]
public sealed record Reading(DateTimeOffset T, int Mgdl, double? SensorRate = null)
{
    /// <summary>THE trend at this reading (contracts/trend, #204), never stored or sent; written only by
    /// <c>TrendRate.Annotate</c>, or by <c>TrendRate.WithTrend</c> where the logic did it in its own process.</summary>
    public ReadingTrend? Trend { get; internal init; }

    /// <summary>The trend's rate (mg/dL/min) every arrow, word and output shows; null = no trend.</summary>
    public double? Rate => Trend?.Rate;
}

sealed class ReadingJson : JsonConverter<Reading>
{
    public override Reading Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        using var doc = JsonDocument.ParseValue(ref reader);
        var o = doc.RootElement;
        try
        {
            return new Reading(
                DateTimeOffset.FromUnixTimeMilliseconds(o.GetProperty("t").GetInt64()), o.GetProperty("mgdl").GetInt32(),
                o.TryGetProperty("rate", out var r) && r.ValueKind != JsonValueKind.Null ? r.GetDouble() : null);
        }
        catch (Exception e) when (e is KeyNotFoundException or InvalidOperationException or FormatException)
        {
            throw new JsonException("not a reading", e);
        }
    }

    public override void Write(Utf8JsonWriter writer, Reading r, JsonSerializerOptions options)
    {
        writer.WriteStartObject();
        writer.WriteNumber("t", Num.Long(r.T.TimeIntervalSince1970 * 1000));
        writer.WriteNumber("mgdl", r.Mgdl);
        if (r.SensorRate is { } rate) writer.WriteNumber("rate", rate);
        writer.WriteEndObject();
    }
}

/// <summary>The range a glucose number is shown in. Outside it a reading is a flag, LO or HI, never a number: CGMs
/// measure about 40–400 mg/dL and say "LO" / "HI" beyond. LO / HI travel as 39 / 401 mg/dL (the values Nightscout,
/// xDrip+ and the Dexcom share use). The card shows the flag and the alert rules (contracts/alerts/SPEC.md §1) treat LO
/// as below every low threshold and HI as above every high one.</summary>
public static class GlucoseRange
{
    public const int Floor = 40;
    public const int Ceiling = 400;

    /// <summary>How a LO reading is stored and sent.</summary>
    public const int Lo = Floor - 1;

    /// <summary>How a HI reading is stored and sent.</summary>
    public const int Hi = Ceiling + 1;

    public static bool IsLo(double mgdl) => mgdl < Floor;

    public static bool IsHi(double mgdl) => mgdl > Ceiling;

    /// <summary><paramref name="reading"/> as it is stored (Android <c>GlucoseRange.normalise</c>, at the hub): any
    /// number below the floor becomes <see cref="Lo"/> and any above the ceiling <see cref="Hi"/>, without a rate, so a
    /// wearer's raw 35 or 450 reaches the card, graph and export as the flag.</summary>
    public static Reading Normalised(Reading reading)
    {
        if (IsLo(reading.Mgdl)) return new Reading(reading.T, Lo);
        if (IsHi(reading.Mgdl)) return new Reading(reading.T, Hi);
        return reading;
    }
}
