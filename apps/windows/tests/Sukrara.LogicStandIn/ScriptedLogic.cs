// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Collections.Concurrent;
using System.Globalization;
using System.Text;
using System.Text.Json;
using Sukrara.App;

namespace Sukrara.LogicStandIn;

/// <summary>A logic that does what a script says, a line each, one after the other:
/// <list type="bullet">
/// <item><c>on start</c>: waits for that message of the window's.</item>
/// <item><c>say {…}</c>: sends it; <c>half {…}</c>: without its end.</item>
/// <item><c>states</c>: every state once but the plan; <c>plan 20</c>: <i>No data</i> would ring in so many minutes, <c>plan
/// never</c>; <c>readings 14</c>: so many days of them.</item>
/// <item><c>beat 0.05</c>: from here on a beat every so many seconds; <c>beat 0.05 stuck</c>: the rules don't run;
/// <c>still</c>: no more.</item>
/// <item><c>answer ok</c> / <c>answer failed refused</c> / <c>answer late 0.5</c> / <c>answer never</c>: every question from
/// here on (<c>ok</c> until then).</item>
/// <item><c>wait 0.5</c>, <c>deaf</c> (it stops reading), <c>flood 10</c> (a line of so many MB that is no message),
/// <c>die 3</c> (its exit code).</item>
/// <item><c>first 2 die 3</c>: only the first two times it is started.</item>
/// </list>
/// After the last line it goes on beating and answering until it is told to quit.</summary>
/// <param name="starts">How many times it was started, this one too.</param>
sealed class ScriptedLogic(Pipe pipe, string script, int starts = 1)
{
    /// <summary>For a person who looks at the app. It plans no <i>No data</i>: the app would leave a notice for it with
    /// Windows, which would sound on their PC long after they had ended all this.</summary>
    public const string ToLookAt = """
        on start
        say {"m":"hello","v":1,"build":"stand-in"}
        beat 5
        states
        plan never
        readings 14
        say {"m":"ready"}
        """;

    readonly BlockingCollection<ToLogic> heard = [];
    volatile string[] answers = ["ok"];
    volatile bool deaf, stuck;
    Timer? beats;
    volatile bool ready;
    readonly long began = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
    long beat;

    public int Run()
    {
        new Thread(Hear) { IsBackground = true }.Start();
        foreach (var line in script.Split('\n', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries))
            if (Do(line) is { } code) return code;
        Thread.Sleep(Timeout.Infinite);
        return 0;
    }

    static double Seconds(string text) => double.Parse(text, CultureInfo.InvariantCulture);

    /// <returns>The code to end with; null = it goes on.</returns>
    int? Do(string line)
    {
        var words = line.Split(' ', 2);
        var rest = words.ElementAtOrDefault(1) ?? "";
        switch (words[0])
        {
            case "first":
                return rest.Split(' ', 2) is [var times, var what] && starts <= Seconds(times) ? Do(what) : null;
            case "flood": pipe.Say(Encoding.UTF8.GetBytes(new string('x', (int)(Seconds(rest) * 1024 * 1024)) + "\n")); break;
            case "on":
                while (Name(heard.Take()) != rest) { }
                break;
            case "say":
                pipe.Say(Encoding.UTF8.GetBytes(rest + "\n"));
                ready |= rest.Contains("\"ready\"", StringComparison.Ordinal);
                break;
            case "half": pipe.Say(Encoding.UTF8.GetBytes(rest)); break;
            case "states":
                foreach (var state in MadeUp.States(began)) pipe.Say(state);
                break;
            case "plan":
                pipe.Say(new FromLogic.Plan(rest == "never" ? null : began + (long)(Seconds(rest) * 60)));
                break;
            case "readings":
                foreach (var some in MadeUp.Readings(began, (int)Seconds(rest))) pipe.Say(some);
                break;
            case "beat":
                stuck = rest.EndsWith("stuck", StringComparison.Ordinal);
                var every = TimeSpan.FromSeconds(Seconds(rest.Split(' ')[0]));
                beats?.Dispose();
                beats = new Timer(_ => pipe.Say(new FromLogic.Beat(
                    ready ? null : "readings", stuck ? began : began + Interlocked.Increment(ref beat))), null, every, every);
                break;
            case "still":
                beats?.Dispose();
                break;
            case "answer": answers = rest.Split(' '); break;
            case "wait": Thread.Sleep(TimeSpan.FromSeconds(Seconds(rest))); break;
            case "deaf": deaf = true; break;
            case "die": return (int)Seconds(rest);
            default: throw new FormatException($"no such line: {line}");
        }
        return null;
    }

    static string Name(ToLogic message) => JsonNamingPolicy.CamelCase.ConvertName(message.GetType().Name);

    void Hear()
    {
        foreach (var message in pipe.Heard())
        {
            heard.Add(message);
            if (message is ToLogic.Ask ask) Answer(ask);
            while (deaf) Thread.Sleep(10);
        }
        // the window is gone
        Environment.Exit(0);
    }

    void Answer(ToLogic.Ask ask)
    {
        switch (answers)
        {
            case ["never"]: return;
            case ["late", var s]: Thread.Sleep(TimeSpan.FromSeconds(Seconds(s))); break;
            case ["failed", var why]:
                pipe.Say(new FromLogic.Failed(ask.Q, why));
                return;
        }
        switch (ask)
        {
            case ToLogic.Stored:
                pipe.Answer(ask.Q, new LogicAnswer.Stored([.. MadeUp.Readings(began, 90).SelectMany(r => r.List)]));
                break;
            default: pipe.Say(new FromLogic.Ok(ask.Q)); break;
        }
        if (ask is ToLogic.Quit or ToLogic.Ends) Environment.Exit(0);
    }
}
#endif
