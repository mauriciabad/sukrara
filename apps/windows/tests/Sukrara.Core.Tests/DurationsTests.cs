// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

public class DurationsTests
{
    static readonly Json root = Contracts.Object("settings/durations.json");

    static void Formats(Json from, DurationWords words)
    {
        var check = new Check();
        foreach (var (key, format) in new (string, Func<int, string>)[]
        {
            ("text", Durations.Text), ("compact", m => Durations.Compact(m, words)), ("whole", m => Durations.Whole(m, words)),
        })
        {
            Assert.NotEmpty(from.Array(key));
            foreach (var c in from.Array(key))
                check.Equal(c.Items[1].Str, format(c.Items[0].GetInt32()), $"{key}({c.Items[0]})");
        }
        check.Done();
    }

    [Fact]
    public void English() => Formats(root, DurationWords.En);

    [Fact]
    public void Spanish() => Formats(root.Child("es"), DurationWords.Es);

    [Fact]
    public void Parse()
    {
        var check = new Check();
        foreach (var c in root.Array("parse"))
            check.Equal((int?)c.Items[1].Num, Durations.Parse(c.Items[0].GetString()!), $"parse(\"{c.Items[0]}\")");
        check.Done(atLeast: 20);
    }

    /// <summary>A compact duration of a single unit of 1, for the plural it agrees with ("queda 1 min", "quedan 1 h 5
    /// min"). </summary>
    [Fact]
    public void CompactIsOneOnlyForASingleUnitOfOne()
    {
        Assert.All([1, 60], m => Assert.True(Durations.CompactIsOne(m)));
        Assert.All([0, 2, 65, 120, 400, 2880], m => Assert.False(Durations.CompactIsOne(m)));
    }

    /// <summary>A length Narrator reads in full words, so a compact "15m" is never "15 metres" (#181).</summary>
    [Theory]
    [InlineData(15, AppLanguage.En, "15 minutes")]
    [InlineData(60, AppLanguage.En, "1 hour")]
    [InlineData(90, AppLanguage.En, "1 hour, 30 minutes")]
    [InlineData(0, AppLanguage.En, "0 minutes")]
    [InlineData(5, AppLanguage.Es, "5 minutos")]
    [InlineData(60, AppLanguage.Es, "1 hora")]
    public void SpokenInFullWords(int minutes, AppLanguage language, string want) =>
        Assert.Equal(want, Durations.Spoken(minutes, language));

    [Fact]
    public void APartialMinuteLeftCountsAsOne()
    {
        Assert.Equal([0, 1, 1, 2], new[] { -5, 0.5 + 1, 60, 61 }.Select(Durations.MinutesLeft));
        Assert.Equal("1 min", Durations.TextOfSeconds(59));
    }
}
