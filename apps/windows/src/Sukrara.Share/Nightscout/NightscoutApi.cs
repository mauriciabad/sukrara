// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>How Sukrara signs in to a Nightscout site: an access token (Admin tools › Subjects; exchanged for a JWT sent
/// as <c>Authorization: Bearer</c>) or the API secret (<c>api-secret: sha1hex(secret)</c>).</summary>
public abstract partial record NightscoutAuth
{
    NightscoutAuth() { }

    public sealed record Token(string Value) : NightscoutAuth
    {
        public override string ToString() => nameof(Token);
    }

    public sealed record Secret(string Value) : NightscoutAuth
    {
        public override string ToString() => nameof(Secret);
    }

    /// <summary>What the one field holds: a token looks like <c>&lt;subject>-&lt;16 hex></c> (Nightscout makes them so);
    /// anything else is the API secret.</summary>
    public static NightscoutAuth Of(string typed)
    {
        var s = typed.Trim();
        return TokenForm().IsMatch(s) ? new Token(s) : new Secret(s);
    }

    [GeneratedRegex(@"^[a-z0-9][a-z0-9_.-]*-[0-9a-f]{16}\z")]
    private static partial Regex TokenForm();
}

/// <summary>Nightscout's REST API as the source reads and writes it (API v1, every server; the token exchange is v2).
/// Pure: requests to build and answers to classify; <see cref="NightscoutSource"/> does the I/O.</summary>
public static class NightscoutApi
{
    /// <summary>GET <c>/api/v1/entries/sgv.json</c> with <c>find[date][$gte]</c> (ms), <c>count</c> and, for a history
    /// read-back, an upper <c>find[date][$lt]</c> (ms).</summary>
    public static HttpRequest Entries(Uri root, long sinceMs, int count, long? untilMs = null)
    {
        List<(string, string)> query = [("find[date][$gte]", Text(sinceMs)), ("count", Text(count))];
        if (untilMs is { } until) query.Add(("find[date][$lt]", Text(until)));
        return Request(root, "api/v1/entries/sgv.json", [.. query]);
    }

    /// <summary>The most treatments one window read asks for: an answer this long may be capped.</summary>
    public const int TreatmentsCount = 1000;

    /// <summary>GET <c>/api/v1/treatments.json</c> with <c>find[created_at][$gte]</c> (ISO, UTC) and at most
    /// <see cref="TreatmentsCount"/> documents.</summary>
    public static HttpRequest Treatments(Uri root, double since) => Request(
        root, "api/v1/treatments.json", ("find[created_at][$gte]", NightscoutTime.Iso(since)),
        ("count", Text(TreatmentsCount)));

    /// <summary>GET the site's newest <paramref name="count"/> treatments of <paramref name="eventType"/> ("Sensor
    /// Start", a part's change, a mode that lasts).</summary>
    public static HttpRequest Newest(Uri root, string eventType, int count = 1) =>
        Request(root, "api/v1/treatments.json", ("find[eventType]", eventType), ("count", Text(count)));

    /// <summary>GET <c>/api/v1/devicestatus.json</c> with <c>find[created_at][$gte]</c> (ISO, UTC) and at most
    /// <paramref name="count"/> documents: the pump's status (docs/54 I1).</summary>
    public static HttpRequest DeviceStatus(Uri root, double since, int count) => Request(
        root, "api/v1/devicestatus.json", ("find[created_at][$gte]", NightscoutTime.Iso(since)), ("count", Text(count)));

    /// <summary>GET <c>/api/v1/profile/current</c>: the newest profile (its basal, targets, Loop's closed loop
    /// switch).</summary>
    public static HttpRequest Profile(Uri root) => Request(root, "api/v1/profile/current");

    /// <summary>GET the site's documents with this <c>identifier</c> (an upsert deletes moved or retyped copies
    /// first).</summary>
    public static HttpRequest Treatments(Uri root, string identifier) =>
        Request(root, "api/v1/treatments.json", ("find[identifier]", identifier), ("count", "10"));

    public static HttpRequest Post(Uri root, byte[] treatment) =>
        Request(root, "api/v1/treatments").With("Content-Type", "application/json; charset=utf-8") with
        {
            Method = "POST",
            Body = treatment,
        };

    public static HttpRequest Delete(Uri root, string documentId) =>
        Request(root, "api/v1/treatments/" + Uri.EscapeDataString(documentId)) with { Method = "DELETE" };

    /// <summary>GET <c>/api/v2/authorization/request/&lt;token></c> → <c>{"token": &lt;JWT>, "exp": &lt;epoch
    /// s>}</c>.</summary>
    public static HttpRequest Jwt(Uri root, string token) =>
        Request(root, "api/v2/authorization/request/" + Uri.EscapeDataString(token));

    static HttpRequest Request(Uri root, string path, params (string Name, string Value)[] query)
    {
        var url = root.AbsoluteUri.TrimEnd('/') + "/" + path;
        if (query.Length > 0)
        {
            url += "?" + string.Join(
                "&", query.Select(q => Uri.EscapeDataString(q.Name) + "=" + Uri.EscapeDataString(q.Value)));
        }
        return new HttpRequest(new Uri(url)) { Timeout = 20 }.With("Accept", "application/json");
    }

    static string Text(long n) => n.ToString(CultureInfo.InvariantCulture);

    /// <summary>The header an API secret signs with; Nightscout and Juggluco take the same: never the secret itself, its
    /// SHA-1 in hex.</summary>
    public const string SecretHeader = "api-secret";
    public static string Sha1Hex(string secret) => Convert.ToHexStringLower(SHA1.HashData(Encoding.UTF8.GetBytes(secret)));

    /// <summary>A status code's outcome (contracts/sources/health.json); null = it answered.</summary>
    public static SourceHealth.Outcome? Outcome(int status) => status switch
    {
        >= 200 and < 300 => null,
        401 or 403 => SourceHealth.Outcome.Refused,
        404 => SourceHealth.Outcome.NotFound,
        429 => SourceHealth.Outcome.RateLimited,
        // 5xx, a redirect never followed, anything else that isn't the site's answer
        _ => SourceHealth.Outcome.Server,
    };

    /// <summary>A failed call: no network on this PC, or (false) no answer from the site.</summary>
    public static bool IsOffline(Exception error) =>
        error is HttpException { Why: HttpFailure.Offline or HttpFailure.Lost };

    /// <summary><c>Retry-After</c> in seconds (a number; a date is read as from now).</summary>
    public static double? RetryAfter(IReadOnlyDictionary<string, string> headers, DateTimeOffset now)
    {
        if (Header(headers, "Retry-After") is not { } v) return null;
        if (LooseJson.NumberIn(v.Trim()) is { } s) return Math.Max(0, s);
        return Date(v) is { } at ? Math.Max(0, at.TimeIntervalSince(now)) : null;
    }

    /// <summary>How far ahead of <paramref name="now"/> the service's own clock is: its answer's <c>Date</c> header (RFC
    /// 9110 §6.6.1); null without one.</summary>
    public static double? Ahead(IReadOnlyDictionary<string, string> headers, DateTimeOffset now) =>
        Header(headers, "Date") is { } v ? Date(v)?.TimeIntervalSince(now) : null;

    static string? Header(IReadOnlyDictionary<string, string> headers, string name) =>
        headers.FirstOrDefault(h => h.Key.Equals(name, StringComparison.OrdinalIgnoreCase)).Value;

    /// <summary>An HTTP date ("Wed, 23 Dec 2026 14:05:00 GMT").</summary>
    static DateTimeOffset? Date(string text) =>
        DateTimeOffset.TryParseExact(
            text.Trim(), "r", CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var d) ? d : null;
}

/// <summary>HTTPS calls to a Nightscout site (<see cref="WebNightscoutHTTP"/>; tests use a fake that never touches the
/// network).</summary>
public interface NightscoutHTTP
{
    /// <summary>The answer. Redirects are never followed: the 3xx itself comes back.</summary>
    Task<HttpAnswer> Send(HttpRequest request, CancellationToken stop = default);
}

/// <summary><see cref="NightscoutHTTP"/> over <see cref="Http"/>, which never follows a redirect: one could carry the
/// token or secret to another host. Plain http only to a site on this PC (<see cref="NightscoutSite"/> refuses any other
/// before).</summary>
public sealed class WebNightscoutHTTP : NightscoutHTTP
{
    public Task<HttpAnswer> Send(HttpRequest request, CancellationToken stop = default) =>
        Http.Send(request with { AllowCleartext = request.Url.IsLoopback }, stop);
}
