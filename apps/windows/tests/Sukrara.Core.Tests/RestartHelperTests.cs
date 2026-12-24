// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Diagnostics;
using System.Globalization;

namespace Sukrara.Core.Tests;

/// <summary>The real helper (<c>Sukrara.Restart.exe</c>) over a stand-in for Sukrara (<c>tests/Sukrara.StandIn</c>): a
/// mistake here leaves someone without alerts, or opens Sukrara twice. When it gives up it asks with a dialog, which no
/// test shows: <see cref="RestartTests"/> has that rule.</summary>
public sealed class RestartHelperTests : IDisposable
{
    readonly StopFiles files = new(Path.Combine(Path.GetTempPath(), "sukrara-helper-" + Guid.NewGuid().ToString("N")));
    readonly List<Process> started = [];

    public RestartHelperTests() => files.Prepare();

    public void Dispose()
    {
        foreach (var p in started)
        {
            if (!p.HasExited) p.Kill(entireProcessTree: true);
            p.WaitForExit();
            p.Dispose();
        }
        Directory.Delete(files.Directory, recursive: true);
    }

    /// <summary>A program of this build: every project's output is beside this one's
    /// (<c>bin/&lt;project&gt;/debug…</c>). </summary>
    static string Program(string project)
    {
        var mine = new DirectoryInfo(Path.TrimEndingDirectorySeparator(AppContext.BaseDirectory));
        return Directory.GetDirectories(Path.Combine(mine.Parent!.Parent!.FullName, project), mine.Name + "*")
            .Select(d => Path.Combine(d, project + ".exe")).Where(File.Exists).MaxBy(File.GetLastWriteTimeUtc)
            ?? throw new FileNotFoundException($"{project} isn't built: its line in Sukrara.Core.Tests.csproj builds it");
    }

    Process Start(string program, string argument)
    {
        var start = new ProcessStartInfo(program, [argument])
        {
            UseShellExecute = false,
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
        };
        start.Environment["SUKRARA_STANDIN_STOPS"] = files.Directory;
        // a program that can't start says so in an exit code, not in a window
        start.Environment["DOTNET_DISABLE_GUI_ERRORS"] = "1";
        var process = Process.Start(start)!;
        started.Add(process);
        return process;
    }

    static readonly RestartWords words = new("t", "t", "t", "t", "Open Sukrara", "Close");

    static CancellationToken InAMinute => new CancellationTokenSource(TimeSpan.FromMinutes(1)).Token;

    /// <summary>Sukrara and its helper, which already watches it.</summary>
    async Task<(Process App, Process Helper)> Running(int inARow = 0)
    {
        var app = Start(Program("Sukrara.StandIn"), "run");
        var order = new RestartOrder(
            app.Id, app.StartTime, Program("Sukrara.StandIn"), files.Directory, inARow, inARow > 0 ? app.StartTime : null, words);
        var helper = Start(Program("Sukrara.Restart"), Coding.Encode(order));
        Assert.Equal(RestartOrder.Watching, await helper.StandardOutput.ReadLineAsync(InAMinute));
        return (app, helper);
    }

    static void EndWith(Process app, int code) => app.StandardInput.WriteLine(code.ToString(CultureInfo.InvariantCulture));

    /// <summary>The helper's end, its pipe from the app closed as Windows closes it with the app.</summary>
    static async Task<int> Ended(Process helper)
    {
        helper.StandardInput.Close();
        await helper.WaitForExitAsync(InAMinute);
        return helper.ExitCode;
    }

    /// <summary>Each time Sukrara was opened again: when, and the stop it took.</summary>
    List<(DateTimeOffset At, AppStop? Stop)> Opened =>
        File.Exists(Path.Combine(files.Directory, "opened.txt"))
            ? [.. File.ReadAllLines(Path.Combine(files.Directory, "opened.txt")).Select(l => l.Split(' ', 2)).Select(l => (
                DateTimeOffset.Parse(l[0], CultureInfo.InvariantCulture), Coding.Decode<AppStop>(l[1])))]
            : [];

    string StopFile => Path.Combine(files.Directory, "stop.json");
    bool HasStop => File.Exists(StopFile);

    [Theory]
    [InlineData(0)]
    [InlineData(unchecked((int)0xc0000005))] // a crash while it was quitting is part of quitting
    public async Task AQuitStaysClosed(int code)
    {
        var (app, helper) = await Running();
        SayQuit(helper);
        EndWith(app, code);
        Assert.Equal(0, await Ended(helper));
        Assert.Empty(Opened);
        Assert.False(HasStop);
    }

    /// <summary>A sign-out or a shutdown that doesn't wait: Sukrara said it was quitting, and Windows ends it before it
    /// is done. Neither opened again nor told of at the next start.</summary>
    [Fact]
    public async Task AQuitWindowsCutsShortStaysClosed()
    {
        var (app, helper) = await Running();
        SayQuit(helper);
        app.Kill();
        Assert.Equal(0, await Ended(helper));
        Assert.Empty(Opened);
        Assert.False(HasStop);
    }

    /// <summary>At an update Sukrara's last act is to wait for its helper, which runs from the folder that is replaced:
    /// the helper goes first, or the two wait for each other and nobody is alerted meanwhile.</summary>
    [Fact]
    public async Task ToldOfTheQuitTheHelperEndsBeforeSukrara()
    {
        var (app, helper) = await Running();
        SayQuit(helper);
        app.StandardInput.WriteLine($"after {helper.Id.ToString(CultureInfo.InvariantCulture)}");
        // the pipe stays open, as the running app's does
        using var soon = new CancellationTokenSource(TimeSpan.FromSeconds(10));
        await app.WaitForExitAsync(soon.Token);
        Assert.True(helper.HasExited);
        Assert.Equal((0, 0), (app.ExitCode, helper.ExitCode));
        Assert.Empty(Opened);
        Assert.False(HasStop);
    }

    /// <summary>What <c>StopKeeper.Quit</c> tells the helper.</summary>
    static void SayQuit(Process helper)
    {
        helper.StandardInput.BaseStream.WriteByte(RestartOrder.Quitting);
        helper.StandardInput.BaseStream.Flush();
    }

    [Theory]
    [InlineData(unchecked((int)0xc0000005), "exit 0xc0000005 (access violation)")]
    [InlineData(unchecked((int)0xe0434352), "exit 0xe0434352 (.NET error)")]
    public async Task AFaultIsOpenedAgainOnceAfterASecond(int code, string reason)
    {
        var (app, helper) = await Running();
        EndWith(app, code);
        Assert.Equal(0, await Ended(helper));
        var (at, stop) = Assert.Single(Opened);
        Assert.Equal((1, true, reason), (stop!.InARow, stop.Restarts, stop.Reason));
        Assert.Equal(stop.At, stop.First);
        Assert.InRange(at - stop.At, TimeSpan.FromSeconds(1), TimeSpan.FromSeconds(30));
        Assert.False(HasStop);
    }

    /// <summary>Ended from outside (here .NET's <c>Kill</c>): someone wanted it closed. The next start knows of
    /// it.</summary>
    [Fact]
    public async Task EndedFromOutsideStaysClosed()
    {
        var (app, helper) = await Running();
        app.Kill();
        Assert.Equal(0, await Ended(helper));
        Assert.Empty(Opened);
        var stop = files.TakeStop();
        Assert.Equal((0, false, "exit 0xffffffff"), (stop!.InARow, stop.Restarts, stop.Reason));
    }

    /// <summary>The same code, but it had written down a crash: a fault that something else finished off.</summary>
    [Fact]
    public async Task ACrashWrittenDownIsAFaultWhateverEndedIt()
    {
        var (app, helper) = await Running();
        using (var record = new CrashRecord(files.Raw, "")) record.Write(new InvalidOperationException(), onMainThread: true);
        app.Kill();
        Assert.Equal(0, await Ended(helper));
        Assert.Single(Opened);
    }

    /// <summary>The person opens Sukrara during the wait: the helper doesn't open another.</summary>
    [Fact]
    public async Task OpenedMeanwhileItIsNotOpenedTwice()
    {
        var (app, helper) = await Running(inARow: 1);
        EndWith(app, 3);
        helper.StandardInput.Close();
        AppStop? stop;
        while ((stop = files.TakeStop()) == null) await Task.Delay(50, InAMinute);
        Assert.Equal((2, true), (stop.InARow, stop.Restarts));
        Assert.Equal(0, await Ended(helper));
        Assert.Empty(Opened);
    }

    /// <summary>A virus scanner looks at the stop just written: that is no Sukrara opened by the person.</summary>
    [Fact]
    public async Task AStopNobodyCanReadIsNoOpenSukrara()
    {
        var (app, helper) = await Running(inARow: 1);
        EndWith(app, 3);
        helper.StandardInput.Close();
        FileStream? scanner = null;
        while (scanner == null)
            try { scanner = new(StopFile, FileMode.Open, FileAccess.Read, FileShare.None); }
            catch (IOException) { await Task.Delay(10, InAMinute); }
        // much longer than any file is waited for, and well within the ten seconds before the second start
        using (scanner) await Task.Delay(3000, InAMinute);
        Assert.Equal(0, await Ended(helper));
        Assert.Equal(2, Assert.Single(Opened).Stop?.InARow);
    }

    [Theory]
    [InlineData("")]
    [InlineData("{}")]
    public async Task WithoutItsOrderItEnds(string order) =>
        Assert.Equal(2, await Ended(Start(Program("Sukrara.Restart"), order)));

    /// <summary>The helper tells its app by the very tick it started: rounded anywhere, a healthy Sukrara would look
    /// gone, and a second one would be opened beside it.</summary>
    [Fact]
    public void AnOrderKeepsTheTickTheAppStarted()
    {
        using var me = Process.GetCurrentProcess();
        DateTimeOffset[] times =
        [
            me.StartTime, DateTimeOffset.UnixEpoch.AddTicks(1), new(2026, 12, 24, 16, 59, 59, new TimeSpan(5, 45, 0)),
            .. Enumerable.Range(0, 1000).Select(i => new DateTimeOffset(me.StartTime).AddTicks(i * 7_654_321L)),
        ];
        foreach (var t in times)
        {
            var order = new RestartOrder(1, t, @"C:\Programas\Ñu ""x""\Sukrara.exe", @"C:\a b\", 2, t, words);
            var back = Coding.Decode<RestartOrder>(Coding.Encode(order));
            Assert.Equal(order, back);
            Assert.Equal(t.UtcTicks, back!.Started.UtcTicks);
        }
        Assert.True(me.StartTime == Coding.Decode<RestartOrder>(Coding.Encode(
            new RestartOrder(1, me.StartTime, "", "", 0, null, words)))!.Started);
    }
}
