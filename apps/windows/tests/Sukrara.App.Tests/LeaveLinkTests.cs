// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Someone followed, waited for or gone, as the pages read it.</summary>
sealed class LinkedModel(SettingsStoring settings) : UnconnectedModel(
    new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(System.IO.Path.GetTempPath())), settings)
{
    LinkState link = new LinkState.NotFollowing();
    public override LinkState Link => link;
    public void Is(LinkState now)
    {
        link = now;
        Touch();
    }

    public override bool ReadsGlucose => true;
    public override string? LinkName => link is LinkState.NotFollowing ? null : "Ana";
    public override Profile? Me => link.IsFollowing ? new Profile("Test PC", null) : null;
    public (bool, DateTimeOffset?) History { get; set; } = (true, new DateTimeOffset(2026, 9, 21, 12, 0, 0, TimeSpan.Zero));
    public override (bool Held, DateTimeOffset? Since) LinkHistory => History;
    public bool Apart { get; set; }
    public override bool KeepsApart => Apart;
    public string? Untold { get; set; }
    public override string? UntoldLeave => Untold;
    public override PathNow? Path => link.IsFollowing ? new(LinkPath.Internet) : null;

    public List<bool> Left { get; } = [];
    public bool Leaves { get; set; } = true;
    public override Task<bool> LeaveLink(bool keepHistory)
    {
        Left.Add(keepHistory);
        if (Leaves) Is(new LinkState.NotFollowing());
        return Task.FromResult(Leaves);
    }
}

/// <summary>Leaving a link (AppModelLinkTests' leave questions), and the rows of the followed Sukrara.</summary>
public class LeaveLinkTests
{
    static readonly WearerSettings theirs =
        WearerSettings.Of("""{"alerts":{"alerts":{"low":{"on":true,"mgdl":80}}}}""", "Ana")!;

    internal sealed record Rig(LinkedModel App, SettingsModel Settings, LeaveLinkModel Leave, List<(SourceKind, bool?)> Taken)
    {
        public static Rig New(WearerSettings? wearer)
        {
            var store = new InMemorySettingsStore();
            SourceSpec.Sukrara.Store(store);
            var app = new LinkedModel(store);
            app.Is(new LinkState.Following("Ana", CanWrite: true));
            var settings = new SettingsModel(store, wearer, version: "0") { Following = () => app.Link.IsFollowing };
            settings.SettingsFrom = SettingsFrom.Wearer;
            List<(SourceKind, bool?)> taken = [];
            return new Rig(app, settings, new LeaveLinkModel(app, settings) { Take = (k, same) => taken.Add((k, same)) }, taken);
        }
    }

    /// <summary>Another source chosen while following asks first; <i>Keep following</i>, which closing does too, changes
    /// nothing.</summary>
    [Fact]
    public Task AnotherSourceAsksFirst() => MainThread.Run(async () =>
    {
        var (app, settings, leave, taken) = Rig.New(theirs);
        Assert.True(leave.Pick(SourceKind.Sukrara, LeaveOrigin.Settings));
        Assert.False(leave.Pick(SourceKind.LibreLinkUp, LeaveOrigin.Settings));
        // only the window it was asked in shows it, once
        Assert.Null(leave.Next(LeaveOrigin.Setup));
        var keep = Assert.IsType<LeaveAsk.Keep>(leave.Next(LeaveOrigin.Settings)).Question;
        Assert.Null(leave.Next(LeaveOrigin.Settings));
        Assert.Equal(("Keep following Ana?", "Keep following"), (keep.Title, keep.Cancel));
        Assert.Contains("Reading LibreLinkUp here instead", keep.Text);
        keep.Cancelled();
        Assert.Equal((0, null), (app.Left.Count, leave.Picked));

        leave.Pick(SourceKind.LibreLinkUp, LeaveOrigin.Settings);
        Assert.IsType<LeaveAsk.Keep>(leave.Next(LeaveOrigin.Settings)).Question.Answers[0].Act();
        Assert.IsType<LeaveAsk.Leave>(leave.Next(LeaveOrigin.Settings));
        Assert.Equal([LinkRules.LeaveQuestion.Settings, LinkRules.LeaveQuestion.History], leave.Questions);
        // nothing shifts, nothing is lost
        Assert.True(leave.KeepSettings && leave.KeepHistory);
        Assert.True(await leave.Confirm());
        Assert.Equal([true], app.Left);
        Assert.Equal([(SourceKind.LibreLinkUp, true)], taken);
        Assert.Equal((SettingsFrom.Custom, 80), (settings.SettingsFrom, settings.Alerts.Settings[AlertKind.Low].Threshold));
        // not linked: nothing to ask
        Assert.True(leave.Pick(SourceKind.Nightscout, LeaveOrigin.Setup));
    });

    /// <summary><i>Stop following</i> alone, with their settings and history given up: Sukrara's defaults, and no source.
    /// </summary>
    [Fact]
    public Task StoppingAlone() => MainThread.Run(async () =>
    {
        var (app, settings, leave, taken) = Rig.New(theirs);
        leave.StopFollowing(LeaveOrigin.Settings);
        Assert.Contains(leave.LeaveText, t => t.Contains("alerts nobody", StringComparison.Ordinal));
        foreach (var row in leave.Form.Rows.Cast<OptionsRow>()) row.Pick(1);
        Assert.False(leave.KeepSettings || leave.KeepHistory);
        Assert.True(await leave.Confirm());
        Assert.Equal([false], app.Left);
        Assert.Empty(taken);
        Assert.Equal(
            (SettingsFrom.Custom, new AlertSettings()[AlertKind.Low].Threshold),
            (settings.SettingsFrom, settings.Alerts.Settings[AlertKind.Low].Threshold));
    });

    /// <summary>It couldn't be left: this PC still follows, says so, and their settings go on deciding.</summary>
    [Fact]
    public Task ALeaveThatFailsChangesNothing() => MainThread.Run(async () =>
    {
        var (app, settings, leave, taken) = Rig.New(theirs);
        app.Leaves = false;
        leave.Pick(SourceKind.LibreLinkUp, LeaveOrigin.Settings);
        leave.Next(LeaveOrigin.Settings);
        Assert.False(await leave.Confirm());
        Assert.Equal((true, SettingsFrom.Wearer, SourceKind.LibreLinkUp), (leave.Failed, settings.SettingsFrom, leave.Picked));
        Assert.Empty(taken);
        app.Leaves = true;
        Assert.True(await leave.Confirm());
        Assert.Single(taken);
    });

    /// <summary>Only what makes a difference is asked: their settings as Sukrara's defaults, or never received, and nothing
    /// received.</summary>
    [Fact]
    public Task OnlyWhatMakesADifferenceIsAsked() => MainThread.Run(() =>
    {
        var (app, settings, leave, _) = Rig.New(WearerSettings.Of("{}", "Ana"));
        leave.StopFollowing(LeaveOrigin.Settings);
        Assert.Equal([LinkRules.LeaveQuestion.History], leave.Questions);
        (settings.Wearer, app.History) = (null, (false, null));
        leave.StopFollowing(LeaveOrigin.Settings);
        Assert.Empty(leave.Form.Rows);
        // a follow that ended has nobody to keep following
        app.Is(new LinkState.Revoked());
        Assert.False(leave.Pick(SourceKind.Nightscout, LeaveOrigin.Setup));
        Assert.IsType<LeaveAsk.Leave>(leave.Next(LeaveOrigin.Setup));
    });

    // MARK: the pages

    static SettingsHost Host(LinkedModel app, SettingsModel settings) => new(settings)
    {
        App = app,
        Follow = new FollowModel(app, "Test PC"),
        Leave = new LeaveLinkModel(app, settings),
    };

    static IEnumerable<Act> Buttons(SettingsForm form) => form.Sections.SelectMany(s => s.Buttons).Concat(form.Rows.SelectMany(
        r => r switch
        {
            TextRow t => t.Buttons,
            PersonRow p => p.Buttons,
            WaitRow w => [w.Cancel],
            NoticeRow n => n.Content.Buttons,
            LinkRow l => [l.Continue],
            ScannerRow s => s.Buttons,
            _ => ValueList<Act>.Empty,
        }));

    /// <summary>Every state of a link has its words, in both places, and a way out that isn't greyed.</summary>
    [Fact]
    public Task EveryStateHasAWayOut() => MainThread.Run(() =>
    {
        var app = new LinkedModel(new InMemorySettingsStore());
        var settings = Scratch.Settings(store: app.Settings);
        var host = Host(app, settings);
        foreach (var (link, inSettings, inStep) in new (LinkState, string, string)[]
        {
            (new LinkState.NotFollowing(), "Follow…", "Choose picture…"),
            (new LinkState.Joining(), "Cancel", "Cancel"),
            (new LinkState.Requested("4821", "Ana", null), "Cancel", "Cancel"),
            (new LinkState.Requested("", "Ana", new(null, false)), "Cancel", "Cancel"),
            (new LinkState.Requested("", "Ana", new("482913", false)), "Different code", "Different code"),
            (new LinkState.Requested("", "Ana", new("482913", true)), "Cancel", "Cancel"),
            (new LinkState.Declined(), "Stop following…", "Choose picture…"),
            (new LinkState.InviteUsed(), "Stop following…", "Choose picture…"),
            (new LinkState.InviteExpired(), "Follow again…", "Choose picture…"),
            (new LinkState.Revoked(), "Follow again…", "Choose picture…"),
            (new LinkState.Broken(LinkProblem.KeyUnreadable), "Stop following…", "Choose picture…"),
        })
        {
            app.Is(link);
            var (rows, step) = (new SettingsForm(FollowingRows.Sections(host)), FollowStep.Form(host));
            Assert.Contains(Buttons(rows), b => b.Title == inSettings && b.Greyed is null);
            Assert.Contains(Buttons(step), b => b.Title == inStep && b.Greyed is null);
            Assert.All(rows.Rows.Concat(step.Rows), r => Assert.False(string.IsNullOrWhiteSpace(r.Title)));
        }
        app.Is(new LinkState.Following("Ana", false));
        app.Untold = "Marta";
        var following = new SettingsForm(FollowingRows.Sections(host));
        Assert.Subset(
            Buttons(following).Select(b => b.Title).ToHashSet(), new HashSet<string> { "Reconnect now", "Edit…", "Stop following…" });
        Assert.Contains(following.Rows, r => r.Detail?.StartsWith("Marta hasn't been told", StringComparison.Ordinal) == true);
        Assert.Contains(FollowStep.Form(host).Rows, r => r is PersonRow { Check: true });
    });

    /// <summary>Who invites, and what <i>Follow</i> costs someone who reads another source now. No button of it is Enter's, and
    /// Esc is <i>Cancel</i>.</summary>
    [Fact]
    public Task TheInviteSaysWhatItDoes() => MainThread.Run(async () =>
    {
        var app = new LinkedModel(new InMemorySettingsStore());
        new SourceSpec(SourceKind.LibreLinkUp).Store(app.Settings);
        var fake = new FakeFollow();
        var host = Host(app, Scratch.Settings(store: app.Settings)) with { Follow = new FollowModel(fake, "Test PC") };
        await host.Follow!.Open(FakeFollow.Link32);
        var card = Assert.IsType<PersonRow>(Assert.Single(FollowStep.Form(host).Rows));
        Assert.Equal(("Follow Marta?", FakeFollow.Marta.Avatar), (card.Title, card.Avatar));
        Assert.Contains(card.Text, t => t.StartsWith("LibreLinkUp goes on until Marta allows", StringComparison.Ordinal));
        Assert.Equal(["Follow", "Cancel"], card.Buttons.Select(b => b.Title));
        card.Me!.Type("");
        Assert.NotNull(((PersonRow)FollowStep.Form(host).Rows.Single()).Buttons[0].Greyed);
        card.Escape!.Do();
        Assert.Null(host.Follow.Invite);
        Assert.DoesNotContain(fake.Did, d => d.StartsWith("join", StringComparison.Ordinal));
    });

    /// <summary>Whose history this PC holds is asked before anybody is, where another person's would delete it; closing the
    /// question asks nobody anything. Nothing held, or histories that stay apart: no question.</summary>
    [Fact]
    public Task TheHistoryIsAskedAboutFirst() => MainThread.Run(async () =>
    {
        foreach (var (apart, held, answer, joined) in new (bool, bool, int?, string?)[]
        {
            (false, true, null, null), (false, true, 0, "join as Test PC, the same person"),
            (false, true, 1, "join as Test PC, someone else"), (true, true, null, "join as Test PC"),
            (false, false, null, "join as Test PC"),
        })
        {
            var app = new LinkedModel(new InMemorySettingsStore()) { Apart = apart };
            if (!held) app.History = (false, null);
            var (fake, asked) = (new FakeFollow(), new List<Question>());
            var host = Host(app, Scratch.Settings(store: app.Settings)) with
            {
                Follow = new FollowModel(fake, "Test PC"),
                Ask = asked.Add,
            };
            await host.Follow!.Open(FakeFollow.Link32);
            ((PersonRow)FollowStep.Form(host).Rows.Single()).Buttons[0].Do();
            await Task.Yield();
            Assert.Equal(held && !apart, asked.Count == 1);
            if (answer is { } i) asked[0].Answers[i].Act();
            else asked.FirstOrDefault()?.Cancelled();
            if (joined != null) await MainThread.Until(() => fake.Did.Count > 1);
            Assert.Equal(joined, fake.Did.ElementAtOrDefault(1));
            Assert.Equal(joined is null, host.Follow.Invite != null);
        }
    });

    /// <summary>Beside a source in use: the page says who is waited for and what goes on, Settings › Source has the way to it, a
    /// no is only to be read, and choosing among the other sources asks nothing about the link.</summary>
    [Fact]
    public Task ARequestBesideASource() => MainThread.Run(() =>
    {
        var app = new LinkedModel(new InMemorySettingsStore());
        new SourceSpec(SourceKind.LibreLinkUp).Store(app.Settings);
        var host = Host(app, Scratch.Settings(store: app.Settings));
        Assert.Empty(FollowingRows.Beside(host));
        foreach (var link in new[]
        {
            new LinkState.Requested("4821", "Ana", null), new LinkState.Requested("", "Ana", new(null, false)),
            new LinkState.Requested("", "Ana", new("482913", true)),
        })
        {
            app.Is(link);
            var card = Assert.IsType<PersonRow>(Assert.Single(FollowStep.Form(host).Rows));
            Assert.Equal(["Until Ana answers, LibreLinkUp goes on, with its alerts."], card.Text);
            Assert.Contains("LibreLinkUp goes on", Assert.Single(FollowingRows.Beside(host).Single().Rows).Detail);
            Assert.True(host.Leave!.Pick(SourceKind.Nightscout, LeaveOrigin.Settings));
        }
        app.Is(new LinkState.Declined());
        var notice = FollowStep.Form(host).Rows.OfType<NoticeRow>().First().Content;
        Assert.Equal(("LibreLinkUp goes on as before.", "OK"), (notice.Text, Assert.Single(notice.Buttons).Title));
        Assert.True(host.Leave!.Pick(SourceKind.Nightscout, LeaveOrigin.Settings));
        // the source itself: its page has all of it, and leaving is asked about
        SourceSpec.Sukrara.Store(app.Settings);
        Assert.Empty(FollowingRows.Beside(host));
        Assert.False(host.Leave.Pick(SourceKind.Nightscout, LeaveOrigin.Settings));
    });

    /// <summary>Without a logic nobody can be followed: the step is there, greyed, with why.</summary>
    [Fact]
    public Task WithoutALogicItSaysWhy() => MainThread.Run(() =>
    {
        var app = new UnconnectedModel(
            new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(System.IO.Path.GetTempPath())), new InMemorySettingsStore());
        var settings = Scratch.Settings();
        var form = FollowStep.Form(new SettingsHost(settings) { App = app, Follow = new FollowModel(app, "Test PC") });
        Assert.All(form.Rows.Where(r => r is LinkRow), r => Assert.Equal("This version can't read glucose yet", r.Reason));
        Assert.All(Buttons(form), b => Assert.NotNull(b.Greyed));
    });
}

/// <summary>The setup's first questions and its follow step (SetupFlowTests' and the Mac's SetupModel).</summary>
public class SetupFollowTests
{
    static (SetupModel Model, SettingsHost Host, LinkedModel App) New(params SetupFlow.Step[] done)
    {
        var app = new LinkedModel(new InMemorySettingsStore());
        var settings = new SettingsModel(app.Settings, version: "0") { Following = () => app.Link.IsFollowing };
        var model = new SetupModel(settings, login: null);
        foreach (var step in done) model.Complete(step);
        return (model, new SettingsHost(settings)
        {
            App = app,
            Follow = new FollowModel(app, "Test PC"),
            Leave = new LeaveLinkModel(app, settings),
        }, app);
    }

    static SetupPage Page(SetupModel model, SettingsHost host) => model.Page(host, () => { });
    static CardsRow Cards(SetupPage page) => Assert.IsType<CardsRow>(Assert.Single(page.Form!.Rows));

    /// <summary>Yes: straight to <i>Follow someone</i>, and Back is the question again. <i>Continue</i> waits until somebody is
    /// followed or asked.</summary>
    [Fact]
    public Task YesGoesToFollowing() => MainThread.Run(() =>
    {
        var (model, host, app) = New(SetupFlow.Step.Welcome);
        var cards = Cards(Page(model, host));
        Assert.Equal((0, "Recommended"), (cards.Selected, cards.Cards[0].Mark));
        cards.Cards[0].Choose();
        Assert.Equal(SetupFlow.Step.Follow, model.Flow.Current);
        Assert.Equal("Follow someone", Page(model, host).Title);
        Assert.NotNull(Page(model, host).Next!.Greyed);
        app.Is(new LinkState.Requested("4821", "Ana", null));
        Assert.Null(Page(model, host).Next!.Greyed);
        model.Back();
        Assert.Equal((SetupFlow.Step.Phone, true), (model.Flow.Current, model.Flow.WentBack));
    });

    /// <summary>A source in use goes on until somebody is followed: the answer alone stops no glucose.</summary>
    [Fact]
    public Task AYesStopsNoSource() => MainThread.Run(() =>
    {
        var (model, host, app) = New(SetupFlow.Step.Welcome);
        new SourceSpec(SourceKind.LibreLinkUp).Store(app.Settings);
        Assert.Equal(1, Cards(Page(model, host)).Selected);
        model.ChoosePhone(host, yes: true);
        Assert.Equal(SourceKind.LibreLinkUp, app.SourceKind);
        Assert.Equal("Follow someone", Page(model, host).Title);
        // asked, and closed before the answer: the next start shows who is waited for, not the source that goes on
        app.Is(new LinkState.Requested("4821", "Ana", null));
        var again = new SetupModel(host.Model, login: null) { Waits = () => app.Link is LinkState.Requested };
        Assert.Equal((SetupFlow.Step.Follow, "Follow someone"), (again.Flow.Current, Page(again, host).Title));
        Assert.Null(Page(again, host).Next!.Greyed);
        Assert.Equal(SourceKind.LibreLinkUp, app.SourceKind);
    });

    /// <summary>No: the pump, where her alarms ring, the sources, and on once the source chosen is the one in use.</summary>
    [Fact]
    public Task NoGoesToThePumpAndTheSources() => MainThread.Run(() =>
    {
        var (model, host, app) = New(SetupFlow.Step.Welcome);
        model.ChoosePhone(host, yes: false);
        Assert.Equal(SetupFlow.Step.Pump, model.Flow.Current);
        model.AnswerPump(host, PumpSystem.Tandem);
        Assert.Equal((true, "Where should your alerts ring?"), (model.Ringing, Page(model, host).Title));
        model.Back();
        Assert.Equal((false, SetupFlow.Step.Pump), (model.Ringing, model.Flow.Current));
        model.AnswerPump(host, null);
        Assert.Equal(SetupFlow.Step.Source, model.Flow.Current);
        Assert.Null(Page(model, host).Next);
        model.ChooseSource(host, SourceKind.LibreLinkUp);
        // not taken yet: a question or the logic answers first
        Assert.Equal(SetupFlow.Step.Source, model.Flow.Current);
        new SourceSpec(SourceKind.LibreLinkUp).Store(app.Settings);
        model.Settings.Refresh();
        Assert.Equal((SetupFlow.Step.Follow, SourceKind.LibreLinkUp), (model.Flow.Current, model.RunningKind));
        Assert.Equal("Sign in to LibreLinkUp", Page(model, host).Title);
    });

    /// <summary>Another source chosen while one is read: that one goes on until the new one has connected, and for good when its
    /// step is left.</summary>
    [Fact]
    public Task ChoosingAnotherSourceStopsNoGlucose() => MainThread.Run(() =>
    {
        var (model, host, app) = New(SetupFlow.Step.Welcome);
        new SourceSpec(SourceKind.LibreLinkUp).Store(app.Settings);
        model.ChoosePhone(host, yes: false);
        model.AnswerPump(host, null);
        model.ChooseSource(host, SourceKind.Nightscout);
        Assert.Equal((SetupFlow.Step.Follow, SourceKind.Nightscout), (model.Flow.Current, model.RunningKind));
        Assert.Equal(("Connect Nightscout", SourceKind.LibreLinkUp), (Page(model, host).Title, app.SourceKind));
        Assert.NotNull(Page(model, host).Next!.Greyed);
        model.Skip(SetupFlow.Step.Follow);
        model.Settings.Refresh();
        Assert.Equal((SourceKind.LibreLinkUp, SourceKind.LibreLinkUp), (model.RunningKind, app.SourceKind));
    });

    /// <summary>A source chosen while following asks first, over the setup; nothing is read before the answer.</summary>
    [Fact]
    public Task ASourceWhileFollowingAsksOverTheSetup() => MainThread.Run(() =>
    {
        var (model, host, app) = New(SetupFlow.Step.Welcome);
        SourceSpec.Sukrara.Store(app.Settings);
        app.Is(new LinkState.Following("Ana", true));
        model.ChoosePhone(host, yes: false);
        model.AnswerPump(host, null);
        model.ChooseSource(host, SourceKind.Nightscout);
        Assert.Equal(SetupFlow.Step.Source, model.Flow.Current);
        Assert.IsType<LeaveAsk.Keep>(host.Leave!.Next(LeaveOrigin.Setup));
    });

    /// <summary>An invite that opens Sukrara for the first time: what Sukrara isn't comes first, then who invites. Later, or with
    /// the setup closed, the settings show it.</summary>
    [Fact]
    public Task AnInviteOpenedAtTheFirstStart() => MainThread.Run(() =>
    {
        var (model, host, _) = New();
        Assert.True(model.TakeInvite(open: false));
        Assert.Equal(SetupFlow.Step.Welcome, model.Flow.Current);
        Page(model, host).Next!.Do();
        Assert.Equal(SetupFlow.Step.Follow, model.Flow.Current);
        // walked now: it isn't the first start any more
        Assert.False(model.TakeInvite(open: false));
        model.Flow.Open(SetupFlow.Step.Alerts);
        Assert.True(model.TakeInvite(open: true));
        Assert.Equal(SetupFlow.Step.Follow, model.Flow.Current);
    });

    /// <summary>A PC that was left half-way goes on where it was.</summary>
    [Fact]
    public Task ItGoesOnWhereItWasLeft() => MainThread.Run(() =>
    {
        var (model, host, app) = New(SetupFlow.Step.Welcome);
        model.ChoosePhone(host, yes: true);
        var again = new SetupModel(new SettingsModel(app.Settings, version: "0"), login: null);
        Assert.Equal(SetupFlow.Step.Follow, again.Flow.Current);
        Assert.True(again.Flow.NeedsFinishing);
    });
}
#endif
