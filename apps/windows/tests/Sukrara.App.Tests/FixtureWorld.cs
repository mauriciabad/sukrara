// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG // over the made-up person of the debug builds
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The made-up person (<c>FixtureModel</c>) on a clock that stands still, with their Treatments page. This PC
/// keeps the log itself. Only on a <see cref="MainThread"/>.</summary>
sealed class FixtureWorld
{
    static readonly LaunchPlan plan = new(
        new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(Path.Combine(Path.GetTempPath(), "sukrara-tests")));

    public FakeClock Clock { get; } = new();
    /// <summary>In memory: nothing is written.</summary>
    public InMemorySettingsStore Store { get; } = new();
    public FixtureModel App { get; }
    public TreatmentsModel Treatments { get; }

    /// <param name="pump">A state of contracts/pump/synthetic.json; null = no pump is linked.</param>
    /// <param name="settings">What the person had set.</param>
    public FixtureWorld(string? pump = null, Action<SettingsStoring>? settings = null)
    {
        Store.Set(SourceKind.LibreLinkUp.RawValue, WindowsSettings.SourceKind);
        settings?.Invoke(Store);
        App = new FixtureModel(
            plan, Store, pump == null ? null : SyntheticPump.Of(pump), Clock,
            sleep: (_, _) => new TaskCompletionSource().Task);
        Treatments = new TreatmentsModel([], canWrite: false, App, Clock);
        App.Sync(Treatments);
    }

    public long NowS => Clock.Now.ToUnixTimeSeconds();
}
#endif
