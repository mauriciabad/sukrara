// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Text;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.LogicStandIn;

/// <summary>The logic's end of the pipe: whole lines, from any thread.</summary>
sealed class Pipe
{
    readonly Stream from = Console.OpenStandardInput(), to = Console.OpenStandardOutput();
    readonly Lock gate = new();

    public void Say(FromLogic message) => Say(LogicJson.Line(message));

    /// <summary>An answer that brings something: its fields beside the question's number.</summary>
    public void Answer(int q, object with)
    {
        var line = LogicJson.Object(new FromLogic.Ok(q));
        foreach (var (name, value) in LogicJson.Object(with))
            if (name != "m") line[name] = value?.DeepClone();
        Say(Encoding.UTF8.GetBytes(line.ToJsonString(LogicJson.Options) + "\n"));
    }

    public void Say(ReadOnlySpan<byte> bytes)
    {
        lock (gate)
        {
            to.Write(bytes);
            to.Flush();
        }
    }

    /// <summary>The window's messages, until it closes its end.</summary>
    public IEnumerable<ToLogic> Heard()
    {
        using var lines = new StreamReader(from, new UTF8Encoding(false));
        while (lines.ReadLine() is { } line)
        {
            var read = LogicJson.Of<ToLogic>(Encoding.UTF8.GetBytes(line));
            if (read.Message is { } message) yield return message;
            // to its log, which the test sees: the name only
            else
            {
                Console.Error.WriteLine($"{read.Name}: {read.Wrong}");
                Say(new FromLogic.Failed(read.Q, "unknown"));
            }
        }
    }
}
#endif
