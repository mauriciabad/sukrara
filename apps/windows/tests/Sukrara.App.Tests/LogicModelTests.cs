// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Text;
using System.Text.Json;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What the logic says, as the windows read it, and what they ask of it, over the real pipe
/// (<see cref="LogicRig"/>).</summary>
public sealed class LogicModelTests
{
    static Task With(string script, Func<LogicRig, Task> test) => LogicRig.Run(script, async rig =>
    {
        await rig.IsReady();
        await test(rig);
    });

    static Task With(Func<LogicRig, Task> test) => With(LogicRig.Works, test);

    /// <summary>Two weeks before <c>ready</c>, the rest behind it: the chart, the report and the export have them all, and the
    /// window is never held up by them.</summary>
    [Fact]
    public Task NinetyDaysOfReadings() => With(
        LogicRig.Works.Replace("readings 1\n", "readings 14\n", StringComparison.Ordinal) + "\nreadings 90", async rig =>
        {
            var model = rig.Model;
            Assert.InRange(model.Readings(DateTimeOffset.MinValue).Count, 14 * 1440, 91 * 1440);
            var loads = model.HistoryLoads;
            await MainThread.Until(() => model.Readings(DateTimeOffset.MinValue).Count >= 90 * 1440 - 2);
            var all = model.Readings(DateTimeOffset.MinValue);
            Assert.InRange(all.Count, 90 * 1440 - 2, 90 * 1440 + 2);
            Assert.Equal(all.Count, all.Select(r => r.T).Distinct().Count());
            Assert.True(all.Zip(all.Skip(1)).All(p => p.First.T < p.Second.T));
            // the report counts anew
            Assert.True(model.HistoryLoads > loads);
            // the panel's card has a month, the others a day, each with its own trend
            Assert.InRange(model.PanelData.Readings.Count, 31 * 1440 - 10, 31 * 1440 + 10);
            Assert.InRange(model.CardData.Readings.Count, 1430, 1441);
            Assert.All(model.PanelData.Readings.Skip(10), r => Assert.NotNull(r.Rate));

            var stored = await model.StoredReadings(DateTimeOffset.MinValue);
            Assert.Equal(90 * 1440, stored.Count);
            Assert.All(stored, r => Assert.Null(r.Trend));
            Assert.Contains(stored, r => r.SensorRate != null);
        });

    [Fact]
    public Task WhatItIsToldAtItsStartAndAfter() => With("""
        on start
        say {"m":"hello","v":1,"build":"test"}
        beat 0.02
        states
        say {"m":"ready"}
        on set
        say {"m":"damaged","what":"treatments"}
        on zone
        on clock
        on network
        on awake
        on opened
        say {"m":"damaged","what":"alerts"}
        """, async rig =>
    {
        rig.Settings.Set("mmol", WindowsSettings.Unit);
        rig.Model.SettingsTouched();
        await MainThread.Until(() => rig.Model.Damaged != null);
        Assert.Equal("Your treatments were damaged", rig.Model.Damaged?.Title);
        rig.Model.CloseDamaged();
        Assert.Null(rig.Model.Damaged);
        rig.Zone = TimeZoneInfo.FindSystemTimeZoneById("Romance Standard Time");
        rig.Model.SystemTimeChanged();
        rig.Model.NetworkChanged(online: true);
        rig.Model.DidWake();
        rig.Model.Opened();
        await MainThread.Until(() => rig.Model.Damaged != null);
        Assert.Equal("What the alerts remembered was damaged", rig.Model.Damaged?.Title);
    });

    /// <summary>The phone nearby: looked for only when the logic says so, its frames cross both ways, and it is left when the
    /// logic goes.</summary>
    [Fact]
    public Task ThePhoneNearby() => With(LogicRig.Works + """

        on opened
        say {"m":"radio","on":true}
        on nearby
        on nearby
        say {"m":"send","phone":"0000000000A1","frame":"AQI="}
        on wrote
        on frame
        say {"m":"leave","phone":"0000000000A1","for":600}
        on nearby
        say {"m":"damaged","what":"readings"}
        on opened
        die 3
        """, async rig =>
    {
        var phones = rig.Bluetooth;
        Assert.Equal(0, phones.Looks);
        rig.Model.Opened();
        await MainThread.Until(() => phones.Found != null);
        phones.Found!(new("0000000000A1", 0xA1, true));
        await MainThread.Until(() => phones.Asked.Count == 1);
        var phone = phones.Answers();
        await MainThread.Until(() => phone.Written.Count == 1);
        Assert.Equal([1, 2], phone.Written[0]);
        phone.Answers.Dequeue().SetResult(true);
        phones.Asked[0].Received([3]);
        await MainThread.Until(() => phone.Left);
        await rig.Said();
        // the logic goes: nobody looks for a phone any more, until the next one asks
        rig.Time.Pass(NearbyRadio.Again);
        await MainThread.Until(() => phones.Found != null);
        rig.Model.Opened();
        await MainThread.Until(() => phones.Found == null);
        Assert.Null(phones.Found);
    });

    /// <summary>Windows doesn't let Sukrara use Bluetooth: the panel says so, only while a phone is looked for.</summary>
    [Fact]
    public Task BluetoothThatIsRefusedIsSaid() => With(LogicRig.Works + """

        say {"m":"link","state":"following","code":null,"pairing":null,"problem":null,"name":"Ana","me":null,"canWrite":false,"path":"internet","site":null,"held":true,"heldSince":null,"keysUnreadable":false}
        on opened
        say {"m":"radio","on":true}
        on nearby
        on opened
        say {"m":"radio","on":false}
        """, async rig =>
    {
        rig.Bluetooth.Why = NearbyState.Refused;
        Assert.False(rig.Model.BluetoothBlocked);
        rig.Model.Opened();
        await MainThread.Until(() => rig.Model.BluetoothBlocked);
        rig.Model.Opened();
        await MainThread.Until(() => !rig.Model.BluetoothBlocked);
        Assert.False(rig.Model.BluetoothBlocked);
    });

    /// <summary>A reading newer than the last minute's look would else be one of the future.</summary>
    [Fact]
    public Task WhatComesIsShownAtItsOwnMoment() => With(LogicRig.Works + """

        on opened
        say {"m":"plan","noData":null}
        """, async rig =>
    {
        var before = rig.Model.CardData.Now;
        rig.Clock.Advance(40);
        rig.Model.Opened();
        await MainThread.Until(() => rig.Model.CardData.Now > before);
        Assert.Equal(before + 40, rig.Model.CardData.Now, tolerance: 0.001);
        // and nothing waits in Windows: No data is off
        Assert.Empty(rig.Center.Scheduled);
    });

    /// <summary>The logic keeps where the glucose comes from; the settings' own rules read it from their store.</summary>
    [Fact]
    public Task WhereTheGlucoseComesFromIsTheLogicsToSay() => With(rig =>
    {
        Assert.Equal(SourceKind.LibreLinkUp, rig.Model.SourceKind);
        Assert.Equal(SettingsFrom.Custom, rig.Settings.SettingsFrom);
        Assert.Equal(FlowNow.Works, rig.Model.SourceNow.Glucose);
        return Task.CompletedTask;
    });

    // MARK: why there is no value

    static NoDataReason? Reason(
        string why, SourceKind? kind = SourceKind.LibreLinkUp, LogicSource? source = null, LinkState? link = null,
        long? heard = 5000)
    {
        var m = Assert.IsType<FromLogic.Why>(LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(why)).Message);
        return LogicWhy.Of(
            m, kind, source ?? (kind is { } k ? new(k, "account", "live", [], null) : null),
            link ?? new LinkState.NotFollowing(), heard);
    }

    static string Why(string state, string more = "") => $$$"""{"m":"why","state":"{{{state}}}"{{{more}}}}""";

    [Fact]
    public void EveryStateOfASourceHasItsReason()
    {
        var states = Contracts.Object("sources/health.json")["states"]!.Value.EnumerateArray().Select(s => s.GetString()!);
        SourceKind[] online =
            [SourceKind.Nightscout, SourceKind.LibreLinkUp, SourceKind.MiniMed, SourceKind.DexcomShare];
        foreach (var kind in online)
        {
            foreach (var state in states)
            {
                var reason = Reason(Why(state), kind);
                Assert.Equal(state is "live" or "late" or "warmingUp", reason == null);
                // and words
                if (reason != null) Assert.NotEmpty(NoDataText.Of(reason, 6000).Title);
            }
            // without an account it isn't refused: it was never set up
            Assert.Contains(
                kind == SourceKind.Nightscout ? "NoSite" : "NotSignedIn",
                Reason(Why("signedOut"), kind, new(kind, null, null, [], null))?.ToString());
        }
        Assert.Equal(
            new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.Maintenance(7000)),
            Reason(Why("noNewReadings", ",\"problem\":\"maintenance\",\"until\":7000")));
        Assert.Equal(
            new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.Silent(4000)), Reason(Why("noNewReadings", ",\"since\":4000")));
        Assert.Equal(
            new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.PickedGone()),
            Reason(Why("notShared"), source: new(SourceKind.LibreLinkUp, "a", "notShared", [new("1", "Ana")], null)));
        Assert.Equal(new NoDataReason.ClockBehind(7), Reason(Why("live", ",\"clockBehind\":7")));
        Assert.Equal(new NoDataReason.UpdateToFollow(true), Reason(Why("live", ",\"update\":\"this\"")));
    }

    [Fact]
    public void EveryStateOfTheLinkHasItsReason()
    {
        var following = new LinkState.Following("Ana", true);
        Assert.Null(Reason(Why("live"), SourceKind.Sukrara, link: following));
        Assert.Equal(
            new NoDataReason.Wearer(new WearerQuiet.Silent(4000)),
            Reason(Why("offline", ",\"since\":4000,\"wearer\":\"phone\""), SourceKind.Sukrara, link: following));
        var theirs = Assert.IsType<WearerQuiet.Source>(Assert.IsType<NoDataReason.Wearer>(
            Reason(Why("signedOut", ",\"wearer\":\"libreLinkUp\""), SourceKind.Sukrara, link: following)).Quiet);
        Assert.Equal(("libreLinkUp", "signedOut", 5000), (theirs.Status.Src, theirs.Status.St, theirs.HeardAt));
        Assert.IsType<NoDataReason.NoSource>(Reason(Why("live"), kind: null));
        Assert.IsType<NoDataReason.NotFollowing>(Reason(Why("live"), SourceKind.Sukrara));
        foreach (var state in new[] { "requested", "declined", "inviteUsed", "inviteExpired", "revoked", "broken", "news" })
        {
            var link = LogicWhy.Link(Assert.IsType<FromLogic.Link>(LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(
                $$$"""{"m":"link","state":"{{{state}}}","canWrite":false,"keysUnreadable":false}""")).Message));
            Assert.False(link.IsFollowing);
            Assert.NotEmpty(NoDataText.Of(Reason(Why("live"), SourceKind.Sukrara, link: link)!, 6000).Title);
        }
    }

    // MARK: the alerts' state

    static AlertUIState Ui(string rest) => LogicAlerts.Ui(Assert.IsType<FromLogic.Alerts>(LogicJson.Of<FromLogic>(
        Encoding.UTF8.GetBytes($$$"""{"m":"alerts","lifted":{},"mirroring":false,"rules":{},{{{rest}}}}""")).Message));

    /// <summary>A very low rings while carbs keep the low quiet: it is never taken for quiet, on the card or in the
    /// panel.</summary>
    [Fact]
    public void AVeryLowBesideAQuietLowIsNotQuiet()
    {
        const string low =
            """{"kind":"low","on":true,"reason":{"what":"treatment","kind":"carbs","at":100,"until":1000},"relax":0,"canRelax":true}""";
        var ui = Ui($$$"""
            "active":{"level":{"kind":"very_low","firedAt":500,"n":1}},"quiets":[{{{low}}}],"muteAllUntil":0
            """);
        Assert.Null(ui.Active[AlertGroup.Level].Quiet);
        Assert.True(ui.IsAlerting);
        Assert.IsType<AlertStatus.Needed>(CardAlertsMapping.Status(ui, [], DateTimeOffset.FromUnixTimeSeconds(600)));
        // the low itself is
        ui = Ui($$$"""
            "active":{"level":{"kind":"low","firedAt":500,"n":1}},"quiets":[{{{low}}}],"muteAllUntil":0
            """);
        Assert.IsType<QuietReason.Treatment>(ui.Active[AlertGroup.Level].Quiet);
        Assert.False(ui.IsAlerting);
    }

    [Theory]
    [InlineData("0", false, false)]
    [InlineData("null", true, true)]
    [InlineData("9000", true, false)]
    public void MuteAll(string until, bool on, bool forever)
    {
        var ui = Ui($$$"""
            "active":{"level":{"kind":"very_low","firedAt":500,"n":1}},"quiets":[],"muteAllUntil":{{{until}}}
            """);
        Assert.Equal(on, ui.MuteAllUntil != null);
        Assert.Equal(forever, ui.MuteAllUntil == Mutes.MuteAllForever);
        Assert.Equal(on, ui.Active[AlertGroup.Level].Quiet is QuietReason.AllMuted);
    }

    /// <summary>Back in range within a time nobody said: paused without one, never <i>needed</i>.</summary>
    [Theory, InlineData("12", 12 * 60 + 600.0), InlineData("null", AlertStatus.Never)]
    public void FallingBackIntoRange(string minutes, double until)
    {
        var ui = Ui($$$"""
            "active":{"level":{"kind":"high","firedAt":500,"n":1}},"muteAllUntil":0,
            "quiets":[{"kind":"high","on":true,"reason":{"what":"falling_back","minutes":{{{minutes}}}},"relax":0,"canRelax":true}]
            """);
        Assert.Equal(
            new AlertStatus.Paused(AlertStatus.Side.High, until),
            CardAlertsMapping.Status(ui, [], DateTimeOffset.FromUnixTimeSeconds(600)));
    }

    // MARK: what is asked of it

    static Treatment Carbs(bool deleted = false) =>
        new(Treatment.Kind.Carbs, 15, 1000, 1_000_000, Treatment.Origin.Mac, Del: deleted, Id: "made-up");

    [Fact]
    public Task ATreatmentIsInTheLogOnceItSaysSo() => With(async rig => Assert.True(await rig.Model.Send(Carbs())));

    [Fact]
    public Task OneItRefusesIsNot() => With("answer failed not_stored\n" + LogicRig.Works, async rig =>
    {
        Assert.False(await rig.Model.Send(Carbs()));
        // and an export doesn't pass for an empty one
        await Assert.ThrowsAsync<IOException>(() => rig.Model.StoredReadings(DateTimeOffset.MinValue));
        Assert.False(await rig.Model.RetrySource());
        Assert.False(await rig.Model.LeaveLink(keepHistory: true));
    });

    /// <summary>It died with the answer: whether the entry is on the disk only the next run's log tells.</summary>
    [Theory, InlineData(true), InlineData(false)]
    public Task ATreatmentWhoseAnswerDiedWithItIsLookedForInTheNextRun(bool stored) => With(
        LogicRig.Works.Replace("on start", "answer never\non start", StringComparison.Ordinal)
        + "\nfirst 1 on log\nfirst 1 die 3"
        + (stored ? "\nsay {\"m\":\"treatments\",\"entries\":[" + JsonSerializer.Serialize(Carbs(), LogicJson.Options)
            + "],\"deliveries\":{},\"canWrite\":true,\"pulled\":[],\"fromPump\":[],\"tokenOnlyReads\":false}" : ""),
        async rig =>
        {
            var logged = rig.Model.Send(Carbs());
            await rig.Is(LogicStanding.Stopped);
            Assert.False(logged.IsCompleted);
            rig.Time.Pass(2);
            await rig.WasStarted(2);
            await rig.IsReady();
            if (stored) await MainThread.Until(() => rig.Model.TreatmentLog.Entries.Count > 0);
            await rig.PassBeating(40);
            await MainThread.Until(() => logged.IsCompleted);
            Assert.Equal(stored, await logged);
        });

    [Fact]
    public Task WhileItIsntReadyNothingAskedHappensAndNothingWaits() => With(LogicRig.Works + "\non opened\ndie 1", async rig =>
    {
        rig.Model.Opened();
        await rig.Is(LogicStanding.Stopped);
        Assert.False(await rig.Model.Perform(new AlertAction.Mute(AlertSide.Low, 30)));
        Assert.False(await rig.Model.SetProfile(new("Test PC", null)));
        // but this PC's own notification can still be tried
        Assert.Null(rig.Model.NoTestAlert);
        Assert.True(await rig.Model.SendTestAlert(AlertKind.Low));
        Assert.Single(rig.Player.Rings);
    });
}
#endif
