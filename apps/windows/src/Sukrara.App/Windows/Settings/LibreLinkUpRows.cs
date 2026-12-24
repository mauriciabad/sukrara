// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The one thing that helps a source that doesn't go.</summary>
enum SourceFix
{
    None,
    /// <summary>A new sign-in.</summary>
    SignIn,
    /// <summary>Asking it again now.</summary>
    TryAgain,
    /// <summary>Reading again whom the account follows, to pick one.</summary>
    PickAgain,
}

/// <summary>How a source goes, in words: the line, its symbol, and the one action that helps.</summary>
/// <param name="Page">The service's own page about its outages.</param>
readonly record struct SourceStatus(string Text, string Symbol, SourceFix Fix = SourceFix.None, string? Page = null);

/// <summary>What the lines of every source share (contracts/sources/health.json).</summary>
static class SourceStatuses
{
    // Windows' own icons
    public const string Asking = "\uE895", Comes = "\uEC05", Late = "\uE823", Unknown = "\uE9CE", NoNetwork = "\uE8CD",
        NoAnswer = "\uE783", Lock = "\uE72E", Wait = "\uE916", Needed = "\uE7BA", Someone = "\uE77B", Ended = "\uEA39",
        Repair = "\uE90F", Done = "\uE73E", Clock = "\uE823";

    public static SourceStatus Connecting => new(L10n.T("Connecting…"), Asking);
    public static SourceStatus Offline => new(L10n.T("No internet. Sukrara catches up when you're back."), NoNetwork);

    /// <summary>"Live · last reading 2 min ago", or late.</summary>
    public static SourceStatus Coming(SourceAccount a, DateTimeOffset now) => a.State == SourceHealth.State.Late
        ? new(L10n.F($"Late · last reading {Ago(a.Last, now)}"), Late)
        : new(L10n.F($"Live · last reading {Ago(a.Last, now)}"), Comes);

    /// <summary>"just now", "9 min ago", "1 h 30 min ago".</summary>
    public static string Ago(DateTimeOffset? t, DateTimeOffset now)
    {
        var minutes = t is { } at ? Math.Max(0, (int)(now.TimeIntervalSince(at) / 60)) : 0;
        return minutes < 1 ? L10n.T("just now") : L10n.F($"{Durations.Text(minutes)} ago");
    }

    /// <summary>A sensor warming up, by when it is ready where that is known.</summary>
    public static SourceStatus WarmingUp(DateTimeOffset? ready, DateTimeOffset now) => new(
        ready > now ? L10n.F($"Sensor warming up · ready at {Core.Clock.Time(ready.Value)}")
            : L10n.T("Sensor almost ready · waiting for the first reading"), Wait);

    /// <summary>What is wrong on this PC with what it keeps of the account; null = nothing.</summary>
    /// <param name="service">Its name.</param>
    public static SourceStatus? Trouble(SourceAccount a, string service) => a.Trouble switch
    {
        AccountTrouble.Unreadable =>
            new(L10n.F($"Windows doesn't give back your {service} account now. Retrying…"), Lock, SourceFix.TryAgain),
        AccountTrouble.Lost => new(
            L10n.F($"Sukrara no longer has your {service} account") + ". " + L10n.T("It is missing from this PC or damaged. Sign in again."),
            Lock, SourceFix.SignIn),
        _ => null,
    };

    /// <summary>The row, with its button.</summary>
    public static StatusRow Row(this SourceStatus status, SourceSignIn model, SettingsHost host) => new(status.Text)
    {
        Id = "status",
        Picture = new RowPicture.Glyph(status.Symbol),
        Buttons =
        [
            .. status.Page is { } page
                ? [new Act(L10n.T("Dexcom's status page"), () => host.OpenLink(page))] : Array.Empty<Act>(),
            .. status.Fix switch
            {
                SourceFix.SignIn => [new Act(L10n.T("Sign in again"), model.SignInAgain)],
                SourceFix.TryAgain => [model.RetryAct()],
                SourceFix.PickAgain => [model.RetryAct(L10n.T("Pick again"))],
                _ => Array.Empty<Act>(),
            },
        ],
    };

    /// <summary>The first reading is there: said without a value.</summary>
    public static StatusRow Received(string? detail = null) => new(L10n.T("Reading received"))
    {
        Id = "status",
        Picture = new RowPicture.Glyph(Done),
        Detail = detail ?? L10n.T("The glucose is on the taskbar now."),
    };

    /// <summary>A reading that is now's: not the old sensor's before a warm-up (the owner's test, 2026-11-18: one 4 hours old
    /// read as received).</summary>
    public static bool HasReading(this SourceAccount a) =>
        a is { Last: not null, State: SourceHealth.State.Live or SourceHealth.State.Late };

    /// <summary>Nothing is known of it yet, or it was only just asked.</summary>
    public static bool Waiting(this SourceAccount a) =>
        a.State is null or SourceHealth.State.Connecting || a is { State: SourceHealth.State.NoNewReadings, Last: null };
}

/// <summary>LibreLinkUp as the source (LibreLinkUpRows.swift; docs/44 step 2): sign in, whose glucose, how it goes and its way
/// out, sign out. The words are Android's too.</summary>
sealed class LibreLinkUpModel(SourceSettings all) : SourceSignIn(SourceKind.LibreLinkUp, all)
{
    public enum Shows { Form, Choose, Problem, Connected }

    /// <summary>What the step and the page show now.</summary>
    public Shows Mode
    {
        get
        {
            var a = Account;
            // the account is there, only Windows won't give it now: its status says so, not a sign-in form
            if (!Changing && a is { Trouble: AccountTrouble.Unreadable, Reads: not null }) return Shows.Connected;
            if (Changing || !a.SignedIn || a.SignInAgain || a.Trouble == AccountTrouble.Lost) return Shows.Form;
            if (a.Reads is null && a.People.Count > 1) return Shows.Choose;
            return a.Reads is null || a.State is SourceHealth.State.NotShared or SourceHealth.State.ActionNeeded
                ? Shows.Problem : Shows.Connected;
        }
    }

    /// <summary><i>Sign in</i>: the source signs in, reads whom the account follows, and reads the one there is.</summary>
    public async Task Connect()
    {
        if (await SignIn()) AskAboutWaiting();
    }

    /// <summary>What a sign-in or <i>Try again</i> met, in words; null = nothing to say.</summary>
    public static string? Problem(SourceRefusal? why) => why switch
    {
        SourceRefusal.Refused => L10n.T("LibreLinkUp refused this email or password"),
        SourceRefusal.Terms => L10n.T(
            "LibreLinkUp needs you first: open the LibreLinkUp app, sign in and accept the new terms. Then try again."),
        SourceRefusal.RateLimited or SourceRefusal.Locked => L10n.T(
            "Too many attempts: LibreLinkUp asks to wait a few minutes. Sukrara doesn't retry by itself, so your account isn't locked longer."),
        SourceRefusal.NoOne => L10n.T(
            "No one shares glucose with this account yet. In the Libre app: Menu › Connected apps › LibreLinkUp, invite this email, accept the invite in LibreLinkUp, then try again."),
        SourceRefusal.Unreachable => L10n.T("No answer from LibreLinkUp. Try again in a moment."),
        SourceRefusal.Offline => L10n.T("No internet. Connect and try again."),
        SourceRefusal.Stopped => LibreLinkUpStatus.Stopped,
        SourceRefusal.Maintenance => LibreLinkUpStatus.Maintenance(null),
        null or SourceRefusal.Cancelled => null,
        _ => SignInFailed,
    };

    /// <summary>Nothing of the service's: this PC couldn't ask, or couldn't keep the account.</summary>
    public static string SignInFailed => L10n.T("Sukrara couldn't sign in now: nothing has changed. Try again.");
}

/// <summary>How LibreLinkUp goes, in words (Android <c>onlineHealthText</c>).</summary>
static class LibreLinkUpStatus
{
    public static string PickedGone => L10n.T("The person picked stopped sharing glucose with this account.");
    public static string Stopped => L10n.T(
        "LibreLinkUp stopped answering Sukrara: Abbott changed it. An update of Sukrara may bring it back.");

    /// <param name="ready">When the sensor's warm-up ends.</param>
    public static SourceStatus Of(SourceAccount a, DateTimeOffset now, DateTimeOffset? ready = null)
    {
        if (SourceStatuses.Trouble(a, "LibreLinkUp") is { } trouble) return trouble;
        return a.State switch
        {
            null or SourceHealth.State.Connecting => SourceStatuses.Connecting,
            SourceHealth.State.Live or SourceHealth.State.Late => SourceStatuses.Coming(a, now),
            SourceHealth.State.NoNewReadings => new(
                a.Last is { } last
                    ? L10n.F($"Nothing new from LibreLinkUp: its last reading was {SourceStatuses.Ago(last, now)}. Open the Libre app: it may have stopped uploading.")
                    : L10n.T("LibreLinkUp has no glucose yet. The Libre app sends it once its sensor runs."),
                SourceStatuses.Unknown, SourceFix.TryAgain),
            SourceHealth.State.Offline => SourceStatuses.Offline,
            SourceHealth.State.Unreachable => new(
                L10n.T("No answer from LibreLinkUp. Sukrara tries again by itself."), SourceStatuses.NoAnswer, SourceFix.TryAgain),
            SourceHealth.State.SignedOut => new(
                L10n.T("LibreLinkUp refused the password. Sign in again."), SourceStatuses.Lock, SourceFix.SignIn),
            SourceHealth.State.RateLimited => new(
                L10n.T("LibreLinkUp asked Sukrara to wait. It tries again by itself."), SourceStatuses.Wait),
            SourceHealth.State.ActionNeeded => new(
                L10n.T("LibreLinkUp needs you: open the LibreLinkUp app, sign in and accept the new terms."),
                SourceStatuses.Needed, SourceFix.TryAgain),
            SourceHealth.State.NotShared when a.Gone => new(PickedGone, SourceStatuses.Someone, SourceFix.PickAgain),
            SourceHealth.State.NotShared => new(
                L10n.T("No one shares glucose with this account now. In the Libre app: Menu › Connected apps › LibreLinkUp, invite this email."),
                SourceStatuses.Someone, SourceFix.TryAgain),
            SourceHealth.State.Stopped => new(Stopped, SourceStatuses.Ended, SourceFix.TryAgain),
            SourceHealth.State.WarmingUp => SourceStatuses.WarmingUp(ready, now),
            // an expected wait, not an error: what is happening and when it ends, and nothing to try
            SourceHealth.State.Maintenance => new(Maintenance(a.Until), SourceStatuses.Repair),
            _ => throw new ArgumentOutOfRangeException(nameof(a), a.State, "has no words"),
        };
    }

    /// <summary>LibreView's maintenance, with its end when Abbott's status page gives one.</summary>
    public static string Maintenance(DateTimeOffset? until) => until is { } end
        ? L10n.F($"LibreView maintenance until {Clock.Time(end)}. LibreLinkUp sends no glucose until then; readings come back by themselves.")
        : L10n.T("LibreView maintenance. LibreLinkUp sends no glucose until it ends; readings come back by themselves.");
}

/// <summary>Settings › Source with LibreLinkUp, and its Connect.</summary>
static class LibreLinkUpRows
{
    /// <summary>It isn't Sukrara's and may change or stop.</summary>
    public static string Note => L10n.T(
        "LibreLinkUp is Abbott's and isn't made for Sukrara: it may change or stop any day. Sukrara tells you when it does.");

    /// <summary>How it goes, the account (<i>Change account…</i>, the form while signed out), whose glucose, and <i>Sign out of
    /// LibreLinkUp…</i>. The password is never shown.</summary>
    public static IEnumerable<SettingsSection> Sections(SettingsHost host)
    {
        if (host.Sources is not { } all) yield break;
        var (model, a) = (all.LibreLinkUp, all.LibreLinkUp.Account);
        var mode = model.Mode;
        if (mode == LibreLinkUpModel.Shows.Form)
        {
            if ((a.SignInAgain || a.Trouble == AccountTrouble.Lost) && model.Result is null && !model.Busy)
                yield return Said(LibreLinkUpStatus.Of(a, all.Now).Text);
            yield return Form(model);
            yield return AccountRows.Note(Note);
        }
        else yield return new SettingsSection([.. Rows(host, model, a, mode)]) { Id = "account", Footer = Note };
        if (a.SignedIn)
            yield return model.SignOutSection(L10n.T("Sign out of LibreLinkUp…"), new Question(
                L10n.T("Sign out of LibreLinkUp?"),
                L10n.T("Sukrara gets no glucose until you sign in again or choose another source. The readings already here stay."),
                [new(L10n.T("Sign out"), () => MainActor.Start(model.SignOut))]));
    }

    static IEnumerable<SettingsRow> Rows(
        SettingsHost host, LibreLinkUpModel model, SourceAccount a, LibreLinkUpModel.Shows mode)
    {
        if (a.Waits is { } waits) yield return AccountRows.Waiting(waits.Name, model.AskAboutWaiting);
        if (a.Reads != null)
        {
            yield return LibreLinkUpStatus.Of(a, model.Now, host.WarmUntil(SourceKind.LibreLinkUp)).Row(model, host);
            if (a.Ahead is { } ahead && ahead.Start > model.Now)
                yield return new StatusRow(MaintenanceAhead.Text(ahead, model.Now))
                {
                    Id = "ahead",
                    Picture = new RowPicture.Glyph(SourceStatuses.Clock),
                };
        }
        else if (mode == LibreLinkUpModel.Shows.Problem)
            yield return new NoticeRow(new(LibreLinkUpModel.Problem(SourceRefusal.NoOne)!) { Buttons = [model.RetryAct()] });
        yield return AccountRows.Account(a, model);
        if (a.People.Count > 1 || a.People.Count == 1 && mode == LibreLinkUpModel.Shows.Choose)
            yield return AccountRows.PersonPicker(a, model, host.Sources!) with { Settings = ["source.libreLinkUpPatient"] };
        else if (a.ReadsName is { } only) yield return AccountRows.Person(only);
        if (model.Result is { } why && LibreLinkUpModel.Problem(why) is { } problem && mode == LibreLinkUpModel.Shows.Connected)
            yield return new NoticeRow(new(problem)) { Id = "problem" };
    }

    /// <summary>The email and the password, and what the last try met: a refused password in red, the others as a
    /// warning.</summary>
    static SettingsSection Form(LibreLinkUpModel model) => AccountRows.Form(
        model, L10n.T("Email"), L10n.T("Type your email and password"), () => MainActor.Start(model.Connect),
        LibreLinkUpModel.Problem(model.Result));

    static SettingsSection Said(string text) => new([new NoticeRow(new(text))]) { Id = "said" };

    /// <summary>Its Connect (Android <c>LluStep</c>): sign in, then <i>Whose glucose?</i> when the account follows several
    /// people, then <i>Signed in as …</i> and how it goes, up to <i>Reading received</i>. No value shows here.</summary>
    public static IEnumerable<SettingsSection> Connect(SettingsHost host)
    {
        if (host.Sources is not { } all) yield break;
        var (model, a) = (all.LibreLinkUp, all.LibreLinkUp.Account);
        if (a.Waits is { } waits)
            yield return new([AccountRows.Waiting(waits.Name, model.AskAboutWaiting)]) { Id = "waits" };
        switch (model.Mode)
        {
            case LibreLinkUpModel.Shows.Form:
                yield return Form(model) with
                {
                    Intro = L10n.T("Use the LibreLinkUp account the Libre app invited. For your own glucose: in the Libre app, Menu › Connected apps › LibreLinkUp, invite your own email, then accept the invite in LibreLinkUp once."),
                };
                break;
            case LibreLinkUpModel.Shows.Choose:
                yield return AccountRows.Whose(
                    a, model, all, L10n.T("This account follows several people. Pick the one Sukrara shows; you can change it in Settings › Source."));
                break;
            case LibreLinkUpModel.Shows.Problem:
                var terms = a.State == SourceHealth.State.ActionNeeded || model.Result == SourceRefusal.Terms;
                // the one picked stopped sharing, others still do: pick again, not "no one shares"
                var gone = !terms && a.Gone;
                yield return AccountRows.Problem(
                    a, terms ? LibreLinkUpModel.Problem(SourceRefusal.Terms)!
                        : gone ? LibreLinkUpStatus.PickedGone : LibreLinkUpModel.Problem(SourceRefusal.NoOne)!,
                    model.RetryAct(gone ? L10n.T("Pick again") : null), model);
                break;
            default:
                yield return AccountRows.SignedIn(
                    a, model, L10n.T("Waiting for the first reading from LibreLinkUp…"),
                    LibreLinkUpStatus.Of(a, model.Now, host.WarmUntil(SourceKind.LibreLinkUp)).Row(model, host));
                break;
        }
    }
}

/// <summary>The rows and groups every service with an account has.</summary>
static class AccountRows
{
    /// <summary>What to know of a service, at the end of its page.</summary>
    public static SettingsSection Note(string text) => new([]) { Id = "note", Footer = text };

    /// <summary>The form of a sign-in: a name, a password, what the last try met, <i>Sign in</i> and the way back.</summary>
    /// <param name="needs">What is missing while a field is empty.</param>
    /// <param name="before">Rows before the name (a country).</param>
    /// <param name="hint">What to know of the name; <paramref name="secretHint"/>: of the password.</param>
    /// <param name="wait">Why it can't be tried now.</param>
    public static SettingsSection Form(
        SourceSignIn model, string name, string needs, Action signIn, string? problem, ValueList<SettingsRow>? before = null,
        string? hint = null, string? secretHint = null, Greyed? wait = null)
    {
        void Submit()
        {
            if (wait is null) signIn();
        }
        return new SettingsSection(
        [
            .. before ?? [],
            new FieldRow(name, model.Name, text => model.Name = text)
            {
                Id = "name", Detail = hint, Submit = model.AskPassword, Locked = model.Busy,
            },
            new SecretRow(L10n.T("Password"), model.Password, model.Edited)
            {
                Id = "password", Detail = secretHint, Submit = Submit, Asked = model.PasswordAsked, Locked = model.Busy,
            },
            .. problem is null ? Array.Empty<SettingsRow>()
                : [new NoticeRow(new(problem, Tone: model.Result == SourceRefusal.Refused ? NoticeTone.Error : NoticeTone.Warning)) { Id = "problem" }],
            .. model.Busy ? [new StatusRow(L10n.T("Signing in…")) { Id = "busy", Busy = true }] : Array.Empty<SettingsRow>(),
        ])
        {
            Id = "form",
            Buttons =
            [
                new Act(L10n.T("Sign in"), signIn)
                {
                    Greyed = wait ?? Greyed.During(model.Busy) ?? Greyed.Unless(model.Typed, needs),
                },
                .. model.Busy ? [new Act(L10n.T("Cancel"), model.Cancel)]
                    : model.CanKeep ? [new Act(L10n.T("Keep this account"), model.Keep)] : Array.Empty<Act>(),
            ],
        };
    }

    /// <summary>The account signed in with, and <i>Change account…</i>.</summary>
    public static TextRow Account(SourceAccount a, SourceSignIn model) => new(L10n.T("Account"))
    {
        Value = a.Name,
        Buttons = [new Act(L10n.T("Change account…"), model.Change) { Greyed = Greyed.During(model.Busy) }],
        Picture = new RowPicture.Service(model.Service),
    };

    /// <summary>The one person there is.</summary>
    public static TextRow Person(string name, string? title = null) => new(title ?? L10n.T("Person"))
    {
        Value = name,
        Picture = new RowPicture.Glyph(SourceStatuses.Someone),
    };

    /// <summary>Whom of the account, in a list that opens.</summary>
    public static PickerRow PersonPicker(SourceAccount a, SourceSignIn model, SourceSettings all, string? title = null) => new(
        title ?? L10n.T("Person"), [.. a.People.Select(p => SourceSettings.PersonName(p.Name))],
        a.People.ToList().FindIndex(p => p.Id == a.Reads), i => all.Read(model.Kind, a.People[i].Id, a.People[i].Name))
    {
        Picture = new RowPicture.Glyph(SourceStatuses.Someone),
        Detail = a.Reads is null || a.Gone ? L10n.T("Pick someone") : null,
        Greyed = Greyed.During(model.Busy),
    };

    /// <summary><i>Whose glucose?</i>: the people the account shows, one to choose, and <i>Choose</i>.</summary>
    public static SettingsSection Whose(SourceAccount a, SourceSignIn model, SourceSettings all, string why)
    {
        var picked = a.People.FirstOrDefault(p => p.Id == model.Picked);
        return new SettingsSection(
        [
            new OptionsRow(
                L10n.T("Whose glucose?"), [.. a.People.Select(p => new RowOption(SourceSettings.PersonName(p.Name)))],
                picked is null ? -1 : a.People.ToList().IndexOf(picked), i => model.Picked = a.People[i].Id) { Titled = false },
        ])
        {
            Id = "whose",
            Title = L10n.T("Whose glucose?"),
            Intro = why,
            Buttons =
            [
                new Act(L10n.T("Choose"), () => all.Read(model.Kind, picked!.Id, picked.Name))
                {
                    Greyed = Greyed.Unless(picked != null, L10n.T("Pick one first")),
                },
                new Act(L10n.T("Change account"), model.Change),
            ],
        };
    }

    /// <summary>Signed in, and nobody's glucose comes: what to do, and the ways on.</summary>
    public static SettingsSection Problem(SourceAccount a, string text, Act retry, SourceSignIn model) => new(
    [
        new NoticeRow(new(L10n.F($"Signed in as {a.Name}"), text)
        {
            Buttons = [retry, new Act(L10n.T("Change account"), model.Change) { Greyed = Greyed.During(model.Busy) }],
        }) { Id = "problem" },
    ])
    { Id = "problem" };

    /// <summary>Signed in and somebody is read: how it goes until the first reading, and that it came.</summary>
    public static SettingsSection SignedIn(
        SourceAccount a, SourceSignIn model, string waiting, StatusRow status, string? received = null) => new(
    [
        new TextRow(L10n.F($"Signed in as {a.Name}"))
        {
            Id = "account", Picture = new RowPicture.Service(model.Service),
            Detail = a.ReadsName is { } name ? L10n.F($"Reading {name}'s glucose.") : null,
            Buttons = [new Act(L10n.T("Change account"), model.Change)],
        },
        a.HasReading() ? SourceStatuses.Received(received)
            : a.Trouble is null && a.Waiting() ? new StatusRow(waiting) { Id = "status", Busy = true } : status,
    ])
        { Id = "account" };

    /// <summary>A sign-in found another person or account, and nothing of theirs is read until somebody says so.</summary>
    public static NoticeRow Waiting(string name, Action answer) => new(new NoticeContent(
        L10n.F($"Read {SourceSettings.PersonName(name)}'s glucose?"),
        L10n.T("This sign-in found another person than the one this PC shows. Nothing changes until you say so."))
    {
        Buttons = [new Act(L10n.T("Answer…"), answer)],
    })
    { Id = "waits" };
}
