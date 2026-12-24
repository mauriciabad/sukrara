// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The readings history under <see cref="SukraraPaths.Data"/> (<c>ReadingsFileStore</c>; fake:
/// <c>InMemoryReadingsStore</c>). A write the disk refuses throws <see cref="IOException"/> or
/// <see cref="UnauthorizedAccessException"/>, and every load still has its readings.</summary>
public interface ReadingsStoring
{
    /// <summary>Readings measured at or after <paramref name="since"/>, oldest first.</summary>
    Task<ValueList<Reading>> Load(DateTimeOffset since);
    /// <summary>Adds readings; one per timestamp: the first reading stored for a <c>T</c> is kept (the sync fixtures'
    /// rule).</summary>
    Task Merge(IEnumerable<Reading> readings);
    /// <summary>Adds readings from a source that may correct one (the wearer's phone, CareLink): another value at a
    /// stored <c>T</c> replaces it.</summary>
    Task Correct(IEnumerable<Reading> readings);
    /// <summary>Forgets every reading (unfollow: two people's history never mix).</summary>
    Task RemoveAll();
    /// <summary>The file was unreadable and moved aside (shown to the person).</summary>
    Task<StoreIssue?> Issue { get; }
}

/// <summary>The treatment log under <see cref="SukraraPaths.Data"/> (<see cref="TreatmentFileStore"/>).</summary>
public interface TreatmentStoring
{
    Task<FollowedTreatments> Load();
    Task Save(FollowedTreatments log);
    /// <summary>Forgets every entry (unfollow).</summary>
    Task RemoveAll();
    /// <summary>The file was unreadable and moved aside (shown to the person).</summary>
    Task<StoreIssue?> Issue { get; }
}

/// <summary>Secrets (identity and follower keys, the sources' passwords and tokens), encrypted for this Windows account
/// (<see cref="SecretsStore"/>; the Mac's Keychain). A call that fails throws <see cref="SecretsError"/>: never read as
/// "no item", which would mean "not following".</summary>
public interface SecretStoring
{
    /// <summary>The stored bytes, or null when the account has no item.</summary>
    byte[]? Read(string account);
    void Write(byte[] data, string account);
    /// <summary>Removes the item; removing a missing item is not an error.</summary>
    void Delete(string account);
}

/// <summary>User settings, keyed by the schema (<see cref="SettingSpec{T}"/>).</summary>
public interface SettingsStoring
{
    /// <summary>The stored value, or the spec's default when nothing (or a value of another type) is stored.</summary>
    T Value<T>(SettingSpec<T> spec) where T : notnull;
    void Set<T>(T value, SettingSpec<T> spec) where T : notnull;
}

/// <summary>A file that couldn't be read: shown to the person, never silently treated as "no data".</summary>
/// <param name="File">Its name.</param>
/// <param name="Quarantined">Where it was moved aside (<c>&lt;name&gt;.corrupt-&lt;unix s&gt;</c>); null = it is still in
/// its place: Windows refuses to read it (another program holds it) or to move it.</param>
public sealed record StoreIssue(string File, string? Quarantined);
