// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace Sukrara.Core;

/// <summary>One answer of LibreLinkUp's login (contracts/sources/librelinkup/login.json <c>answer</c>).</summary>
public abstract record LluLogin
{
    LluLogin() { }

    /// <summary>Signed in: the account's id, a token for the calls, and when it expires (epoch s).</summary>
    public sealed record Account(string AccountId, string Token, double Expires) : LluLogin;

    /// <summary>Sign in again at the account's regional host (<c>api-&lt;region&gt;.libreview.io</c>).</summary>
    public sealed record Redirect(string Region) : LluLogin;

    public sealed record BadCredentials : LluLogin;

    /// <summary>New terms of use or a new privacy policy to accept in LibreLinkUp (<c>tou</c>, <c>pp</c>).</summary>
    public sealed record Terms(string? Step) : LluLogin;

    /// <summary>Too many attempts: wait at least this long (null = the source's own minimum).</summary>
    public sealed record RateLimited(double? RetryAfter) : LluLogin;

    /// <summary>This client's version is refused: the one asked for.</summary>
    public sealed record Version(string Minimum) : LluLogin;

    /// <summary>The login is gone: Abbott retired the API.</summary>
    public sealed record Retired : LluLogin;

    /// <summary>HTTP 911 / status 911: LibreView is down for maintenance in the region (docs/45). Nothing about the
    /// account changes; asked again gently.</summary>
    public sealed record Maintenance : LluLogin;

    public sealed record Failed(string Why) : LluLogin;

    /// <summary>Never the token.</summary>
    public sealed override string ToString() => this switch
    {
        Account => "account(***)",
        Redirect r => $"redirect({r.Region})",
        BadCredentials => "badCredentials",
        Terms t => $"terms({t.Step ?? "-"})",
        RateLimited r => $"rateLimited({r.RetryAfter?.ToString(CultureInfo.InvariantCulture) ?? "-"})",
        Version v => $"version({v.Minimum})",
        Retired => "retired",
        Maintenance => "maintenance",
        Failed f => $"failed({f.Why})",
        _ => throw new InvalidOperationException(),
    };
}

/// <summary>An authenticated call's outcome (contracts/sources/librelinkup/calls.json).</summary>
public enum LluCallOutcome
{
    Ok, Expired, RateLimited, Terms, Version, Retired, Server, Network,
    /// <summary>HTTP 911 / status 911: LibreView is down for maintenance in the region (docs/45).</summary>
    Maintenance,
}

/// <summary>One authenticated call's answer.</summary>
/// <param name="Outcome">What the source acts on.</param>
/// <param name="Body">The whole answer object when <c>Ok</c>.</param>
/// <param name="RetryAfter">Seconds, when asked to wait.</param>
/// <param name="MinimumVersion">The version asked for.</param>
public sealed record LluCall(
    LluCallOutcome Outcome, JsonElement? Body = null, double? RetryAfter = null, string? MinimumVersion = null)
{
    /// <summary>Never the body: it holds people's names and glucose.</summary>
    public override string ToString() => Outcome.RawValue;
}

/// <summary>Someone the account follows (a LibreLinkUp connection): their patient id and name.</summary>
public sealed record LluPerson(string Id, string Name);

/// <summary>Whose glucose the account brings (contracts/sources/librelinkup/connections.json).</summary>
public sealed record LluPick(ValueList<LluPerson> Choices, LluPickState State, string? Pick);

public enum LluPickState { Picked, Choose, None, Gone }

/// <summary>A sensor LibreLinkUp says is running: its serial (a new serial = a new sensor) and start (epoch
/// s).</summary>
public sealed record LluSensor(string Serial, int Start)
{
    /// <summary>As the card and the alert rules take it: LibreLinkUp doesn't say how long it lasts, so
    /// <see cref="SensorTiming"/>'s defaults apply (contracts/sensor/life.json).</summary>
    public WearerSensor Sensor =>
        new(Start, Start + (int)SensorTiming.DefaultWear, Start + (int)SensorTiming.DefaultWarmup);
}

/// <summary>One graph answer: the readings (the live one and the graph's points), the sensor, the person's
/// name.</summary>
public sealed record LluGraph(ValueList<LluGraph.Point> Readings, LluSensor? Sensor, string Name)
{
    /// <summary>A reading and the id it is stored under (<c>librelinkup</c> live, <c>librelinkup-graph</c> a graph
    /// point).</summary>
    public sealed record Point(Reading Reading, string Source)
    {
        public bool Live => Source == LibreLinkUp.LiveId;
    }
}

/// <summary>THE LibreLinkUp client's pure rules (docs/44 step 2, contracts/sources/librelinkup; Android
/// <c>:core:data</c> <c>LibreLinkUp</c>'s companion): the login's and the calls' answers, the people an account follows,
/// whose glucose to read, and the graph's readings and sensor. Every app passes the same fixtures;
/// <c>LibreLinkUpSource</c> does the I/O.</summary>
public static partial class LibreLinkUp
{
    public const string GlobalHost = "api.libreview.io";
    public const string Product = "llu.android";
    /// <summary>The LibreLinkUp version every call names (contracts/sources/librelinkup/poll.json
    /// <c>headers</c>).</summary>
    public const string Version = "4.17.0";
    public const string LoginPath = "/llu/auth/login";
    public const string ConnectionsPath = "/llu/connections";
    /// <summary>The reading ids (contracts/sources/dedup.json): the live reading, and the graph's 5-minute
    /// points.</summary>
    public const string LiveId = "librelinkup";
    public const string GraphId = "librelinkup-graph";

    public static string GraphPath(string patientId) => $"/llu/connections/{patientId}/graph";

    [GeneratedRegex(@"\A[0-9]{1,3}(\.[0-9]{1,4}){1,3}\z")]
    private static partial Regex VersionForm();

    /// <summary>Whether <paramref name="text"/> is a version LibreLinkUp may ask for: it goes into a header as it is, so
    /// nothing else may.</summary>
    public static bool IsVersion(string text) => VersionForm().IsMatch(text);

    /// <summary>Whether version <paramref name="a"/> is newer than <paramref name="b"/>, parts compared as numbers
    /// (4.17.0 &gt; 4.9.9).</summary>
    public static bool Newer(string a, string b)
    {
        static int[] Parts(string v) => [.. v.Split('.').Select(p =>
            int.TryParse(p, NumberStyles.None, CultureInfo.InvariantCulture, out var n) ? n : 0)];
        int[] x = Parts(a), y = Parts(b);
        for (var i = 0; i < Math.Max(x.Length, y.Length); i++)
        {
            var order = x.ElementAtOrDefault(i).CompareTo(y.ElementAtOrDefault(i));
            if (order != 0) return order > 0;
        }
        return false;
    }

    /// <summary>The version every call sends: one LibreLinkUp asked for (kept with the account), unless this build's is
    /// newer (poll.json <c>versions</c>).</summary>
    public static string Send(string? asked) => asked != null && Newer(asked, Version) ? asked : Version;

    /// <summary>A 403's minimum version, when it is one.</summary>
    static string? MinimumVersion(JsonElement? data) =>
        Text(data?.Get("minimumVersion")) is { } v && IsVersion(v) ? v : null;

    /// <summary>LibreView's maintenance: every path of the region's host answers HTTP 911 with
    /// <c>{"status": 911}</c>.</summary>
    public const int MaintenanceCode = 911;

    /// <summary>The host of <paramref name="region"/> (null = the global one).</summary>
    public static string Host(string? region) => region is { } r ? $"api-{r}.libreview.io" : GlobalHost;

    /// <summary>The <c>Account-Id</c> header: the account's id as SHA-256 hex.</summary>
    public static string Sha256(string text) => Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(text)));

    /// <summary>TrendArrow 1…5 (falling quickly … rising quickly) as mg/dL/min; any other: none.</summary>
    static double? ArrowRate(int? arrow) =>
        arrow switch { 1 => -2.5, 2 => -1.5, 3 => 0, 4 => 1.5, 5 => 2.5, _ => null };

    [GeneratedRegex(@"\A[a-z]{2,3}\z")]
    private static partial Regex RegionForm();

    /// <summary>One login answer (<paramref name="code"/>, <paramref name="body"/>, the Retry-After header): login.json's
    /// rules.</summary>
    public static LluLogin ParseLogin(int code, ReadOnlySpan<byte> body, double? retryAfter = null)
    {
        var o = LooseJson.Parse(body)?.AsObject;
        var data = o?.Object("data");
        var status = Int(o?.Get("status"));
        if (code == MaintenanceCode || status == MaintenanceCode) return new LluLogin.Maintenance();
        if (code == 429 || status == 429)
            return new LluLogin.RateLimited(retryAfter ?? data?.Object("data")?.Number("lockout"));
        if (code == 403 && MinimumVersion(data) is { } minimum) return new LluLogin.Version(minimum);
        if (code == 401) return new LluLogin.BadCredentials();
        if (code == 404) return new LluLogin.Retired();
        if (code != 200 || o == null) return new LluLogin.Failed($"HTTP {code}");
        if (status == 0 && data is { } d)
        {
            if (d.Bool("redirect") == true || Text(d.Get("redirect")) == "true")
                return Text(d.Get("region")) is { } region && RegionForm().IsMatch(region)
                    ? new LluLogin.Redirect(region) : new LluLogin.Failed("bad region");
            var ticket = d.Object("authTicket");
            return Text(d.Object("user")?.Get("id")) is { Length: 36 } id
                && Text(ticket?.Get("token")) is { Length: > 0 } token
                ? new LluLogin.Account(id, token, ticket?.Number("expires") ?? 0) : new LluLogin.Failed("no token");
        }
        return status switch
        {
            2 => new LluLogin.BadCredentials(),
            4 => new LluLogin.Terms(Text(data?.Object("step")?.Get("type"))),
            _ => new LluLogin.Failed($"status {status?.ToString(CultureInfo.InvariantCulture) ?? "none"}"),
        };
    }

    /// <summary>An authenticated call's answer: calls.json's rules.</summary>
    public static LluCall ParseCall(int code, ReadOnlySpan<byte> body, double? retryAfter = null)
    {
        var o = LooseJson.Parse(body)?.AsObject;
        var status = Int(o?.Get("status"));
        if (code == MaintenanceCode || status == MaintenanceCode) return new LluCall(LluCallOutcome.Maintenance);
        if (code == 429 || status == 429) return new LluCall(LluCallOutcome.RateLimited, RetryAfter: retryAfter);
        if (code == 401) return new LluCall(LluCallOutcome.Expired);
        if (code == 403 && MinimumVersion(o?.Object("data")) is { } minimum)
            return new LluCall(LluCallOutcome.Version, MinimumVersion: minimum);
        if (code is 403 or 404 or 410) return new LluCall(LluCallOutcome.Retired);
        if (code != 200 || o == null) return new LluCall(LluCallOutcome.Server);
        if (status == 4) return new LluCall(LluCallOutcome.Terms);
        return status == 0 && o?.Get("data") != null
            ? new LluCall(LluCallOutcome.Ok, o) : new LluCall(LluCallOutcome.Server);
    }

    static string NameOf(JsonElement? c) => string.Join(" ",
        new[] { Text(c?.Get("firstName")), Text(c?.Get("lastName")) }.Where(n => !string.IsNullOrWhiteSpace(n))).Trim();

    /// <summary>The people a connections answer (<paramref name="body"/> = its whole object) lists, in its
    /// order.</summary>
    public static ValueList<LluPerson> People(JsonElement body) =>
        (body.List("data") ?? [])
        .Where(c => Text(c.Get("patientId")) is { Length: > 0 })
        .Select(c => new LluPerson(Text(c.Get("patientId"))!, NameOf(c))).ToValueList();

    /// <summary>Whether <see cref="People"/> could read a connections answer: a list, with someone in it when it isn't
    /// empty. Another shape says nothing about who shares: it is the service's trouble, never "no one
    /// shares".</summary>
    public static bool UnderstandsPeople(JsonElement body) =>
        body.List("data") is { } list && (list.Count == 0 || People(body).Count > 0);

    /// <summary>Whose glucose to read among <paramref name="choices"/> (connections.json <c>mac</c>: a computer doesn't
    /// ask whose glucose): <paramref name="saved"/> while still shared (else gone), else the only connection (the
    /// account's own included), else choose.</summary>
    public static LluPick Pick(ValueList<LluPerson> choices, string? saved)
    {
        if (choices.Count == 0) return new LluPick(choices, LluPickState.None, null);
        if (!string.IsNullOrEmpty(saved))
            return choices.Any(p => p.Id == saved)
                ? new LluPick(choices, LluPickState.Picked, saved) : new LluPick(choices, LluPickState.Gone, null);
        return choices.Count == 1
            ? new LluPick(choices, LluPickState.Picked, choices[0].Id) : new LluPick(choices, LluPickState.Choose, null);
    }

    [GeneratedRegex(@"\A([0-9]{1,2})/([0-9]{1,2})/([0-9]{4}) ([0-9]{1,2}):([0-9]{2}):([0-9]{2}) (AM|PM)\z")]
    private static partial Regex FactoryTimestamp();

    /// <summary>A FactoryTimestamp (<c>M/d/yyyy h:mm:ss AM</c>, UTC); null when it isn't one.</summary>
    public static DateTimeOffset? Time(string? text)
    {
        if (text == null || FactoryTimestamp().Match(text.Trim().ToUpperInvariant()) is not { Success: true } m)
            return null;
        int Part(int i) => int.Parse(m.Groups[i].ValueSpan, CultureInfo.InvariantCulture);
        var hour = Part(4);
        return hour is >= 1 and <= 12
            ? Utc(Part(3), Part(1), Part(2), hour % 12 + (m.Groups[7].Value == "PM" ? 12 : 0), Part(5), Part(6)) : null;
    }

    /// <summary>A moment in UTC; null when the calendar or the clock has none such.</summary>
    internal static DateTimeOffset? Utc(int year, int month, int day, int hour, int minute, int second) =>
        year >= 1 && month is >= 1 and <= 12 && day >= 1 && day <= DateTime.DaysInMonth(year, month)
        && hour < 24 && minute < 60 && second < 60
            ? new DateTimeOffset(year, month, day, hour, minute, second, TimeSpan.Zero) : null;

    /// <summary>One measurement of a graph answer.</summary>
    /// <param name="Understood">It has a time, and a number or a LO / HI mark (LibreLinkUp's 0 is "no glucose").</param>
    /// <param name="Point">Its reading; null = none in it.</param>
    readonly record struct Measurement(bool Understood, LluGraph.Point? Point);

    /// <summary>From here on a number is no glucose, whatever it is.</summary>
    const double Absurd = 10_000;

    static Measurement Read(JsonElement m, bool live)
    {
        if (Time(Text(m.Get("FactoryTimestamp"))) is not { } t) return new Measurement(false, null);
        double? said = m.Number("ValueInMgPerDl") is { } n && Math.Abs(n) < Absurd ? n : null;
        var v = said ?? 0;
        // its LO / HI marks count at the sensor's limits (a 40 marked low is below 40) or where the number is missing
        if (m.Bool("isLow") == true && v <= GlucoseRange.Floor) v = GlucoseRange.Lo;
        else if (m.Bool("isHigh") == true && v is >= GlucoseRange.Ceiling or <= 0) v = GlucoseRange.Hi;
        if (v <= 0) return new Measurement(said != null, null);
        var rate = live ? ArrowRate(Int(m.Get("TrendArrow"))) : null;
        return new Measurement(
            true, new LluGraph.Point(new Reading(t, (int)Math.Floor(v + 0.5), rate), live ? LiveId : GraphId));
    }

    static IEnumerable<Measurement> Measurements(JsonElement body)
    {
        var data = body.Object("data");
        foreach (var point in data?.List("graphData") ?? []) yield return Read(point, live: false);
        if (data?.Object("connection")?.Get("glucoseMeasurement") is { } now) yield return Read(now, live: true);
    }

    /// <summary>One graph answer (<paramref name="body"/> = its whole object): graph.json's rules.</summary>
    public static LluGraph Graph(JsonElement body)
    {
        var data = body.Object("data");
        var connection = data?.Object("connection");
        var active = data?.List("activeSensors") is [var first, ..] ? first.Object("sensor") : null;
        return new LluGraph(
            Measurements(body).Select(m => m.Point).OfType<LluGraph.Point>()
                .OrderBy(p => p.Reading.T).ThenBy(p => p.Source, StringComparer.Ordinal).ToValueList(),
            Sensor(active) ?? Sensor(connection?.Object("sensor")), NameOf(connection));
    }

    static LluSensor? Sensor(JsonElement? s) =>
        Text(s?.Get("sn")) is { Length: > 0 } serial
        && s?.Number("a") is { } start and > 0 and < int.MaxValue - SensorTiming.DefaultWear
            ? new LluSensor(serial, (int)start) : null;

    /// <summary>Whether <see cref="Graph"/> could read a graph answer: it has the person's connection, and one of its
    /// measurements says something when it has any. If not, LibreLinkUp changed its answer, which is trouble to show:
    /// "no new readings" would send the person to look at their sensor and their phone.</summary>
    public static bool UnderstandsGraph(JsonElement body)
    {
        var all = Measurements(body).ToList();
        return body.Object("data")?.Object("connection") != null && (all.Count == 0 || all.Any(m => m.Understood));
    }

    /// <summary>THE rank rule for LibreLinkUp's two ids (contracts/sources/dedup.json; <see cref="ReadingRank.Merge"/>
    /// gives the same): every live reading, and a graph point only where no live reading lies within the window and the
    /// live ones around it leave a gap (they only fill gaps). Both lists in time order; linear, for a month of
    /// readings.</summary>
    public static ValueList<Reading> Merge(ValueList<Reading> live, ValueList<Reading> graph)
    {
        var all = new List<Reading>(live.Count + graph.Count);
        var i = 0;
        foreach (var g in graph)
        {
            while (i < live.Count && live[i].T.TimeIntervalSince(g.T) < -ReadingRank.Window) i++;
            var near = i < live.Count && live[i].T.TimeIntervalSince(g.T) <= ReadingRank.Window;
            // not near: live[i] is the first after it, live[i - 1] the last before
            var closed = i > 0 && i < live.Count && live[i].T.TimeIntervalSince(live[i - 1].T) <= ReadingRank.Gap;
            if (!near && !closed) all.Add(g);
        }
        all.AddRange(live);
        return all.OrderBy(r => r.T).ToValueList();
    }

    /// <summary>A string, or a number as text.</summary>
    static string? Text(JsonElement? v) => v?.AsString ?? v?.NumberText;

    static int? Int(JsonElement? v) =>
        v?.AsNumber is { } d && d == Math.Floor(d) && Math.Abs(d) <= int.MaxValue ? (int)d : null;
}

/// <summary>When the LibreLinkUp source asks again (contracts/sources/librelinkup/poll.json).</summary>
public static class LluPoll
{
    /// <summary>The Libre app uploads each reading as the sensor reads it, each minute.</summary>
    public const double Cadence = 60;
    /// <summary>LibreLinkUp has a reading within seconds: the call goes this long after it is due (it grows when
    /// late).</summary>
    public const double Margin = 8;
    public const double MarginUp = 5;
    public const int MarginHold = 10;
    public const double MarginMax = 40;
    /// <summary>A timed call never sooner than this after an answer: one call a reading at most.</summary>
    public const double Minimum = 45;
    public static readonly ValueList<double> Backoff = [60, 120, 300, 600];
    public const double RateLimitedMin = 600;
    /// <summary>The longest wait a server is believed: a wrong number in one answer never ends the source.</summary>
    internal const double RateLimitedMax = 7 * 86_400;
    public const double RenewBefore = 300;
    public const double ConnectionsEvery = 1800;
    /// <summary>New terms: asked again now and then (the person accepts in LibreLinkUp; no lockout risk).</summary>
    public const double Terms = 600;
    /// <summary>Abbott refused this client: asked again rarely.</summary>
    public const double Retired = 3600;
    /// <summary>LibreView's maintenance: the backoff, at most this far apart.</summary>
    public const double MaintenanceMax = 300;
    /// <summary>… and this long after the window's end when the status page gives one and that is sooner.</summary>
    public const double MaintenanceAfterEnd = 30;

    /// <summary>How late after a reading is due the call goes, and the new readings found in time in a row.</summary>
    public sealed record Timing(double Margin = LluPoll.Margin, int Streak = 0)
    {
        /// <summary>The timing after a call answered at <paramref name="now"/> that found the live reading
        /// <paramref name="found"/> (null = none), <paramref name="before"/> the newest live reading known before it
        /// (null = none: a first call says nothing about timing). A new reading more than a cadence old when found missed
        /// its call: the margin grows; <see cref="MarginHold"/> in a row found in time take a second off. Nothing new
        /// (the sensor missed one, or it is on its way): unchanged. (poll.json <c>margins</c>; the Mac's
        /// <c>LluPoll.timing</c>)</summary>
        public Timing Learned(DateTimeOffset now, DateTimeOffset? before, DateTimeOffset? found)
        {
            if (found is not { } f || before is not { } b || f <= b) return this;
            if (now.TimeIntervalSince(f) > Cadence) return new Timing(Math.Min(Margin + MarginUp, MarginMax));
            var streak = Streak + 1;
            return streak >= MarginHold
                ? new Timing(Math.Max(Margin - 1, LluPoll.Margin)) : this with { Streak = streak };
        }
    }

    /// <summary>Seconds to the next call after an answer: <paramref name="margin"/> after the next reading is due (the
    /// newest live reading + a cadence), the first such time at least <see cref="Minimum"/> from now; a reading stamped
    /// ahead counts as now; none yet: a cadence. (poll.json <c>timed</c>)</summary>
    public static double Timed(DateTimeOffset now, DateTimeOffset? newest, double margin)
    {
        if (newest is not { } at) return Cadence;
        var age = Math.Max(0, now.TimeIntervalSince(at));
        var k = Math.Max(1, Math.Ceiling((age + Minimum - margin) / Cadence));
        return k * Cadence + margin - age;
    }

    /// <summary>Seconds to the next call after a failure; null = only when the person acts (a refused password: retries
    /// lock the account).</summary>
    public static double? Wait(int failures, double? rateLimited = null, bool refused = false)
    {
        if (refused) return null;
        return rateLimited is { } wait ? Math.Clamp(wait, RateLimitedMin, RateLimitedMax) : Step(failures);
    }

    static double Step(int failures) => Backoff[Math.Min(Math.Max(failures, 1) - 1, Backoff.Count - 1)];

    /// <summary>Seconds to the next call while LibreView is down for maintenance: the failures' backoff, at most
    /// <see cref="MaintenanceMax"/>, and <see cref="MaintenanceAfterEnd"/> after the window's end
    /// (<paramref name="until"/>, Abbott's status page) when that is sooner, never sooner than the first backoff step
    /// (poll.json <c>after</c>).</summary>
    public static double MaintenanceWait(int failures, DateTimeOffset now, DateTimeOffset? until)
    {
        var wait = Math.Min(Step(failures), MaintenanceMax);
        return until is { } end && end > now
            ? Math.Min(wait, Math.Max(end.TimeIntervalSince(now) + MaintenanceAfterEnd, Backoff[0])) : wait;
    }

    /// <summary>Seconds to the next call after a round that ended in <paramref name="outcome"/> (null = not set up), the
    /// failures in a row and a 429's wait; null = only when the person acts (poll.json <c>after</c>). An answer: timed to
    /// the next reading (<see cref="Timed"/>). Asked to wait without a time: <see cref="RateLimitedMin"/>.</summary>
    public static double? Next(
        SourceHealth.Outcome? outcome, int failures, double? retryAfter = null, DateTimeOffset now = default,
        DateTimeOffset? newest = null, double margin = Margin, DateTimeOffset? until = null) =>
        outcome switch
        {
            null => null,
            SourceHealth.Outcome.Ok => Timed(now, newest, margin),
            SourceHealth.Outcome.Maintenance => MaintenanceWait(failures, now, until),
            SourceHealth.Outcome.Terms => Terms,
            SourceHealth.Outcome.Retired => Retired,
            SourceHealth.Outcome.NotShared => ConnectionsEvery,
            SourceHealth.Outcome.RateLimited => Wait(failures, rateLimited: retryAfter ?? 0),
            SourceHealth.Outcome.Refused => Wait(failures, refused: true),
            _ => Wait(failures),
        };
}
