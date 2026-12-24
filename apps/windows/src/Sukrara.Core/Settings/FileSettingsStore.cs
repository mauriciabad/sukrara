// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;

namespace Sukrara.Core;

/// <summary>This app's settings store (the Mac's <c>DefaultsSettingsStore</c>, Windows having no UserDefaults): one
/// JSON file (<see cref="SukraraPaths.Settings"/>), read once and written whole on each change, so it is never half
/// written. Keys come only from the generated <c>SettingsSpec.Keys</c> through <see cref="WindowsSettings"/>; a stored
/// value of the wrong type reads as the default. Used from any thread.</summary>
public sealed class FileSettingsStore : SettingsStoring
{
    static readonly JsonSerializerOptions options = new() { WriteIndented = true };

    readonly string path;
    readonly Lock gate = new();
    readonly SortedDictionary<string, JsonElement> values;

    /// <summary>A setting has a new value (its key), told on the thread that set it, once it is stored.</summary>
    public event Action<string>? Changed;

    /// <summary>Why the last change isn't in the file (a full disk…), null while it is. The value is in force all the
    /// same and the next change writes it too.</summary>
    public Exception? Unsaved { get; private set; }

    /// <summary>Reads <paramref name="path"/>; no file yet = nothing stored. A file that isn't settings is kept beside
    /// it (<c>settings.broken.json</c>) and the store starts empty. One that can't be read at all throws: starting
    /// empty would write over it.</summary>
    public FileSettingsStore(string path)
    {
        this.path = path;
        values = new SortedDictionary<string, JsonElement>(StringComparer.Ordinal);
        if (!File.Exists(path)) return;
        var stored = Patiently(() => File.ReadAllBytes(path));
        try
        {
            using var stream = new MemoryStream(stored);
            foreach (var (key, value) in JsonSerializer.Deserialize<Dictionary<string, JsonElement>>(stream)
                ?? throw new JsonException("null"))
                values[key] = value;
        }
        catch (JsonException)
        {
            values.Clear();
            Patiently(() => File.Move(path, BrokenPath(path), overwrite: true));
        }
    }

    /// <summary>Where a broken file is kept.</summary>
    public static string BrokenPath(string path) => Path.ChangeExtension(path, ".broken" + Path.GetExtension(path));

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
        lock (gate)
        {
            if (values.TryGetValue(spec.Key, out var stored) && JsonElement.DeepEquals(stored, next) && Unsaved == null)
                return;
            values[spec.Key] = next;
            try
            {
                Write();
                Unsaved = null;
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                Unsaved = e;
            }
        }
        Changed?.Invoke(spec.Key);
    }

    /// <summary>The whole file beside the old one, on the disk, then in its place.</summary>
    void Write()
    {
        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(path))!);
        var next = path + ".tmp";
        using (var file = new FileStream(next, FileMode.Create, FileAccess.Write, FileShare.None))
        {
            JsonSerializer.Serialize(file, values, options);
            file.Flush(flushToDisk: true);
        }
        Patiently(() => File.Move(next, path, overwrite: true));
    }

    /// <summary>A virus scanner or a backup holds a file for a moment: tried again for a quarter of a second.</summary>
    static T Patiently<T>(Func<T> body)
    {
        for (var attempt = 1; ; attempt++)
            try { return body(); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException && attempt < 6)
            {
                Thread.Sleep(50);
            }
    }

    static void Patiently(Action body) => Patiently(() => { body(); return true; });
}
