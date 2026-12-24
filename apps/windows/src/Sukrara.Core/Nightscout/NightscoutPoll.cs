// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>When the Nightscout source asks the site again (contracts/sources/nightscout/poll.json): one cadence after
/// the newest reading plus the uploader's lag, never sooner than <see cref="MinWait"/>; overdue, every 30 s, then every
/// minute; after a failure the backoff (a site's longer Retry-After wins); refused, half an hour or a new
/// token.</summary>
public static class NightscoutPoll
{
    public const double MinWait = 15;
    public const double UploadLag = 45;
    public const double MinCadence = 60;
    public const double MaxCadence = 300;
    public const double Overdue = 30;
    public const double Late = 60;
    public const double LateAfter = 300;
    public static readonly ValueList<double> Backoff = [30, 60, 120, 300];
    public const double RefusedWait = 1800;

    /// <summary>Seconds to wait.</summary>
    /// <param name="newest">With <paramref name="previous"/>, the two newest reading times (epoch s).</param>
    /// <param name="failures">In a row (0 = the last call answered).</param>
    public static double Wait(
        double now, double? newest, double? previous, int failures, double? retryAfter = null, bool refused = false)
    {
        if (refused) return RefusedWait;
        if (failures > 0) return Math.Max(Backoff[Math.Min(failures - 1, Backoff.Count - 1)], retryAfter ?? 0);
        if (newest is not { } last) return Late;
        var cadence = previous is { } before ? Math.Clamp(last - before, MinCadence, MaxCadence) : MaxCadence;
        var due = last + cadence + UploadLag;
        if (now < due) return Math.Max(MinWait, due - now);
        return now - due > LateAfter ? Late : Overdue;
    }
}
