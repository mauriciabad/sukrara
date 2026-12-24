// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App.Tests;

public class SingleInstanceTests
{
    static DataScope Scope() => DataScope.Isolated(Path.Combine(Path.GetTempPath(), Guid.NewGuid().ToString()));

    /// <summary>A second launch is another process, so another thread (a mutex belongs to one).</summary>
    static T Elsewhere<T>(Func<T> launch)
    {
        T result = default!;
        var t = new Thread(() => result = launch());
        t.Start();
        t.Join();
        return result;
    }

    [Fact]
    public void ASecondLaunchAsksTheFirstToOpenItsPanel()
    {
        var data = Scope();
        using var first = SingleInstance.Claim(data);
        Assert.NotNull(first);
        using var opened = new ManualResetEventSlim();
        first.WhenAsked(opened.Set);
        Assert.True(Elsewhere(() => SingleInstance.Claim(data) is null));
        Assert.True(opened.Wait(5000, TestContext.Current.CancellationToken));
    }

    [Fact]
    public void ADevRunIsItsOwnApp()
    {
        using var installed = SingleInstance.Claim(Scope());
        Assert.NotNull(installed);
        Assert.True(Elsewhere(() =>
        {
            using var dev = SingleInstance.Claim(Scope());
            return dev != null;
        }));
    }

    [Fact]
    public void AfterItEndsTheNextOneStarts()
    {
        var data = Scope();
        SingleInstance.Claim(data)!.Dispose();
        Assert.True(Elsewhere(() =>
        {
            using var next = SingleInstance.Claim(data);
            return next != null;
        }));
    }

    [Fact]
    public void PathsStayUnderTheirFolder()
    {
        var p = SukraraPaths.User(@"C:\Users\u\AppData\Local");
        foreach (var path in new[] { p.Data, p.Kept, p.Stops, p.Settings, p.Logs })
            Assert.StartsWith(@"C:\Users\u\AppData\Local\Sukrara\", path);
    }
}
