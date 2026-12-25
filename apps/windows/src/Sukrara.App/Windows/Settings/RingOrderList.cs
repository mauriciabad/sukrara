// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The ring order's edits, pure (RingOrderList.swift): a drag (<see cref="Move"/>) and <i>Move up</i> / <i>Move
/// down</i> (<see cref="Step"/>). Every result keeps each band once.</summary>
static class RingOrderList
{
    /// <summary>The row at <paramref name="from"/> moved to place <paramref name="to"/>.</summary>
    public static ValueList<Band> Move(ValueList<Band> order, int from, int to)
    {
        if (from < 0 || from >= order.Count || to < 0 || to >= order.Count) return order;
        var rest = order.ToList();
        var band = rest[from];
        rest.RemoveAt(from);
        rest.Insert(to, band);
        return [.. rest];
    }

    /// <summary>Row <paramref name="i"/> one place up (<paramref name="by"/> −1) or down (+1); unchanged at either end.
    /// </summary>
    public static ValueList<Band> Step(ValueList<Band> order, int i, int by) => Move(order, i, i + by);

    /// <summary>A row's menu.</summary>
    public static ValueList<Act?> Menu(OrderRow row, int i) =>
    [
        new Act(L10n.T("Move up"), () => row.Set(Step(row.Order, i, by: -1)))
            { Greyed = Greyed.Unless(i > 0, L10n.T("It is the first one")) },
        new Act(L10n.T("Move down"), () => row.Set(Step(row.Order, i, by: 1)))
            { Greyed = Greyed.Unless(i < row.Order.Count - 1, L10n.T("It is the last one")) },
    ];

    /// <summary>A row's place for Narrator: "2 of 6".</summary>
    public static string Place(ValueList<Band> order, int i) =>
        L10n.F($"{(i + 1).ToString(L10nNumbers)} of {order.Count.ToString(L10nNumbers)}");

    static System.Globalization.CultureInfo L10nNumbers => AppLanguage.Current.Locale;

    public static string Name(Band b) => b switch
    {
        Band.VeryLow => L10n.T("Very low"),
        Band.Low => L10n.T("Low"),
        Band.Tight => L10n.T("Very good"),
        Band.Target => L10n.T("In range"),
        Band.High => L10n.T("High"),
        _ => L10n.T("Very high"),
    };
}
