// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Settings › Source › the service that brings the glucose (SourcePages.swift): how it goes, its account or address,
/// whose glucose, its history, <i>Sign out</i>, and the sensor's start and length where the source doesn't say them.</summary>
static class ServicePage
{
    public static SettingsForm Form(SettingsHost host, SourceKind kind) => host.Sources is { } all ? new(
    [
        .. SourcePane.NotDone(all),
        .. all.App.Account(kind) is null ? [NotYet()] : kind switch
        {
            SourceKind.Sukrara => Followed(host),
            SourceKind.Nightscout => NightscoutRows.Sections(host),
            SourceKind.LibreLinkUp => LibreLinkUpRows.Sections(host),
            SourceKind.DexcomShare => DexcomShareRows.Sections(host),
            SourceKind.MiniMed => CareLinkRows.Sections(host),
            _ => JugglucoRows.Sections(host),
        },
        .. kind.Wear != null && all.App.Account(kind) != null ? [SensorLifeRows.Section(all, kind)] : Array.Empty<SettingsSection>(),
    ]) : new([]);

    /// <summary>A source this version doesn't read: nothing of it is chosen here, and its place says so.</summary>
    static SettingsSection NotYet() => new([]) { Id = "not-yet", Intro = L10n.T("Not in this version yet") };

    /// <summary>Whose Sukrara, and every way in and out (<see cref="FollowingRows"/>).</summary>
    static IEnumerable<SettingsSection> Followed(SettingsHost host) => FollowingRows.Sections(host);
}

/// <summary>An online source picked in <i>Choose source…</i> that isn't set up yet: its Connect. The one in use keeps running and
/// is replaced once this connects (<see cref="SourceSettings"/>); going back leaves everything as it was.</summary>
static class ConnectPage
{
    public static SettingsForm Form(SettingsHost host, SourceKind kind)
    {
        if (host.Sources is not { } all) return new([]);
        var form = ConnectForm.Of(kind, ConnectPlace.Settings, host);
        return all.Running is not { } running || running == kind ? form : new(
        [
            .. SourcePane.NotDone(all), .. form.Sections,
            new SettingsSection([])
            {
                Id = "nothing-changes",
                Footer = L10n.F($"Nothing changes until this connects: the glucose keeps coming from {SourceChoiceModel.Title(running)}."),
            },
        ]);
    }
}
