// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core.Tests;

public class AppLanguageTests
{
    static CultureInfo C(string name) => CultureInfo.GetCultureInfo(name);

    /// <summary>Windows keeps the display language and the formats apart: with the first in Sukrara's language, the
    /// decimal separator is the formats' (the Mac's <c>en_ES</c>).</summary>
    [Theory]
    [InlineData("en-US", "en-US", "4.5")]
    [InlineData("en-US", "es-ES", "4,5")]
    [InlineData("en-GB", "en-GB", "4.5")]
    [InlineData("de-DE", "de-DE", "4.5")]  // Windows in another language than Sukrara's: the language's own
    public void EnglishFollowsThePCsRegion(string display, string formats, string want) =>
        Assert.Equal(want, AmountText.Of(4.5, AppLanguage.En.LocaleOn(C(formats), C(display))));

    [Theory]
    [InlineData("es-ES", "es-ES", "4,5")]
    [InlineData("es-MX", "es-MX", "4.5")]
    [InlineData("en-US", "en-US", "4,5")]
    public void SpanishToo(string display, string formats, string want) =>
        Assert.Equal(want, AmountText.Of(4.5, AppLanguage.Es.LocaleOn(C(formats), C(display))));

#if DEBUG
    [Fact]
    public async Task AForcedLanguageStaysInItsFlow()
    {
        await Task.Run(() => AppLanguage.Forced = AppLanguage.Es, TestContext.Current.CancellationToken);
        Assert.Null(AppLanguage.Forced);
        AppLanguage.Forced = AppLanguage.Es;
        Assert.Equal(AppLanguage.Es, AppLanguage.Current);
        Assert.Equal("es", AppLanguage.Current.Locale.Name);
    }
#endif
}
