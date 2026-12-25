// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Diagnostics;

namespace Sukrara.App.Tests;

/// <summary>Real processes without a window: Windows' own <c>cmd</c> and <c>ping</c> (to this PC itself) stand in for
/// Sukrara and what it starts.</summary>
public sealed class WholeProgramTests : IDisposable
{
    readonly string folder = Path.Combine(Path.GetTempPath(), "sukrara-whole-" + Guid.NewGuid().ToString("N"));
    readonly List<Process> found = [];

    public WholeProgramTests() => Directory.CreateDirectory(folder);

    public void Dispose()
    {
        foreach (var p in found)
        {
            if (!p.HasExited) p.Kill();
            p.WaitForExit();
            p.Dispose();
        }
        Directory.Delete(folder, recursive: true);
    }

    /// <summary><c>cmd</c>, and the <paramref name="ping"/> it started.</summary>
    async Task<(Process App, Process Started)> Running(string ping)
    {
        var app = Process.Start(new ProcessStartInfo("cmd.exe", $"/d /c \"\"{ping}\" -n 120 127.0.0.1 >nul\"")
        {
            UseShellExecute = false,
            CreateNoWindow = true,
        })!;
        found.Add(app);
        while (true)
        {
            foreach (var p in Process.GetProcessesByName(Path.GetFileNameWithoutExtension(ping)))
                if (Is(p, ping) && p.StartTime >= app.StartTime)
                {
                    found.Add(p);
                    return (app, p);
                }
                else p.Dispose();
            await Task.Delay(50, TestContext.Current.CancellationToken);
        }
    }

    /// <summary>Whether <paramref name="p"/> runs <paramref name="file"/>; not yet, while Windows is still starting it, and no
    /// more once it has ended. It has its network then, and before that its console: without one yet it would end with
    /// <c>cmd</c> by itself (20 times of 20).</summary>
    static bool Is(Process p, string file)
    {
        try
        {
            return string.Equals(p.MainModule?.FileName, file, StringComparison.OrdinalIgnoreCase)
                && p.Modules.Cast<ProcessModule>().Any(m => m.ModuleName.Equals("mswsock.dll", StringComparison.OrdinalIgnoreCase));
        }
        catch (Exception e) when (e is Win32Exception or InvalidOperationException) { return false; }
    }

    [Fact]
    public async Task ItsOwnProgramsEndWithIt()
    {
        var (app, own) = await Running(Path.Combine(Environment.SystemDirectory, "PING.EXE"));
        WholeProgram.End(app);
        Assert.True(app.HasExited);
        Assert.True(own.HasExited);
    }

    /// <summary>The person's browser, opened from a link in Sukrara, is no part of it.</summary>
    [Fact]
    public async Task WhatItOnlyOpenedStays()
    {
        var other = Path.Combine(folder, "browser.exe");
        File.Copy(Path.Combine(Environment.SystemDirectory, "PING.EXE"), other);
        var (app, opened) = await Running(other);
        WholeProgram.End(app);
        Assert.True(app.HasExited);
        Assert.False(opened.HasExited);
    }
}
