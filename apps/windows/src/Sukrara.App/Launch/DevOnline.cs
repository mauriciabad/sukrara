// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Text.Json;

namespace Sukrara.App;

/// <summary>Debug builds only (DevOnline.swift): a dev run (<c>SUKRARA_DEV=1</c>, its own data) can read the online sources
/// and follow a phone over servers on this PC, so their journeys are walked on the app and not only in unit tests.
/// <c>SUKRARA_LOGIC</c> names the logic: a stand-in's program, or the folder that has a test build in its <c>logic</c>.
/// <c>SUKRARA_DEV_LIBRELINKUP=http://127.0.0.1:8766</c> sends LibreLinkUp's calls to
/// <c>tools/librelinkup-probe/fake.py</c>, <c>SUKRARA_DEV_RELAY=ws://127.0.0.1:7447</c> the follower's to
/// <c>tools/relay/relay.py</c>.</summary>
static class DevOnline
{
    /// <summary>A port of this PC where nobody listens: what has no server of its own asks here, never the real one.</summary>
    const string Nowhere = "127.0.0.1:9";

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
        var relay = Here(env("SUKRARA_DEV_RELAY"), "ws");
        var libreLinkUp = Here(env("SUKRARA_DEV_LIBRELINKUP"), "http");
        return logic with { Arguments = $"{logic.Arguments} --relay {relay} --llu {libreLinkUp}" };
    }

    /// <summary><paramref name="told"/> when it is a server of this PC, else the address where nobody answers.</summary>
    static string Here(string? told, string scheme) =>
        Uri.TryCreate(told, UriKind.Absolute, out var url) && url.Scheme == scheme && url.Host is "127.0.0.1" or "localhost"
        && url.UserInfo.Length == 0 ? $"{scheme}://{url.Host}:{url.Port}" : $"{scheme}://{Nowhere}";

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
