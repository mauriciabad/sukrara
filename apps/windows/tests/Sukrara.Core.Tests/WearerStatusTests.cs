// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>The wearer's source status as a follower decides on it: contracts/sources/status.json.</summary>
public class WearerStatusTests
{
    static readonly Json status = Contracts.Object("sources/status.json");
    const int Now = 1_792_087_200;

    [Fact]
    public void TheNumbersAndTheNamesAreTheContracts()
    {
        Assert.Equal(status.Int("every_default_s"), WearerStatus.EveryDefault);
        Assert.Equal(status.Int("every_min_s"), WearerStatus.EveryMin);
        Assert.Equal(status.Int("every_max_s"), WearerStatus.EveryMax);
        Assert.Equal(status.Int("grace_s"), WearerStatus.Grace);
        var states = status.Child("states");
        Assert.Equal(states.Keys.ToValueSet(), WearerStatus.States);
        Assert.Equal(states.Keys.Where(k => states.Child(k).Bool("fine") == true).ToValueSet(), WearerStatus.Fine);
        Assert.Equal(status.Child("sources").Keys.ToValueSet(), WearerStatus.Sources.ToValueSet());
    }

    [Fact]
    public void ConnectedIsHeardWithinTwoHeartbeatsAndAGrace()
    {
        var check = new Check();
        foreach (var c in status.Array("connected"))
            check.Equal(
                c.Bool("connected"), WearerStatus.Connected(Now - c.Int("heardAge_s"), c.Int("every"), Now), c.Name);
        check.Done(atLeast: 5);
    }

    [Fact]
    public void EveryReason()
    {
        var check = new Check();
        foreach (var c in status.Array("reasons"))
        {
            int? heardAt = c.Bool("heard") == false ? null : Now - (c.Bool("connected") == true ? 240 : 3000);
            var said = c.String("src") is { } src ? new WearerStatus(src, c.Text("st"), heardAt ?? Now) : null;
            var quiet = WearerQuiet.Of(said, heardAt, Now);
            check.Equal(c.String("alert"), quiet.Alert, $"{c.Name} alert");
            check.Equal(
                c.String("reason"),
                quiet is WearerQuiet.Source s ? s.Status.Problem ? "source" : "notArriving" : "silent", c.Name);
        }
        check.Done(atLeast: 10);
    }

    [Fact]
    public void HeardIsTheNewestOfBothAndNeverLaterThanNow()
    {
        var said = new WearerStatus("sensor", "live", 500);
        Assert.Equal(500, WearerStatus.Heard(400, said, 1000));
        Assert.Equal(600, WearerStatus.Heard(600, said, 1000));
        Assert.Equal(450, WearerStatus.Heard(null, said, 450));
        Assert.Null(WearerStatus.Heard(null, null, 1000));
    }

    /// <summary>What the panel offers for a reason (docs/FEATURES.md).</summary>
    [Fact]
    public void AReasonOffersItsWayOut()
    {
        Assert.Equal(NoDataReason.Offer.Follow, new NoDataReason.Revoked().Action);
        Assert.Equal(NoDataReason.Offer.Following, new NoDataReason.Broken(LinkProblem.KeyUnreadable).Action);
        Assert.Null(new NoDataReason.Juggluco(new NoDataReason.JugglucoWait.Looking()).Action);
        Assert.Equal(
            NoDataReason.Offer.Juggluco, new NoDataReason.Juggluco(new NoDataReason.JugglucoWait.Unreachable("a")).Action);
        Assert.Null(new NoDataReason.Nightscout(new NoDataReason.NightscoutWait.Offline()).Action);
        Assert.Equal(
            NoDataReason.Offer.Nightscout, new NoDataReason.Nightscout(new NoDataReason.NightscoutWait.SignedOut()).Action);
        var maintenance = new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.Maintenance(null));
        Assert.Equal(NoDataReason.Offer.LibreLinkUp, maintenance.Action);
        Assert.True(maintenance.IsMaintenance);
        Assert.Equal(NoDataReason.Offer.Update, new NoDataReason.UpdateToFollow(true).Action);
        Assert.Null(new NoDataReason.UpdateToFollow(false).Action);
        Assert.Null(new NoDataReason.AccountUnreadable("LibreLinkUp").Action);
        Assert.Equal(NoDataReason.Offer.Retry, new NoDataReason.AccountRefused("LibreLinkUp").Action);
        Assert.Equal(NoDataReason.Offer.Source, new NoDataReason.AccountLost("LibreLinkUp").Action);
        Assert.Equal(NoDataReason.Offer.Clock, new NoDataReason.ClockBehind(7).Action);
    }
}
