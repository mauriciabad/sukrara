// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>A glucose reading as the rules see it: when it was taken, mg/dL, its trend's rate in mg/dL/min (null = no
/// trend) with its text <c>Band</c> (the arrow the card shows), and <c>Held</c>, the rate the fast alerts judge
/// (contracts/trend: past their threshold for 5 min; null = can't tell).</summary>
[method: JsonConstructor]
public sealed record GlucoseSample(
    [property: JsonPropertyName("at")] DateTimeOffset At,
    [property: JsonPropertyName("mgdl")] double Mgdl,
    [property: JsonPropertyName("rate")] double? Rate = null,
    [property: JsonPropertyName("band")] int? Band = null,
    [property: JsonPropertyName("held")] double? Held = null) : TrendSample
{
    /// <summary>A reading as the rules see it: its trend's rate and held rate (<c>TrendRate.Annotate</c> already ran).
    /// </summary>
    public GlucoseSample(Reading r) : this(r.T, r.Mgdl, r.Trend?.Rate, r.Trend?.Band, r.Trend?.Held) { }

    /// <summary>The sensor's LO (below what it measures): below every low threshold (SPEC §1).</summary>
    public bool IsLo => GlucoseRange.IsLo(Mgdl);

    /// <summary>The sensor's HI (above what it measures): above every high threshold.</summary>
    public bool IsHi => GlucoseRange.IsHi(Mgdl);
}

/// <summary>A logged treatment that can quiet alerts (deleted entries are never passed in).</summary>
public sealed record AlertTreatment(TreatmentKind Kind, DateTimeOffset At);

/// <summary>The current sensor's life (the live event's ss / se / sw): no <c>no_data</c> alert while it has ended or
/// warms up. The warm-up is the card's rule too (<see cref="SensorTiming"/>, contracts/sensor/life.json).</summary>
public sealed record SensorWindow(DateTimeOffset Start, DateTimeOffset End, DateTimeOffset WarmupEnd)
{
    public SensorWindow(DateTimeOffset start, DateTimeOffset end, DateTimeOffset warmupEnd, Word says)
        : this(start, end, warmupEnd) => Says = says;

    /// <summary>The warm-up state lasts until the first reading, at most this long past the warm-up's end.</summary>
    public const double WarmupGrace = SensorTiming.WarmupGrace;

    /// <summary>What stands behind a sensor's end once it has passed (SPEC §1 "A source that must be asked").</summary>
    public abstract record Word
    {
        Word() { }

        /// <summary>Whoever reads the sensor says so: nothing more is expected of it.</summary>
        public sealed record Holds : Word;

        /// <summary>The source has to be asked, and last answered then (null = not in this run): only that it still
        /// knows no other sensor keeps no data quiet, so its silence never passes for "no sensor".</summary>
        public sealed record Asked(DateTimeOffset? At) : Word;
    }

    /// <summary>Swift's <c>word</c>.</summary>
    public Word Says { get; init; } = new Word.Holds();

    /// <summary>Another sensor is on, although nobody has said so: this end quiets nothing any more
    /// (<c>SensorEndedNotice.Disproves</c>).</summary>
    public bool Disproved { get; init; }

    public bool HasEnded(DateTimeOffset t) => t >= End;

    /// <summary>Warming up: started, no reading of this sensor yet, and not more than the grace past the warm-up's end.
    /// </summary>
    public bool IsWarmingUp(DateTimeOffset t, DateTimeOffset? latestReading) =>
        SensorTiming.Warming(
            start: Start.TimeIntervalSince1970, warmupEnd: WarmupEnd.TimeIntervalSince1970,
            latest: latestReading?.TimeIntervalSince1970, now: t.TimeIntervalSince1970);

    /// <summary>No reading is expected: the sensor has ended for sure, or is warming up.</summary>
    public bool ExpectsNoReading(DateTimeOffset t, DateTimeOffset? latestReading) =>
        HasEnded(t) && Says is Word.Holds || IsWarmingUp(t, latestReading);

    /// <summary>A reading this long past the end (s) is another sensor's, which the source doesn't know of: none sends
    /// on for so long.</summary>
    public const double OutlivedAfter = 24 * 3600;

    /// <summary>Its end is over as a reason for quiet: disproved, or the newest <paramref name="reading"/> is another
    /// sensor's.</summary>
    public bool IsOutlived(DateTimeOffset? reading) => Disproved || reading?.TimeIntervalSince(End) > OutlivedAfter;

    /// <summary>The sensor has ended by its time, and that is the source's to confirm.</summary>
    internal bool MustAsk(DateTimeOffset t) => HasEnded(t) && Says is not Word.Holds;

    /// <summary>When the source last said that it has ended (null = not since its end).</summary>
    internal DateTimeOffset? SaidEnded => Says is Word.Asked { At: { } at } && at >= End ? at : null;
}

/// <summary>One firing of an alert (SPEC §4 fields): <c>Id</c> random per firing; a clear repeats the id of the firing
/// it ends.</summary>
/// <param name="Reading">The reading that triggered it (<c>no_data</c>: the last reading, may be null).</param>
/// <param name="Threshold">The threshold that matched (mg/dL, mg/dL/min, or minutes for <c>no_data</c>).</param>
/// <param name="N">1 for the first firing of the episode, 2… for the next ones.</param>
/// <param name="Treated">Answering treatments acknowledged in the headline: 0, 1, or 2 for two or more.</param>
public sealed record AlertFiring(
    [property: JsonPropertyName("id")] string Id,
    [property: JsonPropertyName("kind")] AlertKind Kind,
    [property: JsonPropertyName("at")] DateTimeOffset At,
    [property: JsonPropertyName("threshold")] double Threshold,
    [property: JsonPropertyName("n")] int N,
    [property: JsonPropertyName("treated")] int Treated,
    [property: JsonPropertyName("reading")] GlucoseSample? Reading = null)
{
    public string Headline => Kind.Headline(Treated);

    /// <summary>16 lowercase hex characters (SPEC §4).</summary>
    internal static string NewId(Func<ulong> rng) => rng().ToString("x16", CultureInfo.InvariantCulture);
}

/// <summary>Why an episode is quiet now (the UI words it with <see cref="MuteCopy"/>).</summary>
[JsonConverter(typeof(QuietReasonJson))]
public abstract record QuietReason
{
    QuietReason() { }

    /// <summary>A treatment logged at <c>At</c> quiets it until <c>Until</c>.</summary>
    public sealed record Treatment(TreatmentKind Kind, DateTimeOffset At, DateTimeOffset Until) : QuietReason;
    /// <summary>Falling back below the high threshold within the falling rule's window; no end of its own.
    /// <c>InMinutes</c> null = not said (the logic in its own process, docs/67).</summary>
    public sealed record FallingBack(int? InMinutes) : QuietReason;
    /// <summary>Rising back into range within the rising rule's window (#193); no end of its own.</summary>
    public sealed record RisingBack(int? InMinutes) : QuietReason;
    /// <summary>This device's Mute of the side.</summary>
    public sealed record SideMuted(DateTimeOffset Until) : QuietReason;
    /// <summary>This device's Mute all (<c>Mutes.MuteAllForever</c> = until turned off).</summary>
    public sealed record AllMuted(DateTimeOffset Until) : QuietReason;
}

/// <summary>A quiet reason as Swift writes an enum with values: <c>{"sideMuted": {"until": …}}</c>, a value without a
/// name <c>_0</c>.</summary>
public sealed class QuietReasonJson : JsonConverter<QuietReason>
{
    static readonly EpochSecondsJson seconds = new();

    public override QuietReason Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        TreatmentKind? kind = null;
        DateTimeOffset? at = null, until = null;
        int? minutes = null;
        Expect(ref reader, JsonTokenType.StartObject);
        reader.Read();
        Expect(ref reader, JsonTokenType.PropertyName);
        var name = reader.GetString();
        reader.Read();
        Expect(ref reader, JsonTokenType.StartObject);
        while (reader.Read() && reader.TokenType == JsonTokenType.PropertyName)
        {
            var key = reader.GetString();
            reader.Read();
            switch (key)
            {
                case "_0" when name == "treatment":
                    Expect(ref reader, JsonTokenType.String);
                    kind = TreatmentKind.FromRawValue(reader.GetString());
                    break;
                case "at": at = seconds.Read(ref reader, typeof(DateTimeOffset), options); break;
                case "until": until = seconds.Read(ref reader, typeof(DateTimeOffset), options); break;
                case "inMinutes": minutes = reader.GetInt32(); break;
                default: reader.Skip(); break;
            }
        }
        reader.Read();
        Expect(ref reader, JsonTokenType.EndObject);
        return (name, kind, at, until, minutes) switch
        {
            ("treatment", { } k, { } a, { } u, _) => new QuietReason.Treatment(k, a, u),
            ("fallingBack", _, _, _, var m) => new QuietReason.FallingBack(m),
            ("risingBack", _, _, _, var m) => new QuietReason.RisingBack(m),
            ("sideMuted", _, _, { } u, _) => new QuietReason.SideMuted(u),
            ("allMuted", _, _, { } u, _) => new QuietReason.AllMuted(u),
            _ => throw new JsonException("not a quiet reason"),
        };
    }

    static void Expect(ref Utf8JsonReader reader, JsonTokenType type)
    {
        if (reader.TokenType != type) throw new JsonException("not a quiet reason");
    }

    public override void Write(Utf8JsonWriter writer, QuietReason value, JsonSerializerOptions options)
    {
        void Time(string key, DateTimeOffset t)
        {
            writer.WritePropertyName(key);
            seconds.Write(writer, t, options);
        }

        void Minutes(int? minutes)
        {
            if (minutes is { } m) writer.WriteNumber("inMinutes", m);
        }

        writer.WriteStartObject();
        switch (value)
        {
            case QuietReason.Treatment q:
                writer.WriteStartObject("treatment");
                writer.WriteString("_0", q.Kind.RawValue);
                Time("at", q.At);
                Time("until", q.Until);
                break;
            case QuietReason.FallingBack q:
                writer.WriteStartObject("fallingBack");
                Minutes(q.InMinutes);
                break;
            case QuietReason.RisingBack q:
                writer.WriteStartObject("risingBack");
                Minutes(q.InMinutes);
                break;
            case QuietReason.SideMuted q:
                writer.WriteStartObject("sideMuted");
                Time("until", q.Until);
                break;
            case QuietReason.AllMuted q:
                writer.WriteStartObject("allMuted");
                Time("until", q.Until);
                break;
        }
        writer.WriteEndObject();
        writer.WriteEndObject();
    }
}
