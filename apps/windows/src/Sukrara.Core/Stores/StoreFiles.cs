// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using System.Text.Json;

namespace Sukrara.Core;

/// <summary>File helpers shared by the stores (and the alert state): reading, atomic replace, and moving an unreadable
/// file aside. On Windows a file can be there and refuse to open, because a virus scanner or a backup holds it: each
/// call tries again for a moment, and a file still refused then is an error, never "no file".</summary>
public static class StoreFiles
{
    static readonly Log log = new("stores");

    /// <summary>The bytes of <paramref name="path"/>; null = there is no such file. One that is there and can't be read
    /// throws.</summary>
    public static byte[]? Read(string path)
    {
        try { return Patiently(() => File.ReadAllBytes(path)); }
        catch (Exception e) when (e is FileNotFoundException or DirectoryNotFoundException) { return null; }
    }

    /// <summary><see cref="Read"/> where a file that can't be read now counts as none: for what only informs, and is
    /// never written back.</summary>
    public static byte[]? ReadIfPossible(string path)
    {
        try { return Read(path); }
        catch (Exception e) when (IsRefusal(e))
        {
            log.Error("a saved file can't be opened", e);
            return null;
        }
    }

    /// <summary><see cref="Read"/> for a store that says what is wrong with its file: false = it is there and Windows
    /// won't open it (<paramref name="issue"/> says so until it does), so the store reads it again the next time and
    /// never writes over it.</summary>
    public static bool TryRead(string path, ref StoreIssue? issue, out byte[]? data)
    {
        data = null;
        try { data = Read(path); }
        catch (Exception e) when (IsRefusal(e))
        {
            log.Error("a saved file can't be opened", e);
            issue = new StoreIssue(Path.GetFileName(path), null);
            return false;
        }
        if (issue is { Quarantined: null }) issue = null;
        return true;
    }

    /// <summary>The value of a JSON file's bytes (<see cref="Coding"/>); null when they aren't one.</summary>
    public static T? Decode<T>(byte[] json) where T : class => Coding.Decode<T>(Encoding.UTF8.GetString(json));

    /// <summary><paramref name="value"/> as a JSON file (<see cref="Coding"/>).</summary>
    public static byte[] Encode<T>(T value) => JsonSerializer.SerializeToUtf8Bytes(value, Coding.Options);

    /// <summary>Writes <paramref name="data"/> to <paramref name="path"/> atomically (a file beside it, on the disk,
    /// then in its place), creating the folder.</summary>
    public static void Write(byte[] data, string path)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(path))!);
        // one name per file: a store is its file's only writer, and what a crash left is written over
        var next = path + ".tmp";
        try
        {
            using (var file = new FileStream(next, FileMode.Create, FileAccess.Write, FileShare.None))
            {
                file.Write(data);
                file.Flush(flushToDisk: true);
            }
            Patiently(() => File.Move(next, path, overwrite: true));
        }
        catch (Exception e) when (IsRefusal(e))
        {
            // what got written of it would only take room on a full disk
            Attempt("a half-written file not removed", () => File.Delete(next));
            throw;
        }
    }

    /// <summary>Copies the unreadable <paramref name="path"/> to <c>&lt;name&gt;.corrupt-&lt;unix s&gt;</c> next to it
    /// and returns the issue to show. For a file whose good lines are about to be written again.</summary>
    public static StoreIssue Quarantine(string path, DateTimeOffset now) =>
        Aside(path, now, to => File.Copy(path, to, overwrite: false));

    /// <summary>The same by moving it, which needs no room on the disk: nothing is left at
    /// <paramref name="path"/>.</summary>
    public static StoreIssue SetAside(string path, DateTimeOffset now) => Aside(path, now, to => File.Move(path, to));

    /// <summary><see cref="SetAside"/>, for who is about to write a new file there: throws when the old one won't
    /// move.</summary>
    public static StoreIssue MustSetAside(string path, DateTimeOffset now) =>
        SetAside(path, now) is { Quarantined: not null } issue
            ? issue : throw new IOException($"{Path.GetFileName(path)} can't be read or moved aside");

    static StoreIssue Aside(string path, DateTimeOffset now, Action<string> put)
    {
        var name = Path.GetFileName(path);
        var to = Free(Path.GetDirectoryName(Path.GetFullPath(path))!, CorruptName(name, now));
        log.Error("a saved file is damaged");
        return new StoreIssue(name, Attempt("a damaged file not kept aside", () => Patiently(() => put(to))) ? to : null);
    }

    /// <summary>What the damaged file <paramref name="name"/> is called once it is aside.</summary>
    public static string CorruptName(string name, DateTimeOffset now) => $"{name}.corrupt-{now.ToUnixTimeSeconds()}";

    /// <summary>The path of <paramref name="name"/> in <paramref name="folder"/>, or of <c>&lt;name&gt;-2</c>, <c>-3</c>…
    /// when something of that name is there already.</summary>
    public static string Free(string folder, string name)
    {
        var free = Path.Combine(folder, name);
        for (var n = 2; Path.Exists(free); n++) free = Path.Combine(folder, $"{name}-{n}");
        return free;
    }

    /// <summary>Removes a file, or a folder with all it holds; nothing there is no error.</summary>
    public static void Remove(string path)
    {
        try
        {
            Patiently(() =>
            {
                if (Directory.Exists(path)) Directory.Delete(path, recursive: true);
                else File.Delete(path);
            });
        }
        catch (DirectoryNotFoundException) { }
    }

    /// <summary>Moves a file or a folder.</summary>
    public static void Move(string from, string to) => Patiently(() =>
    {
        if (Directory.Exists(from)) Directory.Move(from, to);
        else File.Move(from, to);
    });

    /// <summary>The disk (or another program holding the file) said no: what a store can survive. Anything else is a
    /// bug and isn't caught.</summary>
    public static bool IsRefusal(Exception e) => e is IOException or UnauthorizedAccessException;

    /// <summary>Runs <paramref name="body"/>; false = the disk refused it, and the caller goes on without it (the log
    /// says <paramref name="failure"/>, never a path).</summary>
    public static bool Attempt(string failure, Action body)
    {
        try
        {
            body();
            return true;
        }
        catch (Exception e) when (IsRefusal(e))
        {
            log.Error(failure, e);
            return false;
        }
    }

    /// <summary>A virus scanner or a backup holds a file for a moment: tried again for a quarter of a second. What isn't
    /// there, or a full disk, isn't waited for.</summary>
    public static T Patiently<T>(Func<T> body)
    {
        for (var attempt = 1; ; attempt++)
            try { return body(); }
            catch (Exception e) when (attempt < 6 && IsHeld(e)) { Thread.Sleep(50); }
    }

    public static void Patiently(Action body) => Patiently(() =>
    {
        body();
        return true;
    });

    /// <summary>What Windows says while someone else has the file open: ERROR_SHARING_VIOLATION, ERROR_LOCK_VIOLATION,
    /// ERROR_USER_MAPPED_FILE; ERROR_ACCESS_DENIED to who replaces, moves or deletes it, and ERROR_DIR_NOT_EMPTY to who
    /// deletes its folder.</summary>
    static bool IsHeld(Exception e) =>
        e is UnauthorizedAccessException || e is IOException && (e.HResult & 0xffff) is 5 or 32 or 33 or 145 or 1224;
}

/// <summary>A small value in one JSON file (<c>sensor.json</c>, <c>wearer-settings.json</c>): null when absent. An
/// unreadable file is moved aside and reported (<see cref="Issue"/>), then treated as absent. The file is read once;
/// after that the value is kept in memory (this store is its only writer), so a snapshot on every relay event reads no
/// file.</summary>
public class JsonFileStore<T>(string url, TimeSource? clock = null) : Actor where T : class
{
    readonly TimeSource clock = clock ?? new SystemClock();
    StoreIssue? issue;
    /// <summary><see cref="value"/> is what the file holds (null = known absent); false = the file wasn't read
    /// yet.</summary>
    bool known;
    T? value;

    public string Url { get; } = url;

    public Task<StoreIssue?> Issue => On(() => issue);

    public Task<T?> Load() => On(() =>
    {
        if (!known) Read();
        return value;
    });

    void Read()
    {
        value = null;
        if (!StoreFiles.TryRead(Url, ref issue, out var data)) return;
        value = data == null ? null : StoreFiles.Decode<T>(data);
        if (data != null && value == null) issue = StoreFiles.SetAside(Url, clock.Now);
        known = issue is not { Quarantined: null };
    }

    /// <summary>Stores <paramref name="value"/>; null removes the file.</summary>
    public Task Save(T? value) => On(() =>
    {
        // a file nobody could read is never written over: it goes aside first
        if (!known) Read();
        if (!known) issue = StoreFiles.MustSetAside(Url, clock.Now);
        // a failed write leaves the file as it was: read it again next time rather than trust the memory
        known = false;
        if (value == null) StoreFiles.Remove(Url);
        else StoreFiles.Write(StoreFiles.Encode(value), Url);
        this.value = value;
        known = true;
    });
}
