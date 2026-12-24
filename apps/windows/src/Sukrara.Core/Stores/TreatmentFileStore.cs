// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The treatment log: <c>treatments.json</c> in a folder (<see cref="FollowedTreatments"/>, atomic writes). An
/// unreadable file (or another format version) is moved aside (<c>treatments.json.corrupt-&lt;unix s&gt;</c>), the log
/// starts empty and <see cref="Issue"/> says so; the wearer's phone re-sends the last 30 days of entries on the next
/// subscription. A log the disk refused stays in memory, and the next save writes it whole.</summary>
public sealed class TreatmentFileStore : Actor, TreatmentStoring
{
    public const string FileName = "treatments.json";

    readonly TimeSource clock;
    /// <summary>null = the file wasn't read yet.</summary>
    FollowedTreatments? cache;
    StoreIssue? issue;

    public string Url { get; }

    public TreatmentFileStore(string directory, TimeSource? clock = null)
    {
        Url = Path.Combine(directory, FileName);
        this.clock = clock ?? new SystemClock();
    }

    public Task<StoreIssue?> Issue => On(() => issue);

    public Task<FollowedTreatments> Load() => On(() =>
    {
        if (cache == null) Read();
        return cache ?? new FollowedTreatments();
    });

    public Task Save(FollowedTreatments log) => On(() =>
    {
        // a file nobody could read is never written over: it goes aside first
        if (cache == null) Read();
        if (cache == null) issue = StoreFiles.MustSetAside(Url, clock.Now);
        cache = log;
        StoreFiles.Write(StoreFiles.Encode(log), Url);
    });

    /// <summary>Forgets every entry (unfollow).</summary>
    public Task RemoveAll() => On(() =>
    {
        cache = new FollowedTreatments();
        StoreFiles.Remove(Url);
    });

    /// <summary>Fills <see cref="cache"/>, unless the file is there and Windows won't open it, or won't move a damaged
    /// one: it is read again the next time.</summary>
    void Read()
    {
        if (!StoreFiles.TryRead(Url, ref issue, out var data)) return;
        var log = data == null ? null : StoreFiles.Decode<FollowedTreatments>(data);
        if (data != null && log?.V != FollowedTreatments.FormatVersion)
        {
            issue = StoreFiles.SetAside(Url, clock.Now);
            log = null;
        }
        if (issue is not { Quarantined: null }) cache = log ?? new FollowedTreatments();
    }
}
