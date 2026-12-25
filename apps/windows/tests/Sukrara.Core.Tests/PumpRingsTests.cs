// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

/// <summary>SPEC §2 "Alert sources", <i>About one pump</i> and <i>Only while that pump is heard</i>.</summary>
public class PumpRingsTests
{
    const long Now = 1_800_000_000;

    static PumpState Read(string? id, long? age = 60) => new()
    {
        Source = id == null ? null
            : new PumpSourceInfo(
                id, null, PumpAlgorithm.Unknown, new PumpCaps(false, false, true, false, false, false), PumpRank.Online, 300,
                0),
        Status = age is { } a ? new PumpStatus(Now - a) : null,
    };

    static bool Holds(string answeredFor, PumpSystem? pump, PumpState read) => PumpRings.Holds(answeredFor, pump, read, Now);

    [Fact]
    public void TheAnswerHoldsForItsPumpWhileItsDataComes()
    {
        Assert.True(Holds("miniMed", PumpSystem.MiniMed, Read("minimed")));
        Assert.True(Holds("nightscout", PumpSystem.Nightscout, Read("nightscout:0000000a")));
    }

    [Fact]
    public void AnotherPumpNoneOrAnAnswerThatNamesNoneNeverKeepsSukraraQuiet()
    {
        Assert.False(Holds("miniMed", PumpSystem.Nightscout, Read("nightscout:0000000a")));
        Assert.False(Holds("miniMed", PumpSystem.Other, Read(null, null)));
        Assert.False(Holds("miniMed", null, Read("minimed")));
        Assert.False(Holds("", PumpSystem.MiniMed, Read("minimed")));
        Assert.False(Holds("", null, Read(null, null)));
    }

    [Fact]
    public void APumpWhoseDataStoppedMayNotRingEither()
    {
        Assert.False(Holds("miniMed", PumpSystem.MiniMed, Read("minimed", 3 * 3600)));
        Assert.False(Holds("miniMed", PumpSystem.MiniMed, Read("minimed", null)));
        Assert.False(Holds("miniMed", PumpSystem.MiniMed, Read("nightscout:0000000a")));
    }

    [Fact]
    public void OneSukraraCantReadHasNoDataToStop() =>
        Assert.All(
            [PumpSystem.Tandem, PumpSystem.TandemMobi, PumpSystem.Other],
            p => Assert.True(Holds(p.RawValue, p, Read(null, null))));
}
