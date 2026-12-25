// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

public sealed class StoreTests : IDisposable
{
    readonly string directory = Path.Combine(Path.GetTempPath(), "sukrara-stores-" + Guid.NewGuid().ToString("N"));
    readonly FakeClock clock = new();

    public StoreTests() => Directory.CreateDirectory(directory);

    public void Dispose() => Directory.Delete(directory, recursive: true);

    string At(string name) => Path.Combine(directory, name);
    string[] Names => [.. Directory.GetFileSystemEntries(directory).Select(p => Path.GetFileName(p)).Order(StringComparer.Ordinal)];
    /// <summary>Another program that opened the file and lets nobody else in.</summary>
    static FileStream Hold(string file) => new(file, FileMode.Open, FileAccess.ReadWrite, FileShare.None);
    /// <summary>One that lets nobody read it, but would let them replace it.</summary>
    static FileStream HoldFromReaders(string file) => new(file, FileMode.Open, FileAccess.Read, FileShare.Delete);

    // MARK: - files

    [Fact]
    public void AWriteReplacesTheFileWholeAndLeavesNothingBeside()
    {
        StoreFiles.Write([1, 2, 3], At("a/b.json"));
        StoreFiles.Write([4], At("a/b.json"));
        Assert.Equal([4], StoreFiles.Read(At("a/b.json")));
        Assert.Equal(["b.json"], Directory.GetFiles(At("a")).Select(Path.GetFileName));
        Assert.Null(StoreFiles.Read(At("a/none")));
        Assert.Null(StoreFiles.Read(At("nowhere/none")));
    }

    [Fact]
    public void ARefusedWriteThrowsAndKeepsTheOldFile()
    {
        StoreFiles.Write([1], At("a.json"));
        DiskFull.Refuse(directory);
        Assert.ThrowsAny<Exception>(() => StoreFiles.Write([2], At("a.json")));
        Assert.Equal([1], StoreFiles.Read(At("a.json")));
        DiskFull.Allow(directory);
        using (Hold(At("a.json"))) Assert.ThrowsAny<Exception>(() => StoreFiles.Write([2], At("a.json")));
        Assert.Equal([1], StoreFiles.Read(At("a.json")));
        Assert.Equal(["a.json"], Names);
    }

    /// <summary>A virus scanner lets go of a file in a moment: nobody notices.</summary>
    [Fact]
    public async Task AFileHeldForAMomentIsWaitedFor()
    {
        StoreFiles.Write([1], At("a.json"));
        var held = Hold(At("a.json"));
        var stop = TestContext.Current.CancellationToken;
        var read = Task.Run(() => StoreFiles.Read(At("a.json")), stop);
        var write = Task.Run(() => StoreFiles.Write([1], At("a.json")), stop);
        // on this thread: while other tests keep the pool busy, a Delay ends long after its time
        Thread.Sleep(80);
        held.Dispose();
        Assert.Equal([1], await read);
        await write;
    }

    [Fact]
    public void DamagedFilesGoAsideWithoutTakingEachOthersName()
    {
        foreach (var n in new byte[] { 1, 2, 3 })
        {
            StoreFiles.Write([n], At("a.json"));
            var issue = n == 1 ? StoreFiles.Quarantine(At("a.json"), clock.Now) : StoreFiles.SetAside(At("a.json"), clock.Now);
            Assert.Equal("a.json", issue.File);
            Assert.Equal([n], File.ReadAllBytes(issue.Quarantined!));
            Assert.Equal(n == 1, File.Exists(At("a.json")));
        }
        Assert.Equal(["a.json.corrupt-1800000000", "a.json.corrupt-1800000000-2", "a.json.corrupt-1800000000-3"], Names);
    }
}
