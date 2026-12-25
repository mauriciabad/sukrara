// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.RegularExpressions;
using Sukrara.Core;

namespace Sukrara.App.Tests;

public partial class L10nTests
{
    [Fact]
    public void AKeyIsWrittenAsTheMacsCatalogWritesIt()
    {
        var (time, n) = ("9:41", 3);
        Assert.Equal("Sukrara · reading at %@", L10n.Key($"Sukrara · reading at {time}"));
        Assert.Equal("%lld of %@", L10n.Key($"{n} of {time}"));
        Assert.True(L10n.Has("Sukrara · reading at %@"));
    }

    /// <summary>A dose is said as rounded, and in the person's own numbers.</summary>
    [Fact]
    public void AValueKeepsTheFormatItIsWrittenWith()
    {
        var dose = 2.4999999;
        Assert.Equal("%@ U", L10n.Key($"{dose:0.0} U"));
        Assert.Equal("%@ of %lld", L10n.Key($"{3:00} of {7}"));
        AppLanguage.Forced = AppLanguage.En;
        Assert.Equal("2.5 xyz", L10n.F($"{dose:0.0} xyz"));
        AppLanguage.Forced = AppLanguage.Es;
        Assert.Equal("2,5 xyz", L10n.F($"{dose:0.0} xyz"));
    }

    /// <summary>The Mac's catalog also says some English otherwise than its key.</summary>
    [Fact]
    public void ItsEnglishIsTheCatalogsToo()
    {
        AppLanguage.Forced = AppLanguage.En;
        Assert.Equal("Ends", L10n.T("End"));
        Assert.Equal("nobody says this", L10n.T("nobody says this"));
    }

    [Fact]
    public void TheMarksAreFilledInOrderOrByNumber()
    {
        Assert.Equal("a b", L10n.Fill("%@ %@", "a", "b"));
        Assert.Equal("b a", L10n.Fill("%2$@ %1$@", "a", "b"));
        Assert.Equal("82% of 7", L10n.Fill("82% of %lld", 7));
        Assert.Equal("100%", L10n.Fill("100%"));
        Assert.Equal("a %@", L10n.Fill("%@ %@", "a"));
    }

    [GeneratedRegex(@"L10n\.T\(\s*""((?:[^""\\]|\\.)*)""|\{\w+:T\s+(?:Key=)?'((?:[^'\\]|\\.)*)'\}", RegexOptions.CultureInvariant)]
    private static partial Regex Plain();

    [GeneratedRegex(@"L10n\.F\(\s*\$""((?:[^""\\]|\\.)*)""", RegexOptions.CultureInvariant)]
    private static partial Regex Interpolated();

    /// <summary>Every text the code asks for is in a catalog: one that isn't would show in English to someone who reads
    /// Spanish.</summary>
    [Fact]
    public void EveryTextOfTheAppHasItsSpanish()
    {
        var src = Path.GetFullPath(Path.Combine(Testing.Contracts.Root, "..", "apps", "windows", "src"));
        var missing = new List<string>();
        var found = 0;
        foreach (var file in Directory.EnumerateFiles(src, "*.*", SearchOption.AllDirectories)
            .Where(f => f.EndsWith(".cs", StringComparison.Ordinal) || f.EndsWith(".xaml", StringComparison.Ordinal)))
        {
            var text = File.ReadAllText(file);
            var keys = Plain().Matches(text).Select(m => m.Groups[1].Success ? m.Groups[1].Value : m.Groups[2].Value)
                .Select(Regex.Unescape);
            // an interpolated key: its marks may be of either kind
            var marked = Interpolated().Matches(text).Select(m => Regex.Replace(m.Groups[1].Value, @"\{[^}]*\}", "%@"));
            foreach (var key in keys)
            {
                found++;
                if (!L10n.Has(key)) missing.Add($"{Path.GetFileName(file)}: {key}");
            }
            foreach (var key in marked)
            {
                found++;
                if (!Marks(key).Any(L10n.Has)) missing.Add($"{Path.GetFileName(file)}: {key}");
            }
        }
        Assert.True(found > 3, "the search finds the app's texts");
        Assert.Empty(missing);
    }

    /// <summary>The keys <paramref name="key"/> can be in a catalog: the source doesn't tell which of its marks stand for a
    /// text (%@) and which for a whole number (%lld).</summary>
    static IEnumerable<string> Marks(string key) => key.IndexOf("%@", StringComparison.Ordinal) is >= 0 and var at
        ? from rest in Marks(key[(at + 2)..]) from mark in new[] { "%@", "%lld" } select key[..at] + mark + rest
        : [key];

    [Fact]
    public void WindowsOwnTextsAreOnlyThoseTheMacDoesntHave()
    {
        using var mac = JsonDocument.Parse(L10n.Resource("Localizable.xcstrings"));
        var theirs = mac.RootElement.GetProperty("strings");
        var seen = new HashSet<string>();
        // every one of them at once, not the first: they come in groups
        var twice = new List<string>();
        foreach (var name in L10n.Own)
        {
            using var own = JsonDocument.Parse(L10n.Resource(name));
            foreach (var e in own.RootElement.EnumerateObject())
            {
                if (theirs.TryGetProperty(e.Name, out _)) twice.Add($"{name}: the Mac's catalog has '{e.Name}'");
                if (!seen.Add(e.Name)) twice.Add($"{name}: '{e.Name}' is in two of Windows' catalogs");
            }
        }
        Assert.True(twice.Count == 0, string.Join("\n", twice));
        Assert.NotEmpty(seen);
    }
}
