// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Testing;

/// <summary>A clock tests set and advance. <paramref name="steady"/>: it also has the clock that never jumps
/// (<see cref="Monotonic"/>), as a PC does.</summary>
public sealed class FakeClock(DateTimeOffset? start = null, bool steady = false) : TimeSource
{
    readonly Lock gate = new();
    DateTimeOffset now = start ?? DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
    double? passed = steady ? 1000 : null;
    double slept;

    public DateTimeOffset Now { get { lock (gate) return now; } }
    public double? Monotonic { get { lock (gate) return passed; } }
    public double? Asleep { get { lock (gate) return slept; } }

    public void Advance(double seconds)
    {
        lock (gate)
        {
            now = now.AddingTimeInterval(seconds);
            passed += seconds;
        }
    }

    /// <summary>The person (or Windows) sets the clock forward by <paramref name="seconds"/>: no time passes.</summary>
    public void SetForward(double seconds)
    {
        lock (gate) now = now.AddingTimeInterval(seconds);
    }

    /// <summary>The PC sleeps for <paramref name="seconds"/>: the clock goes on, nothing runs.</summary>
    public void Sleep(double seconds)
    {
        lock (gate)
        {
            Advance(seconds);
            slept += seconds;
        }
    }
}

/// <summary>Readings in memory, one per timestamp.</summary>
public sealed class InMemoryReadingsStore : Actor, ReadingsStoring
{
    readonly Dictionary<DateTimeOffset, Reading> byTime = [];

    public InMemoryReadingsStore(params IEnumerable<Reading> readings)
    {
        foreach (var r in readings) byTime[r.T] = r;
    }

    public Task<ValueList<Reading>> Load(DateTimeOffset since) =>
        On(() => byTime.Values.Where(r => r.T >= since).OrderBy(r => r.T).ToValueList());

    public Task Merge(IEnumerable<Reading> readings)
    {
        var added = readings.ToValueList();
        return On(() => { foreach (var r in added) byTime.TryAdd(r.T, r); });
    }

    public Task Correct(IEnumerable<Reading> readings)
    {
        var added = readings.ToValueList();
        return On(() =>
        {
            foreach (var r in added)
                if (byTime.GetValueOrDefault(r.T)?.Mgdl != r.Mgdl) byTime[r.T] = r;
        });
    }

    public Task RemoveAll() => On(byTime.Clear);
    public Task<StoreIssue?> Issue => Task.FromResult<StoreIssue?>(null);
}

public sealed class InMemoryTreatmentStore(FollowedTreatments? log = null) : Actor, TreatmentStoring
{
    FollowedTreatments log = log ?? new();

    public Task<FollowedTreatments> Load() => On(() => log);
    public Task Save(FollowedTreatments log) => On(() => { this.log = log; });
    public Task RemoveAll() => On(() => { log = new(); });
    public Task<StoreIssue?> Issue => Task.FromResult<StoreIssue?>(null);
}

public sealed class InMemorySecretStore : SecretStoring
{
    readonly Lock gate = new();
    readonly Dictionary<string, byte[]> items = [];

    public byte[]? Read(string account) { lock (gate) return items.GetValueOrDefault(account); }
    public void Write(byte[] data, string account) { lock (gate) items[account] = data; }
    public void Delete(string account) { lock (gate) items.Remove(account); }
}

/// <summary>Secrets Windows won't give for now, or never again: while it won't, every call throws, and what it holds
/// stays. It counts the reads.</summary>
public sealed class LockableSecretStore : SecretStoring
{
    /// <summary>RPC_S_SERVER_UNAVAILABLE: the service that opens secrets isn't up yet.</summary>
    const int NotYet = 1722;

    readonly InMemorySecretStore items = new();
    readonly Lock gate = new();
    int? failure;
    int reads;

    /// <summary>Not now: reading it again later works.</summary>
    public void Lock(bool on) { lock (gate) failure = on ? NotYet : null; }

    /// <summary>Never again (<see cref="SecretsError.IsRefusal"/>): only the person can mend it.</summary>
    public void Refuse(int code = SecretsError.BadKeyState) { lock (gate) failure = code; }

    public int Reads { get { lock (gate) return reads; } }

    void Check() { lock (gate) if (failure is { } code) throw new SecretsError(code); }

    public byte[]? Read(string account)
    {
        lock (gate) reads++;
        Check();
        return items.Read(account);
    }

    public void Write(byte[] data, string account)
    {
        Check();
        items.Write(data, account);
    }

    public void Delete(string account)
    {
        Check();
        items.Delete(account);
    }
}
