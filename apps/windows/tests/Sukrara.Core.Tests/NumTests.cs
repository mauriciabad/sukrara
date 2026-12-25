// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core.Tests;

public class NumTests
{
    /// <summary>What C's <c>%.1f</c> writes, the Mac's own way.</summary>
    [Theory]
    [InlineData(0.25, "0.2")]
    [InlineData(0.75, "0.8")]
    [InlineData(2.25, "2.2")]
    [InlineData(-2.25, "-2.2")]
    [InlineData(0.15, "0.1")] // the nearest double lies under it
    [InlineData(0.35, "0.3")]
    [InlineData(1.05, "1.1")] // and here over it
    [InlineData(4.5, "4.5")]
    [InlineData(0, "0.0")]
    [InlineData(1234567.25, "1234567.2")]
    public void AnExactHalfGoesToTheEvenDigit(double x, string text) => Assert.Equal(text, Num.Fixed(x, 1));

    [Fact]
    public void ItTakesTheLanguagesSeparatorAndAnyPlaces()
    {
        Assert.Equal("4,5", Num.Fixed(4.5, 1, CultureInfo.GetCultureInfo("es-ES")));
        Assert.Equal("0.12", Num.Fixed(0.125, 2));
        Assert.Equal("2", Num.Fixed(2.5, 0));
    }

    [Fact]
    public void RoundedGoesAwayFromZeroAsSwift()
    {
        Assert.Equal((3, -3, 1), (Num.Int(2.5), Num.Int(-2.5), Num.Int(0.5)));
        // out of all bounds: the largest and the smallest there are; no number: nothing
        Assert.Equal((int.MaxValue, int.MinValue, 0), (Num.Int(1e300), Num.Int(double.NegativeInfinity), Num.Int(double.NaN)));
        Assert.Equal((long.MaxValue, long.MinValue, 0), (Num.Long(1e300), Num.Long(-1e19), Num.Long(double.NaN)));
        Assert.Equal((int.MaxValue, 9_007_199_254_740_992), (Num.Int(3e9), Num.Long(9_007_199_254_740_992)));
    }
}
