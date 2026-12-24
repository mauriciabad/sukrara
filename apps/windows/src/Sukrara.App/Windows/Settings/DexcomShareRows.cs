// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Dexcom Share as the source (DexcomShareRows.swift; docs/56): the country, the name and the password, an account
/// without glucose and its ways out, how it goes, sign out. One click makes one try: too many refused ones lock the person's
/// own Dexcom app.</summary>
sealed class DexcomShareModel(SourceSettings all) : SourceSignIn(SourceKind.DexcomShare, all)
{
    public enum Shows { Form, NoGlucose, Connected }

    DexcomShare.Region? region;
    /// <summary>How many tries in a row Dexcom refused for a name.</summary>
    (string Name, int Times) refused = ("", 0);

    /// <summary>The country asked for: the account's, this PC's own first.</summary>
    public DexcomShare.Region Region
    {
        get => region ?? DexcomShare.Region.FromRawValue(Account.Region)
            ?? DexcomShare.Region.Of(RegionInfo.CurrentRegion.TwoLetterISORegionName);
        set
        {
            region = value;
            Edited();
        }
    }

    public static ValueList<DexcomShare.Region> Regions { get; } =
        [DexcomShare.Region.Us, DexcomShare.Region.Jp, DexcomShare.Region.Ous];

    public static string Country(DexcomShare.Region region) => region switch
    {
        DexcomShare.Region.Us => L10n.T("United States"),
        DexcomShare.Region.Jp => L10n.T("Japan"),
        _ => L10n.T("Another country"),
    };

    /// <summary>What the step and the page show now.</summary>
    public Shows Mode
    {
        get
        {
            var a = Account;
            if (!Changing && a is { Waits: null, Trouble: AccountTrouble.Unreadable, Reads: not null }) return Shows.Connected;
            if (Changing) return Shows.Form;
            // a sign-in with glucose that waits for the person's word: the question is over the form
            if (a.Waits is { } waits) return waits.Glucose ? Shows.Form : Shows.NoGlucose;
            if (!a.SignedIn || a.SignInAgain || a.Trouble == AccountTrouble.Lost) return Shows.Form;
            return a.Reads is null ? Shows.NoGlucose : Shows.Connected;
        }
    }

    /// <summary>Another account is used already: <i>Keep this account</i> leaves the form, or the sign-in that waits.</summary>
    public override bool CanKeep => Account is { Reads: not null, SignInAgain: false } a && (Changing || a.Waits != null);

    /// <summary>When the typed account may be tried again; null = now. Dexcom locked it.</summary>
    public DateTimeOffset? Wait => Account.Locked is { } locked && locked.Until > Now
        && string.Equals(locked.Account, Name.Trim(), StringComparison.OrdinalIgnoreCase)
        && (locked.Region is null || locked.Region == Region.RawValue) ? locked.Until : null;

    /// <summary><i>Sign in</i>: one try.</summary>
    public async Task Connect()
    {
        if (Wait != null) return;
        var name = Name.Trim();
        var done = await SignIn(Region.RawValue);
        refused = Result == SourceRefusal.Refused ? (name, refused.Name == name ? refused.Times + 1 : 1) : ("", 0);
        All.Change();
        if (done && Account.Waits is { Glucose: true }) AskAboutWaiting();
    }

    /// <summary><i>Is it the same person?</i>, before another account's glucose replaces what this PC holds: Dexcom Share says
    /// no name, so only the person knows.</summary>
    public override void AskAboutWaiting()
    {
        if (Account.Waits is not { } waits) return;
        if (!waits.Other)
        {
            All.Pick(Kind, waits.Id, same: null);
            return;
        }
        var question = Question.Whose(
            All.App.KeepsApart
                ? L10n.T("The readings on this PC came from another Dexcom account. If this one is the same person's, the history goes on with it. If it's someone else's, the history stays apart, and comes back if the first account is read again.")
                : L10n.T("The readings here came from another Dexcom account. If this one is someone else's, they are deleted."),
            same: () => All.Pick(Kind, waits.Id, same: true),
            another: () =>
            {
                // somebody else's sensor started some other time
                All.Store.Set(0.0, WindowsSettings.ManualStart);
                All.Pick(Kind, waits.Id, same: false);
            },
            cancelled: Keep);
        All.Ask(All.App.KeepsApart ? question : question.DeletesTheOther());
    }

    /// <summary><i>Cancel</i>, or <i>Keep this account</i>: the sign-in that waits is forgotten, the account used stays.</summary>
    public override void Keep()
    {
        base.Keep();
        region = null;
        if (Account.Waits != null) All.Pick(Kind, null, null);
    }

    public override void Change()
    {
        region = null;
        base.Change();
    }

    public override void Forget()
    {
        base.Forget();
        region = null;
    }

    /// <summary>What <i>Sign in</i> or <i>Try again</i> met, in words; null = nothing to say (a locked account says so by its
    /// time).</summary>
    public string? Problem => Result switch
    {
        SourceRefusal.Refused => L10n.T(
            "Dexcom refused it and doesn't say what is wrong: check the country, the username and the password. Some accounts only take the username, not the email.")
            + (refused.Times > 1 ? " " + L10n.T("More wrong tries lock the account for a while, in the Dexcom app too.") : ""),
        SourceRefusal.RateLimited => L10n.T("Dexcom asks to wait after too many sign-ins. Try again in a few minutes."),
        SourceRefusal.Unreachable => L10n.T("Dexcom doesn't answer. Try again in a moment."),
        SourceRefusal.Offline => L10n.T("No internet. Connect and try again."),
        SourceRefusal.Stopped => DexcomShareStatus.Stopped,
        null or SourceRefusal.Locked or SourceRefusal.NoOne or SourceRefusal.Cancelled => null,
        _ => LibreLinkUpModel.SignInFailed,
    };
}

/// <summary>How Dexcom Share goes, in words (docs/56 "Texts").</summary>
static class DexcomShareStatus
{
    /// <summary>Dexcom's page of outages (dexcom.com links it as <i>System Status</i>).</summary>
    public const string StatusPage = "https://status.dexcom.com";

    public static string Stopped => L10n.T(
        "Dexcom Share stopped answering Sukrara: Dexcom changed it. An update of Sukrara may bring it back.");

    public static SourceStatus Of(SourceAccount a, DateTimeOffset now, DateTimeOffset? ready = null)
    {
        if (SourceStatuses.Trouble(a, "Dexcom Share") is { } trouble) return trouble;
        return a.State switch
        {
            null or SourceHealth.State.Connecting => SourceStatuses.Connecting,
            SourceHealth.State.Live or SourceHealth.State.Late => SourceStatuses.Coming(a, now),
            SourceHealth.State.NoNewReadings => new(
                a.Last is { } last
                    ? L10n.F($"Nothing new from Dexcom Share: its last reading was {SourceStatuses.Ago(last, now)}. Check that the phone with the Dexcom app is on and has internet.")
                    : L10n.T("Dexcom Share has no glucose. In the Dexcom app, Connections › Share must be on with at least one follower."),
                SourceStatuses.Unknown, SourceFix.TryAgain),
            SourceHealth.State.Offline => SourceStatuses.Offline,
            SourceHealth.State.SignedOut => new(
                L10n.T("Dexcom refused the password. Sign in again."), SourceStatuses.Lock, SourceFix.SignIn),
            SourceHealth.State.RateLimited => new(
                L10n.T("Dexcom asked Sukrara to wait after too many sign-ins. It tries again by itself."), SourceStatuses.Wait),
            SourceHealth.State.Stopped => new(Stopped, SourceStatuses.Ended, SourceFix.TryAgain),
            SourceHealth.State.WarmingUp => SourceStatuses.WarmingUp(ready, now),
            _ => new(
                L10n.T("Dexcom doesn't answer. Sukrara tries again by itself."), SourceStatuses.NoAnswer, SourceFix.TryAgain,
                StatusPage),
        };
    }
}

/// <summary>Settings › Source with Dexcom Share, and its Connect.</summary>
static class DexcomShareRows
{
    /// <summary>Dexcom's terms don't allow it, and Share may change or stop (docs/56 D9).</summary>
    public static string Note => L10n.T(
        "Dexcom's terms don't allow other apps to sign in, and it can change or stop Share any day. Sukrara tells you if it does.");

    /// <summary>Which account the form takes, and what must be on in the Dexcom app.</summary>
    static string Intro => L10n.T(
        "Use the account of the Dexcom app on the phone with the sensor. In that app, Connections › Share must be on with at least one follower: you can invite yourself. A Dexcom Follow account doesn't work here.");

    /// <summary>How it goes, the account (<i>Change account…</i>, the form while signed out), <i>Sign out of Dexcom Share…</i>.
    /// </summary>
    public static IEnumerable<SettingsSection> Sections(SettingsHost host)
    {
        if (host.Sources is not { } all) yield break;
        var (model, a) = (all.DexcomShare, all.DexcomShare.Account);
        switch (model.Mode)
        {
            case DexcomShareModel.Shows.Form:
                if ((a.SignInAgain || a.Trouble == AccountTrouble.Lost) && model.Result is null && !model.Busy)
                    yield return new([new NoticeRow(new(DexcomShareStatus.Of(a, all.Now).Text))]) { Id = "said" };
                // nobody signed in here yet: which account, as in Connect
                foreach (var section in Form(model, a.SignedIn ? null : Intro)) yield return section;
                yield return AccountRows.Note(Note);
                break;
            case DexcomShareModel.Shows.NoGlucose:
                yield return NoGlucose(model, a);
                yield return AccountRows.Note(Note);
                break;
            default:
                yield return new SettingsSection(
                [
                    DexcomShareStatus.Of(a, all.Now, host.WarmUntil(SourceKind.DexcomShare)).Row(model, host),
                    AccountRows.Account(a, model) with { Settings = ["source.dexcomShareAccount"] },
                ])
                { Id = "account", Footer = Note };
                break;
        }
        if (a.SignedIn)
            yield return model.SignOutSection(L10n.T("Sign out of Dexcom Share…"), new Question(
                L10n.T("Sign out of Dexcom Share?"),
                L10n.T("Sukrara gets no glucose until you sign in again or choose another source. The readings already here stay."),
                [new(L10n.T("Sign out"), () => MainActor.Start(model.SignOut))]));
    }

    static IEnumerable<SettingsSection> Form(DexcomShareModel model, string? intro)
    {
        var wait = model.Wait;
        if (model.Account.Waits is { Other: true })
            yield return new([new NoticeRow(new(
                L10n.T("Is it the same person?"),
                L10n.T("You signed in to another Dexcom account. Nothing changes until you say whose it is."))
                {
                    Buttons = [new Act(L10n.T("Answer…"), model.AskAboutWaiting)],
                })]) { Id = "waits" };
        yield return AccountRows.Form(
            model, L10n.T("Username, email or phone"), L10n.T("Type your name and password"),
            () => MainActor.Start(model.Connect),
            wait != null ? L10n.T("Dexcom locked this account for a while after too many wrong tries. Each new try makes it longer.")
                : model.Problem,
            before:
            [
                PickerRow.Of(
                    L10n.T("Country of residence"), DexcomShareModel.Regions, DexcomShareModel.Country, model.Region,
                    r => model.Region = r) with
                {
                    Id = "country", Greyed = Greyed.During(model.Busy),
                },
            ],
            hint: L10n.T("A phone number starts with + and the country code"),
            wait: wait is { } until ? new Greyed(L10n.F($"Wait until {Clock.Time(until)}")) : null) with { Intro = intro };
    }

    /// <summary>Signed in, and the account has no glucose: what to look at in the Dexcom app, and the ways on.</summary>
    static SettingsSection NoGlucose(DexcomShareModel model, SourceAccount a)
    {
        var greyed = Greyed.During(model.Busy);
        return new SettingsSection(
        [
            new StatusRow(L10n.T("Signed in, but no glucose yet"))
            {
                Id = "status", Picture = new RowPicture.Glyph(SourceStatuses.Unknown), Detail = a.Waits?.Name ?? a.Name,
            },
            .. new[]
            {
                L10n.T("In the Dexcom app, Connections › Share is on with at least one follower"),
                L10n.T("It is the account of the phone with the sensor"),
                L10n.T("The sensor is running and that phone has internet"),
            }.Select(point => new TextRow(point)),
            .. model.Problem is { } problem
                ? [new NoticeRow(new(problem)) { Id = "problem" }] : Array.Empty<SettingsRow>(),
        ])
        {
            Id = "account",
            Buttons =
            [
                model.RetryAct(),
                // its readings come once there are some
                new Act(L10n.T("Use it anyway"), model.AskAboutWaiting) { Greyed = greyed ?? Greyed.During(a.Waits is null) },
                new Act(L10n.T("Change account"), model.Change) { Greyed = greyed },
                .. model.CanKeep ? [new Act(L10n.T("Keep this account"), model.Keep) { Greyed = greyed }] : Array.Empty<Act>(),
            ],
        };
    }

    /// <summary>Its Connect: sign in, then <i>Signed in as …</i> up to <i>Reading received</i>, or what to look at when the
    /// account has no glucose. No value shows here.</summary>
    public static IEnumerable<SettingsSection> Connect(SettingsHost host)
    {
        if (host.Sources is not { } all) return [];
        var (model, a) = (all.DexcomShare, all.DexcomShare.Account);
        return model.Mode switch
        {
            DexcomShareModel.Shows.Form => Form(model, Intro),
            DexcomShareModel.Shows.NoGlucose => [NoGlucose(model, a)],
            _ =>
            [
                AccountRows.SignedIn(
                    a, model, L10n.T("Waiting for the first reading from Dexcom Share…"),
                    DexcomShareStatus.Of(a, all.Now, host.WarmUntil(SourceKind.DexcomShare)).Row(model, host)),
            ],
        };
    }
}
