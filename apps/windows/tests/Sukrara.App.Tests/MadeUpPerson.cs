// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The made-up person behind a page's tests: <see cref="FixtureModel"/> over a clock and settings of the
/// test's, reading and writing nothing outside it. On a <see cref="MainThread"/>, as every model.</summary>
static class MadeUpPerson
{
    static readonly LaunchPlan plan = new(
        new LaunchMode.Fixture(), ServicesPlan.None,
        DataScope.Isolated(Path.Combine(Path.GetTempPath(), "sukrara-page")));

    /// <param name="pump"><c>SUKRARA_PUMP</c>'s value; null = no pump.</param>
    public static FixtureModel Of(FakeClock clock, SettingsStoring? settings = null, string? pump = null) => new(
        plan, settings ?? new InMemorySettingsStore(),
        pump == null ? null : SyntheticPump.Of(pump, () => clock.Now.ToUnixTimeSeconds()), clock,
        (_, stop) => Task.Delay(1, stop));
}
#endif
