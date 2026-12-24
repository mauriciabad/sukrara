// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Brings Sukrara back when it stops by its own fault (#321, docs/FEATURES.md "When Sukrara for Mac stops"):
/// keeps what stopped it, starts the helper that outlives it (<c>Sukrara.Restart</c>, which decides by
/// <see cref="RestartRule"/>), and knows what the panel says afterwards. Made only by a launch whose plan allows
/// <see cref="Service.Restart"/>: never by a test, a snapshot or a dev build.
/// <para>The app calls <see cref="Installed"/> first thing in a launch, <see cref="Crashed"/> from WinUI's
/// <c>UnhandledException</c> (which .NET never hears of), and <see cref="Quit"/> before it ends on purpose, a sign-out
/// included.</para></summary>
sealed partial class StopKeeper : IDisposable
{
    /// <summary>The helper, beside the app's .exe.</summary>
    internal const string HelperName = "Sukrara.Restart.exe";
    /// <summary>A helper that ended while Sukrara runs is started again, never faster than this (s).</summary>
    const double HelperAgain = 60;

    static readonly Log log = new("restart");

    readonly StopFiles files;
    readonly string app;
    readonly RestartWords words;
    readonly TimeSource clock;
    readonly int mainThread = Environment.CurrentManagedThreadId;
    readonly CancellationTokenSource closed = new();
    readonly Lock gate = new();
    string about = "";
    StopNews? news;
    int inARow;
    DateTimeOffset? first;
    CrashRecord? record;
    /// <summary>The helper: its standard input takes the byte that says Sukrara is quitting.</summary>
    Process? helper;
    bool quitting;

    /// <summary><see cref="News"/> is another one.</summary>
    public event Action? Changed;

    /// <param name="directory">Where how Sukrara ended is kept (<see cref="SukraraPaths.Stops"/>).</param>
    /// <param name="app">The app's .exe.</param>
    /// <param name="words">What the helper says when it gives up.</param>
    /// <param name="clock">The time it is.</param>
    public StopKeeper(string directory, string app, RestartWords words, TimeSource? clock = null)
    {
        files = new StopFiles(directory);
        this.app = app;
        this.words = words;
        this.clock = clock ?? new SystemClock();
    }

    /// <summary>First thing in a launch, on the UI thread, so that whatever fails after it is recorded and
    /// mended.</summary>
    public void Start(string about)
    {
        this.about = about;
        files.Prepare();
        var stop = files.TakeStop();
        if (stop is { Restarts: true }) (inARow, first) = (stop.InARow, stop.First);
        StartHelper();
        // before Listen, which empties the file the last run wrote
        files.Collect(stop, about);
        if (StopNews.After(stop, clock.Now, SignedIn()) is { } fresh) files.Save(fresh);
        news = files.News;
        Listen();
    }

    /// <summary>What the panel says about the last stop at <paramref name="now"/>; null = nothing.</summary>
    public StopNews? News(DateTimeOffset now) => news is { } n && n.IsNews(now) ? n : null;

    /// <summary>The person has read it.</summary>
    public void CloseNews()
    {
        news = null;
        files.Save((StopNews?)null);
        Changed?.Invoke();
    }

    /// <summary>Sukrara is quitting: whatever happens from now on, it stays closed.</summary>
    public void Quit()
    {
        lock (gate)
        {
            quitting = true;
            closed.Cancel();
            if (helper == null) return;
            StoreFiles.Attempt("the restart helper didn't hear the quit", () =>
            {
                helper.StandardInput.BaseStream.WriteByte(RestartOrder.Quitting);
                helper.StandardInput.BaseStream.Flush();
            });
        }
    }

    /// <summary><see cref="Quit"/> was called: the helper has been told.</summary>
    internal bool Quitting { get { lock (gate) return quitting; } }

    /// <summary>The installed app's, started. <paramref name="version"/>: <see cref="AppBuild.Report"/>.</summary>
    public static StopKeeper Installed(SukraraPaths paths, string version)
    {
        var keeper = new StopKeeper(paths.Stops, Environment.ProcessPath!, StopText.GaveUp);
        keeper.Start(About(version));
        // An installer that closed Sukrara opens it again when it is done: only Windows knows when that is, and the
        // helper may run from what is being replaced. Not after a crash (the helper's), a hang (the person's to end:
        // SingleInstance), nor when the PC starts (LoginItem's): two would open.
        if (RegisterApplicationRestart(0, NotAfterACrash | NotAfterAHang | NotAfterAReboot) is not 0 and var refused)
            log.Error($"an installer that closes Sukrara won't open it again (0x{refused:X8})");
        return keeper;
    }

#if DEBUG
    /// <summary>A panel with <paramref name="news"/>, for snapshots and tests: starts nothing.</summary>
    public static StopKeeper Showing(StopNews news, string directory) =>
        new(directory, "", StopText.GaveUp) { news = news };
#endif

    public void Dispose()
    {
        AppDomain.CurrentDomain.UnhandledException -= Unhandled;
        TaskScheduler.UnobservedTaskException -= Unobserved;
        record?.Dispose();
        lock (gate)
        {
            helper?.Dispose();
            helper = null;
        }
        closed.Dispose();
    }

    // MARK: The crash record

    void Listen()
    {
        // Windows' own message about a program that stopped would hold the dead app until someone clicks it away
        Marshal.ThrowExceptionForHR(WerSetFlags(NoUI));
        if (!StoreFiles.Attempt("no crash record", () => record = new CrashRecord(files.Raw, about, clock))) return;
        AppDomain.CurrentDomain.UnhandledException += Unhandled;
        TaskScheduler.UnobservedTaskException += Unobserved;
    }

    void Unhandled(object sender, UnhandledExceptionEventArgs e)
    {
        if (e.ExceptionObject is Exception error) Crashed(error);
    }

    /// <summary>An error that ends Sukrara: written down now, before the process goes.</summary>
    public void Crashed(Exception error) =>
        record?.Write(error, onMainThread: Environment.CurrentManagedThreadId == mainThread);

    /// <summary>Work nobody waited for failed. Sukrara goes on, and the error is kept: what it was doing isn't being
    /// done.</summary>
    void Unobserved(object? sender, UnobservedTaskExceptionEventArgs e)
    {
        var (error, at) = ((Exception)e.Exception, clock.Now);
        // told on the thread that frees memory, which must not wait for a disk
        ThreadPool.QueueUserWorkItem(_ =>
        {
            log.Error("work nobody waited for failed", error);
            files.Survive(error, at, about);
        });
    }

    /// <summary>What a report may say about this Sukrara and this PC.</summary>
    static string About(string version) =>
        $"app: {version}\npc: {RuntimeInformation.OSArchitecture}, {RuntimeInformation.OSDescription}\n";

    // MARK: The helper

    void StartHelper()
    {
        using var me = Process.GetCurrentProcess();
        var order = new RestartOrder(me.Id, me.StartTime, app, files.Directory, inARow, first, words);
        var folder = Path.GetDirectoryName(app)!;
        var start = new ProcessStartInfo(Path.Combine(folder, HelperName), [Coding.Encode(order)])
        {
            UseShellExecute = false,
            RedirectStandardInput = true,
            WorkingDirectory = folder,
        };
        var process = new Process { StartInfo = start, EnableRaisingEvents = true };
        process.Exited += (_, _) => HelperEnded(process);
        lock (gate)
        {
            if (quitting) return;
            try
            {
                process.Start();
                helper = process;
            }
            catch (Win32Exception e)
            {
                process.Dispose();
                log.Error("no restart helper: Sukrara won't start again by itself after a crash", e);
            }
        }
    }

    void HelperEnded(Process ended)
    {
        lock (gate)
        {
            if (quitting || helper != ended) return;
            helper = null;
        }
        ended.Dispose();
        log.Error("the restart helper ended, starting it again in a minute");
        _ = Again();

        async Task Again()
        {
            try { await Sleep.For(HelperAgain, closed.Token).ConfigureAwait(false); }
            catch (OperationCanceledException) { return; }
            StartHelper();
        }
    }

    // MARK: The PC

    /// <summary>When the person signed in to Windows: every sign-out and shutdown is before it (the time the PC started
    /// isn't: Windows' fast start carries it over a shutdown). null = Windows doesn't say.</summary>
    internal static DateTimeOffset? SignedIn()
    {
        if (!WTSQuerySessionInformationW(0, CurrentSession, SessionInfo, out var at, out _)) return null;
        try
        {
            var ticks = Marshal.PtrToStructure<WTSINFOW>(at).LogonTime;
            return ticks > 0 ? DateTimeOffset.FromFileTime(ticks) : null;
        }
        finally { WTSFreeMemory(at); }
    }

    const int CurrentSession = -1, SessionInfo = 24;
    const uint NoUI = 0x20;
    const uint NotAfterACrash = 1, NotAfterAHang = 2, NotAfterAReboot = 8;

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct WTSINFOW
    {
        public int State, SessionId, IncomingBytes, OutgoingBytes, IncomingFrames, OutgoingFrames,
            IncomingCompressedBytes, OutgoingCompressedBytes;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string WinStationName;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 17)] public string Domain;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 21)] public string UserName;
        public long ConnectTime, DisconnectTime, LastInputTime, LogonTime, CurrentTime;
    }

    [LibraryImport("wtsapi32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool WTSQuerySessionInformationW(nint server, int session, int what, out nint data, out int size);

    [LibraryImport("wtsapi32")]
    private static partial void WTSFreeMemory(nint memory);

    [LibraryImport("kernel32")]
    private static partial int WerSetFlags(uint flags);

    [LibraryImport("kernel32")]
    private static partial int RegisterApplicationRestart(nint arguments, uint flags);
}
