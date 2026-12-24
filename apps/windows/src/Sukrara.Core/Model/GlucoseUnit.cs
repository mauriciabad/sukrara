// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core;

/// <summary>THE glucose unit of every number a person reads or types (setting <c>general.unit</c>;
/// contracts/settings/units.json): a setting, never derived from the region. Values are stored, sent, alerted on and
/// exported in mg/dL; mmol/L is only how they are shown and typed. Every surface writes a glucose value or rate through
/// <c>Format</c> / <c>RateText</c>, and every input turns a typed value back with <c>Stored</c>: one conversion and one
/// format.</summary>
public enum GlucoseUnit { Mgdl, Mmol }

public static class GlucoseUnits
{
    extension(GlucoseUnit unit)
    {
        /// <summary>mg/dL per mmol/L: glucose's molar mass / 10 (units.json <c>factor</c>).</summary>
        public static double MgdlPerMmol => 18.0182;

        /// <summary>"mg/dL" / "mmol/L".</summary>
        public string Symbol => unit == GlucoseUnit.Mgdl ? "mg/dL" : "mmol/L";

        /// <summary>"mg/dL/min" / "mmol/L/min".</summary>
        public string RateSymbol => unit == GlucoseUnit.Mgdl ? "mg/dL/min" : "mmol/L/min";

        /// <summary>Decimals of a value.</summary>
        public int Decimals => unit == GlucoseUnit.Mgdl ? 0 : 1;

        /// <summary>Decimals of a rate.</summary>
        public int RateDecimals => unit == GlucoseUnit.Mgdl ? 1 : 2;

        /// <summary>What a screen reader says for the unit.</summary>
        public string Spoken => unit == GlucoseUnit.Mgdl ? "milligrams per decilitre" : "millimoles per litre";

        /// <summary>mg/dL (or mg/dL/min) as a number of this unit, rounded to <paramref name="decimals"/> half away
        /// from zero.</summary>
        public double Shown(double mgdl, int? decimals = null) =>
            Round(unit == GlucoseUnit.Mmol ? mgdl / GlucoseUnit.MgdlPerMmol : mgdl, decimals ?? unit.Decimals);

        /// <summary>A number of this unit (typed or picked) → mg/dL on <paramref name="step"/> (a threshold typed in
        /// mmol/L lands on whole mg/dL).</summary>
        public double Stored(double value, double step = 1) =>
            Num.Rounded((unit == GlucoseUnit.Mmol ? value * GlucoseUnit.MgdlPerMmol : value) / step) * step;

        /// <summary>A value as written, without the unit: "112", "6.2" / "6,2" (the language's decimal
        /// separator).</summary>
        public string Format(int mgdl, CultureInfo? locale = null) =>
            Number(unit.Shown(mgdl), unit.Decimals, locale);

        /// <summary>A trend rate (mg/dL/min) as written in this unit per minute, without the unit: "2.0" /
        /// "0.11".</summary>
        public string RateText(double mgdlPerMin, CultureInfo? locale = null) =>
            Number(unit.Shown(mgdlPerMin, unit.RateDecimals), unit.RateDecimals, locale);
    }

    static double Round(double x, int decimals)
    {
        var p = Math.Pow(10, decimals);
        var r = Math.Floor(Math.Abs(x) * p + 0.5) / p;
        return x < 0 && r != 0 ? -r : r;
    }

    static string Number(double v, int decimals, CultureInfo? locale) =>
        v.ToString("F" + decimals, CultureInfo.InvariantCulture)
            .Replace(".", (locale ?? CultureInfo.CurrentCulture).NumberFormat.NumberDecimalSeparator);
}
