// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;

namespace Sukrara.Core;

/// <summary>This app's settings store (the Mac's <c>DefaultsSettingsStore</c>, Windows having no UserDefaults): one
/// JSON file (<see cref="SukraraPaths.Settings"/>), read once and written whole on each change, so it is never half
/// written. Keys come only from the generated <c>SettingsSpec.Keys</c> through <see cref="WindowsSettings"/>; a stored
/// value of the wrong type reads as the default. Used from any thread.
/// <para>The settings hold the person's alerts, so losing them is never silent. Before each change the settings as they
/// were go into <c>settings.previous.json</c>; a damaged (or vanished) <c>settings.json</c> is moved aside and they come
/// back from there, or are the defaults when that copy is damaged too. Either way <see cref="Lost"/> says so, over
/// restarts, until the person has read it (<see cref="CloseLost"/>).</para></summary>
public sealed class FileSettingsStore : SettingsStoring
{
    /// <summary>The settings couldn't be read when the app started.</summary>
    /// <param name="Issue">The damaged file, and where it was kept (null = it had vanished, or wouldn't move).</param>
    /// <param name="Restored">The settings in force are the ones from before the last change; false = every setting is
    /// its default again, alerts included.</param>
    public sealed record Loss(StoreIssue Issue, bool Restored);

    static readonly JsonSerializerOptions options = new() { WriteIndented = true };

    readonly string path;
    readonly string previousPath;
    readonly string lossPath;
    readonly Lock gate = new();
    readonly SortedDictionary<string, JsonElement> values = new(StringComparer.Ordinal);
    /// <summary>The file as this store last read or wrote it (null = there is none).</summary>
    byte[]? stored;

    /// <summary>A setting has a new value (its key), told on the thread that set it, once it is stored.</summary>
    public event Action<string>? Changed;

    /// <summary><see cref="Unsaved"/> is another one, told on the thread that changed it.</summary>
    public event Action? UnsavedChanged;

    /// <summary>Why the last change isn't in the file (a full disk…), null while it is. The value is in force all the
    /// same and the next change writes it too, but a restart would bring the old one back: the app says so, with a way
    /// to try again (<see cref="SaveAgain"/>).</summary>
    public Exception? Unsaved { get; private set; }

    /// <summary>The settings were lost at this start or an earlier one, and the person hasn't read it yet.</summary>
    public Loss? Lost { get; private set; }

    /// <summary>Reads <paramref name="path"/>; no file yet = nothing stored. A file that is there and can't be opened
    /// throws: starting empty would write over it.</summary>
    public FileSettingsStore(string path, TimeSource? clock = null)
    {
        this.path = path;
        previousPath = Path.ChangeExtension(path, ".previous" + Path.GetExtension(path));
        lossPath = Path.ChangeExtension(path, ".lost" + Path.GetExtension(path));
        if (StoreFiles.ReadIfPossible(lossPath) is { } told) Lost = StoreFiles.Decode<Loss>(told);
        var now = (clock ?? new SystemClock()).Now;
        stored = StoreFiles.Read(path);
        if (stored != null && Take(stored)) return;
        var previous = StoreFiles.Read(previousPath);
        if (stored == null && previous == null) return;
        // one that won't move aside is written over: a damaged file never keeps the app from starting
        var issue = stored == null ? new StoreIssue(Path.GetFileName(path), null) : StoreFiles.SetAside(path, now);
        stored = null;
        var restored = previous != null && Take(previous);
        if (previous != null && !restored) StoreFiles.SetAside(previousPath, now);
        Lost = new Loss(issue, restored);
        StoreFiles.Attempt("lost settings not written down", () => StoreFiles.Write(StoreFiles.Encode(Lost), lossPath));
        if (restored) Save();
    }

    /// <summary>The person has read that the settings were lost.</summary>
    public void CloseLost()
    {
        Lost = null;
        StoreFiles.Attempt("lost settings told again at the next start", () => StoreFiles.Remove(lossPath));
    }

    /// <summary>Puts a file's settings in force; false = they aren't settings.</summary>
    bool Take(byte[] file)
    {
        try
        {
            using var stream = new MemoryStream(file); // a stream may start with a byte order mark (Notepad)
            if (JsonSerializer.Deserialize<Dictionary<string, JsonElement>>(stream) is not { } all) return false;
            foreach (var (key, value) in all) values[key] = value;
            return true;
        }
        catch (JsonException) { return false; }
    }

    public T Value<T>(SettingSpec<T> spec) where T : notnull
    {
        JsonElement stored;
        lock (gate)
            if (!values.TryGetValue(spec.Key, out stored)) return spec.DefaultValue;
        return Read<T>(stored) is T value ? value : spec.DefaultValue;
    }

    /// <summary>The stored value as <typeparamref name="T"/>; null = it is of another type.</summary>
    static object? Read<T>(JsonElement e)
    {
        var type = typeof(T);
        return e.ValueKind switch
        {
            JsonValueKind.True or JsonValueKind.False when type == typeof(bool) => e.GetBoolean(),
            JsonValueKind.Number when type == typeof(int) => e.TryGetInt32(out var n) ? n : null,
            JsonValueKind.Number when type == typeof(double) => e.GetDouble(),
            JsonValueKind.String when type == typeof(string) => e.GetString(),
            JsonValueKind.String when type == typeof(byte[]) => e.TryGetBytesFromBase64(out var bytes) ? bytes : null,
            _ => null,
        };
    }

    public void Set<T>(T value, SettingSpec<T> spec) where T : notnull
    {
        var next = JsonSerializer.SerializeToElement(value);
        Exception? before;
        lock (gate)
        {
            if (values.TryGetValue(spec.Key, out var old) && JsonElement.DeepEquals(old, next) && Unsaved == null)
                return;
            values[spec.Key] = next;
            before = Unsaved;
            Save();
        }
        Changed?.Invoke(spec.Key);
        if (before != Unsaved) UnsavedChanged?.Invoke();
    }

    /// <summary>Tries again to write what <see cref="Unsaved"/> says isn't in the file.</summary>
    public void SaveAgain()
    {
        Exception? before;
        lock (gate)
        {
            before = Unsaved;
            if (before == null) return;
            Save();
        }
        if (before != Unsaved) UnsavedChanged?.Invoke();
    }

    /// <summary>The settings as they were into the previous copy, then as they are into the file.</summary>
    void Save()
    {
        var next = JsonSerializer.SerializeToUtf8Bytes(values, options);
        try
        {
            // from memory: a file damaged while the app runs never takes the good copy's place
            if (stored != null) StoreFiles.Write(stored, previousPath);
            StoreFiles.Write(next, path);
            stored = next;
            Unsaved = null;
        }
        catch (Exception e) when (StoreFiles.IsRefusal(e)) { Unsaved = e; }
    }
}
