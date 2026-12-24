// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Frozen;
using System.Globalization;
using System.Text;
using System.Text.Json;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The windows' texts, keyed by their English (L10n.swift). A text the Mac has too comes from the Mac's String
/// Catalog, so both apps always say the same; what only Windows says is in <c>Resources/Strings.json</c>.</summary>
static class L10n
{
    static readonly Lazy<FrozenDictionary<string, string>> spanish = new(Load);

    /// <summary><paramref name="key"/>'s text in the person's language.</summary>
    public static string T(string key) =>
        AppLanguage.Current == AppLanguage.Es && spanish.Value.TryGetValue(key, out var es) ? es : key;

    /// <summary>A text with values in it: <c>F($"Sukrara · reading at {time}")</c>, looked up as the Mac's catalog writes
    /// it ("Sukrara · reading at %@").</summary>
    public static string F(FormattableString text) => Fill(T(Key(text)), text.GetArguments());

    /// <summary>Whether a catalog has <paramref name="key"/> (the tests ask for every text of the app).</summary>
    public static bool Has(string key) => spanish.Value.ContainsKey(key);

    /// <summary>The catalog's key of an interpolated text: %@ for a text, %lld for a whole number.</summary>
    internal static string Key(FormattableString text)
    {
        var args = text.GetArguments();
        var marks = new object[args.Length];
        for (var i = 0; i < args.Length; i++) marks[i] = args[i] is int or long ? "%lld" : "%@";
        return string.Format(CultureInfo.InvariantCulture, text.Format, marks);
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

    static FrozenDictionary<string, string> Load()
    {
        var all = new Dictionary<string, string>();
        using (var mac = JsonDocument.Parse(Resource("Localizable.xcstrings")))
            foreach (var entry in mac.RootElement.GetProperty("strings").EnumerateObject())
                if (entry.Value.TryGetProperty("localizations", out var l) && l.TryGetProperty("es", out var es)
                    && es.TryGetProperty("stringUnit", out var unit))
                    all[entry.Name] = unit.GetProperty("value").GetString()!;
        using (var own = JsonDocument.Parse(Resource("Strings.json")))
            foreach (var entry in own.RootElement.EnumerateObject()) all[entry.Name] = entry.Value.GetString()!;
        return all.ToFrozenDictionary();
    }

    internal static Stream Resource(string name) => typeof(L10n).Assembly.GetManifestResourceStream(name)
        ?? throw new InvalidOperationException($"{name} isn't in the app");
}
