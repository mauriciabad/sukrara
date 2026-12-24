// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Graph;

/// <summary>One even layer (Layers.swift, Layers.kt): a translucent element drawn as several overlapping pieces comes
/// out darker where they overlap. These draw such an element as one layer instead: its pieces opaque inside, the whole
/// faded at once, so it reads as one even tint.</summary>
static class Layers
{
    /// <summary><paramref name="body"/> drawn opaque inside one transparency layer faded by <paramref name="alpha"/>
    /// (0–1); <paramref name="room"/> = what it can reach. At full strength, just the body.</summary>
    public static void OneLayer(this Canvas ctx, double alpha, Rect? room, Action body)
    {
        if (alpha >= 0.999) { body(); return; }
        ctx.SaveGState();
        ctx.SetAlpha(alpha);
        ctx.BeginTransparencyLayer(room);
        body();
        ctx.EndTransparencyLayer();
        ctx.RestoreGState();
    }

    /// <summary><paramref name="body"/> over what is under it in the same group, replacing it: what it covers is erased
    /// first, then it is drawn as <see cref="OneLayer"/>. Where two faded pieces meet, the later one shows alone instead
    /// of the two adding up. Call it only inside a <see cref="Group"/>, or the erase cuts into the card.</summary>
    public static void Replacing(this Canvas ctx, double alpha, Rect? room, Action body)
    {
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.DestinationOut);
        ctx.BeginTransparencyLayer(room);
        body();
        ctx.EndTransparencyLayer();
        ctx.RestoreGState();
        ctx.OneLayer(alpha, room, body);
    }

    /// <summary><paramref name="body"/> in a transparency layer of its own at full strength: the group
    /// <see cref="Replacing"/> erases within.</summary>
    public static void Group(this Canvas ctx, Rect? room, Action body)
    {
        ctx.BeginTransparencyLayer(room);
        body();
        ctx.EndTransparencyLayer();
    }
}
