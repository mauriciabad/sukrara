// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core;

/// <summary>Active insulin and rates as written (contracts/pump/README.md "Amounts"; cases/amounts.json): 2 decimals
/// under 1, 1 from 1 (0.25, 2.4, 12.6), half away from zero after a stored float's noise goes, trailing zeros dropped,
/// the source's minus as "−" and never on 0. Doses stay exact through <see cref="AmountText"/>.</summary>
public static class PumpAmount
{
    public const string Minus = "−";

    /// <summary>The bare number, <paramref name="separator"/> between whole and decimals: "0.25", "2.4", "0", "−0.3".
    /// </summary>
    public static string Number(double a, string separator = ".")
    {
        static string Text(long n) => n.ToString(CultureInfo.InvariantCulture);
        var m = Math.Min(Num.Long(Math.Abs(a) * 1000), long.MaxValue - 50); // room for the rounding below
        var hundredths = (m + 5) / 10;
        if (hundredths == 0) return "0";
        string text;
        if (hundredths < 100)
        {
            text = "0" + separator + Text(hundredths).PadLeft(2, '0').TrimEnd('0');
        }
        else
        {
            var tenths = (m + 50) / 100;
            text = Text(tenths / 10) + (tenths % 10 == 0 ? "" : separator + Text(tenths % 10));
        }
        return (a < 0 ? Minus : "") + text;
    }

    public static string Of(double a, CultureInfo locale) => Number(a, locale.NumberFormat.NumberDecimalSeparator);

    /// <summary>Active insulin with its unit: "2.4u".</summary>
    public static string Units(double a, CultureInfo locale) => Of(a, locale) + "u";

    /// <summary>A rate: "0.57u/h", or <paramref name="shortened"/> (the Mac's <c>short</c>) "0.57/h" when room is
    /// short. </summary>
    public static string Rate(double uh, CultureInfo locale, bool shortened = false) =>
        Of(uh, locale) + (shortened ? "/h" : "u/h");
}
