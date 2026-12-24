// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace Sukrara.Core;

/// <summary>One answer of Dexcom Share (contracts/sources/dexcomshare signin.json, readings.json
/// <c>answer</c>).</summary>
public abstract record DexcomShareAnswer
{
    DexcomShareAnswer() { }

    /// <summary>A sign-in call's: the account's id, or the session's.</summary>
    public sealed record Id(string Value) : DexcomShareAnswer;

    /// <summary>The readings, oldest first (none: Share is off, no follower or no sensor).</summary>
    public sealed record Readings(ValueList<Reading> List) : DexcomShareAnswer;

    /// <summary>The session is no session any more: sign in again.</summary>
    public sealed record Expired : DexcomShareAnswer;

    /// <summary>The name, the password or the region: Dexcom doesn't say which.</summary>
    public sealed record Refused : DexcomShareAnswer;

    /// <summary>Too many refused sign-ins: the account is locked for a while, in Dexcom's own app too.</summary>
    public sealed record Locked : DexcomShareAnswer;

    /// <summary>Asked to wait (null = no time given).</summary>
    public sealed record RateLimited(double? RetryAfter) : DexcomShareAnswer;

    /// <summary>The service is gone.</summary>
    public sealed record Retired : DexcomShareAnswer;

    /// <summary>The server's own trouble, or a sign-in's answer Sukrara can't read.</summary>
    public sealed record Server : DexcomShareAnswer;

    /// <summary>The readings call answered something nobody knows: trouble, or the end of a session as no client has told
    /// of it.</summary>
    public sealed record Odd : DexcomShareAnswer;

    /// <summary>No answer at all.</summary>
    public sealed record Network : DexcomShareAnswer;

    /// <summary>Never an id.</summary>
    public sealed override string ToString() => this switch
    {
        Id => "id(***)",
        Readings r => $"readings({r.List.Count})",
        Expired => "expired",
        Refused => "refused",
        Locked => "locked",
        RateLimited r => $"rateLimited({r.RetryAfter?.ToString(CultureInfo.InvariantCulture) ?? "-"})",
        Retired => "retired",
        Server => "server",
        Odd => "odd",
        Network => "network",
        _ => throw new InvalidOperationException(),
    };
}

/// <summary>THE rules of Dexcom Share, the server the Dexcom app uploads its glucose to (contracts/sources/dexcomshare;
/// Android's <c>DexcomShare</c> passes the same cases): where it is asked, what is sent and what each answer means.
/// Pure.</summary>
public static partial class DexcomShare
{
    /// <summary>The reading id (sources.json <c>readings</c>).</summary>
    public const string ReadingId = "dexcom-share";

    /// <summary>Where an account lives, by the country its owner said they live in (regions.json).</summary>
    public enum Region { Us, Jp, Ous }

    extension(Region region)
    {
        public string Host => region switch
        {
            Region.Us => "share2.dexcom.com",
            Region.Jp => "share.dexcom.jp",
            _ => "shareous1.dexcom.com",
        };

        /// <summary>Share takes calls with its own application id only (docs/56 D9).</summary>
        public string ApplicationId => region == Region.Jp
            ? "d8665ade-9673-4e27-9ff6-92db4ce13d13" : "d89443d2-327c-4a6f-89e5-496bbb0317db";

        /// <summary>The one offered first, from this PC's own country (an ISO code; null = unknown).</summary>
        public static Region Of(string? country) => country?.ToUpperInvariant() switch
        {
            "US" or "PR" or "GU" or "VI" or "AS" or "MP" => Region.Us,
            "JP" => Region.Jp,
            _ => Region.Ous,
        };
    }

    // the calls

    public enum Call { Authenticate, Login, Read }

    extension(Call call)
    {
        public string Path => "/ShareWebServices/Services/" + call switch
        {
            Call.Authenticate => "General/AuthenticatePublisherAccount",
            Call.Login => "General/LoginPublisherAccountById",
            _ => "Publisher/ReadPublisherLatestGlucoseValues",
        };
    }

    public const double Timeout = 30;

    [GeneratedRegex(@"\A\+[0-9 ().\-]+\z")]
    private static partial Regex PhoneNumber();

    /// <summary><paramref name="typed"/> as it is sent: spaces around it go, and in a phone number (+ and the country
    /// code) the ones inside too.</summary>
    public static string AccountName(string typed)
    {
        var t = typed.Trim();
        return PhoneNumber().IsMatch(t) ? string.Concat(t.Where(c => !" ().-".Contains(c))) : t;
    }

    /// <summary><paramref name="a"/> and <paramref name="b"/> name one account, however they were typed.</summary>
    public static bool SameAccount(string a, string b) =>
        AccountName(a).Equals(AccountName(b), StringComparison.OrdinalIgnoreCase);

    internal const int MinutesMax = 1440;
    internal const int CountMax = 288;
    internal const int FullEvery = 3600;
    internal const int MinutesMin = 60;
    internal const int MinutesSlack = 10;

    /// <summary>How much a readings call asks for: the whole day at first and every <see cref="FullEvery"/>, else since
    /// the newest known.</summary>
    public sealed record Ask(int Minutes, int MaxCount)
    {
        /// <summary>The most Share gives: 24 hours.</summary>
        public static readonly Ask WholeDay = new(MinutesMax, CountMax);

        /// <summary>What to ask at <paramref name="now"/> (epoch s), with the newest reading known and the last time the
        /// whole day was asked for (null = never). The Mac's <c>DexcomShare.ask</c>.</summary>
        public static Ask For(long now, long? newest, long? lastFull)
        {
            if (newest is not { } n || lastFull is not { } full || now - full >= FullEvery) return WholeDay;
            var behind = Math.Max(0, now - n + 59) / 60 + MinutesSlack;
            var minutes = (int)Math.Clamp(behind, MinutesMin, MinutesMax);
            return new Ask(minutes, Math.Min(CountMax, (minutes + 4) / 5 * 2));
        }
    }

    // the answers

    /// <summary>One answer of <paramref name="call"/>.</summary>
    public static DexcomShareAnswer Answer(Call call, int code, ReadOnlySpan<byte> body, double? retryAfter = null) =>
        call == Call.Read ? Read(code, body, retryAfter) : Signed(code, body, retryAfter);

    /// <summary>One answer of either sign-in call: the account's id, then the session's.</summary>
    static DexcomShareAnswer Signed(int code, ReadOnlySpan<byte> body, double? retryAfter)
    {
        var json = LooseJson.Parse(body);
        // newer accounts: an object with the id
        var said = json?.Get("accountId") ?? json;
        if (code == 200 && said?.AsString is { Length: 36 } id && Guid.TryParseExact(id, "D", out var guid))
            return guid == Guid.Empty ? new DexcomShareAnswer.Refused() : new DexcomShareAnswer.Id(id.ToLowerInvariant());
        return Problem(code, json, signingIn: true, retryAfter);
    }

    /// <summary>What an answer that isn't the one asked for says. Share answers a refusal as HTTP 500 with a
    /// <c>Code</c>.</summary>
    static DexcomShareAnswer Problem(int code, JsonElement? json, bool signingIn, double? retryAfter)
    {
        if (code == 429) return new DexcomShareAnswer.RateLimited(retryAfter);
        if (code is 404 or 410) return new DexcomShareAnswer.Retired();
        DexcomShareAnswer odd = signingIn ? new DexcomShareAnswer.Server() : new DexcomShareAnswer.Odd();
        // a server that is down (5xx without a code) says nothing of the session
        var noCode = code < 500 ? odd : new DexcomShareAnswer.Server();
        if (code == 200 || json?.AsObject is not { } said) return noCode;
        var why = said.String("Code") ?? "";
        if (why.Contains("MaxAttempts", StringComparison.Ordinal) || why.Contains("Locked", StringComparison.Ordinal))
            return new DexcomShareAnswer.Locked();
        switch (why)
        {
            case "":
                return noCode;
            case "SessionIdNotFound" or "SessionNotValid":
                return new DexcomShareAnswer.Expired();
            case "AccountPasswordInvalid" or "SSO_AuthenticateAccountNotFound" or "SSO_AuthenticatePasswordInvalid"
                or "AccountNotFound":
                return new DexcomShareAnswer.Refused();
            case "SSO_InternalError" when said.String("Message") is { } message
                && message.Contains("Cannot Authenticate by Account", StringComparison.Ordinal):
                return new DexcomShareAnswer.Refused();
            case "InvalidArgument":
                return signingIn ? new DexcomShareAnswer.Refused() : new DexcomShareAnswer.Expired();
            default:
                return odd;
        }
    }

    /// <summary>Two uploads of one reading (a phone's and a watch's) are this close, seconds.</summary>
    internal const int Twice = 30;
    /// <summary>Below this a value is the sensor's error code.</summary>
    internal const double Lowest = 13;

    /// <summary>One answer of the readings call: oldest first, a reading uploaded twice once.</summary>
    static DexcomShareAnswer Read(int code, ReadOnlySpan<byte> body, double? retryAfter)
    {
        // a session that is no session answers nothing at all
        if (code == 200 && body.Trim(" \t\r\n"u8).IsEmpty) return new DexcomShareAnswer.Expired();
        var json = LooseJson.Parse(body);
        if (code != 200 || json?.AsList is not { } list) return Problem(code, json, signingIn: false, retryAfter);
        var said = list.Select(Measured).OfType<Measurement>().ToList();
        // not one says when and how much: Dexcom changed them. That is trouble to show: "no new readings" would send the
        // person to look at their sensor and their phone
        if (said.Count == 0 && list.Count > 0) return new DexcomShareAnswer.Odd();
        var readings = new List<Reading>();
        foreach (var m in said.Where(m => m.Value >= Lowest).OrderBy(m => m.T))
        {
            var r = new Reading(m.T, (int)(m.Value + 0.5), m.Rate);
            if (readings.Count == 0 || r.T.TimeIntervalSince(readings[^1].T) > Twice || r.Mgdl != readings[^1].Mgdl)
                readings.Add(r);
        }
        return new DexcomShareAnswer.Readings(readings.ToValueList());
    }

    sealed record Measurement(DateTimeOffset T, double Value, double? Rate);

    /// <summary>One of Share's readings: <c>WT</c> (UTC) is its time, 39 is below the sensor's range and 401 above it.
    /// null = it has no time, or no number like a glucose's.</summary>
    static Measurement? Measured(JsonElement m)
    {
        if (m.String("WT") is not { } at || Stamp().Match(at) is not { Success: true } stamp
            || !long.TryParse(stamp.Groups[1].ValueSpan, NumberStyles.None, CultureInfo.InvariantCulture, out var ms)
            || ms > DateTimeOffset.MaxValue.ToUnixTimeMilliseconds()
            || m.Number("Value") is not ({ } value and > -10_000 and < 10_000))
            return null;
        double? rate = Arrow(m.Get("Trend")) is { } arrow && Rates.TryGetValue(arrow, out var r) ? r : null;
        return new Measurement(DateTimeOffset.FromUnixTimeSeconds(ms / 1000), value, rate);
    }

    [GeneratedRegex(@"\A/?Date\(([0-9]+)(?:[+\-][0-9]{4})?\)/?\z")]
    private static partial Regex Stamp();

    /// <summary>The arrow's word: Share writes a number or a name.</summary>
    static string? Arrow(JsonElement? trend)
    {
        if (trend?.AsString is { } name)
            return string.Concat(name.Where(c => !char.IsWhiteSpace(c))).ToLowerInvariant();
        return trend?.AsNumber is { } n && n == Math.Floor(n) && n >= 0 && n < arrows.Count ? arrows[(int)n] : null;
    }

    static readonly ValueList<string> arrows =
    [
        "none", "doubleup", "singleup", "fortyfiveup", "flat", "fortyfivedown", "singledown", "doubledown",
        "notcomputable", "rateoutofrange",
    ];

    /// <summary>mg/dL per minute.</summary>
    public static readonly ValueMap<string, double> Rates = new Dictionary<string, double>
    {
        ["doubleup"] = 3.5,
        ["singleup"] = 2.5,
        ["fortyfiveup"] = 1.5,
        ["flat"] = 0,
        ["fortyfivedown"] = -1.5,
        ["singledown"] = -2.5,
        ["doubledown"] = -3.5,
    }.ToValueMap();
}

/// <summary>One round of calls (rounds.json): from the ids kept, what to ask next and how it ended. Whatever happens, at
/// most one sign-in a round: a lock is counted in sign-ins, and it locks the person's own Dexcom app too. The session kept
/// is used until it is refused. The caller saves <see cref="Session"/> as soon as it changes, before the readings are asked
/// with it.</summary>
/// <param name="account">The account id kept; null = none.</param>
/// <param name="session">The session kept; null = none.</param>
/// <param name="maySignIn">false: its time hasn't come (<see cref="DexcomShareTries.Wait"/>), so a session that ends then
/// ends the round, with no try.</param>
/// <param name="renew">The kept session brings odd answers, so a new one is asked for first; the old one stays unless
/// Dexcom gives another or refuses the account.</param>
public sealed class DexcomShareRound(string? account, string? session, bool maySignIn = true, bool renew = false)
{
    /// <summary>The ids kept; null = none.</summary>
    public string? Account { get; private set; } = account;
    public string? Session { get; private set; } = session;

    /// <summary>A new session is asked for first, while the old one is kept.</summary>
    readonly bool renew = renew && account != null && session != null;
    /// <summary>The round's one sign-in was asked for.</summary>
    bool tried;
    /// <summary>Dexcom took it.</summary>
    bool signedIn;
    DexcomShare.Call? asked;

    public enum Outcome { Ok, Network, Server, Refused, Locked, RateLimited, Retired }

    /// <summary>How a round ended.</summary>
    /// <param name="Outcome">In what.</param>
    /// <param name="RetryAfter">Seconds, when asked to wait.</param>
    /// <param name="SignedIn">Dexcom took a sign-in and gave a session in it, whatever the readings call said
    /// then.</param>
    /// <param name="Odd">It ended with an answer nobody knows (<see cref="DexcomSharePoll.Renews"/>).</param>
    public sealed record End(Outcome Outcome, double? RetryAfter = null, bool SignedIn = false, bool Odd = false)
    {
        public ValueList<Reading> Readings { get; init; } = [];
    }

    public abstract record Step
    {
        Step() { }

        public sealed record Ask(DexcomShare.Call Call) : Step;
        public sealed record Ended(End How) : Step;
    }

    /// <summary>What to do after <paramref name="answer"/> (null = the round begins).</summary>
    public Step Next(DexcomShareAnswer? answer = null)
    {
        switch (asked, answer)
        {
            case (_, null):
                break;
            case (DexcomShare.Call.Authenticate, DexcomShareAnswer.Id id):
                Account = id.Value;
                break;
            case (DexcomShare.Call.Login, DexcomShareAnswer.Id id):
                Session = id.Value;
                signedIn = true;
                break;
            case (DexcomShare.Call.Read, DexcomShareAnswer.Readings r):
                return new Step.Ended(new End(Outcome.Ok, SignedIn: signedIn) { Readings = r.List });
            case (DexcomShare.Call.Read, DexcomShareAnswer.Expired):
                Session = null;
                break;
            case (DexcomShare.Call.Login, DexcomShareAnswer.Refused or DexcomShareAnswer.Locked):
                // the session kept meanwhile goes too: only a sign-in Dexcom takes goes on
                Session = null;
                return Failed(answer);
            default:
                return Failed(answer);
        }
        if (renew && asked == null)
        {
            tried = true;
            return Ask(DexcomShare.Call.Login);
        }
        if (Session != null) return Ask(DexcomShare.Call.Read);
        if (Account != null && asked == DexcomShare.Call.Authenticate) return Ask(DexcomShare.Call.Login);
        if (!maySignIn) return Failed(new DexcomShareAnswer.RateLimited(null));
        // refused again right after a sign-in: the server's trouble, not another try
        if (tried) return Failed(new DexcomShareAnswer.Server());
        tried = true;
        return Ask(Account == null ? DexcomShare.Call.Authenticate : DexcomShare.Call.Login);
    }

    Step.Ask Ask(DexcomShare.Call call)
    {
        asked = call;
        return new Step.Ask(call);
    }

    Step.Ended Failed(DexcomShareAnswer answer) => new(answer switch
    {
        DexcomShareAnswer.RateLimited r => new End(Outcome.RateLimited, r.RetryAfter, signedIn),
        DexcomShareAnswer.Locked => new End(Outcome.Locked, SignedIn: signedIn),
        DexcomShareAnswer.Refused => new End(Outcome.Refused, SignedIn: signedIn),
        DexcomShareAnswer.Retired => new End(Outcome.Retired, SignedIn: signedIn),
        DexcomShareAnswer.Network => new End(Outcome.Network, SignedIn: signedIn),
        DexcomShareAnswer.Odd => new End(Outcome.Server, SignedIn: signedIn, Odd: true),
        _ => new End(Outcome.Server, SignedIn: signedIn),
    });
}

public static class DexcomShareOutcomes
{
    extension(DexcomShareRound.Outcome outcome)
    {
        /// <summary>How the source's health takes it (rounds.json <c>health</c>).</summary>
        public SourceHealth.Outcome Health => outcome switch
        {
            DexcomShareRound.Outcome.Ok => SourceHealth.Outcome.Ok,
            DexcomShareRound.Outcome.Network => SourceHealth.Outcome.Network,
            DexcomShareRound.Outcome.Server => SourceHealth.Outcome.Server,
            DexcomShareRound.Outcome.Refused => SourceHealth.Outcome.Refused,
            DexcomShareRound.Outcome.Locked or DexcomShareRound.Outcome.RateLimited => SourceHealth.Outcome.RateLimited,
            DexcomShareRound.Outcome.Retired => SourceHealth.Outcome.Retired,
            _ => throw new ArgumentOutOfRangeException(nameof(outcome)),
        };
    }
}
