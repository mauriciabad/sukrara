// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>How an online source is doing as the person sees it (contracts/sources/health.json; docs/44 "Living with two
/// apps"): one state from the last call's outcome, whether the PC has a network, and the newest reading's age. The
/// panel, Settings › Source and setup's Connect say it in words; the no-data alert still counts from the reading's
/// time. Android <c>SourceHealth</c>.</summary>
public static class SourceHealth
{
    /// <summary>The last call's outcome (null = nothing asked yet).</summary>
    public enum Outcome
    {
        /// <summary>The site answered.</summary>
        Ok,
        /// <summary>No answer (DNS, TLS, timeout, refused connection).</summary>
        Network,
        /// <summary>5xx, or an answer that isn't the site's.</summary>
        Server,
        /// <summary>404: not a Nightscout at that address.</summary>
        NotFound,
        /// <summary>401 / 403: the token or API secret.</summary>
        Refused,
        /// <summary>429: the site asked to wait.</summary>
        RateLimited,
        /// <summary>LibreLinkUp asks the person to accept new terms (login status 4).</summary>
        Terms,
        /// <summary>LibreLinkUp: the account follows no one, or no longer the person picked.</summary>
        NotShared,
        /// <summary>LibreLinkUp refuses this client (a version it asks for, an endpoint gone): Abbott changed
        /// it.</summary>
        Retired,
        /// <summary>LibreLinkUp's region answers HTTP 911: LibreView is down for maintenance (docs/45).</summary>
        Maintenance,
    }

    public enum State
    {
        Connecting, Live, Late, NoNewReadings, Offline, Unreachable, SignedOut, RateLimited,
        /// <summary>LibreLinkUp's own: new terms to accept, no one shares (any more), stopped answering
        /// Sukrara.</summary>
        ActionNeeded, NotShared, Stopped,
        /// <summary>The source answers and its sensor warms up: nothing new until the warm-up's end (the newest reading
        /// is the old sensor's).</summary>
        WarmingUp,
        /// <summary>LibreView is down for maintenance: an expected wait, not an error; it ends with the first normal
        /// answer.</summary>
        Maintenance,
    }

    /// <summary>Newer than this is live; up to <see cref="SilentAfter"/> late (readings come in gaps); older: nothing
    /// new reaches the site.</summary>
    public const double LateAfter = 420;
    public const double SilentAfter = 900;

    /// <summary>The state for the last call's <paramref name="outcome"/>, the network, the newest reading's age and
    /// whether the source's sensor is <paramref name="warmingUp"/> (an answer then says <see cref="State.WarmingUp"/>,
    /// whatever the age). The Mac's <c>state(outcome:…)</c>.</summary>
    public static State Of(Outcome? outcome, bool online, double? newestAge, bool warmingUp = false)
    {
        // a refusal or a rate limit says so whatever the network
        switch (outcome)
        {
            case Outcome.Refused: return State.SignedOut;
            case Outcome.RateLimited: return State.RateLimited;
            case Outcome.Terms: return State.ActionNeeded;
            case Outcome.NotShared: return State.NotShared;
            case Outcome.Retired: return State.Stopped;
            case Outcome.Maintenance: return State.Maintenance;
        }
        if (!online) return State.Offline;
        switch (outcome)
        {
            case null: return State.Connecting;
            case Outcome.Network or Outcome.Server or Outcome.NotFound: return State.Unreachable;
            default:
                if (warmingUp) return State.WarmingUp;
                if (newestAge is not { } age) return State.NoNewReadings;
                if (age <= LateAfter) return State.Live;
                return age <= SilentAfter ? State.Late : State.NoNewReadings;
        }
    }

    /// <summary>The source's <paramref name="sensor"/> (its start and the default warm-up) is warming up at
    /// <paramref name="now"/>, the newest reading taken at <paramref name="latest"/>
    /// (<see cref="SensorTiming.Warming"/>: no reading since its start).</summary>
    public static bool Warming(WearerSensor? sensor, DateTimeOffset? latest, DateTimeOffset now) =>
        sensor is { } s
        && SensorTiming.Warming(s.Start, s.WarmupEnd, latest?.TimeIntervalSince1970, now.TimeIntervalSince1970);
}
