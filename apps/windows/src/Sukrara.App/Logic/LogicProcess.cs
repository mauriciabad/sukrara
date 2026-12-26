// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Buffers;
using System.Collections.Concurrent;
using System.Diagnostics;
using System.Text;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What starts the logic, and the folder it starts in.</summary>
sealed record LogicCommand(string Program, string Arguments, string Directory)
{
    /// <summary>THE command that starts an installed logic: Java's program and its arguments, their paths from the folder it
    /// is installed in, <c>logic</c> beside Sukrara.exe.</summary>
    internal const string Java = @"bin\java.exe";
    const string Main = @"-jar lib\logic.jar";

    /// <summary>A program that is all there is of it: a stand-in's.</summary>
    internal static LogicCommand Of(string program, string arguments = "") =>
        new(program, arguments, Path.GetDirectoryName(program)!);

    /// <summary>The logic installed with <paramref name="app"/>, Sukrara.exe's folder; null = this version has
    /// none.</summary>
    public static LogicCommand? Installed(string app)
    {
        var folder = Path.Combine(app, "logic");
        return System.IO.Directory.Exists(folder) ? new(Path.Combine(folder, Java), Main, folder) : null;
    }
}

/// <summary>One run of the logic: its process, the pipe to it and the answers it owes. Nothing here waits for it: threads of
/// its own read and write, so a logic that says nothing, too much or doesn't read holds up nobody.</summary>
sealed class LogicProcess
{
    /// <summary>Years of readings fit in one line; what is longer has no end.</summary>
    const int LongestLine = 128 * 1024 * 1024;

    static readonly Log log = new("logic");

    readonly Process process;
    readonly ProcessJob job = new();
    readonly Action<FromLogic> said;
    readonly Func<double, CancellationToken, Task> sleep;
    readonly BlockingCollection<byte[]> lines = [];
    readonly ConcurrentDictionary<int, TaskCompletionSource<FromLogic>> asked = [];
    readonly TaskCompletionSource ended = new(TaskCreationOptions.RunContinuationsAsynchronously);
    int questions, written, waiting;

    /// <summary>Starts it. Windows can take its time, so not on the UI thread.</summary>
    /// <param name="command">What to start.</param>
    /// <param name="said">Gets each message in order, on a thread of the pipe's; answers go to who asked.</param>
    /// <param name="sleep">The wait for an answer.</param>
    /// <exception cref="System.ComponentModel.Win32Exception">It isn't there, or Windows won't start it.</exception>
    public LogicProcess(LogicCommand command, Action<FromLogic> said, Func<double, CancellationToken, Task> sleep)
    {
        (this.said, this.sleep) = (said, sleep);
        process = new Process
        {
            StartInfo = new ProcessStartInfo(command.Program, command.Arguments)
            {
                WorkingDirectory = command.Directory,
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardInput = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                StandardErrorEncoding = Encoding.UTF8,
            },
        };
        try
        {
            process.Start();
            // it does nothing before its first line, which leaves after this
            if (!job.Take(process.Handle)) process.Kill();
        }
        catch
        {
            // one outside the job would outlive Sukrara
            job.End();
            job.Dispose();
            process.Dispose();
            throw;
        }
        var reader = Begin("said", () => Read(process.StandardOutput.BaseStream));
        Begin("log", CopyLog);
        Begin("told", Write);
        Begin("end", () => WaitForTheEnd(reader));
    }

    static Thread Begin(string name, Action body)
    {
        var thread = new Thread(() => body()) { IsBackground = true, Name = $"logic: {name}" };
        thread.Start();
        return thread;
    }

    /// <summary>Completes once it has ended, all of it, and everything it said was read.</summary>
    public Task Ended => ended.Task;

    /// <summary>Counts the lines it took.</summary>
    public int Written => Volatile.Read(ref written);
    /// <summary>How many it has yet to take, the one it is being given among them.</summary>
    public int Waiting => Volatile.Read(ref waiting);

    /// <summary>Ends it at once, with all it started.</summary>
    public void Kill() => job.End();

    // MARK: to it

    /// <summary>Written as soon as what was said before is. Callable from any thread.</summary>
    public void Send(ToLogic message) => Send(LogicJson.Line(message));

    internal void Send(byte[] line)
    {
        // closed: it has ended, and nobody is left to tell
        try
        {
            lines.Add(line);
            Interlocked.Increment(ref waiting);
        }
        catch (InvalidOperationException) { }
    }

    void Write()
    {
        try
        {
            var to = process.StandardInput.BaseStream;
            foreach (var line in lines.GetConsumingEnumerable())
            {
                to.Write(line);
                to.Flush();
                Interlocked.Increment(ref written);
                Interlocked.Decrement(ref waiting);
            }
        }
        // it closed its end: its process is over, or will be found silent
        catch (Exception e) when (e is IOException or ObjectDisposedException) { log.Error("it doesn't listen any more", e); }
    }

    /// <summary>Its answer: <c>Ok</c>, or <c>Failed</c> also when none came in <paramref name="within"/> s.</summary>
    public async Task<FromLogic> Ask(ToLogic.Ask question, double within)
    {
        var (q, answer) = Ask(question);
        using var enough = new CancellationTokenSource();
        if (await Task.WhenAny(answer, sleep(within, enough.Token)) == answer)
        {
            await enough.CancelAsync();
            return await answer;
        }
        asked.TryRemove(q, out _);
        log.Error($"no answer to {question.GetType().Name} in {within:0} s");
        return new FromLogic.Failed(q, NoAnswer);
    }

    /// <summary>The same for a moment in which the UI thread must stand still: Windows waits for it.</summary>
    /// <returns>Whether it answered.</returns>
    public bool AskAndWait(ToLogic.Ask question, TimeSpan within) => Ask(question).Answer.Wait(within);

    (int Q, Task<FromLogic> Answer) Ask(ToLogic.Ask question)
    {
        var q = Interlocked.Increment(ref questions);
        var answer = new TaskCompletionSource<FromLogic>(TaskCreationOptions.RunContinuationsAsynchronously);
        asked[q] = answer;
        Send(question with { Q = q });
        if (ended.Task.IsCompleted) Forget();
        return (q, answer.Task);
    }

    /// <summary>Nobody is there any more to answer.</summary>
    void Forget()
    {
        foreach (var q in asked.Keys)
            if (asked.TryRemove(q, out var answer)) answer.TrySetResult(new FromLogic.Failed(q, NotRunning));
    }

    /// <summary><see cref="FromLogic.Failed.Reason"/> when it said none itself.</summary>
    public const string NoAnswer = "no_answer", NotRunning = "not_running";

    // MARK: from it

    void Read(Stream from)
    {
        var line = new ArrayBufferWriter<byte>();
        var buffer = new byte[64 * 1024];
        try
        {
            for (int n; (n = from.Read(buffer)) > 0;)
            {
                ReadOnlySpan<byte> rest = buffer.AsSpan(0, n);
                for (int end; (end = rest.IndexOf((byte)'\n')) >= 0; rest = rest[(end + 1)..])
                {
                    line.Write(rest[..end]);
                    Take(line.WrittenSpan.ToArray());
                    line.ResetWrittenCount();
                }
                line.Write(rest);
                if (line.WrittenCount <= LongestLine) continue;
                log.Error("a line without an end");
                Kill();
                return;
            }
        }
        catch (IOException e) { log.Error("it can't be heard", e); }
        if (line.WrittenCount > 0) log.Error("it ended in the middle of a line");
    }

    void Take(byte[] line)
    {
        var read = LogicJson.Of<FromLogic>(line);
        if (read.Wrong is { } wrong)
        {
            // its name is the interface's or nobody's: never what the line holds
            log.Error($"{(LogicJson.Messages<FromLogic>().ContainsKey(read.Name ?? "") ? read.Name : "a line")}: {wrong}");
            if (read.Q is { } q) Send(new ToLogic.Failed(q, "unknown"));
            return;
        }
        var answered = read.Message switch
        {
            FromLogic.Ok ok => ok.Q,
            FromLogic.Failed { Q: { } q } => q,
            _ => (int?)null,
        };
        if (answered is not { } question) said(read.Message!);
        else if (asked.TryRemove(question, out var asker)) asker.TrySetResult(read.Message!);
        else log.Error("an answer nobody waits for any more");
    }

    /// <summary>Its error output is its log, without values or names.</summary>
    void CopyLog()
    {
        const int longest = 500;
        try
        {
            while (process.StandardError.ReadLine() is { } line)
                log.Info(line.Length > longest ? line[..longest] : line);
        }
        catch (IOException e) { log.Error("its log can't be read", e); }
    }

    void WaitForTheEnd(Thread reader)
    {
        process.WaitForExit();
        // what it started, which may hold the pipe open
        job.End();
        // its last words
        reader.Join(TimeSpan.FromSeconds(5));
        log.Info($"ended: {AppStop.ReasonOf(process.ExitCode)}");
        lines.CompleteAdding();
        ended.SetResult();
        Forget();
        // the job and the process are let go with this object: someone may be ending them right now
    }
}
