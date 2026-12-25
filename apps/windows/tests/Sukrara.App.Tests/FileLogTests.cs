// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.App.Tests;

public sealed class FileLogTests : IDisposable
{
    readonly string directory = Path.Combine(Path.GetTempPath(), "sukrara-log-" + Guid.NewGuid().ToString("N"));

    public FileLogTests() => Directory.CreateDirectory(directory);

    public void Dispose() => Directory.Delete(directory, recursive: true);

    [Fact]
    public void ItRotatesAtItsLimit()
    {
        var log = new RotatingFileLog(directory, limit: 200);
        for (var i = 0; i < 20; i++) log.Write($"event {i}");
        Assert.InRange(new FileInfo(log.Current).Length, 1, 200);
        Assert.InRange(new FileInfo(log.Previous).Length, 1, 200);
        Assert.EndsWith(" event 19\n", File.ReadAllText(log.Current));
    }

    /// <summary>Never an error for who logs, and the file says that lines are missing.</summary>
    [Fact]
    public void WhatTheDiskRefusesIsCounted()
    {
        var log = new RotatingFileLog(directory);
        var at = DateTimeOffset.FromUnixTimeSeconds(1_797_000_000);
        log.Write("one", at);
        DiskFull.Refuse(directory);
        log.Write("two", at);
        log.Write("three", at);
        DiskFull.Allow(directory);
        log.Write("four", at);
        Assert.Equal(
            "2026-12-11T14:40:00Z one\n2026-12-11T14:40:00Z log: 2 lines lost\n2026-12-11T14:40:00Z four\n",
            File.ReadAllText(log.Current));
    }

    [Fact]
    public async Task ManyThreadsLoseNoLine()
    {
        var log = new RotatingFileLog(directory);
        await Task.WhenAll(Enumerable.Range(0, 8).Select(t => Task.Run(
            () => { for (var i = 0; i < 25; i++) log.Write($"{t}-{i}"); }, TestContext.Current.CancellationToken)));
        Assert.Equal(200, File.ReadAllLines(log.Current).Select(l => l.Split(' ')[1]).Distinct().Count());
    }
}
