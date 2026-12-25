// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text;

namespace Sukrara.Core;

/// <summary>The Add treatment form's rules (contracts/treatments/treatment-form.json): what the fields keep of typed
/// text, the limits, rounding, the entries Save creates and when they happened (<see cref="When"/>).</summary>
public static partial class TreatmentForm
{
    public const double MaxUnits = 100;
    public const double MaxGrams = 500;

    public abstract record Amount
    {
        Amount() { }
        public sealed record Empty : Amount;
        public sealed record Invalid : Amount;
        public sealed record Value(double Of) : Amount;
    }

    /// <summary>What an amount field keeps of a typed text: ASCII digits, <c>.</c> and <c>,</c>, at most 5 characters.
    /// </summary>
    public static string FilterAmount(string s) =>
        string.Concat(s.Where(c => char.IsAsciiDigit(c) || c is '.' or ',').Take(5));

    /// <summary>What the note keeps: one line (a line break becomes a space); a change past the byte limit is refused.
    /// </summary>
    public static string FilterNote(string text, string old)
    {
        var s = text.Replace("\r\n", " ").Replace('\r', ' ').Replace('\n', ' ');
        return Encoding.UTF8.GetByteCount(s) <= Treatment.NoteBytes ? s : old;
    }

    /// <summary>"4", "4.5" (insulin in 0.1u steps) or whole grams; <c>Invalid</c> past the limits, at 0 or 0 after
    /// rounding. </summary>
    public static Amount Parse(string s, bool grams)
    {
        var t = s.Trim().Replace(',', '.');
        if (t.Length == 0) return new Amount.Empty();
        if (!double.TryParse(t, NumberStyles.Float, CultureInfo.InvariantCulture, out var v) || !double.IsFinite(v)
            || v <= 0 || v > (grams ? MaxGrams : MaxUnits)) return new Amount.Invalid();
        var a = grams ? Num.Rounded(v) : Num.Rounded(v * 10) / 10;
        return a > 0 ? new Amount.Value(a) : new Amount.Invalid();
    }

    /// <summary>The four fields as typed.</summary>
    public sealed record Fields(string Rapid = "", string Long = "", string Carbs = "", string Note = "")
    {
        public ValueList<(Treatment.Kind Kind, Amount Amount)> Amounts =>
        [
            (Treatment.Kind.Rapid, Parse(Rapid, grams: false)), (Treatment.Kind.Long, Parse(Long, grams: false)),
            (Treatment.Kind.Carbs, Parse(Carbs, grams: true)),
        ];

        public bool HasInvalidAmount => Amounts.Any(a => a.Amount is Amount.Invalid);

        /// <summary>The entries Save creates in kind order; null = an invalid amount (Save disabled).</summary>
        public ValueList<(Treatment.Kind Kind, double Amount, string Note)>? Entries
        {
            get
            {
                if (HasInvalidAmount) return null;
                var o = new List<(Treatment.Kind, double, string)>();
                foreach (var (k, a) in Amounts)
                    if (a is Amount.Value v) o.Add((k, v.Of, ""));
                var n = Note.Trim();
                if (n.Length > 0) o.Add((Treatment.Kind.Note, 0, Treatment.Truncated(n)));
                return [.. o];
            }
        }

        public bool CanSave => Entries is { Count: > 0 };

        /// <summary>The entries as treatments written by this PC at <paramref name="t"/> (epoch s), version
        /// <paramref name="u"/> (epoch ms).</summary>
        public ValueList<Treatment> Treatments(long t, long u) =>
            [.. (Entries ?? []).Select(e => new Treatment(e.Kind, e.Amount, t, u, Treatment.Origin.Mac, e.Note))];
    }
}
