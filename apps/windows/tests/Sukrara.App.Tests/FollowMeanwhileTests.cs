// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What changes while a person decides about following, choosing or leaving: an answer is about what it was asked
/// about, the newest input counts, and nothing is done that nobody was asked.</summary>
[Collection(QRScannerTests.Pictures)]
public class FollowMeanwhileTests
{
    const string Another = "sukrara:join#BBECAwQFBgcICQoLDA0ODxAREhMUFRYX";
    static readonly InviteFound ana = new("Ana", null, CanWrite: true), bea = new("Bea", null, CanWrite: true);

    /// <summary>The follow step over an app that holds a history, with what is asked over it.</summary>
    static (SettingsHost Host, FakeFollow App, List<Question> Asked) Step()
    {
        var app = new LinkedModel(new InMemorySettingsStore());
        var (fake, asked) = (new FakeFollow { Invites = link => link == Another ? bea : ana }, new List<Question>());
        var settings = Scratch.Settings(store: app.Settings);
        return (new SettingsHost(settings)
        {
            App = app,
            Sources = new SourceSettings(app, settings),
            Follow = new FollowModel(fake, "Test PC", (_, _) => Task.CompletedTask),
            Ask = asked.Add,
        }, fake, asked);
    }

    static PersonRow Card(SettingsHost host) => FollowStep.Form(host).Rows.OfType<PersonRow>().Single();

    static async Task Turns()
    {
        for (var i = 0; i < 10; i++) await Task.Yield();
    }

    /// <summary><i>Is it the same person?</i> is about Ana; meanwhile Bea's link is opened: whatever is answered, nobody is
    /// asked, and Bea's card waits for its own <i>Follow</i>.</summary>
    [Theory]
    [InlineData(0)]
    [InlineData(1)]
    public Task AnAnswerAboutOneInviteIsntAboutAnother(int answer) => MainThread.Run(async () =>
    {
        var (host, app, asked) = Step();
        await host.Follow!.Open(FakeFollow.Link32);
        Card(host).Buttons[0].Do();
        await Turns();
        var question = Assert.Single(asked);
        Assert.False(question.Until.IsCancellationRequested);
        await host.Follow.Open(Another);
        // its dialog closes
        Assert.True(question.Until.IsCancellationRequested);
        question.Answers[answer].Act();
        await Turns();
        Assert.DoesNotContain(app.Did, d => d.StartsWith("join", StringComparison.Ordinal));
        Assert.Equal("Follow Bea?", Card(host).Title);
    });

    /// <summary>The same with a phone nearby: Ana's offer goes, and Bea's is the first.</summary>
    [Fact]
    public Task AnAnswerAboutOnePhoneIsntAboutAnother() => MainThread.Run(async () =>
    {
        var (host, app, asked) = Step();
        host.Follow!.OnScreen(true);
        app.Nearby = [new("a", "Ana", null, null), new("b", "Bea", null, null)];
        host.Follow.Update();
        Card(host).Buttons[0].Do();
        await Turns();
        app.Nearby = [new("b", "Bea", null, null)];
        host.Follow.Update();
        Assert.Single(asked).Answers[0].Act();
        await Turns();
        Assert.DoesNotContain(app.Did, d => d.StartsWith("join", StringComparison.Ordinal));
    });

    /// <summary>A text that is no invite, or a picture without one, entered while Ana's link is looked up: hers never shows.
    /// </summary>
    [Fact]
    public Task TheNewestInputCounts() => MainThread.Run(async () =>
    {
        foreach (var wrong in new Func<FollowModel, Task>[]
        {
            m => { m.Type("hello"); return m.LookUp(); }, m => m.Read(null),
        })
        {
            var app = new FakeFollow { Hold = new TaskCompletionSource() };
            var m = new FollowModel(app, "Test PC", (_, _) => Task.CompletedTask);
            var first = m.Open(FakeFollow.Link32);
            await wrong(m);
            var why = m.Failure;
            Assert.NotNull(why);
            app.Hold.SetResult();
            await first;
            Assert.Equal((null, why, false), (m.Invite, m.Failure, m.LookingUp));
        }
    });

    /// <summary>A link starts Sukrara, and a request of before still waits: it isn't looked up, and nothing is asked a second
    /// time; nor when the request appears under a card that is open.</summary>
    [Fact]
    public Task NoSecondRequestBesideOneThatWaits() => MainThread.Run(async () =>
    {
        var waits = new LinkState.Requested("4821", "Ana", null);
        var app = new FakeFollow { CantFollow = "Starting…" };
        var m = new FollowModel(app, "Test PC", (_, _) => Task.CompletedTask);
        await m.Open(FakeFollow.Link32);
        (app.CantFollow, app.Link) = (null, waits);
        m.Update();
        await Turns();
        Assert.Empty(app.Did);
        Assert.Equal((null, FollowFailure.AlreadyFollowing, false), (m.Invite, m.Failure, m.LookingUp));

        var other = new FakeFollow();
        var card = new FollowModel(other, "Test PC", (_, _) => Task.CompletedTask);
        await card.Open(FakeFollow.Link32);
        other.Link = waits;
        await card.ConfirmInvite(card.Invite!, null);
        Assert.Single(other.Did);
        Assert.Equal(FollowFailure.AlreadyFollowing, card.Failure);
    });

    /// <summary>Another history is here by the answer (someone picked another account meanwhile): it is asked about anew, and
    /// only then is anybody asked to be followed.</summary>
    [Fact]
    public Task AnAnswerAboutAnotherHistoryIsAskedAnew() => MainThread.Run(async () =>
    {
        var (host, app, asked) = Step();
        await host.Follow!.Open(FakeFollow.Link32);
        Card(host).Buttons[0].Do();
        await Turns();
        new SourceSpec(SourceKind.Nightscout).Store(host.App!.Settings);
        asked[0].Answers[1].Act();
        await Turns();
        Assert.Equal((2, 1), (asked.Count, app.Did.Count));
        asked[1].Answers[1].Act();
        await Turns();
        Assert.Equal("join as Test PC, someone else", app.Did[^1]);
    });

    /// <summary>The logic knows first that the history here is another one (<c>changed</c>), or that nobody was asked about it
    /// (<c>whose</c>): no error, the question comes anew, and nothing is sent a second time without an answer. With nothing left
    /// to ask, the person chooses again.</summary>
    [Fact]
    public Task WhatTheLogicKnowsFirstIsAskedAnew() => MainThread.Run(async () =>
    {
        foreach (var why in new[] { FollowFailure.Changed, FollowFailure.Whose })
        {
            var (host, app, asked) = Step();
            await host.Follow!.Open(FakeFollow.Link32);
            Card(host).Buttons[0].Do();
            await Turns();
            app.Fails = why;
            asked[0].Answers[0].Act();
            await Turns();
            Assert.Equal((2, 2, null), (asked.Count, app.Did.Count, host.Follow.Failure));
            Assert.Equal("Follow Ana?", Card(host).Title);
            app.Fails = null;
            asked[1].Answers[1].Act();
            await Turns();
            Assert.Equal(["join as Test PC, the same person", "join as Test PC, someone else"], app.Did.Skip(1));
            Assert.Null(host.Follow.Invite);
        }
        var (alone, logic, none) = Step();
        ((LinkedModel)alone.App!).History = (false, null);
        await alone.Follow!.Open(FakeFollow.Link32);
        logic.Fails = FollowFailure.Changed;
        Card(alone).Buttons[0].Do();
        await Turns();
        Assert.Equal((0, 2, FollowFailure.Changed), (none.Count, logic.Did.Count, alone.Follow.Failure));
        Assert.Equal("Follow Ana?", Card(alone).Title);
        logic.Fails = null;
        Card(alone).Buttons[0].Do();
        await Turns();
        Assert.Equal((3, null), (logic.Did.Count, alone.Follow.Failure));
    });

    /// <summary>A picture that takes its time shows so and can be called off; one that takes too long is given up on, and a
    /// second one isn't begun beside it.</summary>
    [Fact]
    public Task APictureThatTakesTooLong() => MainThread.Run(async () =>
    {
        var m = new FollowModel(new FakeFollow(), "Test PC", (_, _) => Task.CompletedTask);
        var slow = new TaskCompletionSource<PictureRead>();
        var first = m.ReadPicture(() => slow.Task);
        Assert.True(m.Reading);
        await m.Cancel();
        slow.SetResult(new(FakeFollow.Link32));
        await first;
        Assert.Equal((false, null, null), (m.Reading, m.Invite, m.Failure));
        await m.ReadPicture(() => Task.FromResult(new PictureRead(null, TooLong: true)));
        Assert.Equal((false, FollowFailure.PictureTooLong), (m.Reading, m.Failure));
        await m.ReadPicture(() => Task.FromResult(new PictureRead(FakeFollow.Link32)));
        Assert.Equal((FakeFollow.Marta, null), (m.Invite, m.Failure));

        var (stuck, began) = (new TaskCompletionSource<string?>(), 0);
        Task<string?> Look()
        {
            Interlocked.Increment(ref began);
            return stuck.Task;
        }
        Assert.True((await QRImport.Read(Look, 0.1)).TooLong);
        Assert.True((await QRImport.Read(Look, 0.1)).TooLong);
        Assert.Equal(1, began);
        stuck.SetResult(null);
        Assert.Equal(new PictureRead("x"), await QRImport.Read(() => Task.FromResult<string?>("x"), 5));
    });

    // MARK: the scanner

    /// <summary>The window closes for good, or only hides: the camera, the scanner and the search for phones stop, whatever
    /// WinUI says afterwards or doesn't, and each is told once.</summary>
    [Fact]
    public Task TheCameraGoesOffWithTheWindow() => MainThread.Run(() =>
    {
        var (host, app, _) = Step();
        var camera = new FakeCamera();
        host.Follow!.MakeCamera = () => camera;
        var page = new PageOnScreen();
        page.Shows(FollowStep.Form(host));
        Assert.Empty(app.Did);
        page.Loaded(true);
        host.Follow.StartScanning();
        host.Follow.Scanner!.Appear();
        // made anew at each change: nothing is told twice
        page.Shows(FollowStep.Form(host));
        page.Shows(FollowStep.Form(host));
        Assert.Equal((true, 1), (camera.Running, app.Did.Count(d => d == "search")));
        page.Loaded(false);
        page.Loaded(false);
        page.Shows(FollowStep.Form(host));
        Assert.Equal((false, null, null), (camera.Running, camera.Changed, host.Follow.Scanner));
        Assert.Equal(["search", "search no more"], app.Did);
        // shown again: phones are looked for, the camera waits to be asked for
        page.Loaded(true);
        Assert.Equal((false, "search"), (camera.Running, app.Did[^1]));
        // another page in its place
        page.Shows(new SettingsForm([]));
        Assert.Equal("search no more", app.Did[^1]);
    });

    /// <summary>The settings and the setup both show the scanner: closing one leaves the other's picture.</summary>
    [Fact]
    public Task TheScannerInTwoWindows() => MainThread.Run(() =>
    {
        var camera = new FakeCamera();
        var m = new FollowModel(new FakeFollow(), "Test PC") { MakeCamera = () => camera };
        m.OnScreen(true);
        m.OnScreen(true);
        m.StartScanning();
        var scanner = m.Scanner!;
        scanner.Appear();
        scanner.Appear();
        scanner.Disappear();
        m.OnScreen(false);
        Assert.Equal((true, scanner), (camera.Running, m.Scanner));
        scanner.Refresh();
        Assert.True(camera.Running);
        scanner.Disappear();
        m.OnScreen(false);
        Assert.Equal((false, null), (camera.Running, m.Scanner));
    });

    /// <summary>A picture made to keep the reader busy: ten thousand corners of a QR code, and no code. It is given up on, and
    /// the next picture is read.</summary>
    [Theory]
    [InlineData(2, 9)]
    [InlineData(3, 10)]
    public async Task APictureMadeToBlockTheReader(int module, int apart)
    {
        var side = 100 * module * apart;
        var file = Path.Combine(Path.GetTempPath(), $"sukrara-test-{Guid.NewGuid():N}.png");
        try
        {
            using (var bitmap = new SkiaSharp.SKBitmap(side, side))
            {
                bitmap.Erase(SkiaSharp.SKColors.White);
                for (var x = 0; x < side; x++)
                    for (var y = 0; y < side; y++)
                    {
                        var (dx, dy) = (Math.Abs(x / module % apart - 3), Math.Abs(y / module % apart - 3));
                        var ring = Math.Max(dx, dy);
                        if (ring is 3 or <= 1) bitmap.SetPixel(x, y, SkiaSharp.SKColors.Black);
                    }
                using var png = bitmap.Encode(SkiaSharp.SKEncodedImageFormat.Png, 100);
                await File.WriteAllBytesAsync(file, png.ToArray(), TestContext.Current.CancellationToken);
            }
            Assert.Null((await QRImport.Read(file)).Link);
            // it isn't at work on it any more, given up on or not
            Assert.Equal(new PictureRead("next"), await QRImport.Read(() => Task.FromResult<string?>("next"), 5));
        }
        finally { File.Delete(file); }
        var shown = SyntheticCamera.Phone(SyntheticCamera.Invite);
        Assert.Equal([SyntheticCamera.Invite], QRImport.Texts(shown.Width, shown.Height, shown.Bgra));
    }

    // MARK: leaving

    /// <summary>Nothing had come through the link when the dialog opened, and readings came before its answer: nobody was asked
    /// about them, so they stay, and the next source hears that nobody was.</summary>
    [Fact]
    public Task AHistoryThatCameMeanwhileStays() => MainThread.Run(async () =>
    {
        var (app, _, leave, taken) = LeaveLinkTests.Rig.New(null);
        app.History = (false, null);
        leave.Pick(SourceKind.LibreLinkUp, LeaveOrigin.Settings);
        Assert.IsType<LeaveAsk.Keep>(leave.Next(LeaveOrigin.Settings)).Question.Answers[0].Act();
        Assert.Empty(leave.Questions);
        app.History = (true, DateTimeOffset.UtcNow);
        Assert.True(await leave.Confirm());
        Assert.Equal([true], app.Left);
        Assert.Equal([(SourceKind.LibreLinkUp, null)], taken);
    });

    /// <summary>A leave that fails has written nothing: this PC's own levels are as the person set them, behind the wearer's,
    /// and the wearer's go on deciding.</summary>
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public Task ALeaveThatFailsWritesNothing(bool keepTheirs) => MainThread.Run(async () =>
    {
        var (app, settings, leave, _) = LeaveLinkTests.Rig.New(
            WearerSettings.Of("""{"alerts":{"alerts":{"low":{"on":true,"mgdl":80}}}}""", "Ana"));
        settings.Alerts.Update(s => s.With(AlertKind.Low, s[AlertKind.Low] with { Threshold = 95 }));
        var before = settings.Store.Value(WindowsSettings.Alerts);
        app.Leaves = false;
        leave.StopFollowing(LeaveOrigin.Settings);
        if (!keepTheirs) ((OptionsRow)leave.Form.Rows.First()).Pick(1);
        Assert.False(await leave.Confirm());
        Assert.Equal((95, SettingsFrom.Wearer), (settings.Alerts.Settings[AlertKind.Low].Threshold, settings.SettingsFrom));
        Assert.Equal(before, settings.Store.Value(WindowsSettings.Alerts));
        // done, theirs are kept, also when they went with the link
        app.Leaves = true;
        settings.Wearer = null;
        Assert.True(await leave.Confirm());
        Assert.Equal(
            (keepTheirs ? 80 : new AlertSettings()[AlertKind.Low].Threshold, SettingsFrom.Custom),
            (settings.Alerts.Settings[AlertKind.Low].Threshold, settings.SettingsFrom));
    });

    // MARK: the setup

    static SetupPage Page(SetupModel model, SettingsHost host) => model.Page(host, () => { });

    /// <summary>A setup over sources that answer, where LibreLinkUp is read and Nightscout was chosen: it connects first.
    /// </summary>
    static (SetupModel Model, SettingsHost Host, SourceWorld World) Connecting()
    {
        var world = new SourceWorld(SourceKind.LibreLinkUp);
        world.Say(SourceKind.LibreLinkUp, a => a with { Name = "made-up", Reads = "p1" });
        var host = world.Host with
        {
            Follow = new FollowModel(new FakeFollow(), "Test PC"),
            Leave = new LeaveLinkModel(world, world.Model),
        };
        world.All.Shown = host;
        var model = new SetupModel(world.Model, login: null);
        model.Complete(SetupFlow.Step.Welcome);
        ((CardsRow)Page(model, host).Form!.Rows.Single()).Cards[1].Choose();
        model.AnswerPump(host, null);
        model.ChooseSource(host, SourceKind.Nightscout);
        Assert.Equal((SetupFlow.Step.Follow, "Connect Nightscout"), (model.Flow.Current, Page(model, host).Title));
        return (model, host, world);
    }

    static void Connected(SourceWorld world) => world.Say(
        SourceKind.Nightscout, a => a with { Name = "https://made-up.example.com", Reads = "https://made-up.example.com" });

    /// <summary>A sign-in taken back that is done all the same changes no source: it would be one without an account.</summary>
    [Fact]
    public Task ASignInTakenBackChoosesNothing() => MainThread.Run(async () =>
    {
        var (_, _, world) = Connecting();
        world.All.TakenBack(SourceKind.Nightscout);
        Connected(world);
        await world.Rest();
        Assert.DoesNotContain(world.Asked, a => a.StartsWith("choose", StringComparison.Ordinal));
        world.All.Wanted(SourceKind.Nightscout);
        world.Model.Refresh();
        await world.WasAsked(1);
        Assert.StartsWith("choose", world.Asked[^1]);
    });

    /// <summary>An invite opened while another source connects is what the setup shows.</summary>
    [Fact]
    public Task AnInviteWhileAnotherSourceConnects() => MainThread.Run(async () =>
    {
        var (model, host, world) = Connecting();
        Assert.True(model.TakeInvite(open: true));
        Assert.Equal((SourceKind.Sukrara, "Follow someone"), (model.RunningKind, Page(model, host).Title));
        Connected(world);
        await world.Rest();
        Assert.Empty(world.Asked);
    });

    /// <summary>The follow step was done once; back at the first question, an answer that isn't true yet opens it again.
    /// </summary>
    [Fact]
    public Task AStepWhoseAnswerIsntTrueAnyMoreIsOpen() => MainThread.Run(() =>
    {
        var world = new SourceWorld(SourceKind.LibreLinkUp);
        world.Say(SourceKind.LibreLinkUp, a => a with { Name = "made-up", Reads = "p1" });
        var host = world.Host with
        {
            Follow = new FollowModel(new FakeFollow(), "Test PC"),
            Leave = new LeaveLinkModel(world, world.Model),
        };
        var model = new SetupModel(world.Model, login: null);
        CardsRow Phone() => (CardsRow)Page(model, host).Form!.Rows.Single();
        foreach (var step in new[] { SetupFlow.Step.Welcome, SetupFlow.Step.Phone, SetupFlow.Step.Source, SetupFlow.Step.Follow })
            model.Complete(step);
        Assert.Equal(SetupFlow.Step.Alerts, model.Flow.Current);
        // yes, and nobody is followed
        model.Flow.Open(SetupFlow.Step.Phone);
        Phone().Cards[0].Choose();
        Assert.Equal((SetupFlow.Step.Follow, "Follow someone"), (model.Flow.Current, Page(model, host).Title));
        Assert.Contains(SetupFlow.Step.Follow, model.Flow.Unfinished);
        // a source that isn't connected
        model.Flow.Open(SetupFlow.Step.Phone);
        Phone().Cards[1].Choose();
        model.AnswerPump(host, null);
        model.ChooseSource(host, SourceKind.Nightscout);
        Assert.Equal((SetupFlow.Step.Follow, "Connect Nightscout"), (model.Flow.Current, Page(model, host).Title));
        // the one in use, which is: there is nothing left to connect
        model.Skip(SetupFlow.Step.Follow);
        model.Flow.Open(SetupFlow.Step.Follow);
        Assert.Null(Page(model, host).Next!.Greyed);
    });
}
#endif
