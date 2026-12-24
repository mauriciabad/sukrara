// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Reflection;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What every surface reads of the model and asks of it, over the made-up person and over no logic at all.
///</summary>
public class AppModelTests
{
    static readonly LaunchPlan plan = new(
        new LaunchMode.Fixture(), ServicesPlan.None,
        DataScope.Isolated(Path.Combine(Path.GetTempPath(), "sukrara-model")));

    readonly FakeClock clock = new();
    readonly InMemorySettingsStore settings = new();

    /// <summary>The made-up person; a wait of theirs ends at once.</summary>
    FixtureModel Person(string pump = "auto") =>
        new(plan, settings, SyntheticPump.Of(pump, () => clock.Now.ToUnixTimeSeconds()), clock,
            (_, stop) => Task.Delay(1, stop));

    // MARK: Changed

    [Fact]
    public Task ManyChangesInATurnAreToldOnce() => MainThread.Run(async () =>
    {
        var model = Person();
        await Task.Yield();
        var told = 0;
        model.Changed += () => told++;
        model.DidWake();
        model.SystemTimeChanged();
        model.NetworkChanged(online: false);
        Assert.Equal(0, told);
        await Task.Yield();
        Assert.Equal(1, told);
    });

    /// <summary>A drawing error of one surface must not reach the others, nor the alerts.</summary>
    [Fact]
    public Task ASurfaceThatFailsDoesntStopTheOthers() => MainThread.Run(async () =>
    {
        var model = Person();
        var told = 0;
        model.Changed += () => throw new InvalidOperationException("no brush");
        model.Changed += () => told++;
        model.DidWake();
        await Task.Yield();
        Assert.Equal(1, told);
    });

    [Fact]
    public Task SettingsWrittenTogetherAreTakenUpOnce() => MainThread.Run(async () =>
    {
        var model = Person();
        settings.Set(GlucoseUnit.Mmol.RawValue, WindowsSettings.Unit);
        await Task.Yield();
        var told = 0;
        model.Changed += () => told++;
        var elsewhere = new Thread(model.SettingsTouched); // a store tells on whatever thread wrote it
        elsewhere.Start();
        elsewhere.Join();
        model.SettingsTouched();
        Assert.Equal(GlucoseUnit.Mgdl, model.Unit);
        await MainThread.Until(() => told > 0);
        Assert.Equal((GlucoseUnit.Mmol, 1), (model.Unit, told));
    });

    // MARK: no logic behind the windows

    [Fact]
    public Task WithoutLogicItSaysSoEverywhere() => MainThread.Run(async () =>
    {
        var model = new UnconnectedModel(plan, settings);
        var says = L10n.T("This version can't read glucose yet");
        Assert.Equal(says, model.Reason.Title);
        Assert.Equal(says, model.NotMonitoringReason);
        Assert.True(model.ReasonReplacesCard);
        Assert.Equal(says, model.TrayTitle.Tooltip);
        Assert.Contains(says, model.MenubarTitle.AccessibilityLabel);
        Assert.False(model.Look.Shown);
        // nothing asked of it passes for done
        Assert.Null(model.Alerts);
        Assert.False(await model.Perform(new AlertAction.MuteAll(Mutes.MuteAllForever)));
        Assert.False(await model.SendTestAlert(AlertKind.Low));
        Assert.False(await model.Send(new Treatment(Treatment.Kind.Carbs, 20, 1, 1, Treatment.Origin.Mac)));
        Assert.False(await model.RetrySource());
        model.Ask(new AlertAction.UnmuteAll());
        await MainThread.Until(() => model.AskFailed);
        Assert.True(model.AskFailed);
    });

    // MARK: the made-up person

    [Fact]
    public Task TheirReadingsGoOn() => MainThread.Run(async () =>
    {
        var model = Person();
        var first = model.NewestReading!;
        Assert.InRange(clock.Now.TimeIntervalSince(first.T), 0, 60);
        Assert.NotNull(first.Trend);
        Assert.True(model.PanelData.Readings.Count > 13 * 1440);
        Assert.InRange(model.CardData.Readings.Count, 1430, 1441);
        clock.Advance(180);
        model.Run();
        await MainThread.Until(() => model.NewestReading != first);
        Assert.Equal(180, model.NewestReading!.T.TimeIntervalSince(first.T));
        await model.Stop();
    });

    [Theory]
    [InlineData(FixtureModel.Scene.Low, LookState.Value)]
    [InlineData(FixtureModel.Scene.High, LookState.Value)]
    [InlineData(FixtureModel.Scene.Quiet, LookState.NoReadings)]
    [InlineData(FixtureModel.Scene.WarmingUp, LookState.WarmingUp)]
    [InlineData(FixtureModel.Scene.Ended, LookState.Ended)]
    internal Task EachSceneShowsWhatItSays(FixtureModel.Scene scene, LookState look) => MainThread.Run(() =>
    {
        var model = Person();
        model.Glucose = scene;
        Assert.Equal(look, model.Look.State);
        var level = model.Alerts.Ui.Active.GetValueOrDefault(AlertGroup.Level)?.Kind.Side;
        Assert.Equal(
            scene switch
            {
                FixtureModel.Scene.Low => AlertSide.Low,
                FixtureModel.Scene.High => AlertSide.High,
                _ => (AlertSide?)null,
            }, level);
    });

    [Fact]
    public Task AMuteShowsUntilItIsTakenBack() => MainThread.Run(async () =>
    {
        var model = Person();
        Assert.False(model.TrayTitle.Muted);
        Assert.True(await model.Perform(new AlertAction.MuteAll(clock.Now.AddHours(1))));
        Assert.Equal(clock.Now.AddHours(1), model.Alerts.Ui.MuteAllUntil);
        Assert.True(model.TrayTitle.Muted);
        Assert.True(await model.Perform(new AlertAction.UnmuteAll()));
        Assert.False(model.TrayTitle.Muted);
        model.Glucose = FixtureModel.Scene.Low;
        Assert.True(await model.Perform(new AlertAction.Mute(AlertSide.Low, 30)));
        Assert.True(model.TrayTitle.Muted);
    });

    [Fact]
    public Task ATreatmentIsLoggedChangedAndTakenBack() => MainThread.Run(async () =>
    {
        var model = Person();
        var page = new TreatmentsModel([], canWrite: false, actions: null);
        model.Sync(page);
        Assert.True(page.CanWrite);
        Assert.Equal("Fixture", page.Wearer);
        Assert.Contains(page.Rows, r => page.FromPump.Contains(r.Id));
        var before = page.Rows.Count;
        var t = clock.Now.ToUnixTimeSeconds();
        var carbs = new Treatment(Treatment.Kind.Carbs, 20, t, U: 1, Treatment.Origin.Mac, Id: "new");
        Assert.Equal(LogAnswer.Logged, await page.Log(carbs));
        Assert.Contains(model.CardData.Marks, m => m.Id == "new");
        await MainThread.Until(() => model.TreatmentLog.Deliveries["new"] == TreatmentDelivery.Accepted);
        model.Sync(page);
        var row = page.Rows.Single(r => r.Id == "new");
        Assert.Equal(TreatmentDeliveryState.Accepted, row.Delivery);
        Assert.True(await page.Delete(row));
        Assert.Equal(before, model.TreatmentLog.Entries.Count);
        await Task.Delay(5); // versions are milliseconds: nobody takes back in the same one
        Assert.True(await page.UndoLast());
        Assert.Equal(20, model.TreatmentLog.Entries.Single(e => e.Id == "new").A);
        Assert.False(await model.Send(carbs)); // an older version never wins
    });

    [Fact]
    public Task TheirPumpFeedsTheCardAndTheSet() => MainThread.Run(() =>
    {
        var model = Person("pause");
        Assert.Equal(PumpFlow.Paused, model.CardData.Pump!.Flow);
        Assert.True(model.PumpLinked && model.LogsSetChanges);
        Assert.Equal("minimed-extended", model.WornSet(clock.Now.ToUnixTimeSeconds())?.Type);
        Assert.NotNull(model.SetBadge);
        // what the pump says of its boluses: the one in the log, and one nobody can say went in
        Assert.Contains(model.TreatmentLog.Entries, e => e.Id == model.Pump.Boluses[0].Treatment && e.A == 6);
        Assert.True(model.Pump.Boluses[1] is { Unconfirmed: true, Treatment: null });
        Assert.False(model.ShowsRingsTip); // someone else's glucose
        settings.Set(SourceKind.LibreLinkUp.RawValue, WindowsSettings.SourceKind);
        Assert.True(model.ShowsRingsTip);
        model.CloseRingsTip();
        Assert.False(model.ShowsRingsTip);
    });

    [Fact]
    public Task LeavingTheLinkEndsIt() => MainThread.Run(async () =>
    {
        var model = Person();
        Assert.Equal((true, "Fixture"), (model.FollowsSomeoneElse, model.LinkName));
        Assert.Equal("Fixture", model.Wearer?.Wearer);
        Assert.False(model.NeedsFollow);
        Assert.True(await model.LeaveLink(keepHistory: true));
        Assert.True(model.NeedsFollow);
        Assert.False(model.FollowsSomeoneElse);
        Assert.Null(model.Wearer);
        Assert.Equal(new NoDataReason.NoSource(), model.NoDataReason);
    });

    // MARK: the reasons

    /// <summary>Every reason there is can be tried, and has its words, in both languages.</summary>
    [Fact]
    public void EveryReasonCanBeTriedAndHasWords()
    {
        var tried = FixtureModel.Reasons.SelectMany(g => g.Reasons).ToList();
        // the cases of a reason, and of the waits inside it
        static IEnumerable<Type> Cases(Type of) => of.GetNestedTypes().Where(t => t.BaseType == of);
        var kinds = Cases(typeof(NoDataReason)).ToList();
        var waits = typeof(NoDataReason).GetNestedTypes().Where(t => t.IsAbstract).SelectMany(Cases).ToList();
        Assert.True(kinds.Count > 15 && waits.Count > 40, $"{kinds.Count} reasons, {waits.Count} waits");
        Assert.Empty(kinds.Except(tried.Select(r => r.GetType())));
        static Type? Wait(NoDataReason r) => r.GetType().GetProperty("Wait")?.GetValue(r)?.GetType();
        Assert.Empty(waits.Except(tried.Select(Wait).OfType<Type>()));
        foreach (var reason in tried)
        {
            var words = NoDataText.Of(reason, now: 1_800_000_000, wearer: "Ana");
            Assert.NotEmpty(words.Title);
            // a way out that is offered has its button, and the other way round
            Assert.True(reason.Action != null == (words.Action != null), $"{reason}: {reason.Action}, {words.Action}");
        }
    }

    [Fact]
    public Task AReasonTakesTheCardsPlace() => MainThread.Run(() =>
    {
        var model = Person();
        Assert.Null(model.NotMonitoringReason);
        model.Tried = new NoDataReason.Revoked();
        Assert.True(model.ReasonReplacesCard);
        Assert.Equal(model.Reason!.Title, model.TrayTitle.Tooltip);
        model.Tried = null;
        Assert.False(model.ReasonReplacesCard);
    });

    [Fact]
    public void ASilenceSaysHowLong()
    {
        var silent = new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.Silent(1_000_000));
        Assert.Contains("20 min", NoDataText.Of(silent, now: 1_001_200).Body);
    }

    [Fact]
    public void AMaintenanceAheadIsSaidFrom12HoursBefore()
    {
        var now = new DateTimeOffset(2026, 12, 24, 9, 0, 0, TimeSpan.Zero);
        MaintenanceWindow In(double hours) => new(now.AddHours(hours), now.AddHours(hours + 1));
        Assert.Null(MaintenanceAhead.Panel(In(12.5), now));
        Assert.NotNull(MaintenanceAhead.Panel(In(11.5), now));
        Assert.Null(MaintenanceAhead.Panel(In(-0.5), now)); // it has begun: the card says it
        var utc = TimeZoneInfo.Utc;
        Assert.Equal(L10n.T("today"), MaintenanceAhead.Day(now.AddHours(3), now, utc));
        Assert.Equal(L10n.T("tomorrow"), MaintenanceAhead.Day(now.AddHours(20), now, utc));
        Assert.Contains("26", MaintenanceAhead.Day(now.AddDays(2), now, utc));
    }
}
#endif
