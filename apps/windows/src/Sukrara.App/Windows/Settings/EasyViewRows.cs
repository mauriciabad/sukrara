// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The EasyView account a Medtrum Nano is read from (EasyViewRows.swift; docs/54 I5): sign in with a follower's
/// account, whose pump, how it goes and its way out, sign out. Android's <c>EasyViewPage</c> with the same words.</summary>
sealed class EasyViewModel(SourceSettings all) : SourceSignIn(PumpSystem.Medtrum, all)
{
    /// <summary>EasyView's servers, by its own names.</summary>
    public static ValueList<string> Servers { get; } = ["eu", "fr"];

    string? server;

    public string Server
    {
        get => server ?? Account.Region ?? Servers[0];
        set
        {
            server = value;
            Edited();
        }
    }

    public static string ServerName(string server) => server == "fr" ? L10n.T("France") : L10n.T("Europe and others");

    public bool ShowsForm => Changing || !Account.SignedIn || Account.SignInAgain || Account.Trouble == AccountTrouble.Lost;

    public async Task Connect()
    {
        if (!await SignIn(Server)) return;
        server = null;
        All.SignedInToEasyView();
        AskAboutWaiting();
    }

    public override void Forget()
    {
        base.Forget();
        server = null;
    }

    /// <summary>What <i>Sign in</i> met, in words; null = nothing to say.</summary>
    public static string? Problem(SourceRefusal? why) => why switch
    {
        null or SourceRefusal.Cancelled or SourceRefusal.NoOne => null,
        SourceRefusal.Refused => L10n.T("EasyView refused the email or password"),
        SourceRefusal.RateLimited or SourceRefusal.Locked => L10n.T("EasyView asked to wait: try again later"),
        SourceRefusal.Unreachable or SourceRefusal.Offline => L10n.T("Couldn't reach EasyView"),
        _ => LibreLinkUpModel.SignInFailed,
    };
}

/// <summary>How the account goes, in words.</summary>
static class EasyViewStatus
{
    /// <param name="pump">The account's pump, and what was said of it. Someone else's isn't read: it would only be thrown
    /// away.</param>
    public static SourceStatus Of(SourceAccount a, DateTimeOffset now, AccountPump? pump = null)
    {
        if (SourceStatuses.Trouble(a, "EasyView") is { } trouble) return trouble;
        // several share, and nobody said whose pump
        if (a.Reads is null && a.People.Count > 1)
            return new(L10n.T("Several people share with this account: pick whose pump"), SourceStatuses.Someone);
        return a.State switch
        {
            null or SourceHealth.State.Connecting => SourceStatuses.Connecting,
            SourceHealth.State.Offline => new(
                L10n.T("No internet on this PC: it catches up when it's back"), SourceStatuses.NoNetwork),
            SourceHealth.State.Unreachable => new(
                L10n.T("EasyView doesn't answer: Sukrara tries again by itself"), SourceStatuses.NoAnswer, SourceFix.TryAgain),
            SourceHealth.State.SignedOut => new(
                L10n.T("EasyView refused the password: sign in again"), SourceStatuses.Lock, SourceFix.SignIn),
            SourceHealth.State.RateLimited => new(
                L10n.T("EasyView asked to wait: Sukrara tries again later"), SourceStatuses.Wait),
            SourceHealth.State.NotShared => new(
                L10n.T("No one with a Medtrum pump shares with this account"), SourceStatuses.Someone, SourceFix.TryAgain),
            _ when pump?.Said == false => new(
                L10n.T("Not read: you said that it's someone else's pump"), SourceStatuses.Someone),
            _ when a.Last is null => new(
                L10n.T("Their account has no pump data"), SourceStatuses.Unknown, SourceFix.TryAgain),
            _ => new(L10n.F($"Last pump data {SourceStatuses.Ago(a.Last, now)}"), SourceStatuses.Comes),
        };
    }
}

/// <summary>Settings › Source › <i>Medtrum Nano</i>: whether the pump shows and whose it is, the EasyView account it is read from,
/// whom that follows, how it goes and its way out.</summary>
static class MedtrumPage
{
    public static SettingsForm Form(SettingsHost host) => host.Sources is { } all
        ? new([.. SourcePane.NotDone(all), PumpWhose.Section(all), .. Account(host, all)]) : new([]);

    /// <summary>The account alone: a pump's Connect.</summary>
    public static IEnumerable<SettingsSection> Connect(SettingsHost host) =>
        host.Sources is { } all ? Account(host, all) : [];

    static IEnumerable<SettingsSection> Account(SettingsHost host, SourceSettings all)
    {
        var (model, a) = (all.EasyView, all.EasyView.Account);
        if (model.ShowsForm)
        {
            if ((a.SignInAgain || a.Trouble == AccountTrouble.Lost) && model.Result is null && !model.Busy)
                yield return new([new NoticeRow(new(EasyViewStatus.Of(a, all.Now).Text))]) { Id = "said" };
            yield return AccountRows.Form(
                model, L10n.T("Email"), L10n.T("Type your email and password"), () => MainActor.Start(model.Connect),
                EasyViewModel.Problem(model.Result),
                before:
                [
                    PickerRow.Of(L10n.T("Server"), EasyViewModel.Servers, EasyViewModel.ServerName, model.Server, s => model.Server = s)
                        with { Greyed = Greyed.During(model.Busy) },
                ],
                secretHint: L10n.T("Sent only to Medtrum")) with
            { Title = "EasyView" };
        }
        else yield return new SettingsSection(
        [
            EasyViewStatus.Of(a, all.Now, all.App.SourceNow.Account).Row(model, host),
            AccountRows.Account(a, model),
            new TextRow(L10n.T("Server"))
            {
                Value = EasyViewModel.ServerName(model.Server), Picture = new RowPicture.Glyph("\uE774"),
            },
            .. a.People.Count > 1 ? [AccountRows.PersonPicker(a, model, all, L10n.T("The account follows"))]
                : a.ReadsName is { } name ? [AccountRows.Person(name, L10n.T("The account follows"))] : Array.Empty<SettingsRow>(),
        ])
        { Id = "account", Title = "EasyView" };
        yield return AccountRows.Note(
            L10n.T("Sign in with an EasyView follower account (the one EasyFollow uses). Sukrara shows the pump's state, active insulin, insulin left and the patch's time.")
            + "\n\n" + L10n.T("Read the way EasyFollow reads it. Boluses aren't shown: EasyView doesn't say which were automatic."));
        if (a.SignedIn)
            yield return model.SignOutSection(L10n.T("Sign out of EasyView…"), L10n.T("Sign out of EasyView?"),
                L10n.T("The pump isn't shown until you sign in again. What it showed stays in the history."),
                L10n.T("Sign out"), destructive: true);
    }
}
