// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>The pumps' modes a person can name (contracts/pump/words.json).</summary>
public class PumpNamedModeTests
{
    [Fact]
    public void TheModesAreTheContracts()
    {
        var file = Contracts.Object("pump/words.json");
        var modes = file.Array("modes").ToList();
        Assert.Equal(modes.Select(m => m.Text("id")), PumpNamedMode.AllCases.Select(m => m.RawValue));
        Assert.Equal(modes.Select(m => m.Text("kind")), PumpNamedMode.AllCases.Select(m => m.Kind.RawValue));
        Assert.Equal(modes.Select(m => m.Strings("on")), PumpNamedMode.AllCases.Select(m => m.On));
        Assert.NotEmpty(file.Array("sources"));
        foreach (var s in file.Array("sources"))
            Assert.Equal(
                s["parts"] == null ? PartKind.AllCases.ToValueSet()
                    : s.Strings("parts").Select(p => PartKind.FromRawValue(p)!.Value).ToValueSet(),
                PumpNamedMode.Parts(s.Text("id")));
    }

    [Fact]
    public void APumpHasItsOwnModesOnly()
    {
        static PumpSourceInfo Source(string id, string? system = null) => new(
            id, null, PumpAlgorithm.Unknown, new PumpCaps(false, false, true, false, false, false), PumpRank.Online, 300, 60,
            System: system);
        Assert.Equal([PumpNamedMode.TempTarget], PumpNamedMode.Of(Source("minimed"), "minimed_780g"));
        Assert.Equal(
            [PumpNamedMode.Exercise, PumpNamedMode.Sleep], PumpNamedMode.Of(Source("nightscout:1"), "tandem_tslim_x2"));
        // AAPS's modes are AAPS's, whatever pump it drives
        Assert.Equal(
            [PumpNamedMode.Activity, PumpNamedMode.Hypo, PumpNamedMode.EatingSoon],
            PumpNamedMode.Of(Source("aaps"), "omnipod_dash"));
        Assert.Equal(3, PumpNamedMode.Of(Source("nightscout:1", "aaps"), "dana_i").Count);
        // not known: whatever names arrive
        Assert.Empty(PumpNamedMode.Of(Source("nightscout:1"), null));
    }
}
