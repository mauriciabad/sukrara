// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>contracts/apps/formats.json, THE shared formats, as FormatsTests.swift. What this app speaks with other devices it
/// speaks through its logic, which is Android's own code: Android's <c>FormatsTest</c> holds those versions to the registry in
/// the logic's build too. What is left for the windows is here: the picture they draw and the invite they know.</summary>
public class FormatsTests
{
    static readonly Dictionary<string, Json> formats =
        Contracts.Object("apps/formats.json").Array("formats").ToDictionary(f => f.String("format")!);

    /// <summary>A release that raises one of them has to take this app too (tools/formats/release_check.py), or a PC that
    /// follows a phone loses its glucose.</summary>
    [Fact]
    public void TheRegistryKnowsWhatWindowsSpeaks() => Assert.Equal(
        ["avatar", "invite", "sharing", "treatment"],
        formats.Where(f => f.Value.Strings("apps").Contains("windows")).Select(f => f.Key).Order(StringComparer.Ordinal));

    [Fact]
    public void EveryPictureOfTheRegistryIsDrawn()
    {
        // an app keeps every picture it ever drew; one it doesn't know is a letter on a plain ground
        for (var v = 1; v <= formats["avatar"].Int("version"); v++)
        {
            using var wire = JsonDocument.Parse($$"""{"v":{{v}},"c":1,"s":"letter","a":0,"n":1}""");
            Assert.IsNotType<AvatarDrawing.Ground.Solid>(AvatarDrawing.Of(Avatar.FromWire(wire.RootElement), "Ana").Background);
        }
        using var next = JsonDocument.Parse("""{"v":999,"c":1,"s":"letter","a":0,"n":1}""");
        Assert.IsType<AvatarDrawing.Ground.Solid>(AvatarDrawing.Of(Avatar.FromWire(next.RootElement), "Ana").Background);
    }

    [Fact]
    public void AnInvitesLinkNeverMoves()
    {
        var frozen = formats["invite"].Child("frozen");
        Assert.Equal(Wire.InviteBase, frozen.String("link"));
        Assert.Equal(frozen.Int("length"), InviteLink.Of(Wire.InviteBase + new string('A', 32))?.Length);
    }
}
