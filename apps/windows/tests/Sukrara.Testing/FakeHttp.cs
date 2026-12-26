// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.Testing;

/// <summary>A web service in memory, never the network: <paramref name="answer"/> gives each request's answer (null = none
/// comes: <paramref name="unanswered"/> is thrown, a timeout when it isn't given). Every request is kept. Each source's
/// fake is this with the source's interface: <c>class FakeCareLinkHTTP(…) : FakeHttp(…), CareLinkHTTP</c>.</summary>
public class FakeHttp(Func<HttpRequest, HttpAnswer?> answer, Exception? unanswered = null)
{
    readonly Lock gate = new();
    readonly List<HttpRequest> requests = [];

    /// <summary>What was asked so far, in order.</summary>
    public IReadOnlyList<HttpRequest> Requests
    {
        get { lock (gate) return [.. requests]; }
    }

    /// <summary>What it answers to <paramref name="request"/>, for a fake that changes only some of the
    /// answers.</summary>
    public HttpAnswer? Reply(HttpRequest request) => answer(request);

    public Task<HttpAnswer> Send(HttpRequest request, CancellationToken stop = default)
    {
        lock (gate) requests.Add(request);
        if (stop.IsCancellationRequested) return Task.FromCanceled<HttpAnswer>(stop);
        return answer(request) is { } a
            ? Task.FromResult(a) : Task.FromException<HttpAnswer>(unanswered ?? new HttpException(HttpFailure.TimedOut));
    }
}

/// <summary>Answers for a <see cref="FakeHttp"/>.</summary>
public static class Answers
{
    /// <summary>An answer with <paramref name="value"/> as JSON: an anonymous object, a list, a dictionary, a fixture's
    /// <see cref="JsonElement"/>.</summary>
    public static HttpAnswer Json(object? value, int status = 200, params (string Name, string Value)[] headers) =>
        Bytes(JsonSerializer.SerializeToUtf8Bytes(value), status, headers);

    public static HttpAnswer Text(string body, int status = 200, params (string Name, string Value)[] headers) =>
        Bytes(Encoding.UTF8.GetBytes(body), status, headers);

    /// <summary>An answer without a body.</summary>
    public static HttpAnswer Status(int status, params (string Name, string Value)[] headers) =>
        Bytes([], status, headers);

    public static HttpAnswer Bytes(byte[] body, int status = 200, params (string Name, string Value)[] headers) =>
        new(status, body, headers.GroupBy(h => h.Name, StringComparer.OrdinalIgnoreCase)
            .ToDictionary(g => g.Key, g => string.Join(", ", g.Select(h => h.Value)), StringComparer.OrdinalIgnoreCase))
        {
            SetCookies =
            [
                .. headers.Where(h => h.Name.Equals("Set-Cookie", StringComparison.OrdinalIgnoreCase)).Select(h => h.Value),
            ],
        };
}

/// <summary>What a test reads of a request.</summary>
public static class Requests
{
    extension(HttpRequest r)
    {
        /// <summary>The URL's path, as it is sent.</summary>
        public string Path => r.Url.AbsolutePath;
        /// <summary>The URL's parameters.</summary>
        public IReadOnlyDictionary<string, string> Query => Fields(r.Url.Query.TrimStart('?'));
        public string BodyText => Encoding.UTF8.GetString(r.Body ?? []);
        /// <summary>A form body's fields.</summary>
        public IReadOnlyDictionary<string, string> Form => Fields(r.BodyText);
        /// <summary>A JSON body.</summary>
        public Json Json => new(LooseJson.Parse(r.Body ?? []) ?? default);
        /// <summary>The header <paramref name="name"/>; null = not sent.</summary>
        public string? Header(string name) =>
            r.Headers.FirstOrDefault(h => h.Key.Equals(name, StringComparison.OrdinalIgnoreCase)).Value;
    }

    /// <summary>The fields of <c>a=1&amp;b=2</c>, decoded; the first of two with one name.</summary>
    static Dictionary<string, string> Fields(string text)
    {
        var o = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (var pair in text.Split('&', StringSplitOptions.RemoveEmptyEntries))
        {
            var at = pair.IndexOf('=');
            var (name, value) = at < 0 ? (pair, "") : (pair[..at], pair[(at + 1)..]);
            o.TryAdd(Decoded(name), Decoded(value));
        }
        return o;
    }

    static string Decoded(string s) => Uri.UnescapeDataString(s.Replace('+', ' '));
}
