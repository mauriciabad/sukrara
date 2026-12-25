// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>THE sensor life of a source that doesn't say all of it (contracts/sources/sensor-life.json, docs/44
/// decision 10): the source's start or a manual one, with the source's wear length. The card's warm-up and time left,
/// <i>Sensor ended</i> (no data stays quiet) and the alert rules' sensor window take what it gives.</summary>
public static class SensorLives
{
    /// <summary>What a source says of the sensor's life (sources.json <c>life</c>).</summary>
    public enum Life
    {
        /// <summary>Its start and length (another Sukrara relays its wearer's).</summary>
        Full,
        /// <summary>The start, not the length (LibreLinkUp, Juggluco).</summary>
        Start,
        /// <summary>A start only when one is logged (a Nightscout site's Sensor Start), never the length.</summary>
        MaybeStart,
        /// <summary>The end at most (CareLink's time left), never the start: start = end − the wear length.</summary>
        MaybeEnd,
        /// <summary>Nothing (Dexcom Share).</summary>
        None,
    }

    extension(Life life)
    {
        /// <summary>A manual start may stand in for the start (your glucose only).</summary>
        public bool TakesManualStart => life is Life.MaybeStart or Life.MaybeEnd or Life.None;
    }

    /// <summary>The sensor a source said: its id (a new id = a new sensor) and start (epoch s), or its end instead
    /// (life <c>MaybeEnd</c>: the start is then the end less the wear length).</summary>
    public sealed record Said(string Id, int? Start = null, int? End = null);

    /// <summary>Where the start came from.</summary>
    public enum From { Source, Manual }

    /// <summary>The sensor's life (epoch s). <c>Id</c> = the source's, or <c>manual-&lt;start&gt;</c> (a new manual
    /// start is a new sensor).</summary>
    public sealed record Sensor(string Id, int Start, int WarmupEnd, int End, From From)
    {
        /// <summary>As the card and the alert rules take a sensor.</summary>
        public WearerSensor Wearer => new(Start, End, WarmupEnd);
    }

    /// <summary>The life by the contract's rule at <paramref name="now"/> (the Mac's <c>life(_:…)</c>): the source's
    /// start (not ahead of now) or the manual one (a life that takes it, your glucose, not ahead of now), the newer,
    /// the source's on a tie; the wear length <paramref name="wearMin"/> (minutes; 0 or less = the default). Null =
    /// unknown.</summary>
    public static Sensor? Of(Life life, Person person, Said? said, double wearMin, int? manualStart, double now)
    {
        var wear = wearMin > 0 ? (int)(wearMin * 60) : (int)SensorTiming.DefaultWear;
        // the source's start, or its end less the wear length; not ahead of now
        var start = said?.Start ?? said?.End - wear;
        var source = start <= now ? start : null;
        var manual = life.TakesManualStart && person == Person.Yours && manualStart > 0 && manualStart <= now
            ? manualStart : null;
        static Sensor Sensor(string id, int start, int end, From from) =>
            new(id, start, start + (int)SensorTiming.DefaultWarmup, end, from);
        if (source is { } s && (manual is not { } newer || s >= newer))
            return Sensor(said!.Id, s, said.End ?? s + wear, From.Source);
        return manual is { } m ? Sensor($"manual-{m}", m, m + wear, From.Manual) : null;
    }

    /// <summary>The state at <paramref name="now"/>, the newest reading at <paramref name="latest"/>
    /// (<see cref="SensorTiming.Phase"/>).</summary>
    public static SensorPhase State(Sensor s, double? latest, double now) =>
        SensorTiming.Phase(s.Start, s.WarmupEnd, s.End, latest, now);

    /// <summary>The earliest manual start that still leaves the sensor running at <paramref name="now"/> with
    /// <paramref name="wearMin"/> (a start before it would be already ended).</summary>
    public static double EarliestStart(double wearMin, double now) =>
        now - (wearMin > 0 ? wearMin * 60 : SensorTiming.DefaultWear) + 60;
}

/// <summary>What the sensor-life rule takes from the settings (schema <c>source.person</c>, the sources' wear lengths,
/// <c>sensor.manualStart</c>): read together so one change re-applies the sensor once.</summary>
/// <param name="WearMin">Minutes, by source (<c>SourceKind.Wear</c>'s setting, coerced by its format).</param>
/// <param name="ManualStart">Epoch s, 0 = none.</param>
public sealed record SensorLifeSettings(
    Person Person = Person.Yours, ValueMap<SourceKind, double>? WearMin = null, int ManualStart = 0)
{
    public ValueMap<SourceKind, double> WearMin { get; init; } = WearMin ?? ValueMap<SourceKind, double>.Empty;

    /// <summary>This PC's: whatever it reads takes the manual start and the wear lengths (it rings no sensor reminders,
    /// and isn't asked whose glucose it is), so the person is always yours here.</summary>
    public SensorLifeSettings(SettingsStoring store) : this(
        Person.Yours,
        SourceKind.AllCases.Where(k => k.Wear != null).ToValueMap(k => k, k => store.Number(k.Wear!)),
        (int)store.Value(WindowsSettings.ManualStart))
    { }

    /// <summary><paramref name="kind"/>'s sensor by <see cref="SensorLives.Of"/>; null for a source that says all of
    /// it. </summary>
    public SensorLives.Sensor? Life(SourceKind kind, SensorLives.Said? said, double now) =>
        kind.Life == SensorLives.Life.Full ? null
        : SensorLives.Of(
            kind.Life, Person, said, WearMin.GetValueOrDefault(kind), ManualStart > 0 ? ManualStart : null, now);
}
