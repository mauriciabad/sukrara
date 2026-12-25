// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Net;
using System.Text.Json;

namespace Sukrara.App;

/// <summary>Debug builds only (DevOnline.swift): a dev run (<c>SUKRARA_DEV=1</c>, its own data) can read the online sources
/// and follow a phone over servers on this PC, so their journeys are walked on the app and not only in unit tests.
/// <c>SUKRARA_LOGIC</c> names the logic: a stand-in's program, or the folder that has a test build in its <c>logic</c>.
/// Each source has the made-up server that is named for it, or none: <c>SUKRARA_DEV_RELAY=ws://127.0.0.1:7447</c>
/// (tools/relay), <c>_LIBRELINKUP</c>, <c>_EASYVIEW</c>, <c>_CARELINK</c>, <c>_NIGHTSCOUT</c> and <c>_DEXCOM</c> with
/// http, and <c>_JUGGLUCO=192.168.1.23=http://127.0.0.1:8769</c>, the phones of a made-up home network.</summary>
static class DevOnline
{
    /// <summary>A port of this PC where nobody listens: what has no server of its own asks here, never the real one.</summary>
    const string Nowhere = "127.0.0.1:9";

    /// <summary>What the logic's test build calls each of them (its TestServers.kt).</summary>
    static readonly (string Name, string Argument, string Scheme)[] servers =
    [
        ("RELAY", "--relay", "ws"), ("LIBRELINKUP", "--llu", "http"), ("EASYVIEW", "--easyview", "http"),
        ("CARELINK", "--carelink", "http"), ("NIGHTSCOUT", "--nightscout", "http"), ("DEXCOM", "--dexcom", "http"),
    ];

    /// <summary>The logic a dev run was told to use; null = none.</summary>
    /// <exception cref="InvalidOperationException">It can't be used: a dev run never reaches a real account or
    /// relay.</exception>
    public static LogicCommand? Logic(Func<string, string?> env)
    {
        if (env("SUKRARA_LOGIC") is not { Length: > 0 } told) return null;
        var path = Path.GetFullPath(told);
        if (!Directory.Exists(path)) return LogicCommand.Of(path);
        var logic = LogicCommand.Installed(path)
            ?? throw new InvalidOperationException($"no logic in {path}: it has no folder \"logic\"");
        // it takes no addresses: it would ask the real ones
        if (IsRelease(logic.Directory))
            throw new InvalidOperationException("a dev run takes a test build of the logic, not a release build");
        var asks = servers.Select(s => $"{s.Argument} {Here(env($"SUKRARA_DEV_{s.Name}"), s.Scheme) ?? $"{s.Scheme}://{Nowhere}"}");
        if (Phones(env("SUKRARA_DEV_JUGGLUCO")) is { Length: > 0 } phones) asks = asks.Append($"--juggluco {phones}");
        return logic with { Arguments = $"{logic.Arguments} {string.Join(' ', asks)}" };
    }

    /// <summary>Each phone's address in its made-up home network, and the server of this PC that answers for it.</summary>
    static string Phones(string? told) =>
        string.Join(',', from phone in (told ?? "").Split(',')
                         let two = phone.Split('=', 2)
                         where two.Length == 2 && IPAddress.TryParse(two[0], out _)
                         let server = Here(two[1], "http")
                         where server != null
                         select $"{two[0]}={server}");

    /// <summary><paramref name="told"/> when it is a server of this PC; null = it isn't.</summary>
    static string? Here(string? told, string scheme) =>
        Uri.TryCreate(told, UriKind.Absolute, out var url) && url.Scheme == scheme && url.Host is "127.0.0.1" or "localhost"
        && url.UserInfo.Length == 0 ? $"{scheme}://{url.Host}:{url.Port}" : null;

    /// <summary>What the build says of itself (docs/66). The first test builds said nothing.</summary>
    static bool IsRelease(string logic)
    {
        var said = Path.Combine(logic, "build.json");
        if (!File.Exists(said)) return false;
        using var json = JsonDocument.Parse(File.ReadAllText(said));
        return json.RootElement.GetProperty("kind").GetString() != "test";
    }
}
#endif
