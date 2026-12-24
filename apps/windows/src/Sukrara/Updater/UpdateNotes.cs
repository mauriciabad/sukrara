// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.RegularExpressions;
using System.Xml;
using System.Xml.Linq;

namespace Sukrara.Desktop;

/// <summary>A piece of a paragraph that looks one way.</summary>
/// <param name="Link">Where it leads; null = nowhere.</param>
sealed record NoteRun(string Text, bool Bold = false, bool Italic = false, Uri? Link = null);

/// <summary>A paragraph of the notes.</summary>
/// <param name="Depth">How deep in lists it is: 0 = in none.</param>
/// <param name="Marked">The first of its item: it has the bullet.</param>
sealed record NoteParagraph(IReadOnlyList<NoteRun> Runs, int Depth = 0, bool Marked = false, bool Heading = false);

/// <summary>An update's notes, from the little HTML <c>tools/release/appcast.py</c> writes (paragraphs, headings, lists,
/// bold, italic, code, links). The feed isn't signed, so its notes are only text: nothing in them runs, and a link leads
/// only to Sukrara's own places.</summary>
static partial class UpdateNotes
{
    public static IReadOnlyList<NoteParagraph> Of(string html)
    {
        try
        {
            var root = XElement.Parse($"<notes>{html}</notes>", LoadOptions.PreserveWhitespace);
            var o = new List<NoteParagraph>();
            Blocks(root, 0, o);
            return o;
        }
        // notes that can't be read don't hold back an update
        catch (XmlException) { return []; }
    }

    static void Blocks(XElement parent, int depth, List<NoteParagraph> o)
    {
        var line = new List<NoteRun>();
        var marked = parent.Name == "li";
        void End(bool heading = false)
        {
            if (line.Any(r => !string.IsNullOrWhiteSpace(r.Text)))
            {
                o.Add(new NoteParagraph([.. line], depth, marked, heading));
                marked = false;
            }
            line.Clear();
        }
        foreach (var node in parent.Nodes())
            switch (node)
            {
                case XElement { Name.LocalName: "p" or "h3" } block:
                    End();
                    Runs(block, new NoteRun(""), line);
                    End(heading: block.Name == "h3");
                    break;
                case XElement { Name.LocalName: "ul" } list:
                    End();
                    foreach (var item in list.Elements("li")) Blocks(item, depth + 1, o);
                    break;
                default:
                    Runs(node, new NoteRun(""), line);
                    break;
            }
        End();
    }

    /// <summary>The runs of <paramref name="node"/>, each looking as what it is in says.</summary>
    static void Runs(XNode node, NoteRun look, List<NoteRun> o)
    {
        if (node is XText text) o.Add(look with { Text = Space().Replace(text.Value, " ") });
        if (node is not XElement e) return;
        var inside = e.Name.LocalName switch
        {
            "b" => look with { Bold = true },
            "i" => look with { Italic = true },
            "a" when Uri.TryCreate((string?)e.Attribute("href"), UriKind.Absolute, out var to) && IsOurs(to) =>
                look with { Link = to },
            _ => look,
        };
        foreach (var child in e.Nodes()) Runs(child, inside, o);
    }

    public static bool IsOurs(Uri link) =>
        link.Scheme == Uri.UriSchemeHttps && link.UserInfo.Length == 0
        && (link.Host == "sukrara.mauri.app"
            || link.Host == "github.com" && link.AbsolutePath.StartsWith("/mauriciabad/sukrara/", StringComparison.Ordinal));

    [GeneratedRegex(@"\s+", RegexOptions.CultureInvariant)]
    private static partial Regex Space();
}
