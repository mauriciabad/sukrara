// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>One of the made-up servers of <c>tools/</c>, a program of its own on this PC.</summary>
sealed class MadeUp : IDisposable
{
    readonly Process process;
    readonly HttpClient web = new();

    /// <param name="script">Under <c>tools/</c>.</param>
    /// <param name="ports">How many it listens at, one after the other.</param>
    public MadeUp(string script, int ports = 1)
    {
        Port = Free(ports);
        process = Process.Start(new ProcessStartInfo(Environment.GetEnvironmentVariable("SUKRARA_TEST_PYTHON") ?? "python")
        {
            ArgumentList = { "-I", "-X", "utf8", Path.Combine(Contracts.Root, "..", "tools", script), "--port", $"{Port}" },
            CreateNoWindow = true,
        })!;
    }

    public int Port { get; }
    public string At(int port = 0) => new UriBuilder(Uri.UriSchemeHttp, "127.0.0.1", Port + port).Uri.GetLeftPart(UriPartial.Authority);

    /// <summary>Changes what it answers (its <c>/_fake</c>).</summary>
    public Task<string> Set(string knobs, int port = 0) => web.GetStringAsync($"{At(port)}/_fake?{knobs}");

    public async Task Answers()
    {
        for (var tries = 0; ; tries++)
        {
            try
            {
                await Set("");
                return;
            }
            catch (HttpRequestException) when (tries < 100 && !process.HasExited) { await Task.Delay(100); }
        }
    }

    static int Free(int ports)
    {
        for (var first = Random.Shared.Next(20_000, 40_000); ; first++)
        {
            var taken = new List<TcpListener>();
            try
            {
                for (var i = 0; i < ports; i++)
                {
                    taken.Add(new TcpListener(IPAddress.Loopback, first + i));
                    taken[^1].Start();
                }
                return first;
            }
            catch (SocketException) { }
            finally { taken.ForEach(t => t.Stop()); }
        }
    }

    public void Dispose()
    {
        web.Dispose();
        if (!process.HasExited) process.Kill(entireProcessTree: true);
        process.Dispose();
    }
}

/// <summary>Sukrara over its real logic (the test build <c>SUKRARA_TEST_LOGIC</c> names) and made-up servers of this PC, in real
/// time: what the pages ask of the model, and what they then show of it. As in a dev run (<see cref="DevOnline"/>) nothing can reach a
/// real account, and Windows is a simulated one: no notification, no sound.</summary>
sealed class SourceWalk
{
    /// <summary>Whether there is a logic to walk with.</summary>
    public static bool CanWalk => Environment.GetEnvironmentVariable("SUKRARA_TEST_LOGIC") is { Length: > 0 } at && Directory.Exists(at);

    readonly string folder = Directory.CreateTempSubdirectory("sukrara-walk-").FullName;
    readonly InMemorySettingsStore settings = new();
    readonly Dictionary<string, string> servers;

    public LogicModel Model { get; private set; }
    /// <summary>What a simulated Windows shows and sounds.</summary>
    public FakeCenter Center { get; } = new(new FakeClock(DateTimeOffset.UtcNow, steady: true));
    public FakePlayer Player { get; } = new();

    /// <param name="servers">Who answers for whom: <c>LIBRELINKUP</c> and the others of <see cref="DevOnline"/>.</param>
    public static Task Over(Dictionary<string, string> servers, Func<SourceWalk, Task> test) => MainThread.Run(async () =>
    {
        var walk = new SourceWalk(servers);
        try
        {
            await walk.Begins();
            await test(walk);
        }
        finally
        {
            await walk.Ends();
            try { Directory.Delete(walk.folder, recursive: true); }
            // the process that has just ended may hold a file for a moment: the temporary folder is Windows' to empty
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
        }
    });

    SourceWalk(Dictionary<string, string> servers)
    {
        this.servers = servers;
        Model = Opened();
    }

    LogicModel Opened() => new(
        new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(folder)), settings,
        DevOnline.Logic(name => name == "SUKRARA_LOGIC" ? Environment.GetEnvironmentVariable("SUKRARA_TEST_LOGIC")
            : servers.GetValueOrDefault(name.Replace("SUKRARA_DEV_", "")))!,
        new AlertDelivery(Center, Player, () => PcSoundState.On, new AlertText(AppLanguage.En)));

    Task Begins()
    {
        Model.Run();
        return Until("ready", () => Model.Standing == LogicStanding.Ready);
    }

    Task Ends()
    {
        Model.SessionEnds();
        return Task.Delay(2_000);
    }

    /// <summary>Sukrara ends and is opened again, over what it kept.</summary>
    public async Task StartsAgain()
    {
        await Ends();
        Model = Opened();
        await Begins();
    }

    public SourceAccount? Of(AccountKind kind) => Model.Account(kind);
    public SourceHealth.State? State(AccountKind kind) => Of(kind)?.State;

    /// <summary>The page's button was pressed, and it did what it says.</summary>
    public async Task Does(string what, Task<SourceAnswer> asked)
    {
        var answer = await asked;
        if (!answer.Done) Assert.Fail($"{what}: {answer.Why}; {Shown}");
    }

    public async Task Until(string what, Func<bool> so, double seconds = 100)
    {
        for (var waited = Stopwatch.StartNew(); !so(); await Task.Delay(100))
            if (waited.Elapsed.TotalSeconds > seconds) Assert.Fail($"not {what} in {seconds} s: {Shown}");
    }

    /// <summary>What it shows, with nobody's real name in it: they are all made up.</summary>
    string Shown => $"{Model.Standing}, {Model.SourceNow}, {Model.NewestReading?.Mgdl} of {Model.NewestReading?.T:HH:mm:ss} at {DateTimeOffset.UtcNow:HH:mm:ss}, "
        + $"kept {Model.Kept.Count}\n" + string.Join("\n", Model.Sources.Concat(Model.PumpAccounts).Select(a => a.ToString()));

    /// <summary>The service stops answering for a while, this PC is offline for a while, Sukrara is opened again: the same person is
    /// read on each time, and nobody is asked who it is.</summary>
    public async Task ReadsOnThrough(AccountKind kind, Func<Task> stops, Func<Task> comesBack)
    {
        var (reads, kept) = (Of(kind)!.Reads, Model.Kept.Count);
        await stops();
        await Model.Retry(kind);
        await Until("out of reach", () => State(kind) is SourceHealth.State.Unreachable or SourceHealth.State.Offline);
        await comesBack();
        await Model.Retry(kind);
        await IsRead(kind);

        // without a network it isn't there either; once it is back, nobody has to press anything
        await stops();
        Model.NetworkChanged(false);
        await Model.Retry(kind);
        await Until("offline", () => State(kind) is SourceHealth.State.Unreachable or SourceHealth.State.Offline);
        await comesBack();
        Model.NetworkChanged(true);
        await IsRead(kind);

        await StartsAgain();
        await IsRead(kind);
        Assert.Equal((reads, kept), (Of(kind)!.Reads, Model.Kept.Count));
        Assert.Null(Of(kind)!.Waits);
    }

    /// <summary>It works, and what shows is of the last minutes.</summary>
    public Task IsRead(AccountKind kind) => Until("read", () =>
        State(kind) is SourceHealth.State.Live or SourceHealth.State.Late
        && (kind.Source is null || Model.NewestReading is { } r && DateTimeOffset.UtcNow - r.T < TimeSpan.FromMinutes(12)));

    /// <summary>Signed out, and it stays so.</summary>
    public async Task SignsOut(AccountKind kind)
    {
        await Does("Sign out", Model.SignOut(kind));
        await Until("signed out", () => Of(kind)?.SignedIn != true);
        await StartsAgain();
        await Task.Delay(1_000);
        Assert.False(Of(kind)?.SignedIn == true);
    }
}
#endif
