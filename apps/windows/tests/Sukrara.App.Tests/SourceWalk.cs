// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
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

/// <summary>The local relay of <c>tools/</c>: no public one is ever asked.</summary>
sealed class LocalRelay : IDisposable
{
    readonly MadeUp relay = new("relay/relay.py");

    public string Url => $"ws://127.0.0.1:{relay.Port}";

    public async Task Answers()
    {
        for (var tries = 0; ; tries++)
        {
            try
            {
                using var asks = new TcpClient();
                await asks.ConnectAsync(IPAddress.Loopback, relay.Port);
                return;
            }
            catch (SocketException) when (tries < 100) { await Task.Delay(100); }
        }
    }

    public void Dispose() => relay.Dispose();
}

/// <summary>A made-up wearer's phone (<c>MadeUpPhone.kt</c>: Android's own sharing), told a line at a time. By Bluetooth it is the one
/// phone near this PC, and this is the PC's Bluetooth. On the UI thread.</summary>
sealed class MadeUpWearer : BluetoothPhones, IDisposable
{
    /// <summary>The phone, beside the logic it needs.</summary>
    static string Jar => Path.Combine(Path.GetFullPath(Environment.GetEnvironmentVariable("SUKRARA_TEST_LOGIC")!), "phone.jar");
    public static bool CanWalk => SourceWalk.CanWalk && File.Exists(Jar);

    readonly Process process;
    readonly SynchronizationContext ui = SynchronizationContext.Current!;
    readonly SemaphoreSlim turn = new(1);
    TaskCompletionSource<string> says = new();
    Action<byte[]>? received;
    Action? closed;
    /// <summary>What was told and said, for a walk that stops.</summary>
    readonly List<string> talk = [];

    /// <summary>Its last lines, long ones cut.</summary>
    public string Last => string.Join("\n", talk.TakeLast(40));

    void Note(string line) => talk.Add($"{DateTimeOffset.UtcNow:HH:mm:ss.f} {(line.Length > 60 ? line[..60] + "…" : line)}");

    public MadeUpWearer(string name, string? relay = null, bool nearby = false)
    {
        var logic = Path.Combine(Path.GetDirectoryName(Jar)!, "logic");
        process = new Process
        {
            StartInfo = new(Path.Combine(logic, "bin", "java.exe"))
            {
                ArgumentList = { "-cp", $@"lib\logic.jar;{Jar}", "app.mauri.sukrara.desktop.MadeUpPhoneKt", "--name", name },
                WorkingDirectory = logic,
                CreateNoWindow = true,
                RedirectStandardInput = true,
                RedirectStandardOutput = true,
            },
        };
        if (relay != null) foreach (var word in new[] { "--relay", relay }) process.StartInfo.ArgumentList.Add(word);
        if (nearby) process.StartInfo.ArgumentList.Add("--nearby");
        process.OutputDataReceived += (_, line) => ui.Post(_ => Heard(line.Data), null);
        process.Start();
        process.BeginOutputReadLine();
    }

    void Heard(string? line)
    {
        Note($"< {line}");
        if (line == null) says.TrySetException(new EndOfStreamException("the made-up phone ended"));
        else if (line.StartsWith("~frame ", StringComparison.Ordinal)) received?.Invoke(Convert.FromBase64String(line[7..]));
        else if (line == "~closed") closed?.Invoke();
        // what its own code prints beside the answers
        else if (!line.StartsWith("ALLOW", StringComparison.Ordinal)) says.TrySetResult(line);
    }

    public int Id => process.Id;

    public Task Ready() => Answer("ready");

    /// <summary>Its answer to <paramref name="line"/>.</summary>
    public async Task<string> Tell(string line)
    {
        await turn.WaitAsync();
        try
        {
            says = new();
            Note($"> {line}");
            await process.StandardInput.WriteLineAsync(line);
            await process.StandardInput.FlushAsync();
            return await says.Task.WaitAsync(TimeSpan.FromSeconds(60));
        }
        finally { turn.Release(); }
    }

    /// <summary>It does what it is told: `ok`, or how its sharing stands then.</summary>
    public async Task Does(string line)
    {
        var said = await Tell(line);
        Assert.False(said.StartsWith("failed", StringComparison.Ordinal) || said is "unknown" or "no", $"{line}: {said}");
    }

    async Task Answer(string expected) => Assert.Equal(expected, await says.Task.WaitAsync(TimeSpan.FromSeconds(60)));

    // MARK: the Bluetooth of the PC beside it

    event Action? BluetoothPhones.Changed { add { } remove { } }

    public Task<NearbyState?> WhyNot(CancellationToken stop) => Task.FromResult<NearbyState?>(null);

    public IDisposable Look(Action<NearbyPhone> found, Action<string> ended)
    {
        var looks = new CancellationTokenSource();
        MainActor.Start(async () =>
        {
            while (!looks.IsCancellationRequested)
            {
                found(new NearbyPhone("made-up", 1, null));
                await Task.Delay(200);
            }
        });
        return new Ends(looks.Cancel);
    }

    public async Task<NearbyConnection?> Connect(NearbyPhone phone, Action<byte[]> received, Action closed, CancellationToken stop)
    {
        (this.received, this.closed) = (received, closed);
        return await Tell("near connects") == "ok" ? new Connection(this) : null;
    }

    sealed class Connection(MadeUpWearer phone) : NearbyConnection
    {
        public int Mtu => 185;
        public async Task<bool> Write(byte[] frame) => await phone.Tell($"near writes {Convert.ToBase64String(frame)}") == "ok";
        public void Dispose()
        {
            (phone.received, phone.closed) = (null, null);
            MainActor.Start(() => phone.Tell("near hangs"));
        }
    }

    sealed class Ends(Action end) : IDisposable { public void Dispose() => end(); }

    public void Dispose()
    {
        if (!process.HasExited) process.Kill(entireProcessTree: true);
        process.Dispose();
    }
}

static class Frozen
{
    [DllImport("ntdll.dll")]
    internal static extern int NtSuspendProcess(nint process);
    [DllImport("ntdll.dll")]
    internal static extern int NtResumeProcess(nint process);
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
    readonly BluetoothPhones? near;

    public LogicModel Model { get; private set; }
    /// <summary>What a simulated Windows shows and sounds.</summary>
    public FakeCenter Center { get; } = new(new FakeClock(DateTimeOffset.UtcNow, steady: true));
    public FakePlayer Player { get; } = new();

    /// <param name="servers">Who answers for whom: <c>LIBRELINKUP</c> and the others of <see cref="DevOnline"/>.</param>
    public static Task Over(Dictionary<string, string> servers, Func<SourceWalk, Task> test) => MainThread.Run(() => Over(servers, null, test));

    /// <summary>The same on a UI thread that is there already.</summary>
    /// <param name="near">This PC's Bluetooth.</param>
    public static async Task Over(Dictionary<string, string> servers, BluetoothPhones? near, Func<SourceWalk, Task> test)
    {
        var walk = new SourceWalk(servers, near);
        var ended = false;
        try
        {
            await walk.Begins();
            await test(walk);
            await walk.Ends();
            ended = true;
            walk.NothingInTheClear();
        }
        finally
        {
            if (!ended) await walk.Ends();
            try { Directory.Delete(walk.folder, recursive: true); }
            // the process that has just ended may hold a file for a moment: the temporary folder is Windows' to empty
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
        }
    }

    SourceWalk(Dictionary<string, string> servers, BluetoothPhones? near)
    {
        (this.servers, this.near) = (servers, near);
        Model = Opened();
    }

    LogicModel Opened() => new(
        new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(folder)), settings,
        DevOnline.Logic(name => name == "SUKRARA_LOGIC" ? Environment.GetEnvironmentVariable("SUKRARA_TEST_LOGIC")
            : servers.GetValueOrDefault(name.Replace("SUKRARA_DEV_", "")))!,
        new AlertDelivery(Center, Player, () => PcSoundState.On, new AlertText(AppLanguage.En)))
    {
        Bluetooth = near is { } bluetooth ? () => bluetooth : null,
    };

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

    /// <summary>The password every made-up account is signed in to with, and the token of the made-up sites.</summary>
    public const string Password = "made-up-Pa55word-7431", Token = "sukrara-7431fedcba987654";

    /// <summary>Nothing that opens an account stands anywhere on the disk as it is, and the log names nobody: the password, a site's token,
    /// what CareLink gave to stay signed in, a session, a share's own key.</summary>
    void NothingInTheClear()
    {
        string[] secrets = [Password, Token, "SYNTHETIC-refresh-", "SYNTHETIC-access-", "session=", "nsec1"];
        var files = Directory.GetFiles(folder, "*", SearchOption.AllDirectories);
        Assert.Contains(files, f => new FileInfo(f).Length > 0);
        foreach (var file in files)
        {
            var bytes = File.ReadAllBytes(file).AsSpan();
            foreach (var secret in secrets)
                foreach (var way in (byte[][])[
                    Encoding.UTF8.GetBytes(secret), Encoding.Unicode.GetBytes(secret), Encoding.ASCII.GetBytes(Convert.ToBase64String(Encoding.UTF8.GetBytes(secret))[..^4])])
                    Assert.False(bytes.IndexOf(way) >= 0, $"{secret} is in {Path.GetRelativePath(folder, file)}");
            if (file.Contains($"{Path.DirectorySeparatorChar}diag", StringComparison.Ordinal))
                Assert.False(bytes.IndexOf("example.com"u8) >= 0, $"an account or a site is named in {Path.GetRelativePath(folder, file)}");
        }
    }

    /// <summary>Sukrara ends and is opened again, over what it kept.</summary>
    public async Task StartsAgain()
    {
        await Ends();
        Model = Opened();
        await Begins();
    }

    /// <summary>The PC sleeps while <paramref name="meanwhile"/> happens elsewhere: of the logic nothing runs, as Windows leaves it then.</summary>
    /// <param name="others">A made-up phone, which is a program of the same Java.</param>
    public async Task SleepsWhile(int others, Func<Task> meanwhile)
    {
        var java = Path.Combine(Path.GetFullPath(Environment.GetEnvironmentVariable("SUKRARA_TEST_LOGIC")!), "logic", "bin", "java.exe");
        using var logic = Process.GetProcessesByName("java").Single(p =>
            p.Id != others && string.Equals(p.MainModule?.FileName, java, StringComparison.OrdinalIgnoreCase));
        Model.WillSleep();
        await Task.Delay(500);
        Assert.Equal(0, Frozen.NtSuspendProcess(logic.Handle));
        try { await meanwhile(); }
        finally { Assert.Equal(0, Frozen.NtResumeProcess(logic.Handle)); }
        Model.DidWake();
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
    string Shown => $"{Model.Standing}, {Model.Link}, {Model.NearbySearch}, {Model.SourceNow}, {Model.NewestReading?.Mgdl} of {Model.NewestReading?.T:HH:mm:ss} at {DateTimeOffset.UtcNow:HH:mm:ss}, "
        + $"kept {Model.Kept.Count}\n" + string.Join("\n", Model.Sources.Concat(Model.PumpAccounts).Where(a => a.State != null))
        + $"\n{(near as MadeUpWearer)?.Last}\n{LogicsLog}";

    /// <summary>The end of what the logic wrote down: no value, name or key is in it.</summary>
    string LogicsLog
    {
        get
        {
            try
            {
                return string.Join("\n", Directory.EnumerateFiles(folder, "diag*", SearchOption.AllDirectories)
                    .Concat(Directory.EnumerateDirectories(folder, "diag", SearchOption.AllDirectories).SelectMany(Directory.EnumerateFiles))
                    .Distinct().SelectMany(f =>
                    {
                        using var file = new StreamReader(new FileStream(f, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete));
                        return file.ReadToEnd().Split('\n');
                    }).TakeLast(40));
            }
            catch (IOException e) { return e.GetType().Name; }
        }
    }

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
