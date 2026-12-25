// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What Settings says of the glucose and the pump, from <see cref="SourceNow"/> (SourceWords.swift; Android
/// <c>SourcePage</c>'s rows).</summary>
static class SourceWords
{
    /// <summary>One line; <paramref name="Broken"/> = it stopped: in red, and its row opens what fixes it.</summary>
    public readonly record struct Line(string Text, bool Broken = false);

    /// <summary>"Ana's Sukrara", "LibreLinkUp".</summary>
    public static string Title(SourceNow now, SourceKind kind) =>
        kind == SourceKind.Sukrara && now.Name is { } name ? L10n.F($"{name}'s Sukrara") : SourceChoiceModel.Title(kind);

    /// <summary>"Glucose and pump · 2 min ago", or what stopped.</summary>
    /// <param name="why">The source's own reason, when it says one.</param>
    public static Line Glucose(SourceNow now, DateTimeOffset at, string? why)
    {
        if (now.Glucose == FlowNow.Broken)
        {
            if (why != null) return new(why, Broken: true);
            if (now.Latest is null) return new(L10n.T("No glucose yet"), Broken: true);
            var last = SourceStatuses.Ago(now.Latest, at);
            return new(
                now.Together ? L10n.F($"Nothing new: last glucose {last}") : L10n.F($"No new glucose: the last one {last}"),
                Broken: true);
        }
        if (now.Latest is null || now.Glucose != FlowNow.Works) return new(why ?? L10n.T("No glucose yet"));
        var both = now.Together && now.PumpAt != null;
        return new($"{(both ? L10n.T("Glucose and pump") : L10n.T("Glucose"))} · {SourceStatuses.Ago(now.Latest, at)}");
    }

    /// <summary>The pump with a way of its own: its age, why it doesn't show (never red: nothing is broken), or what
    /// stopped.</summary>
    public static Line Pump(SourceNow now, DateTimeOffset at)
    {
        if (now.Pump is not { } pump) return new("");
        if (now.Held is { } held) return new(Held(held, now));
        if (pump.Unread) return new(L10n.T("Sukrara doesn't read it, but counts your infusion set's days"));
        if (pump.PhoneOnly) return new(L10n.T("Only on an Android phone"));
        if (now.PumpAt is not { } t) return new(L10n.T("Nothing from the pump yet"));
        var last = SourceStatuses.Ago(DateTimeOffset.FromUnixTimeSeconds(t), at);
        return now.PumpLink(at.ToUnixTimeSeconds()) == PumpLink.Fresh
            ? new($"{L10n.T("Pump")} · {last}") : new(L10n.F($"No new pump data: the last {last}"), Broken: true);
    }

    static string Held(PumpHeld held, SourceNow now) => held switch
    {
        PumpHeld.NotSaid => now.Account is null
            ? L10n.T("Not shown until you sign in to EasyView") : L10n.T("Not shown until you say whose pump it is"),
        PumpHeld.SomeoneElses => L10n.T("Not shown: it's someone else's"),
        PumpHeld.CantTell => now.Kind == SourceKind.LanJuggluco
            ? L10n.T("Not shown: Juggluco doesn't say whose glucose it sends")
            : L10n.T("Not shown: this PC shows nobody's glucose yet"),
        PumpHeld.OwnGlucose => L10n.T("Not shown: Sukrara reads it only with its own sensor's glucose"),
        _ => throw new ArgumentOutOfRangeException(nameof(held), held, "has no words"),
    };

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

    /// <summary>Whose glucose shows, as its source says it: this PC doesn't ask.</summary>
    public static (string Value, string Detail) Whose(SourceNow now) => now.Kind switch
    {
        null => (L10n.T("Nobody's yet"), L10n.T("Its source says whose it is")),
        SourceKind.Sukrara => (now.Name ?? L10n.T("Not known yet"), L10n.T("The person whose Sukrara you follow")),
        SourceKind.LibreLinkUp => (now.Name ?? L10n.T("Not known yet"), L10n.T("The person you read on LibreLinkUp")),
        SourceKind.DexcomShare => (now.Name ?? L10n.T("The account's"), L10n.T("The person whose Dexcom account this is")),
        SourceKind.MiniMed => (now.Name ?? L10n.T("The account's"), L10n.T("The person CareLink shows")),
        SourceKind.Nightscout => (now.Site ?? L10n.T("Not known yet"), L10n.T("The person this site is for")),
        _ => (L10n.T("Not known"), L10n.T("Juggluco doesn't say whose glucose it sends")),
    };

    /// <summary>Why the glucose of the source in use doesn't come, in that source's own words; null = it says nothing.</summary>
    public static string? GlucoseWhy(SourceSettings all, SourceNow now)
    {
        if (now.Kind is not { } kind) return null;
        // the followed phone is there and its own source isn't: what that phone says of it
        if (kind == SourceKind.Sukrara && now.OtherStopped
            && WearerQuietText.Rows(all.App.TheirStatus) is { State: { } theirs }) return theirs;
        // a followed phone, or the logic itself isn't there: the panel's own reason
        if (kind == SourceKind.Sukrara || all.App.Account(kind) is not { } a || a.SignedIn && a.State is null)
            return all.App.Reason?.Title;
        return kind switch
        {
            SourceKind.Nightscout => a.SignedIn ? NightscoutStatus.Of(a, all.Now).Text : L10n.T("Connect your site"),
            SourceKind.LibreLinkUp => a.SignedIn ? LibreLinkUpStatus.Of(a, all.Now).Text : L10n.T("Sign in to LibreLinkUp"),
            SourceKind.DexcomShare => a.SignedIn ? DexcomShareStatus.Of(a, all.Now).Text : L10n.T("Sign in to Dexcom Share"),
            SourceKind.MiniMed => a.SignedIn ? CareLinkStatus.Of(a, all.Now).Text : L10n.T("Sign in to CareLink"),
            SourceKind.LanJuggluco => a.SignedIn ? JugglucoStatus.Of(a, all.Now).Text : L10n.T("Choose the phone with Juggluco"),
            _ => null,
        };
    }
}
