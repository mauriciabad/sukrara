// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;

namespace Sukrara.Testing;

/// <summary>Locates <c>contracts/</c> for tests: <c>SUKRARA_CONTRACTS</c> when set, else the first <c>contracts/</c>
/// folder found walking up from the test's build output. Test-only: the shipped app never reads the repo.</summary>
public static class Contracts
{
    public static readonly string Root = Find();

    static string Find()
    {
        var env = Environment.GetEnvironmentVariable("SUKRARA_CONTRACTS");
        if (!string.IsNullOrEmpty(env)) return env;
        foreach (var start in new[] { AppContext.BaseDirectory, Environment.CurrentDirectory })
        {
            for (var dir = new DirectoryInfo(start); dir != null; dir = dir.Parent)
            {
                var candidate = Path.Combine(dir.FullName, "contracts");
                if (File.Exists(Path.Combine(candidate, "graph", "README.md"))) return candidate;
            }
        }
        throw new DirectoryNotFoundException(
            $"contracts/ not found above {AppContext.BaseDirectory}; set SUKRARA_CONTRACTS");
    }

    /// <summary><c>contracts/&lt;path&gt;</c>, e.g. <c>Contracts.Url("alerts/scenarios")</c>.</summary>
    public static string Url(string path) => path.Length == 0 ? Root : Path.Combine(Root, path.Replace('/', Path.DirectorySeparatorChar));

    public static bool Exists(string path) => File.Exists(Url(path)) || Directory.Exists(Url(path));

    public static string Text(string path) => File.ReadAllText(Url(path));

    /// <summary>A JSON file under <c>contracts/</c> as an object (a missing or broken file fails the test that asks).
    /// </summary>
    public static Json Object(string path)
    {
        using var doc = JsonDocument.Parse(Text(path));
        return new Json(doc.RootElement.Clone());
    }

    /// <summary>The <c>cases</c> of every <c>*.json</c> in <paramref name="folder"/> (or of one file when it ends in
    /// <c>.json</c>), named "file: case".</summary>
    public static IEnumerable<Json> Cases(string folder)
    {
        var files = folder.EndsWith(".json", StringComparison.Ordinal)
            ? [folder]
            : Directory.GetFiles(Url(folder), "*.json").Select(f => $"{folder}/{Path.GetFileName(f)}")
                .OrderBy(f => f, StringComparer.Ordinal).ToArray();
        foreach (var file in files)
            foreach (var c in Object(file).Array("cases"))
                yield return c.Named($"{file}: {c.String("name") ?? "?"}");
    }
}

/// <summary>One immutable JSON object from a fixture (the Mac tests' <c>JSON</c>).</summary>
public readonly struct Json(JsonElement element, string? name = null)
{
    public JsonElement Element { get; } = element;
    public string Name => name ?? String("name") ?? "?";
    public Json Named(string n) => new(Element, n);
    public override string ToString() => Name;

    /// <summary>The value of <paramref name="key"/>; null when it is missing or JSON null.</summary>
    public JsonElement? this[string key] =>
        Element.ValueKind == JsonValueKind.Object && Element.TryGetProperty(key, out var v)
        && v.ValueKind != JsonValueKind.Null ? v : null;

    /// <summary>Whether <paramref name="key"/> is there, also as JSON null.</summary>
    public bool Has(string key) => Element.ValueKind == JsonValueKind.Object && Element.TryGetProperty(key, out _);

    public double? Number(string key) => this[key] is { ValueKind: JsonValueKind.Number } v ? v.GetDouble() : null;
    public string? String(string key) => this[key] is { ValueKind: JsonValueKind.String } v ? v.GetString() : null;
    public bool? Bool(string key) =>
        this[key] is { ValueKind: JsonValueKind.True or JsonValueKind.False } v ? v.GetBoolean() : null;
    public Json Child(string key) => new(this[key] ?? default);
    public Json Expect => Child("expect");
    public IEnumerable<Json> Array(string key) =>
        this[key] is { ValueKind: JsonValueKind.Array } v ? v.EnumerateArray().Select(e => new Json(e)) : [];
    public IEnumerable<string> Keys =>
        Element.ValueKind == JsonValueKind.Object ? Element.EnumerateObject().Select(p => p.Name) : [];
}
