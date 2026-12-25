// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>How the logic is, for the person: only a <see cref="Ready"/> one alerts.</summary>
enum LogicStanding
{
    /// <summary>The start's first <see cref="LogicGuard.SlowAfter"/> s.</summary>
    Starting,
    /// <summary>It still starts.</summary>
    Slow,
    Ready,
    /// <summary>It ended or hung, and is being started again.</summary>
    Stopped,
    /// <summary>Its program isn't there, or Windows won't start it; tried again too.</summary>
    Missing,
    /// <summary>It is of another version than this app: a broken installation, which trying again doesn't mend.</summary>
    OtherVersion,
}

/// <summary>Starts the logic, watches it and starts it again (docs/67 "When one of them dies"). Used on the UI thread; what
/// waits for the logic is on threads of the pipe's (<see cref="LogicProcess"/>).</summary>
/// <param name="command">What to start.</param>
/// <param name="clock">Its clock that never jumps counts every limit.</param>
/// <param name="sleep">The waits.</param>
sealed class LogicGuard(LogicCommand command, TimeSource clock, Func<double, CancellationToken, Task> sleep)
{
    /// <summary>The limits (s): the first line, the next beat, the start, the rules' last run.</summary>
    internal const double HelloWithin = 10, BeatWithin = 15, ReadyWithin = 120, RulesWithin = 90;
    /// <summary>From then on (s) the person hears that nobody alerts yet.</summary>
    internal const double SlowAfter = 20;
    /// <summary>So many failures within so long (s), and Sukrara rings itself.</summary>
    internal const int Often = 3;
    internal const double OftenWithin = 600;
    /// <summary>With more lines than this to read, it doesn't read any more.</summary>
    const int MostLines = 1000;
    /// <summary>How often (s) it is looked at. The time before a look counts <see cref="MostAwake"/> at most: when this
    /// process stood still too (the PC slept, or Windows paused its programs), it was nobody's silence.</summary>
    internal const double Look = 1;
    const double MostAwake = 2;

    static readonly Log log = new("logic");

    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
    /// <summary>When it failed, by the clock that never jumps.</summary>
    readonly List<double> failures = [];
    MainTask? watching;
    LogicProcess? running;
    /// <summary>How many times in a row it has stopped.</summary>
    int inARow;
    /// <summary>Sukrara rang, and no run has worked for long since.</summary>
    bool alarmed;

    // of the run that goes on
    bool greeted, otherVersion;
    long? ran;
    /// <summary>For how long (s) it hasn't beaten, and <see cref="ran"/> has been the same.</summary>
    double silent, rulesStill;

    /// <summary>What a run begins with.</summary>
    public required Func<ToLogic.Start> Begin { get; init; }
    /// <summary>A message of the run that goes on.</summary>
    public required Action<FromLogic> Said { get; init; }
    /// <summary>Nobody has been alerting for a while, and the person must know: once a series of failures, not at each try
    /// of it.</summary>
    public required Action Alarm { get; init; }
    /// <summary><see cref="Standing"/> is another one.</summary>
    public required Action Changed { get; init; }

    public LogicStanding Standing
    {
        get;
        private set
        {
            if (field == value) return;
            field = value;
            Changed();
        }
    }

    /// <summary>How often it has beaten in all.</summary>
    internal int Beats { get; private set; }

    /// <summary>The time (s) that a clock change doesn't move.</summary>
    internal double Steady => clock.Monotonic ?? clock.Now.TimeIntervalSince1970;

    // MARK: to it

    /// <summary>Its answer; <c>Failed</c> at once while it isn't running.</summary>
    public Task<FromLogic> Ask(ToLogic.Ask question, double within) => running?.Ask(question, within)
        ?? Task.FromResult<FromLogic>(new FromLogic.Failed(null, LogicProcess.NotRunning));

    /// <summary><see cref="LogicProcess.AskAndWait"/>; true also when there is nobody to ask.</summary>
    public bool AskAndWait(ToLogic.Ask question, TimeSpan within) => running?.AskAndWait(question, within) ?? true;

    public void Send(ToLogic message) => running?.Send(message);

    // MARK: start and stop

    /// <summary>From here on it runs, and is started again whenever it stops.</summary>
    public void Start() => watching ??= MainActor.Start(Watch);

    /// <summary>The person quits: once it says that it saved, or after <paramref name="within"/> s, it is ended.</summary>
    public async Task Stop(double within)
    {
        // before the watch goes, which lets go of it at once
        var last = running;
        watching?.Cancel();
        if (last is null) return;
        await last.Ask(new ToLogic.Quit(), within);
        last.Kill();
        await last.Ended;
    }

    /// <summary>Windows ends the session: the same, all of it before this returns.</summary>
    public void EndNow(TimeSpan within)
    {
        // before the watch goes, which lets go of it at once
        var last = running;
        watching?.Cancel();
        if (last is null) return;
        last.AskAndWait(new ToLogic.Ends(), within);
        last.Kill();
    }

    /// <summary>Ends it at once: it is started again like one that ended by itself.</summary>
    internal void Kill() => running?.Kill();

    // MARK: watching

    async Task Watch(CancellationToken stop)
    {
        while (true)
        {
            var began = Steady;
            var trouble = await Run(stop);
            // a run that worked for long: what stopped it is a new problem
            if (Steady - began >= RestartRule.Worked) (inARow, alarmed) = (0, false);
            inARow++;
            failures.Add(Steady);
            failures.RemoveAll(t => Steady - t > OftenWithin);
            log.Error($"it isn't running ({trouble}), {inARow} in a row");
            Standing = trouble;
            if (!alarmed && (failures.Count >= Often || trouble == LogicStanding.OtherVersion))
            {
                alarmed = true;
                Alarm();
            }
            if (trouble == LogicStanding.OtherVersion) return;
            await sleep(RestartRule.Waits[Math.Min(inARow, RestartRule.Waits.Count) - 1], stop);
        }
    }

    /// <summary>One run, from its start to its end.</summary>
    /// <returns>Why there is none any more.</returns>
    async Task<LogicStanding> Run(CancellationToken stop)
    {
        (greeted, otherVersion, ran, silent, rulesStill) = (false, false, null, 0, 0);
        LogicProcess? run = null;
        void Tell(FromLogic message) => ui.Post(_ => { if (run != null && running == run) Hear(message); }, null);
        try
        {
            // whatever guards the PC may look at the program for long first
            var starting = Task.Run(() => new LogicProcess(command, Tell, sleep), CancellationToken.None);
            if (await Task.WhenAny(starting, sleep(SlowAfter, CancellationToken.None)) != starting)
            {
                if (Standing == LogicStanding.Starting) Standing = LogicStanding.Slow;
                if (await Task.WhenAny(starting, sleep(ReadyWithin - SlowAfter, CancellationToken.None)) != starting)
                {
                    log.Error("it can't be started: Windows doesn't answer");
                    // one that comes after all is nobody's
                    _ = starting.ContinueWith(
                        late => late.Result.Kill(), CancellationToken.None, TaskContinuationOptions.OnlyOnRanToCompletion,
                        TaskScheduler.Default);
                    return LogicStanding.Stopped;
                }
            }
            run = await starting;
        }
        catch (Exception e) when (e is Win32Exception or IOException or InvalidOperationException)
        {
            log.Error("it can't be started", e);
            return LogicStanding.Missing;
        }
        if (stop.IsCancellationRequested) run.Kill();
        stop.ThrowIfCancellationRequested();
        running = run;
        try
        {
            run.Send(Begin());
            if (await WatchOver(run, stop) is { } hung) log.Error($"it hangs: {hung}");
            run.Kill();
            await run.Ended;
        }
        finally { running = null; }
        return otherVersion ? LogicStanding.OtherVersion : LogicStanding.Stopped;
    }

    /// <summary>Until it ends (null), or must be ended and why.</summary>
    async Task<string?> WatchOver(LogicProcess run, CancellationToken stop)
    {
        var (looked, age, stuck, written) = (Steady, 0.0, 0.0, run.Written);
        while (true)
        {
            await Task.WhenAny(run.Ended, sleep(Look, stop));
            stop.ThrowIfCancellationRequested();
            if (run.Ended.IsCompleted) return null;
            if (otherVersion) return "another version";
            var awake = Math.Clamp(Steady - looked, 0, MostAwake);
            looked = Steady;
            age += awake;
            silent += awake;
            rulesStill += awake;
            stuck = run.Waiting > 0 && written == run.Written ? stuck + awake : 0;
            written = run.Written;
            if (!greeted && age >= HelloWithin) return "no hello";
            if (silent >= BeatWithin) return "no beat";
            if (stuck >= BeatWithin || run.Waiting > MostLines) return "it doesn't read";
            if (Standing == LogicStanding.Ready)
            {
                if (rulesStill >= RulesWithin) return "its alert rules don't run";
                continue;
            }
            if (age >= ReadyWithin) return "it doesn't get ready";
            if (age >= SlowAfter && Standing == LogicStanding.Starting) Standing = LogicStanding.Slow;
        }
    }

    void Hear(FromLogic message)
    {
        switch (message)
        {
            case FromLogic.Hello hello:
                (greeted, silent, otherVersion) = (true, 0, hello.V != LogicJson.Version);
                log.Info($"hello: version {hello.V}, build {hello.Build}");
                break;
            // of one that didn't say who it is, or is another version, nothing is believed
            case var _ when !greeted || otherVersion: break;
            case FromLogic.Beat beat:
                if (beat.Ran != ran) rulesStill = 0;
                (ran, silent) = (beat.Ran, 0);
                Beats++;
                break;
            case FromLogic.Ready:
                (silent, rulesStill) = (0, 0);
                Said(message);
                Standing = LogicStanding.Ready;
                break;
            default: Said(message); break;
        }
    }
}
