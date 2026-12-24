// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Frozen;
using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The windows' texts, keyed by their English (L10n.swift). A text the Mac has too comes from the Mac's String
/// Catalog, so both apps always say the same; what only Windows says is in <c>Resources/Strings.json</c>
/// and <c>Resources/Strings/</c>.</summary>
static partial class L10n
{
    static readonly Lazy<FrozenDictionary<string, string>> spanish = new(() => Load("es"));
    /// <summary>The Mac's few texts whose English isn't their key ("End" is shown as "Ends").</summary>
    static readonly Lazy<FrozenDictionary<string, string>> english = new(() => Load("en"));

    /// <summary><paramref name="key"/>'s text in the person's language.</summary>
    public static string T(string key) =>
        (AppLanguage.Current == AppLanguage.Es ? spanish : english).Value.GetValueOrDefault(key, key);

    /// <summary>A text with values in it: <c>F($"Sukrara · reading at {time}")</c>, looked up as the Mac's catalog writes
    /// it ("Sukrara · reading at %@"). A value may say how it is written (<c>{dose:0.0}</c>), in the person's language.
    /// </summary>
    public static string F(FormattableString text) => Fill(T(Key(text)), Written(text));

    /// <summary><paramref name="text"/> (a number with a point) with the decimal separator numbers are written with here
    /// ("2.5" / "2,5").</summary>
    public static string Decimal(string text) =>
        text.Replace(".", AppLanguage.Current.Locale.NumberFormat.NumberDecimalSeparator);

    /// <summary>Whether a catalog has <paramref name="key"/> (the tests ask for every text of the app).</summary>
    public static bool Has(string key) => spanish.Value.ContainsKey(key);

    /// <summary>The catalog's key of an interpolated text: %@ for a text, %lld for a whole number.</summary>
    internal static string Key(FormattableString text)
    {
        var args = Written(text);
        var marks = new object[args.Length];
        for (var i = 0; i < args.Length; i++) marks[i] = args[i] is int or long ? "%lld" : "%@";
        return string.Format(CultureInfo.InvariantCulture, text.Format, marks);
    }

    [GeneratedRegex(@"\{(\d+):([^}]*)\}")]
    private static partial Regex Formatted();

    /// <summary>The values of an interpolated text: one with a format is a text from here on, else it would be said
    /// unrounded.</summary>
    static object?[] Written(FormattableString text)
    {
        var args = text.GetArguments();
        foreach (Match m in Formatted().Matches(text.Format))
        {
            var i = int.Parse(m.Groups[1].ValueSpan, CultureInfo.InvariantCulture);
            if (args[i] is IFormattable value) args[i] = value.ToString(m.Groups[2].Value, AppLanguage.Current.Locale);
        }
        return args;
    }

    /// <summary><paramref name="text"/> with its marks replaced: in order (%@, %lld) or by their number (%2$@), which a
    /// translation uses to say them in another order.</summary>
    internal static string Fill(string text, params object?[] args)
    {
        var o = new StringBuilder(text.Length + 16);
        var next = 0;
        for (var i = 0; i < text.Length; i++)
        {
            if (text[i] != '%') { o.Append(text[i]); continue; }
            var j = i + 1;
            var number = 0;
            while (j < text.Length && char.IsAsciiDigit(text[j])) number = number * 10 + (text[j++] - '0');
            var numbered = number > 0 && j < text.Length && text[j] == '$';
            if (numbered) j++;
            else j = i + 1;
            var length = text.AsSpan(j).StartsWith("@") ? 1 : text.AsSpan(j).StartsWith("lld") ? 3 : 0;
            var index = numbered ? number - 1 : next;
            // a "%" that isn't a mark is a "%": "82%"
            if (length == 0 || index >= args.Length) { o.Append('%'); continue; }
            if (!numbered) next++;
            o.Append(Convert.ToString(args[index], AppLanguage.Current.Locale));
            i = j + length - 1;
        }
        return o.ToString();
    }

    static FrozenDictionary<string, string> Load(string language)
    {
        var all = new Dictionary<string, string>();
        using (var mac = JsonDocument.Parse(Resource("Localizable.xcstrings")))
            foreach (var entry in mac.RootElement.GetProperty("strings").EnumerateObject())
                if (entry.Value.TryGetProperty("localizations", out var l) && l.TryGetProperty(language, out var said)
                    && said.TryGetProperty("stringUnit", out var unit))
                    all[entry.Name] = unit.GetProperty("value").GetString()!;
        // what only Windows says is keyed by its English
        foreach (var name in language == "es" ? Own : [])
        {
            using var own = JsonDocument.Parse(Resource(name));
            foreach (var entry in own.RootElement.EnumerateObject()) all[entry.Name] = entry.Value.GetString()!;
        }
        return all.ToFrozenDictionary();
    }

    /// <summary>The catalogs of what only Windows says.</summary>
    internal static IEnumerable<string> Own => typeof(L10n).Assembly.GetManifestResourceNames()
        .Where(n => n.StartsWith("Strings", StringComparison.Ordinal) && n.EndsWith(".json", StringComparison.Ordinal));

    internal static Stream Resource(string name) => typeof(L10n).Assembly.GetManifestResourceStream(name)
        ?? throw new InvalidOperationException($"{name} isn't in the app");
}
