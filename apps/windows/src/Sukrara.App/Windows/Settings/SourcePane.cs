// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The source as the settings choose it (SourcePane.swift's <c>SourceChoiceModel</c>): the stored answer, what
/// the PC runs on, and each source's name.</summary>
sealed class SourceChoiceModel(SettingsStoring store)
{
    /// <summary>Whether this PC follows someone now (the answer an unanswered PC runs on).</summary>
    public Func<bool> Following { get; set; } = () => false;

    /// <summary>The stored answer (null = not answered yet).</summary>
    public SourceSpec? Stored => SourceSpec.Stored(store);

    /// <summary>What the PC runs on: the answer, else following → their Sukrara.</summary>
    public SourceSpec? Running => SourceSpec.Running(store, Following());

    public static string Title(SourceKind kind) => kind switch
    {
        SourceKind.Sukrara => L10n.T("Sukrara on a phone"),
        SourceKind.LanJuggluco => L10n.T("Juggluco on this network"),
        SourceKind.Nightscout => "Nightscout",
        SourceKind.LibreLinkUp => "LibreLinkUp",
        SourceKind.DexcomShare => "Dexcom Share",
        _ => "MiniMed CareLink",
    };
}
