// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Two PCs whose rules run in processes of their own, for every timeline of a class: the wearer's device and the
/// follower's.</summary>
public sealed class PipedPCs : IDisposable
{
    readonly Dictionary<bool, PipedAlerts> pcs = [];

    /// <param name="setup">Which of the two.</param>
    /// <param name="kills"><see cref="PipedAlerts"/>.</param>
    internal PipedAlerts Of(ScenarioSetup setup, bool kills = false)
    {
        var wearer = setup.Role == ScenarioRole.Wearer;
        if (!pcs.TryGetValue(wearer, out var pc)) pcs[wearer] = pc = new PipedAlerts(kills);
        return pc.Begin(setup);
    }

    public void Dispose()
    {
        foreach (var pc in pcs.Values) pc.Dispose();
    }
}

/// <summary>Every timeline of <c>contracts/alerts/scenarios</c> over the real pipe: the rules in another process, the
/// notifications, sounds and answers here, held against the same rules of the delivery as
/// <see cref="AlertRuntimeTests"/>.</summary>
public abstract class LogicTimelineTests(PipedPCs pcs) : IClassFixture<PipedPCs>
{
    /// <summary>In how many parts they are played at once.</summary>
    const int Parts = 3;

    protected static TheoryData<Scenario> Part(int part) => [.. PipedAlerts.Timelines.Where((_, i) => i % Parts == part)];

    protected void Holds(Scenario sc) => AlertRuntimeTests.Holds(sc, crashes: false, setup => pcs.Of(setup));
}

public sealed class LogicTimelineTests0(PipedPCs pcs) : LogicTimelineTests(pcs)
{
    public static TheoryData<Scenario> Mine => Part(0);

    [Theory, MemberData(nameof(Mine), DisableDiscoveryEnumeration = true)]
    public void Timeline(Scenario sc) => Holds(sc);
}

public sealed class LogicTimelineTests1(PipedPCs pcs) : LogicTimelineTests(pcs)
{
    public static TheoryData<Scenario> Mine => Part(1);

    [Theory, MemberData(nameof(Mine), DisableDiscoveryEnumeration = true)]
    public void Timeline(Scenario sc) => Holds(sc);
}

public sealed class LogicTimelineTests2(PipedPCs pcs) : LogicTimelineTests(pcs)
{
    public static TheoryData<Scenario> Mine => Part(2);

    [Theory, MemberData(nameof(Mine), DisableDiscoveryEnumeration = true)]
    public void Timeline(Scenario sc) => Holds(sc);
}

/// <summary>A sample of them with the rules started anew after every instant, in the same process.</summary>
public sealed class LogicTimelineAgainTests(PipedPCs pcs) : IClassFixture<PipedPCs>
{
    public static TheoryData<Scenario> Sample => [.. PipedAlerts.Timelines.Where((_, i) => i % 8 == 3)];

    [Theory, MemberData(nameof(Sample), DisableDiscoveryEnumeration = true)]
    public void WithTheRulesStartedAnewAfterEveryInstant(Scenario sc) =>
        AlertRuntimeTests.Holds(sc, crashes: true, setup => pcs.Of(setup));
}

/// <summary>A few short ones with the logic's process killed after every instant: the window finds it gone, starts it again,
/// and every alert still comes, once, at its time.</summary>
public sealed class LogicTimelineKilledTests(PipedPCs pcs) : IClassFixture<PipedPCs>
{
    public static TheoryData<Scenario> Sample => [.. PipedAlerts.Timelines.Where(sc => sc.End is > 3 and <= 6).Where((_, i) => i % 13 == 0)];

    [Theory, MemberData(nameof(Sample), DisableDiscoveryEnumeration = true)]
    public void WithTheProcessKilledAfterEveryInstant(Scenario sc) =>
        AlertRuntimeTests.Holds(sc, crashes: true, setup => pcs.Of(setup, kills: true));
}
#endif
