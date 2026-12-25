// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>User settings, keyed by the schema (<see cref="SettingSpec{T}"/>).</summary>
public interface SettingsStoring
{
    /// <summary>The stored value, or the spec's default when nothing (or a value of another type) is stored.</summary>
    T Value<T>(SettingSpec<T> spec) where T : notnull;
    void Set<T>(T value, SettingSpec<T> spec) where T : notnull;
}

/// <summary>A file that couldn't be read: shown to the person, never silently treated as "no data".</summary>
/// <param name="File">Its name.</param>
/// <param name="Quarantined">Where it was moved aside (<c>&lt;name&gt;.corrupt-&lt;unix s&gt;</c>); null = it is still in
/// its place: Windows refuses to read it (another program holds it) or to move it.</param>
public sealed record StoreIssue(string File, string? Quarantined);
