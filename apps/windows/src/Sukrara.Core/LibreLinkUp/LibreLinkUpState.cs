// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;

namespace Sukrara.Core;

/// <summary>What the LibreLinkUp source keeps of one person beside their readings (<c>state.json</c> in their folder,
/// <see cref="KeptHistory"/>): their name, the sensor LibreLinkUp last said, and this PC's own treatment log (LibreLinkUp
/// brings none; nothing is uploaded).</summary>
public sealed record LibreLinkUpState
{
    public const int FormatVersion = 1;

    [JsonRequired] public int V { get; init; } = FormatVersion;
    /// <summary>Whose it is: the patient id.</summary>
    [JsonRequired] public string Patient { get; init; } = "";
    /// <summary>Their name as LibreLinkUp says it ("" = not known yet).</summary>
    [JsonRequired] public string Name { get; init; } = "";
    /// <summary>The sensor LibreLinkUp last said (null = none known).</summary>
    public LluSensor? Sensor { get; init; }
    /// <summary>This PC's treatment log, by id, tombstones included.</summary>
    [JsonRequired] public ValueMap<string, Treatment> Entries { get; init; } = ValueMap<string, Treatment>.Empty;

    /// <summary>Whether it holds anything of the person worth keeping (<see cref="KeptHistory"/>).</summary>
    public bool Holds => Entries.Count > 0;

    /// <summary>The live entries, oldest first.</summary>
    public ValueList<Treatment> Live => Entries.Live;
}
