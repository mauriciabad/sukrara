// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The <i>Graph and metrics</i> guide says THE guide's words (contracts/guide/guide.json, Android's
/// GuideStringsTest the same) in both languages, and the panel's guide tip follows its rule (<see cref="GuideTip"/>,
/// Android's <c>BannerKind.LearnTheCard</c>).</summary>
public class GuideTextTests
{
    static readonly Json contract = Contracts.Object("guide/guide.json");

    /// <summary><paramref name="key"/> says what the contract does, in English and in Spanish.</summary>
    static void Same(string? en, string? es, string? key, string what)
    {
        Assert.True(en == key, $"{what}: {key}, the contract says {en}");
        if (key == null) return;
        AppLanguage.Forced = AppLanguage.Es;
        Assert.True(es == L10n.T(key), $"{what}: {L10n.T(key)}, the contract says {es}");
    }

    static void Same(Json words, string? key, string what) => Same(words.String("en"), words.String("es"), key, what);

    [Fact]
    public void EverySentenceIsTheContracts()
    {
        Same(contract.Child("title"), GuideText.TitleEnglish, "title");
        Same(contract.Child("summary"), GuideText.SummaryEnglish, "summary");
        Same(contract.Child("intro"), GuideText.IntroEnglish, "intro");
        Same(contract.Child("tip"), GuideText.TipEnglish, "tip");
        var items = 0;
        foreach (var section in contract.Array("sections"))
        {
            var id = section.String("id")!;
            Same(section, GuideText.SectionEnglish(id), id);
            foreach (var item in section.Array("items"))
            {
                items++;
                var name = item.String("id")!;
                Same(item, GuideText.English(name), name);
                Same(item.Child("name"), GuideText.NameEnglish(name), $"{name}'s name");
            }
        }
        Assert.Equal(Guide.Items.Count, items);
    }

    /// <summary>Every symbol the page shows has its name and every other item its sentence, read as it is ("90%"
    /// stays). </summary>
    [Fact]
    public void EveryItemHasItsWords()
    {
        AppLanguage.Forced = AppLanguage.En;
        foreach (var item in Guide.Items)
        {
            Assert.True((item.Part.Symbol ? GuideText.Name(item.Id) : GuideText.Sentence(item.Id)) != null, item.Id);
            Assert.NotEmpty(GuideText.Spoken(item.Id));
        }
        Assert.Equal("Rewards. Laurel from 90%, flowers from 95%, crown at 100%", GuideText.Spoken("metric-rewards"));
    }

    [Fact]
    public void TheTipShowsADayAfterTheFirstUseUntilClosed()
    {
        var first = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
        var day = first.AddSeconds(GuideTip.After);
        var f = new GuideTip.Facts { FirstUse = first };
        // the first day: not yet; a day on: shown
        Assert.False(GuideTip.Shows(f, first.AddHours(23)));
        Assert.True(GuideTip.Shows(f, day));
        // never while an alert is under way, another notice shows, setup is open or the card isn't shown
        Assert.False(GuideTip.Shows(f with { Alerting = true }, day));
        Assert.False(GuideTip.Shows(f with { OtherNotice = true }, day));
        Assert.False(GuideTip.Shows(f with { SetupDone = false }, day));
        Assert.False(GuideTip.Shows(f with { CardShown = false }, day));
        // closed (See examples or Not now): for good; an unknown first use: never
        Assert.False(GuideTip.Shows(f with { Closed = true }, day.AddDays(30)));
        Assert.False(GuideTip.Shows(new GuideTip.Facts(), day));
    }

    /// <summary>The first use is the data folder's creation: none before the first launch made it.</summary>
    [Fact]
    public void TheFirstUseIsTheDataFolders()
    {
        var paths = new SukraraPaths(Path.Combine(Path.GetTempPath(), $"guide-tip-{Guid.NewGuid()}"));
        Assert.Null(GuideTip.FirstUse(paths));
        Directory.CreateDirectory(paths.Root);
        try
        {
            Assert.InRange((DateTimeOffset.UtcNow - GuideTip.FirstUse(paths)!.Value).TotalSeconds, -5, 60);
        }
        finally { Directory.Delete(paths.Root); }
    }
}
