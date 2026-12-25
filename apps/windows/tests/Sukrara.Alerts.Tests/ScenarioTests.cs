// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Alerts.Tests;

/// <summary>The shared alert timelines (<c>contracts/alerts/scenarios</c>, SPEC §7): the regression guard every
/// platform runs. Expectations never change without the owner's OK (CLAUDE.md).</summary>
public sealed class ScenarioTests
{
    [Fact]
    public void ScenarioFilesAreFound() =>
        Assert.True(Scenario.All().Count() >= 50, $"no scenarios under {Scenario.Directory}");

    /// <summary>The driver isn't vacuous: a wrong or missing expectation is reported.</summary>
    [Fact]
    public void DriverReportsDifferences()
    {
        var wrong = Scenario.Parse("t.txt", "scenario wrong\n 0 glucose 69 => High glucose\n 5");
        Assert.Equal(
            [
                "minute 0: expected [High glucose], got [Low glucose]",
                "minute 5: expected [nothing], got [Low glucose]",
            ],
            ScenarioRun.Run(wrong[0]));
        var missing = Scenario.Parse("t.txt", "scenario missing\n 0 glucose 69\n 5");
        Assert.Equal(
            [
                "minute 0: expected [nothing], got [Low glucose]", "minute 5: expected [nothing], got [Low glucose]",
            ],
            ScenarioRun.Run(missing[0]));
    }

    public static TheoryData<Scenario> Scenarios => [.. Scenario.All()];

    /// <summary>A new timeline is run here or named in <see cref="KotlinsAlone"/>, never neither; and the list names none that
    /// is gone.</summary>
    [Fact]
    public void EveryLaterTimelineIsNamedAsKotlinsAlone()
    {
        var names = Scenario.InTheContracts().Select(s => s.Title).ToHashSet();
        Assert.Empty(KotlinsAlone.Timelines.Except(names));
        Assert.True(
            Scenario.All().Count() == KotlinsAlone.Runs,
            $"{Scenario.All().Count()} timelines, not {KotlinsAlone.Runs}: name the new ones in KotlinsAlone (docs/67)");
    }

    /// <summary>The driver knows every line of the others too: over the pipe the Kotlin plays them all with it.</summary>
    [Fact]
    public void TheDriverPlaysEveryTimelineThereIs()
    {
        foreach (var sc in Scenario.InTheContracts().Where(s => KotlinsAlone.Timelines.Contains(s.Title)))
            Assert.Null(Record.Exception(() => ScenarioRun.Run(sc)));
    }

    [Theory, MemberData(nameof(Scenarios), DisableDiscoveryEnumeration = true)]
    public void Timeline(Scenario sc)
    {
        var diffs = ScenarioRun.Run(sc);
        Assert.True(diffs.Count == 0, $"{sc}\n{string.Join("\n", diffs)}");
    }
}
