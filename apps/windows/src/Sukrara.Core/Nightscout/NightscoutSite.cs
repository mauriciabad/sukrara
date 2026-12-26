// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Net;
using System.Text.RegularExpressions;

namespace Sukrara.Core;

/// <summary>What is wrong with a typed Nightscout address (<see cref="NightscoutSite"/>).</summary>
public enum NightscoutSiteProblem
{
    /// <summary>Not a web address (or one with a user name).</summary>
    Url,
    /// <summary>Plain http to anything but this PC: the token would travel unprotected.</summary>
    Https,
}

/// <summary>The Nightscout address a person types or pastes (setup's Connect, Settings › Source) as the site Sukrara
/// reads (contracts/sources/nightscout/sites.json): its root (scheme + host [+ port] + path, lowercase scheme and host,
/// no default port, trailing "/" or API path), a <c>?token=</c> taken out of a pasted address, and what is wrong with
/// it. Plain http only to this PC itself (CLAUDE.md "Cleartext"). Android <c>NsSite</c>.</summary>
/// <param name="Token">The access token a pasted <c>…?token=</c> carried, null without one.</param>
public sealed partial record NightscoutSite(string Root, string? Token, NightscoutSiteProblem? Problem)
{
    /// <summary>The root as a URL to call, null when there's a problem.</summary>
    public Uri? Url => Problem == null ? new Uri(Root) : null;

    /// <summary>"ns.example.org" (or with a port and path) for the words.</summary>
    public string Host => Form().Match(Root) is { Success: true } m
        ? m.Groups["host"].Value + (m.Groups["port"].Success ? ":" + m.Groups["port"].Value : "") + m.Groups["path"].Value
        : Root;

    /// <summary>Without the token: a record's own text would show it.</summary>
    public override string ToString() => Root;

    [GeneratedRegex(
        @"^(?<scheme>https?)://(?<host>\[[0-9a-f:.]+\]|[^/?#@:\[\]]+)(?::(?<port>\d+)|:)?(?<path>/[^?#]*)?(?:\?(?<query>[^#]*))?(?:#.*)?\z",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex Form();

    public static NightscoutSite Parse(string input)
    {
        var typed = input.Trim();
        var bad = new NightscoutSite(typed, null, NightscoutSiteProblem.Url);
        var m = Form().Match(typed.Contains("://", StringComparison.Ordinal) ? typed : "https://" + typed);
        if (!m.Success) return bad;
        var scheme = m.Groups["scheme"].Value.ToLowerInvariant();
        var host = m.Groups["host"].Value.ToLowerInvariant();
        if (Uri.CheckHostName(host) == UriHostNameType.Unknown) return bad;
        var port = "";
        if (m.Groups["port"].Success)
        {
            if (!int.TryParse(m.Groups["port"].Value, NumberStyles.None, CultureInfo.InvariantCulture, out var n) || n > 65535)
                return bad;
            if (n != (scheme == "https" ? 443 : 80)) port = $":{n.ToString(CultureInfo.InvariantCulture)}";
        }
        var path = m.Groups["path"].Value.TrimEnd('/');
        foreach (var api in new[] { "/api/v1", "/api/v3" })
            if (path.EndsWith(api, StringComparison.OrdinalIgnoreCase)) path = path[..^api.Length];
        var root = $"{scheme}://{host}{port}{path.TrimEnd('/')}";
        if (!Uri.TryCreate(root, UriKind.Absolute, out _)) return bad;
        return new NightscoutSite(
            root, TokenIn(m.Groups["query"].Value), scheme == "http" && !IsLoopback(host) ? NightscoutSiteProblem.Https : null);
    }

    static string? TokenIn(string query) =>
        query.Split('&').Select(q => q.Split('=', 2)).FirstOrDefault(q => q[0] == "token") is [_, { Length: > 0 } token]
            ? Uri.UnescapeDataString(token) : null;

    /// <summary>Two addresses are the same site when their roots are equal (docs/44 "Data" rule 2).</summary>
    public static bool Same(string a, string b) => Parse(a).Root == Parse(b).Root;

    /// <summary>This PC itself: the only host plain http may reach. An address, never a name that only begins like one
    /// ("127.example.org" is somebody's server).</summary>
    static bool IsLoopback(string host) =>
        host == "localhost" || IPAddress.TryParse(host, out var ip) && IPAddress.IsLoopback(ip);
}
