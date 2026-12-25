// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.IO;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What the logic last said that counts once it is gone (<c>Data\logic-last.json</c>): whether
/// <i>Sukrara stopped monitoring</i> is news to anyone, and may sound. Also after the PC was started again, with a logic that
/// can't start.</summary>
/// <param name="Awaits">A source was set up that should bring readings.</param>
/// <param name="MuteAllUntil">Until when every alert is muted (epoch s); null = they aren't.</param>
sealed record LogicLast(
    [property: JsonPropertyName("awaits")] bool Awaits, [property: JsonPropertyName("muteAllUntil")] long? MuteAllUntil)
{
    static string File(SukraraPaths paths) => Path.Combine(paths.Data, "logic-last.json");

    /// <summary>null = nothing was kept, or it can't be read: then it is news, and sounds.</summary>
    public static LogicLast? Load(SukraraPaths paths) =>
        StoreFiles.ReadIfPossible(File(paths)) is { } data ? StoreFiles.Decode<LogicLast>(data) : null;

    public void Save(SukraraPaths paths) => StoreFiles.Attempt(
        "what counts of the logic isn't kept", () => StoreFiles.Write(StoreFiles.Encode(this), File(paths)));
}
