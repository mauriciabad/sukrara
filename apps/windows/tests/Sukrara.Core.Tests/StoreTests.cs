// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

public sealed class StoreTests : IDisposable
{
    readonly string directory = Path.Combine(Path.GetTempPath(), "sukrara-stores-" + Guid.NewGuid().ToString("N"));
    readonly FakeClock clock = new();
    static readonly WearerSensor sensor = new(1, 2, 3);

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

    // MARK: - one value in one file

    [Fact]
    public async Task JsonFileStoreRoundTripAndAbsent()
    {
        var store = new SensorStateStore(At("sensor.json"), clock);
        Assert.Null(await store.Load());
        await store.Save(sensor);
        Assert.Equal(sensor, await new SensorStateStore(At("sensor.json")).Load());
        await store.Save(null);
        Assert.Null(await store.Load());
        Assert.Empty(Names);
    }

    /// <summary>The runtime publishes a snapshot on every relay event: the file is read once, then the store answers from
    /// memory (it is the file's only writer); a broken file is still moved aside on that first read.</summary>
    [Fact]
    public async Task JsonFileStoreReadsItsFileOnce()
    {
        var url = At("wearer-settings.json");
        var store = new WearerSettingsStore(url, clock);
        await store.Save(new MirroredSettings(1, "{}"));
        File.Delete(url);
        Assert.Equal(1, (await store.Load())?.U);
        await File.WriteAllTextAsync(url, "{not json", TestContext.Current.CancellationToken);
        var broken = new WearerSettingsStore(url, clock);
        Assert.Null(await broken.Load());
        Assert.NotNull((await broken.Issue)?.Quarantined);
        await File.WriteAllTextAsync(url, "{not json either", TestContext.Current.CancellationToken);
        Assert.Null(await broken.Load()); // known absent: not read (or moved aside) again
    }

    /// <summary>A file Windows won't open isn't an absent one: it is said, read again the next time, and never written
    /// over. (The Mac reads it as absent.)</summary>
    [Fact]
    public async Task AFileThatCantBeOpenedIsNeverTakenForNone()
    {
        await new SensorStateStore(At("sensor.json"), clock).Save(sensor);
        var store = new SensorStateStore(At("sensor.json"), clock);
        using (Hold(At("sensor.json")))
        {
            Assert.Null(await store.Load());
            Assert.Equal(new StoreIssue("sensor.json", null), await store.Issue);
            await Assert.ThrowsAnyAsync<Exception>(() => store.Save(new WearerSensor(7, 8, 9)));
        }
        Assert.Equal(sensor, await store.Load());
        Assert.Null(await store.Issue);
    }

    /// <summary>A new value over a file nobody could read: the old one goes aside first, whole.</summary>
    [Fact]
    public async Task AFileNobodyCouldReadIsKeptAsideBeforeANewOne()
    {
        await new SensorStateStore(At("sensor.json"), clock).Save(sensor);
        await new TreatmentFileStore(directory, clock).Save(treatments);
        var (sensors, log) = (new SensorStateStore(At("sensor.json"), clock), new TreatmentFileStore(directory, clock));
        using (HoldFromReaders(At("sensor.json")))
        using (HoldFromReaders(log.Url))
        {
            await sensors.Save(new WearerSensor(7, 8, 9));
            await log.Save(new FollowedTreatments());
        }
        var kept = (await sensors.Issue)?.Quarantined;
        Assert.Equal(sensor, await new SensorStateStore(kept!, clock).Load());
        kept = (await log.Issue)?.Quarantined;
        Assert.Equal(treatments, StoreFiles.Decode<FollowedTreatments>(await File.ReadAllBytesAsync(
            kept!, TestContext.Current.CancellationToken)));
        Assert.Equal(7, (await new SensorStateStore(At("sensor.json"), clock).Load())?.Start);
    }

    /// <summary>A failed save leaves the file as it was, and the next load says what the file says.</summary>
    [Fact]
    public async Task ARefusedSaveIsReadAgainFromTheFile()
    {
        var store = new SensorStateStore(At("sensor.json"), clock);
        await store.Save(sensor);
        DiskFull.Refuse(directory);
        await Assert.ThrowsAnyAsync<Exception>(() => store.Save(new WearerSensor(7, 8, 9)));
        Assert.Equal(sensor, await store.Load());
        DiskFull.Allow(directory);
    }

    // MARK: - treatments

    static readonly FollowedTreatments treatments = new(Entries: ValueMap<string, FollowedTreatments.Entry>.Empty.With(
        "a", new(
            new Treatment(Treatment.Kind.Rapid, 2, 1_800_000_000, 1, Treatment.Origin.Follower, Id: "a"), "f",
            TreatmentDelivery.Sending, "e")));

    [Fact]
    public async Task TreatmentsRoundTripAndCorruption()
    {
        var store = new TreatmentFileStore(directory, clock);
        await store.Save(treatments);
        var reopened = new TreatmentFileStore(directory, clock);
        Assert.Equal(treatments, await reopened.Load());
        Assert.Equal(1, (await reopened.Load()).UnsentCount);
        foreach (var bad in new[] { "{not json", """{"v":2,"entries":{}}""" })
        {
            await File.WriteAllTextAsync(store.Url, bad, TestContext.Current.CancellationToken);
            var broken = new TreatmentFileStore(directory, clock);
            Assert.Empty((await broken.Load()).Entries);
            Assert.NotNull((await broken.Issue)?.Quarantined);
        }
        await reopened.RemoveAll();
        Assert.Empty((await reopened.Load()).Entries);
        Assert.False(File.Exists(store.Url));
    }

    [Fact]
    public async Task TreatmentsThatCantBeOpenedAreNeverWrittenOver()
    {
        await new TreatmentFileStore(directory, clock).Save(treatments);
        var store = new TreatmentFileStore(directory, clock);
        using (Hold(store.Url))
        {
            Assert.Empty((await store.Load()).Entries);
            Assert.Equal(new StoreIssue("treatments.json", null), await store.Issue);
            await Assert.ThrowsAnyAsync<Exception>(() => store.Save(new FollowedTreatments()));
        }
        Assert.Equal(treatments, await store.Load());
        Assert.Null(await store.Issue);
    }

    /// <summary>What the disk refused is there to read all the same, and the next save writes it.</summary>
    [Fact]
    public async Task RefusedTreatmentsStayInMemory()
    {
        var store = new TreatmentFileStore(directory, clock);
        await store.Load();
        DiskFull.Refuse(directory);
        await Assert.ThrowsAnyAsync<Exception>(() => store.Save(treatments));
        Assert.Equal(treatments, await store.Load());
        DiskFull.Allow(directory);
        await store.Save(await store.Load());
        Assert.Equal(treatments, await new TreatmentFileStore(directory, clock).Load());
    }
}
