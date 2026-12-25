// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>An infusion set's name and drawing, and a <i>Set changed</i> entry's words. <c>mine</c> = <i>My infusion
/// sets</i>: only her own list knows a custom set's name and look, so it is always asked for (without it hers would be
/// called <i>Infusion set</i>).</summary>
static class SetTypeLook
{
    /// <summary>The name on the box, or a custom set's; an id this PC doesn't know: <i>Infusion set</i>.</summary>
    public static string Name(string? id, IReadOnlyList<MySet> mine) => Known(id, mine) ?? L10n.T("Infusion set");

    static MySet? Hers(string? id, IReadOnlyList<MySet> mine) => mine.FirstOrDefault(s => s.Id == id);

    static string? Known(string? id, IReadOnlyList<MySet> mine) => PumpSets.Set(id)?.Name ?? Hers(id, mine)?.Name;

    /// <summary>The set's drawing (<c>SetLooks</c>, drawn by tools/looks); null for an unknown id.</summary>
    public static Picture? Picture(string? id, IReadOnlyList<MySet> mine) =>
        PictureOf(PumpSets.Set(id)?.Look ?? Hers(id, mine)?.Look);

    public static Picture? PictureOf(string? look) => look == null ? null : Pictures.Find("SetLooks", look);

    /// <summary>"7 days", "1 day".</summary>
    public static string Days(int n) => n == 1 ? L10n.T("1 day") : L10n.F($"{n} days");

    /// <summary>"Extended, 7 days" (the set and the length the entry recorded); a set this PC can't name: "4 days".
    /// </summary>
    public static string? TypeAndLength(string? type, int? days, IReadOnlyList<MySet> mine)
    {
        var name = Known(type, mine);
        if (days is not { } d) return name;
        var length = Days(d);
        return name == null ? length : L10n.F($"{name}, {length}");
    }

    /// <summary>The Treatments page's line: "Set changed · Extended, 7 days".</summary>
    public static string Entry(Treatment t, IReadOnlyList<MySet> mine) =>
        TypeAndLength(t.St, t.Sd, mine) is { } set ? L10n.F($"Set changed · {set}") : L10n.T("Set changed");
}
