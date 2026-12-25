// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Concurrent;

namespace Sukrara.Core;

/// <summary>Settings kept in memory only: snapshots (<c>Sukrara.Snap</c>) and tests. It leaves nothing on the
/// PC.</summary>
public sealed class InMemorySettingsStore : SettingsStoring
{
    readonly ConcurrentDictionary<string, object> values = new(StringComparer.Ordinal);

    public T Value<T>(SettingSpec<T> spec) where T : notnull =>
        values.TryGetValue(spec.Key, out var v) && v is T value ? value : spec.DefaultValue;

    public void Set<T>(T value, SettingSpec<T> spec) where T : notnull => values[spec.Key] = value;
}
