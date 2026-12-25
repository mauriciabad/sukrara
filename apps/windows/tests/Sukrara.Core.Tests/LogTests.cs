// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

[Collection(nameof(LogTests))] // the sink is the process's
public class LogTests
{
    [Fact]
    public void AnErrorSaysItsKindNeverItsWords()
    {
        var lines = new List<Log.Entry>();
        var before = Log.Sink;
        Log.Sink = e => { if (e.Category == "test") lock (lines) lines.Add(e); };
        try
        {
            var log = new Log("test");
            log.Info("asked");
            log.Error("no answer", new InvalidOperationException("https://site.example/?token=secret said 104"));
        }
        finally { Log.Sink = before; }
        Assert.Equal(new Log.Entry("test", "asked", false), lines[0]);
        Assert.True(lines[1].Trouble);
        Assert.StartsWith("no answer (InvalidOperationException 0x", lines[1].Text);
        Assert.DoesNotContain("secret", lines[1].Text);
        Assert.DoesNotContain("104", lines[1].Text);
    }

    [Fact]
    public void WithoutASinkNothingHappens() => new Log("test").Error("nobody listens", new IOException());
}
