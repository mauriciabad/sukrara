// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Frozen;

namespace Sukrara.App;

/// <summary>One of the drawings and icons both desktop apps share (the Mac's <c>Resources/</c>, one copy, in this
/// assembly): an SVG or a PNG. The windows show it with <c>PictureSource</c>.</summary>
/// <param name="Folder"><c>SetLooks</c>, <c>SensorLooks</c>, <c>PumpLooks</c>, <c>PenLooks</c> or <c>ServiceIcons</c>.
/// </param>
sealed record Picture(string Folder, string Name, bool Svg)
{
    internal string Resource => $"{Pictures.Root}{Folder}/{Name}{(Svg ? ".svg" : ".png")}";

    public Stream Open() => L10n.Resource(Resource);
}

static class Pictures
{
    internal const string Root = "Pictures/";

    static readonly FrozenSet<string> names = typeof(Pictures).Assembly.GetManifestResourceNames()
        .Where(n => n.StartsWith(Root, StringComparison.Ordinal)).ToFrozenSet(StringComparer.Ordinal);

    /// <summary>The picture <paramref name="name"/> of <paramref name="folder"/>; null only if it is missing: its place
    /// stays empty, never a crash.</summary>
    public static Picture? Find(string folder, string name)
    {
        var svg = new Picture(folder, name, Svg: true);
        if (names.Contains(svg.Resource)) return svg;
        var png = svg with { Svg = false };
        return names.Contains(png.Resource) ? png : null;
    }
}
