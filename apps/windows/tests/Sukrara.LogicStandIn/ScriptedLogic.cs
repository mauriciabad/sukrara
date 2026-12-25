// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Collections.Concurrent;
using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using Sukrara.App;

namespace Sukrara.LogicStandIn;

/// <summary>A logic that does what a script says, a line each, one after the other:
/// <list type="bullet">
/// <item><c>on start</c>: waits for that message of the window's; <c>on choose {"same":true}</c>: for one with these
/// fields.</item>
/// <item><c>say {…}</c>: sends it; <c>half {…}</c>: without its end.</item>
/// <item><c>states</c>: every state once but the plan; <c>plan 20</c>: <i>No data</i> would ring in so many minutes, <c>plan
/// never</c>; <c>readings 14</c>: so many days of them.</item>
/// <item><c>follow requested</c>, <c>declined</c>, <c>inviteUsed</c>, <c>inviteExpired</c>, <c>notFollowing</c>: the made-up
/// wearer's link says so, and nothing else changes; <c>follow following</c>: only then she becomes the source, once, with a
/// history of her own (docs/67 "The source while a follow waits").</item>
/// <item><c>beat 0.05</c>: from here on a beat every so many seconds; <c>beat 0.05 stuck</c>: the rules don't run;
/// <c>still</c>: no more.</item>
/// <item><c>answer ok</c> / <c>answer failed refused</c> / <c>answer late 0.5</c> / <c>answer never</c>: every question from
/// here on (<c>ok</c> until then).</item>
/// <item><c>reply invite {…}</c>: the questions of that name, answered <c>ok</c> with these fields; <c>refuse join
/// expired</c>: answered <c>failed</c>. The last one of a name holds, before <c>answer</c>.</item>
/// <item><c>wait 0.5</c>, <c>deaf</c> (it stops reading), <c>flood 10</c> (a line of so many MB that is no message),
/// <c>die 3</c> (its exit code).</item>
/// <item><c>first 2 die 3</c>: only the first two times it is started.</item>
/// </list>
/// It answers <c>failed</c>, <c>changed</c>, before anything else, whatever a person said of another history than the last one it
/// sent (<c>history</c>). After the last line it goes on beating and answering until it is told to quit.</summary>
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
        reply invite {"by":"Marta","scope":"write","expires":null,"version":5,"avatar":{"a":45,"c":6,"n":11,"s":"dots","v":1}}
        on join
        follow requested
        wait 15
        follow following
        """;

    readonly BlockingCollection<ToLogic> heard = [];
    volatile string[] answers = ["ok"];
    readonly ConcurrentDictionary<string, JsonObject> replies = new(StringComparer.Ordinal);
    volatile bool deaf, stuck;
    Timer? beats;
    volatile bool ready;
    readonly long began = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
    long beat;
    /// <summary>The number of the last readings it sent; null = none yet.</summary>
    volatile object? sent;
    /// <summary>How many messages it has heard, and how many of them the script had taken when it began to wait for
    /// another.</summary>
    volatile int given, waitsAfter = -1;

    public int Run()
    {
        new Thread(Hear) { IsBackground = true }.Start();
        foreach (var line in script.Split('\n', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries))
            if (Do(line) is { } code) return code;
        waitsAfter = int.MaxValue;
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
                while (!Is(Next(), rest.Split(' ', 2))) { }
                break;
            case "say":
                // a line with a number nobody can read isn't taken
                if (rest.Contains("\"readings\"", StringComparison.Ordinal) && JsonNode.Parse(rest) is JsonObject said
                    && (string?)said["m"] == "readings" && said["history"] is JsonValue number && number.TryGetValue(out int one))
                    sent = one;
                pipe.Say(Encoding.UTF8.GetBytes(rest + "\n"));
                ready |= rest.Contains("\"ready\"", StringComparison.Ordinal);
                break;
            case "half": pipe.Say(Encoding.UTF8.GetBytes(rest)); break;
            case "states":
                foreach (var state in MadeUp.States(began)) Say(state);
                break;
            case "follow":
                foreach (var state in MadeUp.Follow(rest, began)) Say(state);
                break;
            case "plan":
                pipe.Say(new FromLogic.Plan(rest == "never" ? null : began + (long)(Seconds(rest) * 60)));
                break;
            case "readings":
                foreach (var some in MadeUp.Readings(began, (int)Seconds(rest))) Say(some);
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
            case "reply" or "refuse":
                var (to, with) = (rest.Split(' ', 2)[0], rest.Split(' ', 2)[1]);
                replies[to] = words[0] == "refuse" ? new JsonObject { ["m"] = "failed", ["why"] = with }
                    : Merged(new JsonObject { ["m"] = "ok" }, JsonNode.Parse(with)!.AsObject());
                break;
            case "wait": Thread.Sleep(TimeSpan.FromSeconds(Seconds(rest))); break;
            case "deaf": deaf = true; break;
            case "die": return (int)Seconds(rest);
            default: throw new FormatException($"no such line: {line}");
        }
        return null;
    }

    void Say(FromLogic state)
    {
        if (state is FromLogic.Readings { History: var number }) sent = number;
        pipe.Say(state);
    }

    int taken;

    ToLogic Next()
    {
        waitsAfter = taken;
        var message = heard.Take();
        taken++;
        return message;
    }

    /// <summary>What the script says because of the messages before this one is said before it is looked at.</summary>
    void Settle()
    {
        for (var i = 0; i < 2000 && waitsAfter < given; i++) Thread.Sleep(1);
    }

    /// <summary>What the person said is about another history than the one that is here.</summary>
    bool Overtaken(ToLogic ask) => ask switch
    {
        ToLogic.Choose { History: var of } => !Equals(of, sent),
        ToLogic.Patient { History: var of } => !Equals(of, sent),
        ToLogic.Site { History: var of } => !Equals(of, sent),
        ToLogic.Join { History: var of } => !Equals(of, sent),
        ToLogic.JoinNearby { History: var of } => !Equals(of, sent),
        _ => false,
    };

    static JsonObject Merged(JsonObject one, JsonObject other)
    {
        foreach (var (name, value) in other) one[name] = value?.DeepClone();
        return one;
    }

    static bool Is(ToLogic message, string[] asked)
    {
        if (Name(message) != asked[0]) return false;
        if (asked is not [_, var fields]) return true;
        var said = LogicJson.Object(message);
        return JsonNode.Parse(fields)!.AsObject().All(f => JsonNode.DeepEquals(f.Value, said[f.Key]));
    }

    static string Name(ToLogic message) => JsonNamingPolicy.CamelCase.ConvertName(message.GetType().Name);

    void Hear()
    {
        foreach (var message in pipe.Heard())
        {
            if (message is ToLogic.Choose or ToLogic.Patient or ToLogic.Site or ToLogic.Join or ToLogic.JoinNearby) Settle();
            // as the script has it now: its next lines, which wait for this one, are about the next
            var reply = replies.GetValueOrDefault(Name(message));
            given++;
            heard.Add(message);
            if (message is ToLogic.Ask ask) Answer(ask, reply);
            while (deaf) Thread.Sleep(10);
        }
        // the window is gone
        Environment.Exit(0);
    }

    void Answer(ToLogic.Ask ask, JsonObject? reply)
    {
        if (Overtaken(ask))
        {
            pipe.Say(new FromLogic.Failed(ask.Q, "changed"));
            return;
        }
        if (reply != null)
        {
            pipe.Say(Encoding.UTF8.GetBytes(
                Merged(reply.DeepClone().AsObject(), new JsonObject { ["q"] = ask.Q }).ToJsonString() + "\n"));
            return;
        }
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
            case ToLogic.Stored(var since, _):
                // in pieces, as the real one's
                var rest = MadeUp.Readings(began, 90).SelectMany(r => r.List).Where(r => r.T >= since).OrderBy(r => r.T).Take(50_001).ToList();
                pipe.Answer(ask.Q, new LogicAnswer.Stored([.. rest.Take(50_000)], rest.Count > 50_000 ? rest[^1].T : null));
                break;
            default: pipe.Say(new FromLogic.Ok(ask.Q)); break;
        }
        if (ask is ToLogic.Quit or ToLogic.Ends) Environment.Exit(0);
    }
}
#endif
