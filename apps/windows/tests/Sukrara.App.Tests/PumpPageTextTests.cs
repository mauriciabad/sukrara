// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App.Tests;

/// <summary>The Pump page names each source as Android's does (feature/home <c>sourceLine</c>), and says a set's state
/// and when it was changed.</summary>
public class PumpPageTextTests
{
    [Theory]
    [InlineData("minimed", "CareLink")]
    [InlineData("nightscout", "Nightscout")]
    [InlineData("nightscout:0a1b2c3d", "Nightscout")]
    [InlineData("medtrum", "Medtrum EasyView")]
    [InlineData("sukrara", "Sukrara")]
    [InlineData("tidepool", "Tidepool")]
    [InlineData("tandem-source", "Tandem Source")]
    [InlineData("unknown-one", "unknown-one")]
    public void EverySourceHasAndroidsName(string id, string name) => Assert.Equal(name, PumpPageText.Source(id));

    [Theory]
    [InlineData(2, "Day 1 of 3", "Día 1 de 3")]
    [InlineData(0, "Due today", "Toca cambiarlo hoy")]
    [InlineData(-1, "1 day late", "1 día de retraso")]
    [InlineData(-4, "4 days late", "4 días de retraso")]
    public void ASetsState(int left, string en, string es)
    {
        AppLanguage.Forced = AppLanguage.En;
        Assert.Equal(en, PumpPageText.SetState(left, life: 3));
        AppLanguage.Forced = AppLanguage.Es;
        Assert.Equal(es, PumpPageText.SetState(left, life: 3));
    }

    /// <summary>By the calendar's days, not by 24 hours: at 0:10 the evening before is yesterday.</summary>
    [Fact]
    public void WhenItWasChanged()
    {
        AppLanguage.Forced = AppLanguage.En;
        var now = new DateTimeOffset(new DateTime(2026, 12, 24, 0, 10, 0, DateTimeKind.Local));
        string Changed(double hoursAgo) => PumpPageText.Changed(now.AddHours(-hoursAgo).ToUnixTimeSeconds(), now);
        Assert.StartsWith("Changed today ", Changed(0.1));
        Assert.StartsWith("Changed yesterday ", Changed(1));
        Assert.StartsWith("Changed yesterday ", Changed(24));
        Assert.Contains(Clock.NamedDay(new DateOnly(2026, 12, 22)), Changed(25));
    }
}
