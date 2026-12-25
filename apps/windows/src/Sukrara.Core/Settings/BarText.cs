// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary><i>What the text shows</i> (schema <c>pump.iobBeside</c>, options <c>barText</c>): the glucose, or active
/// insulin too, after it or first. The tray's value goes first always: there <c>InsulinFirst</c> is <c>WithInsulin</c>.
/// </summary>
public enum BarText
{
    [Raw("no")] Glucose,
    [Raw("after")] WithInsulin,
    [Raw("first")] InsulinFirst,
}

public static class BarTexts
{
    extension(BarText text)
    {
        /// <summary>A stored value; anything else is the default.</summary>
        public static BarText FromStored(string? stored) => BarText.FromRawValue(stored) ?? BarText.Glucose;

        public bool Insulin => text != BarText.Glucose;
    }
}
