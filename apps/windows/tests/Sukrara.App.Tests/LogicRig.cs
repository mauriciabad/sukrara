// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Diagnostics;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Time that passes only when a test says so: the clock, and every wait over it. It passes on the test's UI thread;
/// a wait may be called off on any.</summary>
sealed class ToldTime
{
    readonly Lock gate = new();
    readonly List<(double Seconds, double Over, TaskCompletionSource Wait)> waits = [];

    public FakeClock Clock { get; } = new(steady: true);

    /// <summary>How long each wait that isn't over was to be.</summary>
    public ValueList<double> Pending { get { lock (gate) return [.. waits.Select(w => w.Seconds)]; } }

    public Task Sleep(double seconds, CancellationToken stop)
    {
        // completed on the UI thread, so whoever waited goes on before Pass does
        var wait = new TaskCompletionSource();
        lock (gate) waits.Add((seconds, Clock.Monotonic!.Value + seconds, wait));
        stop.Register(() =>
        {
            lock (gate) waits.RemoveAll(w => w.Wait == wait);
            wait.TrySetCanceled(stop);
        });
        return wait.Task;
    }

    /// <summary>So many seconds pass, one by one.</summary>
    public void Pass(double seconds)
    {
        for (var s = 0.0; s < seconds; s++)
        {
            Clock.Advance(Math.Min(1, seconds - s));
            List<TaskCompletionSource> over;
            lock (gate)
            {
                over = [.. waits.Where(w => w.Over <= Clock.Monotonic).Select(w => w.Wait)];
                waits.RemoveAll(w => over.Contains(w.Wait));
            }
            foreach (var wait in over) wait.TrySetResult();
        }
    }
}

/// <summary>Sukrara over a stand-in for its logic (<c>tests/Sukrara.LogicStandIn</c>), a real program at the other end of a
/// real pipe, with a simulated Windows for the notifications and the sounds. On a <see cref="MainThread"/>.</summary>
sealed class LogicRig
{
    public static string Program => Built.Program("Sukrara.LogicStandIn");

    /// <summary>What a logic that works does first.</summary>
    public const string Works = """
        on start
        say {"m":"hello","v":1,"build":"test"}
        beat 0.02
        states
        plan 20
        readings 1
        say {"m":"ready"}
        """;

    readonly string folder = Directory.CreateTempSubdirectory("sukrara-logic-").FullName;
    readonly string script;
    readonly string? program;

    public ToldTime Time { get; } = new();
    public FakeClock Clock => Time.Clock;
    public FakeCenter Center { get; }
    public FakePlayer Player { get; } = new();
    public PcSoundState Sound { get; set; } = PcSoundState.On;
    public TimeZoneInfo Zone { get; set; } = TimeZoneInfo.Utc;
    public InMemorySettingsStore Settings { get; } = new();
    public LogicModel Model { get; private set; }
    public NotificationResponder Answers { get; } = new();
    public FakeBluetooth Bluetooth { get; } = new();

    /// <summary>Runs <paramref name="test"/> over a model whose logic plays <paramref name="script"/>, and ends all of
    /// it.</summary>
    public static Task Run(string script, Func<LogicRig, Task> test, string? program = null) => MainThread.Run(async () =>
    {
        var rig = new LogicRig(script, program);
        var failed = true;
        try
        {
            rig.Model.Run();
            await test(rig);
            failed = false;
        }
        finally { await rig.End(failed); }
    });

    LogicRig(string lines, string? program)
    {
        this.program = program;
        Center = new FakeCenter(Clock);
        script = Path.Combine(folder, "script.txt");
        File.WriteAllText(script, lines);
        // the stand-in lives in real time: so do its readings
        Clock.SetForward((DateTimeOffset.UtcNow - Clock.Now).TotalSeconds);
        Model = Opened(program);
    }

    LogicModel Opened(string? program)
    {
        var model = new LogicModel(
            new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(folder)), Settings,
            LogicCommand.Of(program ?? Program, $"\"{script}\""),
            new AlertDelivery(Center, Player, () => Sound, new AlertText(AppLanguage.En)), Clock, Time.Sleep,
            () => Zone, (_, body) => body())
        {
            Bluetooth = () => Bluetooth,
        };
        model.Hear(Answers);
        return model;
    }

    /// <summary>The PC was started again, over what the disk and Windows still have.</summary>
    /// <param name="with">The logic's program now; null = the same.</param>
    public async Task ThePCStartsAgain(string? with = null)
    {
        Model.SessionEnds();
        await Until(() => !Started.Any(Runs));
        Player.Going.Clear();
        Model = Opened(with ?? program);
        Model.Run();
    }

    /// <summary>The programs started so far, by their process's id.</summary>
    public int[] Started
    {
        get
        {
            if (!File.Exists(script + ".starts")) return [];
            using var file = new FileStream(script + ".starts", FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
            // the last line may be half written
            return [.. new StreamReader(file).ReadToEnd().Split('\n')[..^1].Select(int.Parse)];
        }
    }

    public static bool Runs(int id)
    {
        try
        {
            using var process = Process.GetProcessById(id);
            return !process.HasExited;
        }
        catch (ArgumentException) { return false; }
    }

    /// <summary>As <see cref="MainThread.Until(Func{bool})"/>, but for programs that start while others are being
    /// built.</summary>
    static async Task Until(Func<bool> condition)
    {
        for (var i = 0; i < 2 && !condition(); i++) await MainThread.Until(condition);
    }

    public Task IsReady() => Is(LogicStanding.Ready);

    public async Task Is(LogicStanding standing)
    {
        await Until(() => Model.Standing == standing);
        Assert.Equal(standing, Model.Standing);
    }

    /// <summary>It was started so many times.</summary>
    public async Task WasStarted(int times)
    {
        await Until(() => Started.Length >= times);
        Assert.Equal(times, Started.Length);
    }

    /// <summary>It said this (<c>say {"m":"damaged"…}</c>), so all before it was said too.</summary>
    public async Task Said()
    {
        await Until(() => Model.Damaged != null);
        Assert.NotNull(Model.Damaged);
        Model.CloseDamaged();
    }

    public const string Marks = "\nsay {\"m\":\"damaged\",\"what\":\"readings\"}\n";

    /// <summary>So many seconds pass, in which the logic goes on beating.</summary>
    public async Task PassBeating(double seconds)
    {
        for (var s = 0.0; s < seconds; s += 5)
        {
            var before = Model.Beats;
            Time.Pass(Math.Min(5, seconds - s));
            await Until(() => Model.Beats > before);
        }
    }

    /// <summary>Time passes until it is so.</summary>
    /// <param name="real">What each second of it takes at most (ms): long where a program still has to start.</param>
    /// <returns>For how long (s).</returns>
    public async Task<int> PassUntil(LogicStanding standing, int real = 10)
    {
        var passed = 0;
        for (; passed < 1000 && Model.Standing != standing; passed++)
        {
            Time.Pass(1);
            for (var i = 0; i < real && Model.Standing != standing; i += 10) await Task.Delay(10);
        }
        Assert.Equal(standing, Model.Standing);
        return passed;
    }

    /// <summary>Nothing it started stays, whatever became of the test: why that <paramref name="failed"/> comes
    /// first.</summary>
    async Task End(bool failed)
    {
        Model.SessionEnds();
        // also one that was being started
        await Until(() => !Started.Any(Runs));
        if (!failed) Assert.DoesNotContain(Started, Runs);
        Directory.Delete(folder, recursive: true);
    }
}
#endif
