// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>One person, one link (contracts/sources/link.json), as the Mac's LinkContractTests. Keeping a history apart from
/// the next source's (<c>fence</c>, <c>after</c>) is the logic's.</summary>
public class LinkRulesTests
{
    static readonly JsonElement all = JsonDocument.Parse(Contracts.Text("sources/link.json")).RootElement;

    static string? Text(JsonElement e, string name) =>
        e.GetProperty(name) is { ValueKind: JsonValueKind.String } s ? s.GetString() : null;

    [Fact]
    public void WhatChoosingASourceAsks()
    {
        var cases = 0;
        foreach (var c in all.GetProperty("pick").EnumerateArray())
        {
            // the phone's own sources aren't a computer's
            if (SourceKind.FromRawValue(Text(c, "picked")!) is not { } picked) continue;
            var linked = Text(c, "linked") switch
            {
                "none" => LinkRules.State.None,
                "active" => LinkRules.State.Active,
                _ => LinkRules.State.Ended,
            };
            LinkRules.PickQuestion? asks = Text(c, "asks") switch
            {
                null => null,
                "keepFollowing" => LinkRules.PickQuestion.KeepFollowing,
                _ => LinkRules.PickQuestion.Leave,
            };
            Assert.Equal((Text(c, "name"), asks), (Text(c, "name"), LinkRules.PickAsks(linked, picked)));
            cases++;
        }
        Assert.InRange(cases, 10, 20);
    }

    [Fact]
    public void WhatLeavingAsks()
    {
        var cases = 0;
        foreach (var c in all.GetProperty("leave").EnumerateArray())
        {
            // a phone's own: it asks whose glucose it is
            if (c.GetProperty("personChange").GetBoolean()) continue;
            var (questions, result) = LinkRules.Leave(
                Text(c, "settingsFrom") == "custom" ? SettingsFrom.Custom : SettingsFrom.Wearer,
                Text(c, "theirs") switch
                {
                    "none" => LinkRules.Theirs.None,
                    "defaults" => LinkRules.Theirs.Defaults,
                    _ => LinkRules.Theirs.Differ,
                }, c.GetProperty("history").GetBoolean());
            Assert.Equal(
                c.GetProperty("questions").EnumerateArray().Select(q => q.GetString()),
                questions.Select(q => q == LinkRules.LeaveQuestion.Settings ? "settings" : "history"));
            Assert.Equal(Text(c, "result"), result?.ToString().ToLowerInvariant());
            cases++;
        }
        Assert.Equal(6, cases);
        var defaults = all.GetProperty("defaults");
        Assert.Equal(("theirs", "keep"), (Text(defaults, "settings"), Text(defaults, "history")));
        Assert.True(LinkRules.KeepTheirSettings && LinkRules.KeepHistory);
    }
}
