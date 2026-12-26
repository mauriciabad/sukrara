// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>What the source says now of its sensor's end (unix s), as <c>SensorTiming.Phase</c> reads it.</summary>
/// <param name="End">Null = none known.</param>
/// <param name="EndedAt">When the source said that it ended (null = it doesn't say).</param>
/// <param name="SourceStart">When the source started (null = long ago).</param>
/// <param name="Start">0 = not said: every reading is this sensor's.</param>
/// <param name="Id">The source's identity of the sensor (null = none).</param>
/// <param name="SaidAt">When the source last answered without knowing another sensor (null = not since the end,
/// <c>long.MaxValue</c> = it says so now; <c>SensorWindow.Word</c>).</param>
/// <param name="Dated">Its dates are the sensor's own; false = someone typed the start in (a Nightscout
/// site's).</param>
public sealed record SensorEndNow(
    long? End, long? EndedAt = null, long? SourceStart = null, long Start = 0, string? Id = null,
    long? SaidAt = long.MaxValue, bool Dated = true)
{
    /// <summary>The source itself stands behind the end, its <paramref name="latest"/> reading being the last: it
    /// answered after the readings had stopped.</summary>
    public bool Said(long? latest) =>
        // from the very second of the end, as no data is quiet from then on (`SensorWindow.SaidEnded`)
        SaidAt is { } said && End is { } end && said >= (EndedAt == null ? end : 0)
        && said > (latest is { } l ? l + SensorEndedNotice.Stopped : 0);

    /// <summary>Since when nothing was heard of it: its <paramref name="latest"/> reading, or the source's start (one
    /// ahead of the clock says nothing).</summary>
    public long? Heard(long? latest, long now) => SensorEndedNotice.Newest(latest, Started(now));

    long? Started(long now) => SourceStart <= now ? SourceStart : null;

    public SensorPhase Phase(long? latest, long now) =>
        SensorTiming.Phase(
            start: Start, warmupEnd: Start, end: End ?? double.PositiveInfinity, latest: latest, now: now,
            endedAt: EndedAt, sourceStart: Started(now));
}

/// <summary>THE rules of <i>Sensor ended</i> on a device that doesn't read the wearer's own sensor (SPEC §10; Android's
/// SensorEndedNotice the same): a follower's phone, every Mac and every PC. No data is quiet from the sensor's end on,
/// so this one notice says that the readings stopped.
/// <para>Only while the source itself stands behind the end: a PC that was cut off while a new sensor went on says
/// nothing here, its no data rings (SPEC §1 "A source that must be asked"). Android's no data stays quiet then, so its
/// notice rings with other words.</para> An end that another sensor has disproved (<see cref="Disproves"/>) is over: no
/// data counts as always, and nothing is said here.</summary>
public sealed class SensorEndedNotice(SensorEndedNotice.State? saved = null)
{
    /// <summary>What it does: ring, show without sound (a restart, readings that were back only for a moment), or go.
    /// </summary>
    public enum Effect { Ring, Show, Clear }

    /// <summary>As saved, also once it went: the sensor it is about (<c>Id</c>, <c>End</c> unix s), whether it is
    /// <c>Up</c>, whether this stop rang (false = <i>Mute All</i> holds it, or it is <c>Shown</c> without sound until
    /// no data is on again) and when it last did or was so shown, and whether the person dismissed it.</summary>
    public sealed record State
    {
        [JsonPropertyName("end"), JsonRequired] public long End { get; init; }
        [JsonPropertyName("id")] public string? Id { get; init; }
        [JsonPropertyName("rang"), JsonRequired] public bool Rang { get; init; }
        [JsonPropertyName("seen"), JsonRequired] public bool Seen { get; init; }
        [JsonPropertyName("up"), JsonRequired] public bool Up { get; init; } = true;
        /// <summary>Its words: <i>Sensor ended</i>, or only that no readings come (the dates aren't the sensor's own).
        /// </summary>
        [JsonPropertyName("sure"), JsonRequired] public bool Sure { get; init; } = true;
        [JsonPropertyName("rangAt")] public long? RangAt { get; init; }
        /// <summary>The first reading back after its first ring, and after its last one (null = none).</summary>
        [JsonPropertyName("backAt")] public long? BackAt { get; init; }
        [JsonPropertyName("againAt")] public long? AgainAt { get; init; }
        /// <summary>Those readings have proved another sensor. Null = no (as saved by an earlier version
        /// too).</summary>
        [JsonPropertyName("disproved")] public bool? Disproved { get; init; }
        /// <summary>A ring was taken back at once, so it didn't count (once per sensor).</summary>
        [JsonPropertyName("takenBack")] public bool? TakenBack { get; init; }
        /// <summary>The newest reading known while it is up, and when one last came that was newer and yet
        /// old.</summary>
        [JsonPropertyName("latest")] public long? Latest { get; init; }
        [JsonPropertyName("lateAt")] public long? LateAt { get; init; }
        /// <summary>It is up without sound, and rings once no data is on again. Null = no (as saved by an earlier
        /// version too).</summary>
        [JsonPropertyName("shown")] public bool? Shown { get; init; }

        /// <summary>The person can see it.</summary>
        public bool Visible => Up && (Rang || Shown == true);

        /// <summary><paramref name="sensor"/> is the one this was about: by its id, or without one by its end. A new
        /// sensor in between was seen running, which has dropped this one already.</summary>
        internal bool IsOf(SensorEndNow sensor, long? latest)
        {
            if (sensor.Id != null && Id != null) return sensor.Id == Id;
            if (sensor.End is not { } other) return !(latest - End > Recent);
            return Math.Abs(other - End) <= Recent;
        }

        /// <summary>Readings were back for <see cref="Again"/> since the last ring, gaps or not, the newest at
        /// <paramref name="latest"/>. None seen coming back: they came while this PC was closed or cut off, and count
        /// from the ring.</summary>
        internal bool StoppedAgain(long? latest) => latest - (AgainAt ?? RangAt) >= Again;
    }

    /// <summary>Told at most this long after it ended (s) by a device that has read nothing of that sensor: who follows
    /// since today hears nothing of last week's. One that has read it tells whenever it learns of the end: a PC can
    /// sleep through it, and its no data is quiet by then.</summary>
    public const long Recent = 12 * 3600;
    /// <summary>A reading this old (s) or newer is one of now.</summary>
    internal const long Stopped = (long)SensorTiming.StoppedAfter;
    /// <summary>A reading this long past the end (s) is another sensor's: no sensor sends for longer than its 12 extra
    /// hours.</summary>
    internal const long Another = (long)SensorWindow.OutlivedAfter;
    /// <summary>Readings that come this long after the first one back (s) are another sensor's, or of one that hasn't
    /// ended.</summary>
    internal const long ComeBack = 3600;
    /// <summary>Readings back for this long since the last ring (s), and the next stop rings too.</summary>
    internal const long Again = 15 * 60;
    /// <summary>A reading this soon after the ring (s) came with the same answer of the source.</summary>
    internal const long SameAnswer = 10;

    /// <summary>What to save: the notice up, or the last one, so that the same stop never rings twice. Null = none yet.
    /// Swift's <c>state</c>.</summary>
    public State? Saved { get; private set; } = saved;

    State? Up => Saved is { Up: true } ? Saved : null;

    internal static long? Newest(long? a, long? b) => a >= b ? a : b ?? a;

    /// <summary>The rules at <paramref name="now"/>: the source's <paramref name="sensor"/> (null = it says nothing of
    /// it now, which changes nothing), its newest reading's time (<paramref name="latest"/>), whether the notice and
    /// the alerts are on, and this device's Mute all (<paramref name="muteAllUntil"/>, 0 = off).
    /// <paramref name="quietUntil"/>: no data is off until then, by the night rule or by the day's alone
    /// (<c>AlertSettings.NoDataOffUntil</c>, 0 = it isn't): it shows without sound, and rings then.</summary>
    public Effect? Evaluate(
        SensorEndNow? sensor, long? latest, bool on, long muteAllUntil, long now, long quietUntil = 0)
    {
        if (!on) return End();
        var phase = sensor?.Phase(latest, now);
        var fresh = now - latest <= Stopped ? latest : null;
        // running or warming up: another sensor (or the same one, its end moved)
        if (phase is SensorPhase.Active or SensorPhase.Warming)
        {
            var gone = fresh is { } r ? Back(r, now) : End();
            if (sensor!.Id == null || sensor.Id != Saved?.Id) Saved = null;
            return gone;
        }
        // a reading of now: it still sends, whatever the source says of it: a wearer's phone with 0.26.0 says *ended*
        // at the planned end
        if (fresh is { } sends) return Back(sends, now);
        if (sensor == null) return null;
        // noted when it comes, also while a start still gives the readings their time
        Late(sensor, latest, now);
        if (phase != SensorPhase.Ended) return null;
        if (now - Heard(sensor, latest, now) <= Stopped) return null;
        if (Disproves(sensor, latest)) return End();
        if (!sensor.Said(latest)) return null;
        var muted = muteAllUntil > now;
        var quiet = !muted && quietUntil > now;
        var was = Saved?.IsOf(sensor, latest) == true ? Saved : null;
        // readings were back for long enough since the last ring: this is another stop, to be told as the first one
        var again = was is { Rang: true } && was.StoppedAgain(latest);
        if (was is not { Up: true } up)
        {
            var passed = sensor.End > 0 && sensor.End <= now ? sensor.End : null;
            if (Newest(passed, latest) is not { } ended) return null;
            var read = latest > sensor.Start;
            if (!read && now - ended > Recent) return null;
            var told = was?.Rang == true && !again;
            var rings = !told && !muted && !quiet;
            var shows = !told && quiet;
            Saved = new State
            {
                End = sensor.End ?? was?.End ?? ended,
                Id = sensor.Id ?? was?.Id,
                Rang = told || rings,
                Sure = sensor.Dated,
                RangAt = rings || shows ? now : was?.RangAt,
                // the hour goes on over a stop and its ring
                BackAt = was?.BackAt,
                AgainAt = rings || shows ? null : was?.AgainAt,
                TakenBack = was?.TakenBack,
                Shown = shows ? true : null,
                Latest = latest,
            };
            return told || shows ? Effect.Show : rings ? Effect.Ring : null;
        }
        if (again && muted)
        {
            Saved = up with { Rang = false, Seen = false };
            return Effect.Clear;
        }
        if (up.Rang && !again || muted) return null;
        // already there without sound
        if (quiet && !again && up.Visible) return null;
        Saved = up with { Rang = !quiet, Shown = quiet ? true : null, Seen = false, RangAt = now, AgainAt = null };
        return quiet ? Effect.Show : Effect.Ring;
    }

    /// <summary>Another sensor is on, although nobody has said so: the end <paramref name="sensor"/> tells of quiets no
    /// data no more (SPEC §1). Its readings still came an hour after the first one that followed the ring, or its
    /// <paramref name="latest"/> one is more than a day past the end.</summary>
    public bool Disproves(SensorEndNow? sensor, long? latest) =>
        sensor != null
        && (latest - sensor.End > Another || Saved is { Disproved: true } s && s.IsOf(sensor, latest));

    /// <summary>The person dismissed or clicked it away: it stays away until the readings come back and stop again. One
    /// shown without sound has told them, so it doesn't ring later. Swift's <c>seen()</c>.</summary>
    public void Seen()
    {
        if (Up is { } up) Saved = up with { Seen = true, Rang = up.Visible, Shown = null };
    }

    /// <summary>This PC's clock was set back by <paramref name="delta"/> (s): its own times move with it, never the
    /// sensor's end.</summary>
    public void ShiftBack(long delta)
    {
        if (Saved is not { } s) return;
        Saved = s with
        {
            RangAt = s.RangAt - delta,
            BackAt = s.BackAt - delta,
            AgainAt = s.AgainAt - delta,
            Latest = s.Latest - delta,
            LateAt = s.LateAt - delta,
        };
    }

    /// <summary>After a restart: what is up shows again without sound, unless it was dismissed.</summary>
    public Effect? Resume() => Up is { Visible: true, Seen: false } ? Effect.Show : null;

    /// <summary>Another person's readings, or none any more: nothing of the last sensor is kept.</summary>
    public Effect? Clear()
    {
        var gone = End();
        Saved = null;
        return gone;
    }

    /// <summary>When to evaluate again without a new input: when the readings will have stopped, or the end of what
    /// holds it (Mute all, <paramref name="quietUntil"/>); null = never.</summary>
    public long? NextCheckAt(SensorEndNow? sensor, long? latest, long muteAllUntil, long now, long quietUntil = 0)
    {
        var stopped = sensor is null ? 0 : Heard(sensor, latest, now) + Stopped + 1 ?? 0;
        if (Up is { } up)
        {
            // told, and nothing has come back since
            if (up.Rang && !up.StoppedAgain(latest)) return null;
            // held, or another stop to tell; after a start or a wake the readings get their time first
            var held = Math.Max(muteAllUntil > now ? muteAllUntil : quietUntil, stopped);
            return held > now && held != long.MaxValue ? held : null;
        }
        if (sensor?.End is not { } end) return null;
        // said to have ended, its planned end doesn't count
        var at = Math.Max(sensor.EndedAt == null ? end : 0, stopped);
        return at > now ? at : null;
    }

    /// <summary>While it is up, a newer reading that is old already: the rest of what was missed may be right behind it
    /// (a Bluetooth backlog comes oldest hour first), or a source is always this late. The readings get their time
    /// again, as after a start.</summary>
    void Late(SensorEndNow sensor, long? latest, long now)
    {
        if (Up is not { } was || !was.IsOf(sensor, latest) || latest == null || latest == was.Latest) return;
        Saved = was with { LateAt = latest > was.Latest ? now : was.LateAt, Latest = latest };
    }

    /// <summary>Since when nothing was heard of <paramref name="sensor"/>, the readings that came late counted from
    /// when they came.</summary>
    long? Heard(SensorEndNow sensor, long? latest, long now)
    {
        var late = Up is { } up && up.IsOf(sensor, latest) && up.LateAt <= now ? up.LateAt : null;
        return Newest(sensor.Heard(latest, now), late);
    }

    Effect? End()
    {
        if (Up is not { } was) return null;
        // held it never rang: nothing to remember
        Saved = was.Rang || was.TakenBack == true || was.BackAt != null
            ? was with { Up = false, Seen = false, Shown = null } : null;
        return was.Visible ? Effect.Clear : null;
    }

    /// <summary>Readings come (again), the newest at <paramref name="latest"/>: it goes, and what they prove is
    /// remembered. </summary>
    Effect? Back(long latest, long now)
    {
        if (Saved is not { } was || !was.Rang && was.BackAt == null) return End();
        Effect? gone = was.Visible ? Effect.Clear : null;
        if (was is { Up: true, Rang: true } && was.TakenBack != true && now - was.RangAt is >= 0 and <= SameAnswer)
        {
            // the answer it rang at brought them: that ring told nothing
            was = was with { Rang = false, TakenBack = true };
        }
        else
        {
            var since = was.BackAt <= latest ? was.BackAt.Value : latest;
            was = was with
            {
                BackAt = since,
                AgainAt = was.AgainAt <= latest ? was.AgainAt : latest,
                Disproved = latest - since >= ComeBack ? true : was.Disproved,
            };
        }
        Saved = was with { Up = false, Seen = false, Shown = null };
        return gone;
    }
}
