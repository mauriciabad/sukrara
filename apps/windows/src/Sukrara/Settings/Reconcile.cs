// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Sukrara.Desktop;

/// <summary>Puts a list on screen without making anew what is already there: an item with the same id and of the same kind
/// keeps its control, which changes in place, so the keyboard's focus and what is being typed stay while something else on
/// the page changes.</summary>
static class Reconcile
{
    /// <summary>Makes <paramref name="panel"/>'s children the controls of <paramref name="items"/>, in their order.</summary>
    /// <param name="id">What an item is among them.</param>
    /// <param name="make">A new control for an item.</param>
    /// <param name="show">Gives a control its item as it is now.</param>
    public static void Fill<T, V>(
        Panel panel, IReadOnlyList<T> items, Func<T, string> id, Func<T, V> make, Action<V, T> show)
        where T : notnull where V : FrameworkElement
    {
        var children = panel.Children;
        for (var i = 0; i < items.Count; i++)
        {
            var key = $"{items[i].GetType().Name}/{id(items[i])}";
            var at = i;
            while (at < children.Count && (children[at] as FrameworkElement)?.Tag as string != key) at++;
            V view;
            if (at < children.Count)
            {
                view = (V)children[at];
                if (at != i)
                {
                    children.RemoveAt(at);
                    children.Insert(i, view);
                }
            }
            else
            {
                view = make(items[i]);
                view.Tag = key;
                children.Insert(i, view);
            }
            show(view, items[i]);
        }
        while (children.Count > items.Count) children.RemoveAt(children.Count - 1);
    }
}
