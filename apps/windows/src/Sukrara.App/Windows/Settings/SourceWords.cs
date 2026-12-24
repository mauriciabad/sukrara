// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What Settings says of the glucose and the pump, from <see cref="SourceNow"/> (SourceWords.swift; the lines of
/// Settings › Source come with that page).</summary>
static class SourceWords
{
    /// <summary>Why the pump doesn't show, under <i>Not shown</i> (Settings › Insulin pump's top); null = it does.</summary>
    public static string? Reason(SourceNow now) => now.Held switch
    {
        null => null,
        PumpHeld.NotSaid => now.Account is null ? L10n.T("Sign in to EasyView") : L10n.T("Say whose pump it is"),
        PumpHeld.SomeoneElses => L10n.T("It's someone else's"),
        PumpHeld.CantTell => now.Kind == SourceKind.LanJuggluco
            ? L10n.T("Juggluco doesn't say whose glucose it sends") : L10n.T("This PC shows nobody's glucose yet"),
        PumpHeld.OwnGlucose => L10n.T("Sukrara reads it only with its own sensor's glucose"),
        _ => throw new InvalidOperationException($"{now.Held} has no reason"),
    };
}
