// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

/// <summary>The quiet-alerts warning's rule: hidden on purpose for what is down then, back when anything else goes
/// down, forgotten for what comes back up.</summary>
public class QuietWarningTests
{
    static ValueSet<string> S(params string[] parts) => [.. parts];

    [Fact]
    public void TheRule()
    {
        Assert.False(QuietWarning.Shown(S(), S()));
        Assert.True(QuietWarning.Shown(S("sound"), S()));
        Assert.False(QuietWarning.Shown(S("sound"), S("sound")));
        // something else went down: it shows again
        Assert.True(QuietWarning.Shown(S("sound", "banners"), S("sound")));
        // what came back up leaves the hidden list
        Assert.Empty(QuietWarning.Kept(S(), S("sound")));
        Assert.Equal(S("sound"), QuietWarning.Kept(S("sound"), S("sound", "banners")));
        Assert.Equal(S("sound"), QuietWarning.Kept(S("sound", "banners"), S("sound")));
        Assert.Equal("banners,sound", QuietWarning.Encode(S("sound", "banners")));
        Assert.Equal(S("sound", "banners"), QuietWarning.Decode("banners, sound,"));
        Assert.Empty(QuietWarning.Decode(""));
    }
}
