// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.RegularExpressions;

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
                if (!L10n.Has(key) && !L10n.Has(key.Replace("%@", "%lld"))) missing.Add($"{Path.GetFileName(file)}: {key}");
            }
        }
        Assert.True(found > 3, "the search finds the app's texts");
        Assert.Empty(missing);
    }

    [Fact]
    public void WindowsOwnTextsAreOnlyThoseTheMacDoesntHave()
    {
        using var own = JsonDocument.Parse(L10n.Resource("Strings.json"));
        using var mac = JsonDocument.Parse(L10n.Resource("Localizable.xcstrings"));
        var theirs = mac.RootElement.GetProperty("strings");
        Assert.Empty(own.RootElement.EnumerateObject().Where(e => theirs.TryGetProperty(e.Name, out _)).Select(e => e.Name));
    }
}
