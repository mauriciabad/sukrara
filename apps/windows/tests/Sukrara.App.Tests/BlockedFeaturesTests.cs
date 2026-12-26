// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App.Tests;

/// <summary>The features Windows blocks (docs/40): listed only while they cost the person something, each with a way
/// out.</summary>
public class BlockedFeaturesTests
{
    [Fact]
    public void OnlyWhatIsBlockedIsListed()
    {
        Assert.Empty(BlockedFeature.Of(bluetooth: false, login: null));
        Assert.Empty(BlockedFeature.Of(false, LoginItem.Status.On));
        Assert.Empty(BlockedFeature.Of(false, LoginItem.Status.Off));
        Assert.Equal([BlockedFeature.OpenAtLogin], BlockedFeature.Of(false, LoginItem.Status.NeedsApproval));
        Assert.Equal(
            [BlockedFeature.BluetoothFollowing, BlockedFeature.OpenAtLogin],
            BlockedFeature.Of(true, LoginItem.Status.NeedsApproval));
    }

    [Fact]
    public void EveryFeatureHasAWayOutBesidesAllowingIt()
    {
        foreach (var f in BlockedFeature.AllCases)
        {
            Assert.All([f.Title, f.Text, f.Allow], Assert.NotEmpty);
            Assert.StartsWith("ms-settings:", f.SettingsPage);
        }
        Assert.True(BlockedFeature.OpenAtLogin.CanTurnOff);
        Assert.False(BlockedFeature.BluetoothFollowing.CanTurnOff);
    }
}
