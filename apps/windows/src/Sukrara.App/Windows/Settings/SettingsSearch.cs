// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The search of the settings: every row of every page, by its title and what it is, read from the same forms the
/// pages are drawn from (Windows' own: the Mac has no search).</summary>
static class SettingsSearch
{
    /// <summary>A row found.</summary>
    /// <param name="Path">Where it is: "Alerts › Very low".</param>
    /// <param name="Open">Opens its page.</param>
    public sealed record Found(string Title, string? Detail, string Path, Action Open)
    {
        /// <summary>As the search's list shows it.</summary>
        public override string ToString() => $"{Title} — {Path}";
    }

    /// <summary>What can be found: the pages by their name, then their rows, in the pages' order.</summary>
    static IEnumerable<Found> All(SettingsHost host)
    {
        var model = host.Model;
        foreach (var pane in SettingsPane.AllCases)
        {
            if (model.Missing(pane) != null || SettingsForms.Of(pane, host) is not { } form) continue;
            yield return new Found(pane.Title, pane.Help, L10n.T("Settings"), () => model.Go(pane));
            foreach (var row in Rows(form)) yield return new Found(row.Title, row.Detail, pane.Title, () => model.Go(pane));
            foreach (var page in pane.Pages.Where(p => SourcePane.HasPage(host, p)))
            {
                void Open()
                {
                    model.Go(pane);
                    model.Open(page);
                }
                var path = $"{pane.Title} › {page.Title}";
                yield return new Found(page.Title, null, pane.Title, Open);
                foreach (var row in Rows(SettingsForms.Of(page, host)))
                    yield return new Found(row.Title, row.Detail, path, Open);
            }
        }
    }

    /// <summary>The rows that set or say something of their own: not the previews, nor the doors to other pages (the page
    /// itself is found).</summary>
    static IEnumerable<SettingsRow> Rows(SettingsForm form) =>
        form.Rows.Where(r => r is not (PreviewRow or PageRow or NoticeRow or PictureRow or StatusRow or MapRow));

    /// <summary>The rows with every word of <paramref name="text"/>, titles that begin with it first, twenty at most;
    /// capitals and accents don't matter.</summary>
    public static IReadOnlyList<Found> Find(SettingsHost host, string text)
    {
        var words = text.Split(' ', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
        if (words.Length == 0) return [];
        return
        [
            .. All(host).Where(f => words.All(w => Has(f.Title, w) || Has(f.Detail, w) || Has(f.Path, w)))
                .DistinctBy(f => (f.Title, f.Path))
                .OrderBy(f => words.All(w => Has(f.Title, w)) ? Begins(f.Title, text.Trim()) ? 0 : 1 : 2).Take(20),
        ];
    }

    const CompareOptions Loose = CompareOptions.IgnoreCase | CompareOptions.IgnoreNonSpace;

    static bool Has(string? text, string word) =>
        text != null && CultureInfo.InvariantCulture.CompareInfo.IndexOf(text, word, Loose) >= 0;

    static bool Begins(string text, string start) =>
        CultureInfo.InvariantCulture.CompareInfo.IsPrefix(text, start, Loose);
}
