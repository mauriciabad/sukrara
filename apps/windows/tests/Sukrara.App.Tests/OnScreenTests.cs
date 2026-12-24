// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App.Tests;

/// <summary>The glucose over the taskbar: what is there is now's, or nothing is.</summary>
public sealed class OnScreenTests
{
    readonly List<int> drawn = [];
    int? there;
    bool taken = true, broken;

    OnScreen<int> Screen() => new("a test", n =>
    {
        if (broken) throw new InvalidOperationException("no");
        if (taken) { drawn.Add(n); there = n; }
        return taken;
    }, () => there = null);

    [Fact]
    public void TheSameIsNotDrawnAgain()
    {
        var screen = Screen();
        foreach (var n in new[] { 62, 62, 61, 61 }) Assert.True(screen.Show(() => n));
        Assert.Equal([62, 61], drawn);
        Assert.True(screen.Show(() => null));
        Assert.Null(there);
        Assert.True(screen.Show(() => 61));
        Assert.Equal([62, 61, 61], drawn);
    }

    /// <summary>Windows doesn't take the new one, drawing it fails, or what to show can't be worked out: 110 doesn't stay while
    /// the glucose is 62, and 62 comes as soon as it can.</summary>
    [Theory, InlineData("taken"), InlineData("drawing"), InlineData("asking")]
    public void AnOldGlucoseNeverStays(string fails)
    {
        var screen = Screen();
        Assert.True(screen.Show(() => 110));
        (taken, broken) = (fails != "taken", fails == "drawing");
        int? Wanted() => fails == "asking" && broken ? throw new InvalidOperationException("no") : 62;
        if (fails == "asking") broken = true;
        Assert.False(screen.Show(Wanted));
        Assert.Null(there);
        Assert.False(screen.Show(Wanted));
        (taken, broken) = (true, false);
        Assert.True(screen.Show(Wanted));
        Assert.Equal(62, there);
        Assert.Equal([110, 62], drawn);
    }
}
