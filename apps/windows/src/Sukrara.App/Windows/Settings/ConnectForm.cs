// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Where a <i>Connect</i> shows: a step of setup, or Settings › Source's page of a source that waits to
/// connect.</summary>
enum ConnectPlace { Setup, Settings }

/// <summary>What connects a source, or a pump with an account of its own, as the Mac's <c>…Connect</c> views: the form of its
/// service, whom of the account, and how it goes until its first reading, with the service's own note. It is over once
/// <see cref="AppModel.Connected"/>.</summary>
static class ConnectForm
{
    public static SettingsForm Of(SourceKind kind, ConnectPlace place, SettingsHost host) => new(
    [
        // the settings' page says it itself, above
        .. place == ConnectPlace.Setup && host.Sources is { } all ? SourcePane.NotDone(all) : [],
        .. kind switch
        {
            SourceKind.Nightscout => NightscoutRows.Connect(host),
            SourceKind.LibreLinkUp => LibreLinkUpRows.Connect(host).Append(AccountRows.Note(LibreLinkUpRows.Note)),
            SourceKind.DexcomShare => DexcomShareRows.Connect(host).Append(AccountRows.Note(DexcomShareRows.Note)),
            SourceKind.MiniMed => CareLinkRows.Connect(host).Append(AccountRows.Note(CareLinkRows.Note)),
            SourceKind.LanJuggluco => JugglucoRows.Connect(host),
            // another Sukrara is followed
            _ => [],
        },
    ]);

    /// <summary>The same for the pump's own account; one without has nothing to connect.</summary>
    public static SettingsForm Of(PumpSystem pump, ConnectPlace place, SettingsHost host) => new(
    [
        .. place == ConnectPlace.Setup && host.Sources is { } all ? SourcePane.NotDone(all) : [],
        .. pump == PumpSystem.Medtrum ? MedtrumPage.Connect(host) : [],
    ]);
}
