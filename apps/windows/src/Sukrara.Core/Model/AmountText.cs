// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core;

/// <summary>A treatment amount as the person reads it (contracts/treatments/amounts.json): insulin exactly as dosed, to
/// the 0.001 u a pump doses in (a MiniMed's 0.025 u steps: "1.95", "1.725", "0.025"), trailing zeros dropped ("2",
/// "2.5"), with the language's decimal separator (Spanish "1,95"), like <see cref="GlucoseUnits"/>' <c>Format</c>;
/// never rounded to fewer decimals. A stored float's noise goes first (1.9500000476 → "1.95"). Carbs are whole grams
/// (<see cref="Grams"/>). The card, its labels, its rings and the treatment windows write an amount through here; the
/// wire formats keep their point. </summary>
public static class AmountText
{
    public static string Of(double a, CultureInfo locale) => Exact(a, locale.NumberFormat.NumberDecimalSeparator);

    /// <summary><paramref name="a"/> to 0.001, trailing zeros dropped, <paramref name="separator"/> between the whole
    /// part and the decimals: "1.95", "12", "0.025".</summary>
    public static string Exact(double a, string separator = ".")
    {
        var m = Num.Long(Math.Abs(a) * 1000);
        var sign = a < 0 && m > 0 ? "-" : "";
        var frac = (m % 1000).ToString("000", CultureInfo.InvariantCulture).TrimEnd('0');
        return sign + (m / 1000).ToString(CultureInfo.InvariantCulture) + (frac.Length == 0 ? "" : separator + frac);
    }

    /// <summary>Insulin units as the card writes them: "4.5u", "1,95u", "12u".</summary>
    public static string Units(double a, CultureInfo locale) => Of(a, locale) + "u";

    /// <summary>Carbs as the card writes them: whole grams, "30" (a fraction rounds: 12.5 → "13").</summary>
    public static string Grams(double a) => Num.Int(a).ToString(CultureInfo.InvariantCulture);
}
