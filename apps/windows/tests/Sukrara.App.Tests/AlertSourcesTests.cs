// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary><i>Your pump</i> rings the alarms is an answer about one pump (contracts/alerts/SPEC.md §2 "Alert sources"): with
/// another one it is gone and asked again.</summary>
public class AlertSourcesTests
{
    [Theory]
    [InlineData(PumpSystem.Nightscout)]
    [InlineData(PumpSystem.Other)]
    [InlineData(null)]
    public void AnotherPumpTakesTheAnswerAway(PumpSystem? next)
    {
        var m = Scratch.Settings();
        var asked = 0;
        m.RingsForgotten = () => asked++;
        m.Alerts.PumpNow = () => m.Store.Value(WindowsSettings.SourcePump);
        m.UsePump(PumpSystem.MiniMed);
        m.Store.Set(true, WindowsSettings.AlertRingsTipClosed);
        m.Alerts.Update(s => s with { Rings = [AlertRinger.Pump] });
        Assert.Equal("miniMed", m.Alerts.Settings.RingsPump);
        m.UsePump(PumpSystem.MiniMed);
        Assert.Equal([AlertRinger.Pump], m.Alerts.Settings.Rings);
        m.UsePump(next);
        Assert.Empty(m.Alerts.Settings.Rings);
        Assert.Empty(m.Alerts.Settings.RingsPump);
        Assert.Equal(1, asked);
        Assert.False(m.Store.Value(WindowsSettings.AlertRingsTipClosed));
    }

    /// <summary>The answer acts at once, and says what it does.</summary>
    [Fact]
    public void EachAnswerSaysWhatItDoes()
    {
        string Of(params AlertRinger[] rings) => AlertSourcesSection.Effect([.. rings]);
        var said = new[]
        {
            Of(), Of(AlertRinger.Sukrara), Of(AlertRinger.Pump), Of(AlertRinger.Pump, AlertRinger.Sukrara),
        };
        Assert.All(said, s => Assert.False(string.IsNullOrWhiteSpace(s)));
        // rung elsewhere alone and rung here too are never the same words
        Assert.NotEqual(said[2], said[3]);
        Assert.Equal(said[2], Of(AlertRinger.App));
    }
}
