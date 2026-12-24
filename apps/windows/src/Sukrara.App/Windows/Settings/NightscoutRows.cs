// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A Nightscout site as the source (NightscoutRows.swift): the site, the token, how it goes and its way out,
/// treatments both ways, the history. The words are Android's (<c>ds_source_nightscout_*</c>).</summary>
sealed class NightscoutModel(SourceSettings all)
{
    static readonly AccountKind kind = SourceKind.Nightscout;

    string? address;

    public SourceAccount Account => all.App.Account(kind) ?? new(kind);

    /// <summary>The site as typed, else the one that is read.</summary>
    public string Address
    {
        get => address ?? Account.Name ?? "";
        set
        {
            (Problem, Refused) = (null, null);
            // a pasted `…?token=` address fills the token and leaves the site (Nightscout's way of sharing one). Typed key by
            // key it stays until Connect: the token isn't whole before
            var pasted = value.Length > Address.Length + 1;
            address = value;
            if (pasted && NightscoutSite.Parse(value) is { Token: { } token } parsed)
            {
                address = parsed.Root;
                Token.Type(token);
            }
            all.Change();
        }
    }

    /// <summary>A new token as typed; empty = the one it has stays.</summary>
    public SecretText Token { get; } = new();
    /// <summary>What is wrong with the typed address, under it until it changes.</summary>
    public NightscoutSiteProblem? Problem { get; private set; }
    /// <summary>Why the site wasn't taken.</summary>
    public SourceRefusal? Refused { get; private set; }
    public bool Busy { get; private set; }
    public int TokenAsked { get; private set; }

    public void Edited()
    {
        Refused = null;
        all.Change();
    }

    /// <summary><i>Connect</i>, and Enter: checks the address, then the site is read. Another site than the one this PC holds
    /// readings of is asked about first: its address can't say whether it is the same person's.</summary>
    public void Connect()
    {
        var parsed = NightscoutSite.Parse(Address);
        if (parsed.Problem is { } wrong)
        {
            Problem = wrong;
            all.Change();
            return;
        }
        var (root, token, a) = (parsed.Root, Token.Text.Trim(), Account);
        if (token.Length == 0) token = parsed.Token ?? "";
        if (a.Held is not { } held || NightscoutSite.Same(held, root) || a.Name is null && all.App.KeepsApart)
        {
            if (!all.OnlyAsks) MainActor.Start(() => Use(root, token, same: null));
        }
        else AskWhose(root, token);
    }

    async Task Use(string root, string token, bool? same)
    {
        var before = Account.Name;
        // another site is another source: the start set by hand was for the old one's sensor. Only once the new one is read
        if (await Take(root, token.Length > 0 ? token : null, same) && same != true && before != null
            && !NightscoutSite.Same(before, root)) all.Store.Set(0.0, WindowsSettings.ManualStart);
        // the logic knows of a history that nobody was asked about
        else if (same is null && Refused == SourceRefusal.Whose)
        {
            Edited();
            AskWhose(root, token);
        }
        else if (Refused == SourceRefusal.Changed)
        {
            Refused = null;
            all.Overtaken(SourceRefusal.Changed, Connect);
        }
    }

    void AskWhose(string root, string token)
    {
        Action Answer(bool same) => StillSo.Answer(() => (all.Here, Account.Name), () => Use(root, token, same), Connect);
        var (reads, next) = ((Account.Name ?? Account.Held) is { } now ? NightscoutSite.Parse(now).Host : null, NightscoutSite.Parse(root).Host);
        var question = Question.Whose(
            reads is null ? SourceSettings.WhoseText : all.App.KeepsApart
                ? L10n.F($"This PC reads {reads} now. If {next} is the same person's, the history on this PC goes on with it. If it's someone else's, the history stays apart, and comes back if the first site is read again.")
                : L10n.F($"Sukrara reads {reads} now. If {next} is the same person's, the history on this PC stays. If it's someone else's, the history is deleted first: two people's glucose never mix."),
            same: Answer(true), another: Answer(false), cancelled: () =>
            {
                Forget();
                all.Change();
            });
        all.Ask(all.App.KeepsApart ? question : question.DeletesTheOther());
    }

    /// <returns>Whether the site is read now.</returns>
    async Task<bool> Take(string root, string? token, bool? same)
    {
        if (Busy) return false;
        (Busy, Refused) = (true, null);
        all.Change();
        var went = await all.App.UseSite(kind, root, token, Account.Treatments, same);
        (Busy, Refused) = (false, went.Why);
        if (went.Done)
        {
            address = null;
            Token.Forget();
        }
        all.Change();
        return went.Done;
    }

    /// <summary><i>Treatments both ways</i>.</summary>
    public void SetTreatments(bool on)
    {
        if (Account.Name is { } site) MainActor.Start(() => all.Do(all.App.UseSite(kind, site, null, on, null)));
    }

    /// <summary><i>Sign in again</i>: the token's field, empty, with the cursor in it, under the same site.</summary>
    public void SignIn()
    {
        address = null;
        Token.Forget();
        TokenAsked++;
        all.Change();
    }

    public void Retry() => MainActor.Start(() => all.Do(all.App.Retry(kind)));
    public void BringBack(bool on) => MainActor.Start(() => all.Do(all.App.BringBack(kind, on)));

    /// <summary>The page was left.</summary>
    public void Forget()
    {
        Token.Forget();
        (address, Problem, Refused) = (null, null, null);
    }

    public static string ProblemText(NightscoutSiteProblem problem) => problem == NightscoutSiteProblem.Url
        ? L10n.T("Not a web address") : L10n.T("Use https://: the token would travel unprotected");

    /// <summary>Why the site wasn't taken, in words.</summary>
    public string? RefusedText => Refused switch
    {
        null => null,
        SourceRefusal.Refused => L10n.T("Nightscout refused the token."),
        SourceRefusal.Offline => L10n.T("No internet. Connect and try again."),
        SourceRefusal.Unreachable => L10n.F($"No answer from {NightscoutSite.Parse(Address).Host}. Check the address."),
        _ => LibreLinkUpModel.SignInFailed,
    };
}

/// <summary>How the site goes, in words.</summary>
static class NightscoutStatus
{
    public static SourceStatus Of(SourceAccount a, DateTimeOffset now, DateTimeOffset? ready = null)
    {
        if (SourceStatuses.Trouble(a, "Nightscout") is { } trouble) return trouble;
        var upload = " " + L10n.T("Check the app that uploads to it.");
        var host = NightscoutSite.Parse(a.Name ?? "").Host;
        return a.State switch
        {
            null or SourceHealth.State.Connecting => SourceStatuses.Connecting,
            SourceHealth.State.Live or SourceHealth.State.Late => SourceStatuses.Coming(a, now),
            SourceHealth.State.NoNewReadings => new(
                (a.Last is { } last ? L10n.F($"Nothing new from Nightscout: its last reading was {SourceStatuses.Ago(last, now)}.")
                    : L10n.T("Nightscout has no glucose yet.")) + upload,
                SourceStatuses.Unknown, SourceFix.TryAgain),
            SourceHealth.State.Offline => SourceStatuses.Offline,
            SourceHealth.State.SignedOut => new(
                L10n.T("Nightscout refused the token."), SourceStatuses.Lock, SourceFix.SignIn),
            SourceHealth.State.RateLimited => new(
                L10n.T("Nightscout asked Sukrara to wait. It tries again by itself."), SourceStatuses.Wait),
            SourceHealth.State.WarmingUp => SourceStatuses.WarmingUp(ready, now),
            _ => new(
                L10n.F($"No answer from {host}. Check the address."), SourceStatuses.NoAnswer,
                SourceFix.TryAgain),
        };
    }

    public static StatusRow Row(SourceStatus status, NightscoutModel model) => new(status.Text)
    {
        Id = "status",
        Picture = new RowPicture.Glyph(status.Symbol),
        Buttons = status.Fix switch
        {
            SourceFix.SignIn => [new Act(L10n.T("Sign in again"), model.SignIn)],
            SourceFix.None => [],
            _ => [new Act(L10n.T("Try again"), model.Retry)],
        },
    };

    /// <summary>What <i>Treatments both ways</i> does now.</summary>
    public static string TreatmentsLine(bool on, bool readOnly) =>
        !on ? L10n.T("Yours stay on this PC")
        : readOnly ? L10n.T("This token can only read: your treatments stay on this PC")
        : L10n.T("Nightscout's arrive here; yours go there");
}

/// <summary>Settings › Source with Nightscout, and its Connect.</summary>
static class NightscoutRows
{
    /// <summary>How it goes, the site and the token, treatments both ways, <i>Open Nightscout</i> and the history.</summary>
    public static IEnumerable<SettingsSection> Sections(SettingsHost host)
    {
        if (host.Sources is not { } all) yield break;
        var (model, a) = (all.Nightscout, all.Nightscout.Account);
        if (a.SignedIn)
            yield return new([NightscoutStatus.Row(
                NightscoutStatus.Of(a, all.Now, host.WarmUntil(SourceKind.Nightscout)), model)])
            { Id = "status" };
        yield return Fields(model, a);
        if (!a.SignedIn) yield break;
        yield return new SettingsSection(
        [
            new SwitchRow(L10n.T("Treatments both ways"), a.Treatments, model.SetTreatments)
            {
                Detail = NightscoutStatus.TreatmentsLine(a.Treatments, a.ReadOnly), Settings = ["source.nightscoutTreatments"],
            },
        ])
        {
            Id = "treatments",
            Buttons = [new Act(L10n.T("Open Nightscout"), () => host.OpenLink(a.Name!)) { Hint = L10n.T("Open the site in the browser") }],
        };
        yield return new SettingsSection([HistoryRow.Of(
            a.Fill, L10n.T("Every reading your site has, never twice"), L10n.T("Your site didn't answer: it tries again later"),
            L10n.T("Read every reading your site has again, never twice"), model.BringBack)])
        { Id = "history" };
    }

    /// <summary>The site and the token, what is wrong with them, and <i>Connect</i>.</summary>
    static SettingsSection Fields(NightscoutModel model, SourceAccount a) => new(
    [
        new FieldRow(L10n.T("Site address"), model.Address, text => model.Address = text)
        {
            Id = "address", Submit = model.Connect, Locked = model.Busy, Settings = ["source.nightscoutUrl"],
            Picture = new RowPicture.Service(AppService.Nightscout),
        },
        .. model.Problem is { } wrong
            ? [new NoticeRow(new(NightscoutModel.ProblemText(wrong), Tone: NoticeTone.Error)) { Id = "problem" }]
            : Array.Empty<SettingsRow>(),
        new SecretRow(L10n.T("Access token or API secret"), model.Token, model.Edited)
        {
            Id = "token", Submit = model.Connect, Asked = model.TokenAsked, Locked = model.Busy,
            Detail = a.Token && model.Token.IsEmpty ? L10n.T("Saved. Leave it empty to keep it.") : null,
        },
        .. model.RefusedText is { } refused
            ? [new NoticeRow(new(refused, Tone: model.Refused == SourceRefusal.Refused ? NoticeTone.Error : NoticeTone.Warning)) { Id = "refused" }]
            : Array.Empty<SettingsRow>(),
        .. model.Busy ? [new StatusRow(L10n.T("Connecting…")) { Id = "busy", Busy = true }] : Array.Empty<SettingsRow>(),
    ])
    {
        Id = "site",
        Footer = L10n.T("In Nightscout › Admin tools › Subjects, a token with the careportal role reads glucose and sends treatments; readable only reads."),
        Buttons =
        [
            new Act(L10n.T("Connect"), model.Connect)
            {
                Greyed = Greyed.During(model.Busy)
                    ?? Greyed.Unless(model.Address.Trim().Length > 0, L10n.T("Type the address"))
                    ?? Greyed.Unless(
                        !a.SignedIn || !model.Token.IsEmpty || !NightscoutSite.Same(model.Address, a.Name!),
                        L10n.T("This is the site Sukrara reads")),
            },
        ],
    };

    /// <summary>Its Connect: the fields, then where it stands: refused or unreachable, waiting for the first reading, received.
    /// </summary>
    public static IEnumerable<SettingsSection> Connect(SettingsHost host)
    {
        if (host.Sources is not { } all) yield break;
        var (model, a) = (all.Nightscout, all.Nightscout.Account);
        yield return Fields(model, a);
        if (!a.SignedIn || model.Busy) yield break;
        var status = NightscoutStatus.Row(NightscoutStatus.Of(a, all.Now, host.WarmUntil(SourceKind.Nightscout)), model);
        yield return new SettingsSection(
        [
            a.HasReading() ? SourceStatuses.Received()
            : a.State is null or SourceHealth.State.Connecting
                ? new StatusRow(L10n.T("Connecting…")) { Id = "status", Busy = true }
            : a.State == SourceHealth.State.NoNewReadings
                ? status with { Detail = L10n.T("Waiting for the first reading") } : status,
        ])
        { Id = "status" };
    }
}
