// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

/// <summary>What Settings › Source says of a source and of the pump in use (Android <c>SourceNowTest</c>). The Mac's
/// three tests with a pump in the hub need <c>EasyViewPumpMap</c>, which has no twin here.</summary>
public class SourceNowTests
{
    const string Medtrum = "medtrum:0000000a";

    /// <summary>Only a reading that came makes a source look as if data came.</summary>
    [Fact]
    public void NoStateWithoutAReadingWorks()
    {
        foreach (var s in SourceHealth.State.AllCases)
            Assert.NotEqual(FlowNow.Works, SourceNow.GlucoseOf(s, hasReadings: false));
        foreach (var s in new[]
        {
            SourceHealth.State.Offline, SourceHealth.State.Unreachable, SourceHealth.State.SignedOut,
            SourceHealth.State.NotShared, SourceHealth.State.Stopped, SourceHealth.State.NoNewReadings,
        })
            Assert.Equal(FlowNow.Broken, SourceNow.GlucoseOf(s, hasReadings: true));
    }

    /// <summary>Android <c>PumpSystem.inUse</c>: the pump that comes with the glucose, else the one chosen, else the
    /// one whose data shows.</summary>
    [Fact]
    public void ThePumpInUse()
    {
        Assert.Equal(PumpSystem.MiniMed, PumpSystem.InUse("", SourceKind.MiniMed, read: null));
        Assert.Null(PumpSystem.InUse("none", SourceKind.LibreLinkUp, read: null));
        Assert.Equal(PumpSystem.Medtrum, PumpSystem.InUse("", SourceKind.LibreLinkUp, read: Medtrum));
        Assert.Equal(PumpSystem.Medtrum, PumpSystem.InUse("medtrum", SourceKind.LibreLinkUp, read: null));
        Assert.Equal(PumpSystem.Nightscout, PumpSystem.InUse("", SourceKind.Nightscout, read: "nightscout:1"));
        Assert.Equal(PumpSystem.Tandem, PumpSystem.InUse("tandem", SourceKind.Nightscout, read: "nightscout:1"));
        Assert.Equal(PumpSystem.Sukrara, PumpSystem.InUse("", SourceKind.Sukrara, read: "sukrara"));
        // the followed pump is never one to choose
        Assert.Null(PumpSystem.InUse("sukrara", SourceKind.LibreLinkUp, read: null));
        Assert.True(PumpSystem.MiniMed.Apart(SourceKind.LibreLinkUp));
        Assert.False(PumpSystem.MiniMed.Apart(SourceKind.MiniMed));
        Assert.Equal(
            [PumpSystem.Tandem, PumpSystem.TandemMobi, PumpSystem.Other],
            PumpSystem.AllCases.Where(p => p.Unread));
    }
}
