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
