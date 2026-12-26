// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core;

/// <summary>The language Sukrara speaks where no resource file reaches (the card's words, the widget's, the mute
/// lines): Spanish when Windows is displayed in it, else English, the same choice the resources make for the
/// windows.</summary>
public enum AppLanguage { En, Es }

public static class AppLanguages
{
    extension(AppLanguage language)
    {
        /// <summary>The locale every number is written in: this PC's own when Windows is displayed in this language, so
        /// the decimal separator is its region's or the one chosen in Windows' settings ("4,5u" in English with Spain's
        /// formats, as in every other app and on Android), else the language's.</summary>
        public CultureInfo Locale
        {
            get
            {
#if DEBUG
                if (forced.Value != null) return CultureInfo.GetCultureInfo(language.RawValue);
#endif
                return language.LocaleOn(CultureInfo.CurrentCulture, CultureInfo.CurrentUICulture);
            }
        }

        /// <summary><c>Locale</c> on a PC with <paramref name="formats"/>, displayed in <paramref name="display"/>
        /// (Windows keeps the two apart; a Mac has one locale for both).</summary>
        internal CultureInfo LocaleOn(CultureInfo formats, CultureInfo display)
        {
            var own = CultureInfo.GetCultureInfo(language.RawValue);
            if (display.TwoLetterISOLanguageName != language.RawValue) return own;
            if (formats.TwoLetterISOLanguageName == language.RawValue) return formats;
            var mixed = (CultureInfo)own.Clone();
            mixed.NumberFormat = (NumberFormatInfo)formats.NumberFormat.Clone();
            return CultureInfo.ReadOnly(mixed);
        }

        public static AppLanguage Current
        {
            get
            {
#if DEBUG
                if (forced.Value is { } f) return f;
#endif
                return CultureInfo.CurrentUICulture.TwoLetterISOLanguageName == "es" ? AppLanguage.Es : AppLanguage.En;
            }
        }

#if DEBUG
        /// <summary>Snapshots render one language whatever the PC's (<c>Sukrara.Snap …-es</c>). Debug builds only, and
        /// only in the flow that sets it: tests run in parallel.</summary>
        public static AppLanguage? Forced
        {
            get => forced.Value;
            set => forced.Value = value;
        }
#endif
    }

#if DEBUG
    static readonly AsyncLocal<AppLanguage?> forced = new();
#endif
}
