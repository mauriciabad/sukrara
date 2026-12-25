// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The notice an update leaves with Windows: what it says, when it shows, and what counts as watching
/// again.</summary>
public sealed class UpdaterNoticeTests
{
    readonly FakeClock clock = new();
    readonly FakeCenter center;

    public UpdaterNoticeTests()
    {
        center = new FakeCenter(clock);
        // the app has shown one before (LastWord.Opened)
        center.Add(new(LastWord.FirstId, new("Sukrara is open", "", InterruptionLevel.Passive)), _ => { });
    }

    UpdateNotice Notice(AppLanguage language = AppLanguage.En) => new(center, clock, new AlertText(language));

    [Fact]
    public void WithNoSukraraThatWatchesWindowsTellsAfterFiveMinutes()
    {
        Notice().Leave(canGoBack: true);
        clock.Advance(UpdateNotice.Ahead - 1);
        center.Pass();
        Assert.Empty(center.CameByItself);
        clock.Advance(1);
        center.Pass();
        var toast = FakeCenter.Xml(Assert.Single(center.CameByItself));
        // it stays, sounds again and again, and goes through Do not disturb as an alarm does
        Assert.Equal("alarm", toast.Attribute("scenario")?.Value);
        Assert.Equal("true", toast.Element("audio")?.Attribute("loop")?.Value);
        Assert.Equal("Sukrara isn't monitoring your glucose", toast.Descendants("text").First().Value);
        // both buttons are Windows' to open: Sukrara may be blocked, or gone
        Assert.Equal(
            [("Go back", "protocol", "sukrara-before:"), ("What to do", "protocol", "https://sukrara.mauri.app/windows/#back")],
            toast.Descendants("action").Select(a =>
                (a.Attribute("content")!.Value, a.Attribute("activationType")!.Value, a.Attribute("arguments")!.Value)));
    }

    [Fact]
    public void WithoutTheVersionBeforeItOnlySaysWhereToLook()
    {
        Notice(AppLanguage.Es).Leave(canGoBack: false);
        var toast = FakeCenter.Xml(center.Scheduled[UpdateNotice.Id]);
        Assert.Equal(["https://sukrara.mauri.app/windows/#back"],
            toast.Descendants("action").Select(a => a.Attribute("arguments")!.Value));
    }

    [Fact]
    public void TheNewVersionTakesItAwayAlsoOnceItShows()
    {
        Notice().Leave(canGoBack: true);
        Notice().Take();
        Assert.Empty(center.Scheduled);
        Notice().Leave(canGoBack: true);
        clock.Advance(UpdateNotice.Ahead);
        center.Pass();
        Notice().Take();
        Assert.DoesNotContain(UpdateNotice.Id, center.Up.Keys);
    }

    /// <summary>A quit takes the last word away, never the update's.</summary>
    [Fact]
    public Task TheLastWordDoesNotTouchIt() => MainThread.Run(() =>
    {
        Notice().Leave(canGoBack: true);
        var last = new LastWord(center, clock, new AlertText(AppLanguage.En), later: (_, _) => { });
        last.Opened();
        last.Closed();
        Assert.Contains(UpdateNotice.Id, center.Scheduled.Keys);
    });

    // MARK: who watches

    static readonly LaunchPlan plan = new(
        new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(Path.Combine(Path.GetTempPath(), "sukrara-notice")));

    /// <summary>A version whose source, alerts and readings a test sets.</summary>
    sealed class Watching() : UnconnectedModel(plan, new InMemorySettingsStore())
    {
        public bool HasSource { get; init; } = true;
        public FlowNow Glucose { get; init; } = FlowNow.Works;
        public AlertUIState? Ui { get; init; } = AlertUIState.Idle;
        public Reading? Newest { get; init; }

        public override bool Awaits => HasSource;
        public override SourceNow SourceNow => new() { Glucose = Glucose };
        public override AlertsNow? Alerts => Ui == null ? null : new(Ui, new AlertSettings());
        public override Reading? NewestReading => Newest;
    }

    static readonly NotificationState allowed = new(NotificationPermission.Allowed, TimeSensitive.On);
    static readonly NotificationState off = new(NotificationPermission.Denied, TimeSensitive.On);
    static readonly DateTimeOffset began = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);

    [Fact]
    public Task ItWatchesOnlyWithGlucoseAndAlertsThatCanBeShown() => MainThread.Run(() =>
    {
        static bool Watches(Watching model, NotificationState? may)
        {
            model.Notifications = may;
            return UpdateNotice.Watches(model, began);
        }
        Assert.True(Watches(new(), allowed));
        // a reading of this run, before the source's own state says so
        Assert.True(Watches(new() { Glucose = FlowNow.Waiting, Newest = new(began.AddSeconds(1), 120) }, allowed));
        // opened, and nothing came yet but what was stored; a source that broke; nobody to alert
        Assert.False(Watches(new() { Glucose = FlowNow.Waiting, Newest = new(began.AddMinutes(-1), 120) }, allowed));
        Assert.False(Watches(new() { Glucose = FlowNow.Broken }, allowed));
        Assert.False(Watches(new() { Ui = null }, allowed));
        Assert.False(Watches(new() { HasSource = false }, allowed));
        // glucose, but an alert would show nowhere
        Assert.False(Watches(new(), off));
        Assert.False(Watches(new(), null));
    });

    [Fact]
    public Task AVersionThatCannotAlertHasNothingToLeave() => MainThread.Run(() =>
    {
        Assert.False(UpdateNotice.IsWanted(new UnconnectedModel(plan, new InMemorySettingsStore()) { Notifications = allowed }));
        // its source is quiet now: that is no reason to leave without a word
        Assert.True(UpdateNotice.IsWanted(new Watching { Glucose = FlowNow.Broken, Notifications = allowed }));
    });

    [Fact]
    public Task AnAlertThatIsUpHoldsTheUpdateNoDataDoesNot() => MainThread.Run(() =>
    {
        static bool Holds(params (AlertGroup Group, AlertKind Kind, QuietReason? Quiet)[] active) =>
            UpdateNotice.AlertIsUp(new Watching
            {
                Ui = AlertUIState.Idle with
                {
                    Active = active.ToDictionary(
                        a => a.Group, a => new AlertUIState.ActiveAlert(a.Kind, a.Quiet, null, 1)).ToValueMap(),
                },
            });
        Assert.False(Holds());
        Assert.True(Holds((AlertGroup.Level, AlertKind.Low, null)));
        Assert.True(Holds((AlertGroup.Rate, AlertKind.FallingFast, null)));
        // quiet for now, it will ring again
        Assert.True(Holds((AlertGroup.Level, AlertKind.High, new QuietReason.SideMuted(began))));
        // an update may be what brings the glucose back
        Assert.False(Holds((AlertGroup.NoData, AlertKind.NoData, null)));
        Assert.False(UpdateNotice.AlertIsUp(new UnconnectedModel(plan, new InMemorySettingsStore())));
    });
}
