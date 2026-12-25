// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>One setting as the schema (<c>contracts/settings/settings.json</c>) defines it: its stored key
/// (<see cref="SettingsSpec.Keys"/>, never spelled by hand) and the value used when nothing is stored.
/// <typeparamref name="T"/> is what a store holds natively: bool, int, double, string or byte[].</summary>
public sealed record SettingSpec<T>(string Key, T DefaultValue) where T : notnull;
