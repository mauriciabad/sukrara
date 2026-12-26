// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>How this PC appears to the person it follows, while it is edited: a name and a generated picture
/// (PROTOCOL-v2 "Profiles"). Never published: the picture travels as a few numbers inside the encrypted request and the
/// later <c>profile</c> update.</summary>
sealed class IdentityDraft(string name, Avatar? avatar)
{
    /// <summary>A picture from a newer app version can't be edited here: customizing starts from a fresh one.</summary>
    readonly Avatar fresh = Avatar.Random();

    public event Action? Changed;

    public string Name { get; private set; } = name;
    /// <summary>null = the grey initial.</summary>
    public Avatar? Avatar { get; private set; } = avatar;

    public Avatar Editable => Shown ?? fresh;
    /// <summary>The picture as drawn; null while it is the grey initial (no picture, or one from a newer version).
    /// </summary>
    public Avatar? Shown => Avatar is { IsKnown: true } a ? a : null;
    /// <summary>The drawn picture's shape and colours, for Customize: null (nothing selected) for the grey initial.
    /// </summary>
    public string? Shape => Shown is { } a ? a.Object.String("s") ?? "cube" : null;
    public int? Colors => Shown is { } a ? AvatarDrawing.NumberOf(a, "c") : null;

    public Greyed? Greyed => Greyed.Unless(Name.Trim().Length > 0, L10n.T("Type a name"));

    /// <summary>What was typed: past the limit it stops at 40 UTF-16 units (Android's field takes the first
    /// 40).</summary>
    public void Type(string typed)
    {
        Name = typed.Length > Profile.MaxName ? Profile.NormalisedName(typed, previous: "") : typed;
        Changed?.Invoke();
    }

    public void Shuffle() => Draw(Avatar.Random());
    public void SetShape(string shape) => Draw(Editable.With(shape: shape));
    public void SetColors(int colors) => Draw(Editable.With(colors: colors));
    public void Turn() => Draw(Editable.Turned());

    void Draw(Avatar next)
    {
        Avatar = next;
        Changed?.Invoke();
    }

    /// <summary>The shapes and their names, as Customize lists them.</summary>
    public static ValueList<(string Shape, string Name)> Shapes =>
    [
        ("cube", L10n.T("Cube")), ("drop", L10n.T("Drop")), ("dots", L10n.T("Dots")), ("rings", L10n.T("Rings")),
        ("letter", L10n.T("Letter")),
    ];
}
