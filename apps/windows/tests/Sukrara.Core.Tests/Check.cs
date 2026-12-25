// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using Sukrara.Core;

namespace Sukrara.Testing;

/// <summary>Collects every mismatch of a contract's cases with the case's name, then fails once with all of
/// them.</summary>
sealed class Check
{
    readonly List<string> wrong = [];
    int seen;

    public void Equal<T>(T want, T got, string name)
    {
        seen++;
        if (!EqualityComparer<T>.Default.Equals(want, got)) wrong.Add($"{name}: {Text(got)}, expected {Text(want)}");
    }

    public void Same<T>(IEnumerable<T> want, IEnumerable<T> got, string name) =>
        Equal(want.ToValueList(), got.ToValueList(), name);

    public void True(bool ok, string name) => Equal(true, ok, name);

    /// <summary>Numbers within <paramref name="by"/>, or both null.</summary>
    public void Near(double? want, double? got, string name, double by = 1e-6)
    {
        seen++;
        if (want is { } w && got is { } g ? Math.Abs(w - g) >= by : want != got)
            wrong.Add($"{name}: {Text(got)}, expected {Text(want)}");
    }

    static string Text<T>(T x) => x is null ? "null" : Convert.ToString(x, CultureInfo.InvariantCulture) ?? "null";

    /// <summary>Fails when anything was wrong, or when fewer than <paramref name="atLeast"/> things were
    /// checked.</summary>
    public void Done(int atLeast = 1)
    {
        Assert.True(wrong.Count == 0, $"{wrong.Count} wrong:\n{string.Join("\n", wrong)}");
        Assert.True(seen >= atLeast, $"only {seen} checked");
    }
}

/// <summary>A fixture's values as the tests read them; a missing key and JSON null are null.</summary>
static class Fixture
{
    extension(Json j)
    {
        public long? Long(string key) => j.Number(key) is { } n ? Num.Long(n) : null;
        public int? Int(string key) => j.Number(key) is { } n ? Num.Int(n) : null;
        public string Text(string key) => j.String(key) ?? throw new KeyNotFoundException($"{j.Name}: no {key}");
        public T? Raw<T>(string key) where T : struct, Enum => RawValues.FromRawValue<T>(j.String(key));
        public T Enum<T>(string key) where T : struct, Enum =>
            j.Raw<T>(key) ?? throw new KeyNotFoundException($"{j.Name}: no {typeof(T).Name} {j.String(key)}");
        public ValueList<string> Strings(string key) => [.. j.Array(key).Select(e => e.Element.GetString()!)];
        /// <summary>The items of a list in the fixture's lists: <c>[["LO", 1], …]</c>.</summary>
        public JsonElement[] Items => [.. j.Element.EnumerateArray()];
        /// <summary>An object, or null when it is missing or JSON null.</summary>
        public Json? Object(string key) => j[key] is { } e ? new Json(e) : null;
    }

    extension(JsonElement e)
    {
        public double? Num => e.ValueKind == JsonValueKind.Number ? e.GetDouble() : null;
        public string? Str => e.ValueKind == JsonValueKind.String ? e.GetString() : null;
    }
}
