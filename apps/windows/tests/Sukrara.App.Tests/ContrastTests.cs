// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App.Tests;

/// <summary>The ink of the glucose in a contrast theme (<see cref="Contrast"/>).</summary>
public class ContrastTests
{
    /// <summary>The grounds of Windows' own themes, as GetSysColor gives them (0x00BBGGRR).</summary>
    [Theory]
    [InlineData(0x000000, true)] // the older black one, Night sky
    [InlineData(0x202020, true)] // Aquatic
    [InlineData(0x32302D, true)] // Dusk
    [InlineData(0xEFFAFF, false)] // Desert
    [InlineData(0xFFFFFF, false)]
    [InlineData(0x0000FF, true)] // red
    [InlineData(0x00FFFF, false)] // yellow
    public void WhiteOnADarkGroundBlackOnALightOne(uint ground, bool dark) => Assert.Equal(dark, Contrast.Dark(ground));
}
