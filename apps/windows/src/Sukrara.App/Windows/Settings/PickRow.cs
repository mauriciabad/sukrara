// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>One thing to pick in a list that acts on a click (a pump, a source; PickRow.swift; Android's <c>PickRow</c>): its
/// picture, its name with a tag (<i>Recommended</i>), what it brings; the one in use says so with a check. Greyed, the reason is on
/// the row or, where it says none, under the group's title.</summary>
sealed record PickRow(string Title, Action Pick) : SettingsRow(Title)
{
    public string? Tag { get; init; }
    public bool InUse { get; init; }
}
