// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>contracts/graph/clock: the clock times and the hour labels in both cycles.</summary>
public class ClockTests
{
    /// <summary>The no-break spaces each system's language data puts before "PM" and in "p. m.".</summary>
    static string Plain(string s) => s.Replace('\u00a0', ' ').Replace('\u202f', ' ');

    [Fact]
    public void TimesAndHourLabels()
    {
        var check = new Check();
        foreach (var c in Contracts.Cases("graph/clock"))
        {
            var locale = CultureInfo.GetCultureInfo(c.Text("locale"));
            var (minute, hour24) = (c.Int("minute")!.Value, c.Bool("hour24")!.Value);
            check.Equal(c.Expect.String("time"), Plain(Clock.MinuteOfDay(minute, hour24, locale)), c.Name);
            check.Equal(c.Expect.String("axis"), Plain(Clock.HourLabel(minute / 60, hour24, locale)), c.Name);
        }
        check.Done(atLeast: 14);
    }

    [Fact]
    public void ATestsCycleStaysInsideIt()
    {
        var before = Clock.Hour24;
        Clock.WithHour24(!before, () => Assert.Equal(!before, Clock.Hour24));
        Assert.Equal(before, Clock.Hour24);
    }
}
