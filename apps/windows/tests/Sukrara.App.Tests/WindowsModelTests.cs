// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

// WindowsModelTests.swift: the windows' models without their windows (the treatments' are in
// WindowsModelTests.Treatments.cs).

/// <summary><c>sukrara:</c> links (<see cref="AppLink"/>): the widget's two clicks never reach the follow step as a bad
/// invite.</summary>
public class AppLinkTests
{
    const string Invite = "sukrara:join#AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
    const string Add = "sukrara://treatment/new";

    [Fact]
    public void TheWidgetsLinksGoToTheirPlace()
    {
        Assert.Equal(new AppLink.NewTreatment(), AppLink.Of(Add));
        Assert.Equal(new AppLink.Panel(), AppLink.Of("sukrara://open"));
        Assert.Equal(new AppLink.Panel(), AppLink.Of("sukrara://open/"));
    }

    /// <summary>What the taskbar button's list offers opens what it says.</summary>
    [Fact]
    public void TheTaskbarsListOpensPages()
    {
        Assert.Equal(new AppLink.Page(PageId.Treatments), AppLink.Of("sukrara://treatments"));
        Assert.Equal(new AppLink.Page(PageId.Settings), AppLink.Of("sukrara://settings/"));
        Assert.Equal(
            [new AppLink.NewTreatment(), new AppLink.Page(PageId.Treatments), new AppLink.Page(PageId.Report),
                new AppLink.Page(PageId.Settings)],
            TaskbarList.Entries.Select(e => AppLink.Of(e.Link)));
    }

    /// <summary>Set once, not at every start: where Windows holds the files of these lists each try leaves a piece of one. A
    /// try that failed is made again, and so is one for another place or version.</summary>
    [Fact]
    public void TheTaskbarsEntriesAreToldOnce()
    {
        var told = Path.Combine(Directory.CreateTempSubdirectory("sukrara-entries-").FullName, "taskbar-entries.txt");
        try
        {
            var (tries, works) = (0, false);
            bool Set()
            {
                tries++;
                return works;
            }
            Assert.False(TaskbarList.SetOnce(@"C:\a\Sukrara.exe", told, Set));
            works = true;
            Assert.True(TaskbarList.SetOnce(@"C:\a\Sukrara.exe", told, Set));
            Assert.True(TaskbarList.SetOnce(@"C:\a\Sukrara.exe", told, Set));
            Assert.Equal(2, tries);
            Assert.True(TaskbarList.SetOnce(@"C:\b\Sukrara.exe", told, Set));
            Assert.Equal(3, tries);
        }
        finally { Directory.Delete(Path.GetDirectoryName(told)!, recursive: true); }
    }

    [Fact]
    public void EverythingElseOfOursIsAnInvite()
    {
        Assert.Equal(new AppLink.Invite(Invite), AppLink.Of(Invite));
        Assert.Equal(new AppLink.Invite("sukrara://treatment/old"), AppLink.Of("sukrara://treatment/old"));
        var web = "https://sukrara.mauri.app/join#" + new string('A', 32);
        Assert.Equal(new AppLink.Invite(web), AppLink.Of(web));
    }

    [Theory]
    [InlineData("https://sukrara.mauri.app/")]
    [InlineData("https://sukrara.mauri.app/privacy")]
    [InlineData("https://example.com/join#AAAA")]
    [InlineData("http://sukrara.mauri.app/join#AAAA")]
    [InlineData("not a link")]
    public void AnyOtherLinkIsNotOurs(string link) => Assert.Null(AppLink.Of(link));

    /// <summary>#110: a link that starts the app arrives before the windows exist; it waits and opens once.</summary>
    [Fact]
    public void ALinkThatArrivesDuringLaunchOpensAfterIt()
    {
        var inbox = new LinkInbox();
        Assert.Empty(inbox.Receive(Invite, "https://example.com"));
        Assert.Empty(inbox.Receive(Add));
        Assert.Equal([Invite, Add], inbox.Pending);
        Assert.Equal([Invite, Add], inbox.Launched());
        Assert.True(inbox.Pending.Count == 0 && inbox.Launched().Count == 0);
        Assert.Equal([Add], inbox.Receive(Add));
    }
}

/// <summary>The panel's <i>Add treatment</i>: only while following with the wearer's permission, else one of the named reasons
/// that say what would change it.</summary>
public class AddTreatmentAvailabilityTests
{
    [Fact]
    public void GreyedWithItsReasonUnlessAllowed()
    {
        var can = AddTreatmentAvailability.Of(new LinkState.Following("Ana", CanWrite: true));
        Assert.True(can.IsAvailable && can.Reason is null);
        var not = AddTreatmentAvailability.Of(new LinkState.Following("Ana", CanWrite: false));
        Assert.Equal(new AddTreatmentAvailability.NotWriter("Ana"), not);
        Assert.StartsWith("Ana hasn't", not.Reason);
        Assert.Equal(new AddTreatmentAvailability.Revoked(), AddTreatmentAvailability.Of(new LinkState.Revoked()));
        Assert.Equal(new AddTreatmentAvailability.Ended(), AddTreatmentAvailability.Of(new LinkState.Declined()));
        Assert.Equal(new AddTreatmentAvailability.Ended(), AddTreatmentAvailability.Of(new LinkState.InviteUsed()));
        Assert.Equal(new AddTreatmentAvailability.NotFollowing(), AddTreatmentAvailability.Of(new LinkState.NotFollowing()));
        AddTreatmentAvailability[] all =
        [
            new AddTreatmentAvailability.Waiting(null), new AddTreatmentAvailability.NotWriter(null),
            new AddTreatmentAvailability.Revoked(), new AddTreatmentAvailability.Ended(),
            new AddTreatmentAvailability.NotFollowing(), new AddTreatmentAvailability.KeyUnreadable(),
        ];
        Assert.Equal(all.Length, all.Select(a => a.Reason).OfType<string>().Distinct().Count());
    }
}

/// <summary>Where the window was left.</summary>
public class WindowPlaceTests
{
    static readonly Rect screen = new(0, 0, 1920, 1040);

    [Fact]
    public void ItComesBackWhereItWas()
    {
        var place = new WindowPlace(100, 80, 1200, 700);
        Assert.Equal(place, place.On([screen]));
        var second = new Rect(1920, 0, 1280, 700);
        Assert.Equal(2000, new WindowPlace(2000, 10, 800, 600).On([screen, second]).X);
    }

    /// <summary>Its screen is gone, or is smaller now: whole on one there is.</summary>
    [Fact]
    public void ItIsAlwaysWholeOnAScreen()
    {
        foreach (var lost in new WindowPlace[]
        {
            new(2500, 100, 1200, 700), new(-5000, -5000, 800, 600), new(1900, 1000, 800, 600), new(0, 0, 9000, 9000),
        })
        {
            var on = lost.On([screen]);
            Assert.True(on.X >= 0 && on.Y >= 0 && on.X + on.Width <= 1920 && on.Y + on.Height <= 1040, $"{on}");
        }
    }

    [Fact]
    public void TheFirstTimeItIsInTheMiddle()
    {
        var first = WindowPlace.First(screen, scale: 1.25);
        Assert.Equal((1350, 900), (first.Width, first.Height));
        Assert.Equal((285, 70), (first.X, first.Y));
        // a small screen: all of it, no more
        var small = WindowPlace.First(new Rect(0, 0, 1024, 600), scale: 1.5);
        Assert.Equal((0, 0, 1024, 600), (small.X, small.Y, small.Width, small.Height));
    }

    [Fact]
    public void ItIsKeptAndADamagedOneIsForgotten()
    {
        var folder = Directory.CreateTempSubdirectory("sukrara-window").FullName;
        try
        {
            var path = Path.Combine(folder, "window.json");
            Assert.Null(WindowPlace.Load(path));
            var place = new WindowPlace(1, 2, 300, 400, Maximized: true, Told: true);
            place.Save(path);
            Assert.Equal(place, WindowPlace.Load(path));
            File.WriteAllText(path, "{");
            Assert.Null(WindowPlace.Load(path));
        }
        finally { Directory.Delete(folder, recursive: true); }
    }
}

public class SetupFlowTests
{
    static readonly ValueList<SetupFlow.Step> all = SetupFlow.Step.AllCases;

    static SetupFlow Flow(params (SetupFlow.Step Step, SetupFlow.StepState State)[] states) =>
        new(states.ToValueMap(s => s.Step, s => s.State), all);

    static SetupFlow Done(params SetupFlow.Step[] steps) =>
        Flow([.. steps.Select(s => (s, SetupFlow.StepState.Done))]);

    [Fact]
    public void WalksEveryStepInOrder()
    {
        var f = Flow();
        Assert.True(f.IsFirstRun && f.Current == SetupFlow.Step.Welcome);
        foreach (var step in all)
        {
            Assert.Equal(step, f.Current);
            f.Complete(step);
        }
        Assert.True(f.Current is null && f.IsComplete && !f.NeedsFinishing);
    }

    [Fact]
    public void SkippingLeavesFinishSetup()
    {
        var f = Done(SetupFlow.Step.Welcome, SetupFlow.Step.Phone, SetupFlow.Step.Pump, SetupFlow.Step.Source);
        f.Skip(SetupFlow.Step.Follow);
        Assert.Equal(SetupFlow.Step.Alerts, f.Current);
        f.Complete(SetupFlow.Step.Alerts);
        f.Complete(SetupFlow.Step.GlucosePlace);
        f.Skip(SetupFlow.Step.Notifications);
        f.Complete(SetupFlow.Step.OpenAtLogin);
        Assert.True(f.Current is null && f.NeedsFinishing);
        Assert.Equal([SetupFlow.Step.Follow, SetupFlow.Step.Notifications], f.Unfinished);
        f.Resume();
        Assert.Equal(SetupFlow.Step.Follow, f.Current);
        f.Complete(SetupFlow.Step.Follow);
        Assert.Equal(SetupFlow.Step.Notifications, f.Current);
        f.Complete(SetupFlow.Step.Notifications);
        Assert.True(f.IsComplete && !f.NeedsFinishing);
    }

    /// <summary>#175: <i>Finish setup…</i> goes on exactly where the window was closed, never at an earlier skipped step; after
    /// a restart at the first step not reached; once the walk is over at the first unfinished one.</summary>
    [Fact]
    public void FinishSetupReopensWhereTheWalkWasLeft()
    {
        var f = Done(SetupFlow.Step.Welcome, SetupFlow.Step.Phone, SetupFlow.Step.Pump, SetupFlow.Step.Source);
        f.Skip(SetupFlow.Step.Follow);
        f.Reopen();
        Assert.Equal(SetupFlow.Step.Alerts, f.Current);
        f.Back();
        f.Reopen();
        Assert.Equal(SetupFlow.Step.Follow, f.Current);
        var restarted = new SetupFlow(f.States, all);
        restarted.Reopen();
        Assert.Equal(SetupFlow.Step.Alerts, restarted.Current);
        foreach (var step in all.SkipWhile(s => s != SetupFlow.Step.Alerts)) restarted.Complete(step);
        Assert.True(restarted.Current is null && restarted.NeedsFinishing);
        restarted.Reopen();
        Assert.Equal(SetupFlow.Step.Follow, restarted.Current);
        // the first run keeps its welcome page
        var first = Flow();
        first.Reopen();
        Assert.Equal(SetupFlow.Step.Welcome, first.Current);
    }

    [Fact]
    public void SkipNeverUndoesADoneStep()
    {
        var f = Done(SetupFlow.Step.Welcome, SetupFlow.Step.Follow);
        f.Open(SetupFlow.Step.Follow);
        f.Skip(SetupFlow.Step.Follow);
        Assert.Equal(SetupFlow.StepState.Done, f.States[SetupFlow.Step.Follow]);
    }

    /// <summary>A step slides in from the side it came from: only Back from the other one.</summary>
    [Fact]
    public void BackGoesToThePreviousStepAndSaysSo()
    {
        var f = Flow();
        f.Back();
        Assert.True(f.Current == SetupFlow.Step.Welcome && !f.WentBack);
        f.Complete(SetupFlow.Step.Welcome);
        Assert.False(f.WentBack);
        f.Back();
        Assert.True(f.Current == SetupFlow.Step.Welcome && f.WentBack);
        f.Open(SetupFlow.Step.Alerts);
        Assert.False(f.WentBack);
        // the phone is followed: its answer was the source's too
        f.Open(SetupFlow.Step.Follow);
        f.Back(SetupFlow.Step.Source, SetupFlow.Step.Pump);
        Assert.Equal(SetupFlow.Step.Phone, f.Current);
    }

    /// <summary><i>Do you use an insulin pump?</i> comes before the source, which it decides; someone who answered a later step
    /// isn't sent back for it, nor told that it's unfinished.</summary>
    [Fact]
    public void ThePumpQuestionNeverComesBackwards()
    {
        Assert.Equal(all.ToList().IndexOf(SetupFlow.Step.Source) - 1, all.ToList().IndexOf(SetupFlow.Step.Pump));
        var f = Done(SetupFlow.Step.Welcome, SetupFlow.Step.Phone);
        Assert.Equal(SetupFlow.Step.Pump, f.Current);
        var before = Done([.. all.Where(s => s != SetupFlow.Step.Pump)]);
        Assert.True(before.IsComplete && before.Current is null);
        f.Skip(SetupFlow.Step.Pump);
        Assert.True(f.Current == SetupFlow.Step.Source && f.Unfinished.Contains(SetupFlow.Step.Pump));
    }

    [Fact]
    public void KeptUnderTheSchemasKey()
    {
        var store = new InMemorySettingsStore();
        var f = SetupFlow.Load(store);
        Assert.True(f.IsFirstRun);
        f.Complete(SetupFlow.Step.Welcome);
        f.Skip(SetupFlow.Step.Alerts);
        f.Save(store);
        Assert.Equal(
            """{"alerts":"skipped","welcome":"done"}""",
            System.Text.Encoding.UTF8.GetString(store.Value(WindowsSettings.SetupSteps)));
        Assert.Equal(f.States, SetupFlow.Load(store).States);
        // a step another version had is dropped, and what can't be read is asked again
        store.Set("""{"welcome":"done","person":"done"}"""u8.ToArray(), WindowsSettings.SetupSteps);
        Assert.Equal([SetupFlow.Step.Welcome], SetupFlow.Load(store).States.Keys);
        store.Set("nonsense"u8.ToArray(), WindowsSettings.SetupSteps);
        Assert.True(SetupFlow.Load(store).IsFirstRun);
    }

    /// <summary>Every step has its page, and its ways out: the two that say where the glucose comes from can't be skipped,
    /// for without them nothing is read.</summary>
    [Fact]
    public void EveryStepHasItsPageAndItsWaysOut()
    {
        Assert.Equal(SetupFlow.Step.AllCases, SetupPages.Steps);
        var model = new SetupModel(Scratch.Settings(), login: null);
        var host = Scratch.Host(model.Settings);
        foreach (var step in SetupPages.Steps)
        {
            model.Flow.Open(step);
            var page = model.Page(host, close: () => { });
            Assert.False(string.IsNullOrWhiteSpace(page.Title));
            Assert.Equal(step is SetupFlow.Step.Phone or SetupFlow.Step.Source, page.Skip is null);
            Assert.Equal(step == SetupFlow.Step.Welcome, page.Back is null);
        }
        // and the last page says when this PC doesn't alert, with the way to Windows' own setting
        while (model.Flow.Current is { } left) model.Skip(left);
        var last = model.Page(host, close: () => { });
        var sleep = Assert.IsType<NoticeRow>(Assert.Single(Assert.Single(last.Form!.Sections).Rows)).Content;
        Assert.Equal("This PC gives no alerts while it sleeps", sleep.Title);
        Assert.Equal("Power settings…", Assert.Single(sleep.Buttons).Title);
    }
}

/// <summary>#107: setup's alert step has Android's rows (the five levels and no data), each changeable; nothing is stored before
/// <i>Confirm levels</i>, and a changed level applies (this PC's own rules) even while the wearer's are mirrored.</summary>
public class SetupAlertStepTests
{
    static readonly WearerSettings? marta = WearerSettings.Of(
        """{"alerts":{"alerts":{"low":{"on":true,"mgdl":72},"high":{"on":true,"mgdl":200}}}}""", "Marta");

    static SetupModel Model(WearerSettings? wearer = null)
    {
        var m = new SetupModel(Scratch.Settings(wearer), login: null);
        m.Flow.Open(SetupFlow.Step.Alerts);
        return m;
    }

    static bool IsDone(SetupModel m) => m.Flow.States.ContainsKey(SetupFlow.Step.Alerts);

    [Fact]
    public void TheRowsAreTheFiveLevelsAndNoDataInUse()
    {
        var m = Model(marta);
        Assert.Equal([55, 72, 200, 250, 300, 20], SetupModel.ReviewedKinds.Select(m.Threshold));
        Assert.True(m.LevelsMirrored && m.ThresholdsInOrder);
        var page = m.Page(Scratch.Host(m.Settings), () => { });
        Assert.Equal(6, page.Form!.Rows.OfType<NumberRow>().Count());
        Assert.StartsWith("These are Marta's alerts", page.Form.Sections[0].Footer);
    }

    [Fact]
    public void NoDataIsThisPcsOwnAndTheWearersLevelsStay()
    {
        var m = Model(marta);
        m.SetThreshold(30, AlertKind.NoData);
        Assert.Equal((30, 20), (m.Threshold(AlertKind.NoData), m.Settings.Alerts.Settings[AlertKind.NoData].Threshold));
        m.ConfirmThresholds();
        Assert.Equal(30, m.Settings.Alerts.Settings[AlertKind.NoData].Threshold);
        Assert.Equal(
            (SettingsFrom.Wearer, 72d), (m.Settings.SettingsFrom, m.Settings.ShownAlerts[AlertKind.Low].Threshold));
        Assert.True(IsDone(m));
    }

    [Fact]
    public void AChangedLevelBecomesThisPcsOwnStartingFromTheWearers()
    {
        var m = Model(marta);
        m.SetThreshold(80, AlertKind.Low);
        m.ConfirmThresholds();
        Assert.True(m.Settings.Editable && !m.LevelsMirrored && IsDone(m));
        var shown = m.Settings.ShownAlerts;
        Assert.Equal((80d, 200d), (shown[AlertKind.Low].Threshold, shown[AlertKind.High].Threshold));
    }

    [Fact]
    public void LevelsOutOfOrderWait()
    {
        var m = Model();
        m.SetThreshold(65, AlertKind.VeryLow);
        m.SetThreshold(60, AlertKind.Low); // below very low: both are values each input offers
        Assert.False(m.ThresholdsInOrder);
        var page = m.Page(Scratch.Host(m.Settings), () => { });
        Assert.Equal("Put the values above in order", page.Next?.Greyed?.Reason);
        Assert.Contains(page.Form!.Rows, r => r is NoticeRow);
        m.ConfirmThresholds();
        Assert.True(!IsDone(m) && m.Flow.Current == SetupFlow.Step.Alerts);
        Assert.Equal(SettingsFrom.Wearer, m.Settings.SettingsFrom);
        m.SetThreshold(70, AlertKind.Low);
        Assert.True(m.ThresholdsInOrder);
    }

    /// <summary>The row of <paramref name="kind"/> as the window has it: its entry gets the row anew at every change.</summary>
    static NumberEntry Entry(SetupModel m, AlertKind kind)
    {
        NumberRow Row() => m.Page(Scratch.Host(m.Settings), () => { }).Form!.Rows.OfType<NumberRow>()
            .Single(r => r.Settings.Contains($"alerts.threshold.{kind.RawValue}"));
        var entry = new NumberEntry(Row());
        m.Changed += () =>
        {
            if (m.Flow.Current == SetupFlow.Step.Alerts) entry.Row = Row();
        };
        return entry;
    }

    static Act Next(SetupModel m) => m.Page(Scratch.Host(m.Settings), () => { }).Next!;

    /// <summary>A wrong level in sight is never passed over: another one would be confirmed.</summary>
    [Fact]
    public void AWrongLevelTypedHoldsConfirmBack()
    {
        var m = Model();
        var low = Entry(m, AlertKind.Low);
        low.Pick(low.Choices.Count - 1);
        Assert.Null(Next(m).Greyed);
        low.Type("7");
        Assert.Equal("A number above isn't right yet", Next(m).Greyed?.Reason);
        // Enter in the field, the cursor leaving it, and whatever presses the button
        low.Commit();
        Next(m).Do();
        Assert.True(!IsDone(m) && m.Flow.Current == SetupFlow.Step.Alerts);
        Assert.Equal(SettingsFrom.Wearer, m.Settings.SettingsFrom);
        Assert.Empty(m.Settings.Store.Value(WindowsSettings.Alerts));
        Assert.Empty(m.Settings.Store.Value(WindowsSettings.SetupSteps));
        Assert.Equal("7", low.Text);
        // right: it counts from its last key, without leaving the field
        low.Type("78");
        Assert.Null(Next(m).Greyed);
        Next(m).Do();
        Assert.True(IsDone(m) && m.Settings.Editable);
        Assert.Equal(78, m.Settings.ShownAlerts[AlertKind.Low].Threshold);
    }

    /// <summary>In mmol/L the levels are shown rounded: walked through with the Tab key and confirmed, they are the wearer's
    /// still, and go on following them.</summary>
    [Fact]
    public void WalkingThroughTheLevelsChangesNone()
    {
        var m = Model(WearerSettings.Of(
            """{"alerts":{"alerts":{"low":{"on":true,"mgdl":62},"high":{"on":true,"mgdl":185}}}}""", "Marta"));
        m.Settings.Unit = GlucoseUnit.Mmol;
        foreach (var kind in SetupModel.ReviewedKinds)
        {
            var entry = Entry(m, kind);
            entry.Type(entry.Text);
            entry.Commit();
        }
        Next(m).Do();
        Assert.True(IsDone(m) && m.LevelsMirrored);
        Assert.Empty(m.Settings.Store.Value(WindowsSettings.Alerts));
        var shown = m.Settings.ShownAlerts;
        Assert.Equal((62d, 185d), (shown[AlertKind.Low].Threshold, shown[AlertKind.High].Threshold));
    }

    /// <summary>One wrong number is enough, a list's value cures it, and one left with <i>Skip</i> isn't there when the step
    /// comes back.</summary>
    [Fact]
    public void EachWrongLevelCountsUntilItIsRightOrGone()
    {
        var m = Model();
        var (low, high) = (Entry(m, AlertKind.Low), Entry(m, AlertKind.High));
        low.Type("7");
        high.Type("9999");
        low.Type("75");
        Assert.NotNull(Next(m).Greyed);
        high.Pick(0);
        Assert.Null(Next(m).Greyed);
        high.Type("");
        Assert.NotNull(Next(m).Greyed);
        m.Skip(SetupFlow.Step.Alerts);
        // the field loses the cursor as its step goes away
        high.Commit();
        high.Type("9999");
        m.Back();
        Assert.True(m.Flow.Current == SetupFlow.Step.Alerts && Next(m).Greyed is null);
    }

    [Fact]
    public void ConfirmedWithoutAChangeNothingIsStored()
    {
        var m = Model();
        m.SetThreshold(70, AlertKind.Low); // the level in use: no change
        m.ConfirmThresholds();
        Assert.True(IsDone(m));
        Assert.Equal(SettingsFrom.Wearer, m.Settings.SettingsFrom);
        Assert.Empty(m.Settings.Store.Value(WindowsSettings.Alerts));
    }

    /// <summary>The line under each level says only what sets the alert off (SetupThresholdLineTests.swift).</summary>
    [Fact]
    public void TheLineUnderALevelSaysWhatSetsItOff()
    {
        static string? Of(AlertKind kind, double v, bool on = true, GlucoseUnit unit = GlucoseUnit.Mgdl) =>
            SetupPages.ThresholdLine(kind, v, on, unit);
        Assert.Equal("Up to 55", Of(AlertKind.VeryLow, 55));
        Assert.Equal("Below 70", Of(AlertKind.Low, 70));
        Assert.Equal("From 180", Of(AlertKind.High, 180));
        Assert.Equal("From 300", Of(AlertKind.ExtremelyHigh, 300));
        Assert.Equal("Below 3.9", Of(AlertKind.Low, 70, unit: GlucoseUnit.Mmol));
        Assert.Equal("Off", Of(AlertKind.VeryHigh, 250, on: false));
        Assert.Null(Of(AlertKind.NoData, 20));
    }
}

/// <summary>Setup's other steps: notifications and starting with Windows are done only once Windows has them.</summary>
public class SetupStepsTests
{
    sealed class FakeLogin : LoginService
    {
        public LoginItem.Status Status { get; set; }
        public LoginItem.Status Next { get; set; } = LoginItem.Status.On;
        public int Asked { get; private set; }

        public void Register()
        {
            Asked++;
            Status = Next;
        }

        public void Unregister() => Status = LoginItem.Status.Off;
    }

    /// <summary>#108: switched off in Windows' own list, the step stays, with the reason and the way there.</summary>
    [Fact]
    public void StartingWithWindowsIsDoneOnlyOnceItIsOn()
    {
        var fake = new FakeLogin { Next = LoginItem.Status.NeedsApproval };
        var m = new SetupModel(Scratch.Settings(), new LoginItem(fake));
        m.Flow.Open(SetupFlow.Step.OpenAtLogin);
        SetupPage Page() => m.Page(Scratch.Host(m.Settings), () => { });
        Page().Next!.Do();
        Assert.True(m.Flow.Current == SetupFlow.Step.OpenAtLogin && m.Flow.States.Count == 0);
        // switched on in Windows' startup apps: the same button finds it on, and doesn't ask again
        fake.Status = LoginItem.Status.On;
        Page().Next!.Do();
        Assert.Equal(SetupFlow.StepState.Done, m.Flow.States[SetupFlow.Step.OpenAtLogin]);
        Assert.Equal(1, fake.Asked);
    }

    [Fact]
    public void ARunThatMayNotTouchItSaysSo()
    {
        var m = new SetupModel(Scratch.Settings(), login: null);
        m.Flow.Open(SetupFlow.Step.OpenAtLogin);
        Assert.StartsWith("Not available in this run", m.Page(Scratch.Host(m.Settings), () => { }).Next?.Greyed?.Reason);
        m.StartWithWindows();
        Assert.Equal(SetupFlow.Step.OpenAtLogin, m.Flow.Current);
    }

    [Fact]
    public void NotificationsWaitUntilTheyAreOn()
    {
        var m = new SetupModel(Scratch.Settings(), login: null);
        var state = new NotificationState(NotificationPermission.Denied, TimeSensitive.On);
        m.Settings.Notifications = () => state;
        m.Flow.Open(SetupFlow.Step.Notifications);
        SetupPage Page() => m.Page(Scratch.Host(m.Settings), () => { });
        Assert.NotNull(Page().Next?.Greyed);
        Assert.Contains(Page().Form!.Rows, r => r is NoticeRow { Content.Buttons.Count: 1 });
        state = state with { Permission = NotificationPermission.Allowed };
        Assert.Null(Page().Next?.Greyed);
        Page().Next!.Do();
        Assert.Equal(SetupFlow.StepState.Done, m.Flow.States[SetupFlow.Step.Notifications]);
    }
}

public class AlertSettingsStoreTests
{
    [Fact]
    public void TheLastGoodAlertsStayWhenTheirsCantBeRead()
    {
        var store = new InMemorySettingsStore();
        var a = new AlertSettingsStore(store);
        a.Update(s => s.With(AlertKind.Low, s[AlertKind.Low] with { Threshold = 75 }));
        store.Set("not json"u8.ToArray(), WindowsSettings.Alerts);
        a.Reload();
        Assert.True(a.ReadError && a.Settings.On);
        Assert.Equal(75, a.Settings[AlertKind.Low].Threshold);
        a.ResetToDefaults();
        Assert.False(a.ReadError);
        Assert.Equal(70, a.Settings[AlertKind.Low].Threshold);
    }
}
