// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Diagnostics;
using System.IO.MemoryMappedFiles;
using Sukrara.Core;

namespace Sukrara.App.Tests;

/// <summary>One Sukrara at a time, and never none that looks like one: a launch finds one that answers, or becomes it.
/// </summary>
public class SingleInstanceTests
{
    static readonly SingleInstance.Patience quick = new(Answer: 0.3, Starting: 30, Quitting: 30);

    /// <summary>A launch that waits for ever fails its test.</summary>
    static readonly TimeSpan limit = TimeSpan.FromSeconds(20);

    readonly DataScope data = Scope();
    int questions;

    static DataScope Scope() => DataScope.Isolated(Path.Combine(Path.GetTempPath(), Guid.NewGuid().ToString()));

    /// <summary>A second launch is another process, so another thread (a mutex belongs to one).</summary>
    static Task<T> Elsewhere<T>(Func<T> launch)
    {
        var done = new TaskCompletionSource<T>(TaskCreationOptions.RunContinuationsAsynchronously);
        new Thread(() =>
        {
            try { done.SetResult(launch()); }
            catch (Exception e) { done.SetException(e); }
        })
        { IsBackground = true }.Start();
        return done.Task;
    }

    /// <summary>What a second launch comes to: true = it is the Sukrara that runs.</summary>
    Task<bool> Launch(
        Func<bool>? person = null, Action<Process>? end = null, SingleInstance.Patience? patience = null,
        string? link = null) =>
        Launched(person, end, patience, link).WaitAsync(limit, Stop);

    Task<bool> Launched(
        Func<bool>? person, Action<Process>? end, SingleInstance.Patience? patience, string? link) =>
        Elsewhere(() =>
        {
            using var claim = SingleInstance.Claim(
                data,
                () =>
                {
                    Interlocked.Increment(ref questions);
                    return person?.Invoke() ?? throw new InvalidOperationException("nobody was to be asked");
                },
                link, patience ?? quick, end ?? (_ => throw new InvalidOperationException("nothing was to be ended")));
            return claim != null;
        });

    /// <summary>The running Sukrara, on a thread of its own so that it can be ended as Windows ends a process: with
    /// what it has not given back.</summary>
    sealed class Running
    {
        readonly ManualResetEventSlim end = new();
        readonly TaskCompletionSource<SingleInstance> up = new();
        readonly Thread thread;
        bool orderly;

        public Running(DataScope data, SingleInstance.Newcomer? me = null)
        {
            thread = new Thread(() =>
            {
                var claim = SingleInstance.Claim(data, () => false, me: me)!;
                up.SetResult(claim);
                end.Wait();
                if (orderly) claim.Dispose();
            })
            { IsBackground = true };
            thread.Start();
        }

        public SingleInstance Claim => up.Task.GetAwaiter().GetResult();

        public void Kill()
        {
            end.Set();
            thread.Join();
        }

        public void Quit()
        {
            orderly = true;
            Kill();
        }
    }

    static CancellationToken Stop => TestContext.Current.CancellationToken;

    [Fact]
    public async Task ASecondLaunchLeavesOnceTheUIThreadHasAnswered()
    {
        var first = new Running(data);
        var (turns, opened) = (new List<Action>(), 0);
        using var posted = new ManualResetEventSlim();
        first.Claim.WhenAsked(
            turn =>
            {
                turns.Add(turn);
                posted.Set();
            }, _ => opened++);
        var second = Launch(patience: quick with { Answer = 30 });
        Assert.True(posted.Wait(10_000, Stop));
        await Task.Delay(200, Stop);
        Assert.False(second.IsCompleted, "it left before anyone heard it");
        Assert.Single(turns)();
        Assert.False(await second);
        Assert.Equal((1, 0), (opened, questions));
        first.Quit();
    }

    /// <summary>A link clicked while Sukrara runs is opened by the one that runs, once: the next launch without one opens the
    /// window. Something too long to be a link of ours does that too.</summary>
    [Fact]
    public async Task ALinkIsHandedToTheOneThatRuns()
    {
        var first = new Running(data);
        var opened = new List<string?>();
        first.Claim.WhenAsked(turn => turn(), opened.Add);
        const string invite = "sukrara:join#AAAAñ";
        Assert.False(await Launch(link: invite));
        Assert.False(await Launch());
        Assert.False(await Launch(link: "sukrara:" + new string('a', SingleInstance.LongestLink)));
        Assert.False(await Launch(link: SukraraIDs.Link.Report));
        Assert.Equal([invite, null, null, SukraraIDs.Link.Report], opened);
        first.Quit();
    }

    /// <summary>Its UI thread hangs: nothing opens, and nothing may be alerting. The person decides; without their yes
    /// it stays as it is.</summary>
    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task OneThatDoesntAnswerIsEndedOnlyWithThePersonsYes(bool yes)
    {
        var first = new Running(data);
        first.Claim.WhenAsked(_ => { }, _ => { });
        var ended = 0;
        var second = await Launch(() => yes, process =>
        {
            Assert.Equal(1, questions);
            Assert.Equal(Environment.ProcessId, process.Id);
            ended++;
            first.Kill();
        });
        Assert.Equal((yes, 1, yes ? 1 : 0), (second, questions, ended));
        if (!yes) first.Quit();
        // whoever comes next finds a free place
        Assert.True(await Launch());
    }

    [Fact]
    public async Task OneThatCantBeEndedIsSaid()
    {
        var first = new Running(data);
        first.Claim.WhenAsked(_ => { }, _ => { });
        var error = await Assert.ThrowsAsync<LaunchException>(
            () => Launch(() => true, _ => throw new Win32Exception(5)));
        Assert.IsType<LaunchError.CannotEndTheOther>(error.Error);
        first.Quit();
    }

    /// <summary>It answers while the person still reads the question: it lives, and isn't ended.</summary>
    [Fact]
    public async Task OneThatComesBackMeanwhileIsLeftAlone()
    {
        var first = new Running(data);
        Action? turn = null;
        first.Claim.WhenAsked(t => turn = t, _ => { });
        Assert.False(await Launch(() =>
        {
            turn!();
            return true;
        }));
        Assert.Equal(1, questions);
        first.Quit();
    }

    /// <summary>The person opens Sukrara again right after quitting it: it opens, once the old one is gone.</summary>
    [Fact]
    public async Task OneThatIsQuittingIsWaitedForAndThenTheNewOneStarts()
    {
        var first = new Running(data);
        var opened = 0;
        first.Claim.WhenAsked(turn => turn(), _ => opened++);
        first.Claim.Quits(opensAgain: false);
        var second = Launch();
        await Task.Delay(1000, Stop);
        Assert.False(second.IsCompleted, "two would run");
        first.Quit();
        Assert.True(await second);
        Assert.Equal((0, 0), (opened, questions));
    }

    /// <summary>It was busy when the person quit it and opened it again: it hears the launch first, and quits then. Its
    /// answer is worth nothing, and without the new one nobody would be watching.</summary>
    [Fact]
    public async Task OneThatAnswersAndThenQuitsIsWaitedForToo()
    {
        var first = new Running(data);
        first.Claim.WhenAsked(turn => turn(), _ => first.Claim.Quits(opensAgain: false));
        var second = Launch();
        await Task.Delay(1500, Stop);
        Assert.False(second.IsCompleted, "it left with an answer that no longer held");
        first.Quit();
        Assert.True(await second);
        Assert.Equal(0, questions);
    }

    /// <summary>The update opens Sukrara again by itself, and waits for every program of its folder to end.</summary>
    [Fact]
    public async Task OneThatQuitsForAnUpdateIsLeftToIt()
    {
        var first = new Running(data);
        first.Claim.WhenAsked(turn => turn(), _ => { });
        first.Claim.Quits(opensAgain: true);
        Assert.False(await Launch(patience: quick with { Answer = 30 }));
        first.Quit();
    }

    /// <summary>A slow start (a PC that was just turned on) is no hang.</summary>
    [Fact]
    public async Task OneThatIsStillStartingIsWaitedFor()
    {
        var first = new Running(data);
        _ = first.Claim;
        var second = Launch();
        await Task.Delay(1000, Stop);
        Assert.False(second.IsCompleted);
        var opened = 0;
        first.Claim.WhenAsked(turn => turn(), _ => opened++);
        Assert.False(await second);
        Assert.Equal((1, 0), (opened, questions));
        first.Quit();
    }

    /// <summary>An invite opened while another launch already waits for a Sukrara that is still starting isn't lost: it is
    /// handed on once that launch has been heard.</summary>
    [Fact]
    public async Task ALinkIsntLostBehindAnotherLaunch()
    {
        var first = new Running(data);
        _ = first.Claim;
        var second = Launch();
        await Task.Delay(300, Stop);
        var third = Launch(link: "sukrara:join#made-up");
        // longer than a launch without a link would wait
        await Task.Delay(1000, Stop);
        List<string?> opened = [];
        first.Claim.WhenAsked(turn => turn(), opened.Add);
        Assert.False(await second);
        Assert.False(await third);
        // once; the other launch, if it came first as it was meant to, opened the window
        Assert.Equal(["sukrara:join#made-up"], opened.OfType<string>());
        Assert.Equal(0, questions);
        first.Quit();
    }

    /// <summary>A person who clicks twice reads one message, and one Sukrara opens.</summary>
    [Fact]
    public async Task TwoLaunchesAtOnceAskOnce()
    {
        var first = new Running(data);
        first.Claim.WhenAsked(_ => { }, _ => { });
        using var other = new ManualResetEventSlim();
        var second = Launch(() => other.Wait(20_000), _ => first.Kill());
        while (Volatile.Read(ref questions) == 0 && !second.IsCompleted) await Task.Delay(20, Stop);
        Assert.False(await Launch());
        other.Set();
        Assert.True(await second);
        Assert.Equal(1, questions);
    }

    // MARK: the website's version and the Microsoft Store's

    static readonly DateTimeOffset yesterday = DateTimeOffset.UtcNow.AddDays(-1), today = DateTimeOffset.UtcNow;

    /// <summary>What the person was told in the last launch below that asked.</summary>
    bool startsNoMore;

    /// <summary>The Microsoft Store's version is launched while the website's runs: whether it is the one now, and whether the other
    /// started with Windows until then (null = it took nobody's place).</summary>
    Task<(bool Runs, bool? TookOver)> LaunchTheOther(
        Func<bool>? person = null, bool atSignIn = false, DateTimeOffset lastUsed = default, string? link = null,
        FirstVersion? first = null, bool setUp = true, double turn = 0.3) =>
        Elsewhere(() =>
        {
            using var claim = SingleInstance.Claim(
                data, () => throw new InvalidOperationException("nobody was to be asked that"), link, quick with { Answer = turn },
                _ => throw new InvalidOperationException("nothing was to be ended"),
                new(Distribution.Store, atSignIn, lastUsed, itStartsNoMore =>
                {
                    Interlocked.Increment(ref questions);
                    startsNoMore = itStartsNoMore;
                    return person?.Invoke() ?? throw new InvalidOperationException("nobody was to be asked");
                })
                {
                    IsSetUp = setUp,
                    StartsWithWindows = () => first?.StartsWithWindows
                        ?? throw new InvalidOperationException("the one that quit says it"),
                    Close = process => (first ?? throw new InvalidOperationException("it hears that it is to quit")).Close(process),
                });
            return (claim != null, claim?.TookOver);
        }).WaitAsync(limit, Stop);

    /// <summary>The website's version, which quits when it is told to give its place up.</summary>
    (Running First, List<string?> Opened) Website(bool startsWithWindows, DateTimeOffset lastUsed = default, int quitsAfter = 0)
    {
        var first = new Running(data, new(Distribution.Github, LastUsed: lastUsed));
        var opened = new List<string?>();
        first.Claim.WhenAsked(turn => turn(), opened.Add, () => startsWithWindows, () =>
        {
            first.Claim.Quits(opensAgain: false);
            _ = Task.Run(() =>
            {
                Thread.Sleep(quitsAfter);
                first.Quit();
            }, Stop);
        });
        return (first, opened);
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task TheOtherVersionTakesThePlaceOnlyWithThePersonsYes(bool startsWithWindows)
    {
        var (first, opened) = Website(startsWithWindows);
        // no: the one that runs comes to the front, as with any second launch
        Assert.Equal((false, null), await LaunchTheOther(() => false));
        Assert.Equal([null], opened);
        Assert.Equal((true, startsWithWindows), await LaunchTheOther(() => true));
        Assert.True(startsNoMore);
        Assert.Equal((2, 1), (questions, opened.Count));
        _ = first;
    }

    /// <summary>Both start with Windows, and the person has just signed in: the one they used last watches, whichever Windows started
    /// first, and nobody is asked. In doubt the one that already runs stays: never none.</summary>
    [Fact]
    public async Task AtSignInTheOneUsedLastStays()
    {
        var (first, opened) = Website(startsWithWindows: true, lastUsed: today);
        Assert.Equal((false, null), await LaunchTheOther(atSignIn: true, lastUsed: yesterday));
        Assert.Equal((false, null), await LaunchTheOther(atSignIn: true, lastUsed: today));
        Assert.Empty(opened);
        first.Quit();
        Website(startsWithWindows: true, lastUsed: yesterday);
        // opened once since, and never set up: in its hands nobody would alert
        Assert.Equal((false, null), await LaunchTheOther(atSignIn: true, lastUsed: today, setUp: false));
        Assert.Equal((true, true), await LaunchTheOther(atSignIn: true, lastUsed: today));
        Assert.Equal(0, questions);
    }

    /// <summary>The person has just chosen the older one: the other, which Windows starts a minute later, or a helper after its crash, doesn't
    /// take its place again.</summary>
    [Fact]
    public async Task TheOneThePersonChoseStays()
    {
        var (chosen, opened) = Website(startsWithWindows: true, lastUsed: yesterday);
        chosen.Claim.IsUsedNow();
        Assert.Equal((false, null), await LaunchTheOther(atSignIn: true, lastUsed: today));
        Assert.Empty(opened);
        // 0.1.4 reads the time of use as "all of mine is in that one": it is told only once that is so
        using (var who = MemoryMappedFile.OpenExisting($@"Local\{SingleInstance.NameOf(data)}.who"))
        using (var view = who.CreateViewAccessor())
        {
            Assert.Equal(0, view.ReadInt64(3 * sizeof(long)));
            chosen.Claim.HasItAll();
            Assert.True(view.ReadInt64(3 * sizeof(long)) > yesterday.UtcTicks);
        }
        Assert.Equal((true, true), await LaunchTheOther(() => true, lastUsed: today));
    }

    /// <summary>A person who clicks the Store's twice is asked once: when the second one's turn comes, the first has the place.</summary>
    [Fact]
    public async Task TwoStartsOfTheOtherVersionAskOnce()
    {
        Website(startsWithWindows: true, lastUsed: yesterday, quitsAfter: 500);
        using var asked = new ManualResetEventSlim();
        var first = Elsewhere(() => new Running(data, new(Distribution.Store, LastUsed: today, TakesOver: _ =>
        {
            Interlocked.Increment(ref questions);
            asked.Set();
            return true;
        })));
        asked.Wait(Stop);
        var (second, third) = (
            LaunchTheOther(turn: 10), LaunchTheOther(atSignIn: true, lastUsed: DateTimeOffset.UtcNow.AddDays(1), turn: 10));
        (await first).Claim.WhenAsked(turn => turn(), _ => { });
        Assert.Equal(((false, null), (false, null)), (await second, await third));
        Assert.Equal(1, questions);
    }

    /// <summary>The website's first version (0.1.0), as another launch sees it: the same names, two numbers of its own, and nobody who
    /// hears that its place is wanted.</summary>
    sealed class FirstVersion
    {
        readonly ManualResetEventSlim closed = new();
        public bool StartsWithWindows { get; }

        public FirstVersion(DataScope data, bool startsWithWindows)
        {
            StartsWithWindows = startsWithWindows;
            using var up = new ManualResetEventSlim();
            new Thread(() =>
            {
                var name = $@"Local\{SingleInstance.NameOf(data)}";
                using var mutex = new Mutex(true, name);
                using var ready = new EventWaitHandle(true, EventResetMode.ManualReset, name + ".ready");
                using var quitting = new EventWaitHandle(false, EventResetMode.ManualReset, name + ".quitting");
                using var who = MemoryMappedFile.CreateOrOpen(name + ".who", 2 * sizeof(long));
                using (var view = who.CreateViewAccessor())
                {
                    view.Write(0, (long)Environment.ProcessId);
                    // another process has another start
                    view.Write(sizeof(long), DateTime.UtcNow.ToFileTimeUtc());
                }
                up.Set();
                closed.Wait();
                quitting.Set();
                mutex.ReleaseMutex();
            })
            { IsBackground = true }.Start();
            up.Wait();
        }

        public void Close(int process)
        {
            Assert.Equal(Environment.ProcessId, process);
            closed.Set();
        }
    }

    /// <summary>It would wait in vain for an answer, say of a Sukrara that works that it isn't responding, and end it by force. Whether it
    /// starts with Windows is asked of Windows, and the person is told that it goes on doing so.</summary>
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task TheFirstVersionIsQuitAsFromItsMenu(bool startsWithWindows)
    {
        // another's numbers, from before it, say nothing of it
        using var who = MemoryMappedFile.CreateOrOpen($@"Local\{SingleInstance.NameOf(data)}.who", 6 * sizeof(long));
        using (var view = who.CreateViewAccessor())
            for (var i = 0; i < 6; i++) view.Write(i * sizeof(long), (long)Distribution.Store);
        var first = new FirstVersion(data, startsWithWindows);
        Assert.Equal((true, startsWithWindows), await LaunchTheOther(() => true, first: first));
        Assert.Equal((false, 1), (startsNoMore, questions));

        // Windows started both
        first = new FirstVersion(data, startsWithWindows);
        Assert.Equal((true, startsWithWindows), await LaunchTheOther(atSignIn: true, lastUsed: yesterday, first: first));
        Assert.Equal(1, questions);
    }

    /// <summary>The one that runs is busy when it is told to give its place up, and by the time it hears it the other has left: it
    /// stays, or nobody would watch.</summary>
    [Fact]
    public async Task OneThatHearsItTooLateStays()
    {
        var first = new Running(data);
        List<Action> turns = [];
        using var posted = new ManualResetEventSlim();
        var quits = 0;
        first.Claim.WhenAsked(turn =>
        {
            turns.Add(turn);
            posted.Set();
        }, _ => { }, () => throw new InvalidOperationException("it still starts with Windows"), () => quits++);
        var other = Elsewhere(() =>
        {
            // it doesn't answer, and the person leaves it as it is
            using var claim = SingleInstance.Claim(
                data, () => false, patience: quick, me: new(Distribution.Store, TakesOver: _ => true));
            return claim != null;
        });
        Assert.True(posted.Wait(10_000, Stop));
        Assert.False(await other.WaitAsync(limit, Stop));
        Assert.Single(turns)();
        Assert.Equal(0, quits);
        first.Quit();
    }

    /// <summary>An invite is opened by whichever runs: nobody chose a version by clicking it.</summary>
    [Fact]
    public async Task ALinkNeverChangesTheVersion()
    {
        var (first, opened) = Website(startsWithWindows: true);
        Assert.Equal((false, null), await LaunchTheOther(link: "sukrara:join#made-up"));
        Assert.Equal((0, "sukrara:join#made-up"), (questions, Assert.Single(opened)));
        first.Quit();
    }

    [Fact]
    public async Task ADevRunIsItsOwnApp()
    {
        var installed = new Running(Scope());
        Assert.NotNull(installed.Claim);
        Assert.True(await Launch());
        installed.Quit();
    }

    [Fact]
    public async Task AfterItEndsTheNextOneStarts()
    {
        new Running(data).Quit();
        Assert.True(await Launch());
    }

    [Fact]
    public void PathsStayUnderTheirFolder()
    {
        var p = SukraraPaths.User(@"C:\Users\u\AppData\Local");
        foreach (var path in new[] { p.Data, p.Kept, p.Stops, p.Settings, p.Logs })
            Assert.StartsWith(@"C:\Users\u\AppData\Local\Sukrara\", path);
    }
}
