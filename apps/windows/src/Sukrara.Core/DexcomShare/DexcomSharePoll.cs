// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;

namespace Sukrara.Core;

/// <summary>When Dexcom Share is asked next (contracts/sources/dexcomshare/poll.json; Android's <c>DexcomSharePoll</c>
/// passes the same cases). Whole seconds, as the contract counts them.</summary>
public static class DexcomSharePoll
{
    /// <summary>A sensor's reading every 5 minutes.</summary>
    internal const int Cadence = 300;
    public const int Margin = 20;
    internal const int MarginDown = 5;
    internal const int MarginHold = 2;
    internal const int MarginMax = 150;
    internal static readonly ValueList<int> Retry = [30, 60, 90];
    internal const int Minimum = 15;
    internal static readonly ValueList<int> Backoff = [60, 120, 300, 600];
    internal static readonly ValueList<int> Refused = [900];
    internal static readonly ValueList<int> Locked = [1800, 3600];
    internal const int RateLimitedMin = 600;
    /// <summary>The longest wait a server is believed: a wrong number in one answer never ends the source.</summary>
    internal const int RateLimitedMax = 7 * 86_400;
    internal const int Retired = 1800;
    /// <summary>After this many odd answers to the readings call a new session is asked for, at most once in
    /// <see cref="RenewEvery"/>.</summary>
    internal const int RenewAfter = 3;
    internal const int RenewEvery = 3600;
    /// <summary><i>Sign in</i> stays greyed this long after the last sign-in a locked account refused
    /// (docs/56).</summary>
    public const int LockedForm = 900;

    /// <summary>What the answers taught about how late Share has a reading.</summary>
    /// <param name="Margin">How long after a reading is due it is asked for.</param>
    /// <param name="Streak">The readings in a row that were there at their first call.</param>
    /// <param name="Misses">The calls in a row that didn't have the reading due.</param>
    public sealed record Timing(int Margin = DexcomSharePoll.Margin, int Streak = 0, int Misses = 0)
    {
        /// <summary>After an answer at <paramref name="now"/> whose newest reading is <paramref name="found"/>,
        /// <paramref name="before"/> the newest known before it (null = none). A reading that wasn't there at its call and
        /// was at a later one says how late Share has it: the margin goes half the way there. In time
        /// <see cref="MarginHold"/> times in a row: a little sooner again. One more than a cadence old says nothing (a phone
        /// that was away caught up).</summary>
        public Timing Learned(long now, long? before, long? found)
        {
            if (found is not { } f || before is not { } b || f <= b)
                return before is { } last && now >= Due(last, now, Margin) ? this with { Misses = Misses + 1 } : this;
            var age = now - f;
            if (Misses > 0)
                return age > Cadence ? new Timing(Margin)
                    : new Timing((int)Math.Min(Margin + Math.Max(0, age - Margin + 1) / 2, MarginMax));
            return Streak + 1 >= MarginHold
                ? new Timing(Math.Max(Margin - MarginDown, DexcomSharePoll.Margin)) : new Timing(Margin, Streak + 1);
        }
    }

    /// <summary>When the reading after <paramref name="newest"/> should be there. One stamped ahead of this clock counts as
    /// now.</summary>
    static long Due(long newest, long now, int margin) => Math.Min(newest, now) + Cadence + margin;

    /// <summary>Seconds to the call after an answer. While the reading due isn't there: again after each of
    /// <see cref="Retry"/>, then once for each reading due.</summary>
    static int Timed(long now, long? newest, Timing timing)
    {
        if (newest is not { } last) return Cadence;
        var wait = Due(last, now, timing.Margin) - now;
        if (wait > 0) return (int)Math.Max(wait, Minimum);
        if (timing.Misses <= Retry.Count) return Retry[Math.Max(timing.Misses, 1) - 1];
        // how many more readings are due until one is at least `Minimum` away
        var more = (Minimum - wait + Cadence - 1) / Cadence;
        return (int)(wait + more * Cadence);
    }

    /// <summary>Whether the next round asks for a new session although nobody said the kept one is over:
    /// <paramref name="odd"/> = the odd answers since the last good one (<see cref="DexcomShareAnswer.Odd"/>),
    /// <paramref name="renewed"/> = when the last such try was (null = never).</summary>
    public static bool Renews(int odd, long now, long? renewed) =>
        odd >= RenewAfter && (renewed is not { } last || now - last >= RenewEvery);

    /// <summary>Seconds to the next call after a round that ended in <paramref name="outcome"/>; null = only when the
    /// person acts. <paramref name="failures"/> = the rounds in a row that ended in it. A refused password is tried once
    /// more by itself (a server in trouble has refused good ones), and never again. A locked account: long waits, a try
    /// during the lock makes it longer.</summary>
    public static int? After(
        DexcomShareRound.Outcome? outcome, int failures = 1, long now = 0, long? newest = null, Timing? timing = null,
        double? retryAfter = null)
    {
        int Step(ValueList<int> waits) => waits[Math.Min(Math.Max(failures, 1) - 1, waits.Count - 1)];
        return outcome switch
        {
            null => null,
            DexcomShareRound.Outcome.Ok => Timed(now, newest, timing ?? new Timing()),
            DexcomShareRound.Outcome.Refused => failures <= Refused.Count ? Step(Refused) : null,
            DexcomShareRound.Outcome.Retired => Retired,
            DexcomShareRound.Outcome.RateLimited =>
                (int)Math.Clamp(Math.Ceiling(retryAfter ?? 0), RateLimitedMin, RateLimitedMax),
            DexcomShareRound.Outcome.Locked => Step(Locked),
            _ => Step(Backoff),
        };
    }
}

/// <summary>What the sign-ins of one account left behind (poll.json <c>tries</c>; Android's <c>DexcomTries</c> passes the
/// same cases), kept with it: a restart grants no try. Refusals and locks are counted apart, and only a sign-in Dexcom took
/// clears them: a lock, no network or a server in trouble between two refusals never makes the next one the first
/// again.</summary>
public sealed record DexcomShareTries
{
    [JsonRequired] public int Refusals { get; init; }
    /// <summary>Epoch seconds, as every time here.</summary>
    [JsonRequired] public long RefusedAt { get; init; }
    [JsonRequired] public int Locks { get; init; }
    [JsonRequired] public long LockedAt { get; init; }

    /// <summary>After a sign-in that met <paramref name="outcome"/>; anything but a refusal or a lock leaves it as it
    /// is.</summary>
    public DexcomShareTries After(DexcomShareRound.Outcome? outcome, long now) => outcome switch
    {
        DexcomShareRound.Outcome.Refused => this with { Refusals = Refusals + 1, RefusedAt = now },
        DexcomShareRound.Outcome.Locked => this with { Locks = Locks + 1, LockedAt = now },
        _ => this,
    };

    /// <summary>After a round that ended so.</summary>
    public DexcomShareTries After(DexcomShareRound.End end, long now) =>
        (end.SignedIn ? new DexcomShareTries() : this).After(end.Outcome, now);

    /// <summary>Seconds until the source may sign in by itself: both waits count, the longer one holds. 0 = now, null =
    /// never, only the person. A clock set back never makes a wait longer than it was.</summary>
    public int? Wait(long now)
    {
        int? Left(DexcomShareRound.Outcome outcome, int count, long at) =>
            count == 0 ? 0
            : DexcomSharePoll.After(outcome, count) is { } wait ? (int)Math.Clamp(at + wait - now, 0, wait) : null;
        return Left(DexcomShareRound.Outcome.Refused, Refusals, RefusedAt) is { } refused
            && Left(DexcomShareRound.Outcome.Locked, Locks, LockedAt) is { } locked
                ? Math.Max(refused, locked) : null;
    }
}
