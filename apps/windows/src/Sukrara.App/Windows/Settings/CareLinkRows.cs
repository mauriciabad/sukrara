// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Shows the page of a service one signs in to by itself, in a window of its own, and says where it ended. It never
/// reads what is typed on it, and nothing of it stays on this PC once it is closed. The exe's is a WebView2.</summary>
interface SignInBrowsing
{
    /// <param name="service">Whose page it is, for the window's title.</param>
    /// <param name="left">Closes it.</param>
    Task<SignInEnd> Open(SignInPage page, string service, CancellationToken left);
}

/// <summary>How a sign-in page ended.</summary>
abstract record SignInEnd
{
    SignInEnd() { }

    /// <summary>At the address it was to end at: a secret.</summary>
    public sealed record At(string Address) : SignInEnd
    {
        public override string ToString() => "(not shown)";
    }

    /// <summary>The person closed it.</summary>
    public sealed record Closed : SignInEnd;
    /// <summary>This PC can't show it: Windows' WebView2 isn't installed, or didn't start.</summary>
    public sealed record Missing : SignInEnd;
}

/// <summary>MiniMed through CareLink as the source (CareLinkRows.swift; docs/51): the region, Medtronic's own page (Sukrara
/// never sees the password), whose glucose for a care partner's account, how it goes, sign out.</summary>
sealed class CareLinkModel(SourceSettings all) : SourceSignIn(SourceKind.MiniMed, all)
{
    /// <summary>Where Windows' WebView2 is downloaded from.</summary>
    public const string WebView2 = "https://go.microsoft.com/fwlink/p/?LinkId=2124703";

    public enum Shows { SignIn, Choose, Problem, Connected }

    string? country;

    static string PcCountry => RegionInfo.CurrentRegion.TwoLetterISORegionName;
    static bool IsUS(string country) => country is "US" or "PR";

    /// <summary>The country CareLink is looked for with: the account's, this PC's own first.</summary>
    public string Country => country ?? Account.Region ?? PcCountry;

    /// <summary>The region row: CareLink's cloud in the US, or the one outside it.</summary>
    public bool Us
    {
        get => IsUS(Country);
        set
        {
            country = value ? IsUS(PcCountry) ? PcCountry : "US" : IsUS(PcCountry) ? "GB" : PcCountry;
            Edited();
        }
    }

    public static string RegionName(bool us) => us ? L10n.T("United States") : L10n.T("Outside the US");

    /// <summary>Ends the try on its way, before Medtronic's page and while it is open.</summary>
    CancellationTokenSource? left;
    /// <summary>Medtronic's page is open.</summary>
    public bool OnPage { get; private set; }

    /// <summary><i>Cancel</i>: a page that is open closes (it may be behind another window), one that isn't yet doesn't
    /// open.</summary>
    public override void Cancel()
    {
        left?.Cancel();
        base.Cancel();
    }

    public Shows Mode
    {
        get
        {
            var a = Account;
            if (!Changing && a is { Trouble: AccountTrouble.Unreadable, Reads: not null }) return Shows.Connected;
            if (Changing || !a.SignedIn || a.SignInAgain || a.Trouble == AccountTrouble.Lost) return Shows.SignIn;
            if (a.Reads is null && a.People.Count > 1) return Shows.Choose;
            return a.Reads is null || a.Follows && a.State == SourceHealth.State.NotShared ? Shows.Problem : Shows.Connected;
        }
    }

    /// <summary><i>Sign in to CareLink…</i>: Medtronic's page in a window of its own, then the logic goes on with the address it
    /// ended at.</summary>
    public async Task SignIn()
    {
        var went = await Run(OnItsPage);
        // closed or cancelled there: nothing was saved, and there is nothing to say
        if (Result == SourceRefusal.Cancelled) Result = null;
        if (went is { Done: true } || went?.Why == SourceRefusal.NoOne) (Changing, country) = (false, null);
        All.Change();
        if (went is { Done: true }) AskAboutWaiting();
    }

    async Task<SourceAnswer> OnItsPage()
    {
        if (All.App.SignInPages is not { } pages) return SourceRefusal.NoPage;
        using var mine = left = new CancellationTokenSource();
        try
        {
            var (page, answer) = await All.App.PageToSignIn(Kind, Country);
            if (mine.IsCancellationRequested) return SourceRefusal.Cancelled;
            if (page is null) return answer;
            SignInEnd end;
            OnPage = true;
            All.Change();
            try { end = await pages.Open(page, SourceChoiceModel.Title(SourceKind.MiniMed), mine.Token); }
            finally { OnPage = false; }
            All.Change();
            // also when the page had just ended by itself
            if (mine.IsCancellationRequested) return SourceRefusal.Cancelled;
            return end switch
            {
                SignInEnd.At at => await All.App.SignIn(Kind, new SignInWith("", "") { RedirectedTo = at.Address }),
                SignInEnd.Closed => SourceRefusal.Cancelled,
                _ => SourceRefusal.NoPage,
            };
        }
        finally { if (left == mine) left = null; }
    }

    public override void Forget()
    {
        base.Forget();
        country = null;
    }

    /// <summary>What a sign-in or <i>Try again</i> met, in words; null = nothing to say.</summary>
    public static string? Problem(SourceRefusal? why) => why switch
    {
        null or SourceRefusal.Cancelled => null,
        SourceRefusal.Refused => L10n.T("CareLink didn't accept the sign-in. Try again."),
        SourceRefusal.Offline => L10n.T("No internet. Connect and try again."),
        SourceRefusal.Unreachable => L10n.T("No answer from CareLink. Try again in a moment."),
        SourceRefusal.RateLimited => L10n.T("CareLink asked Sukrara to wait. Try again in a few minutes."),
        SourceRefusal.NoRegion => L10n.T("CareLink doesn't serve this region. Pick the region of your account."),
        SourceRefusal.Stopped => CareLinkStatus.Stopped,
        SourceRefusal.NoOne => CareLinkStatus.NotShared,
        SourceRefusal.NoPage => L10n.T(
            "Medtronic's page can't be shown on this PC: it needs Microsoft's WebView2. Install it, then try again."),
        _ => LibreLinkUpModel.SignInFailed,
    };
}

/// <summary>How CareLink goes, in words (docs/51 "States and exits").</summary>
static class CareLinkStatus
{
    public static string Stopped => L10n.T(
        "CareLink stopped answering Sukrara: Medtronic changed it. An update of Sukrara may bring it back.");
    public static string NotShared => L10n.T(
        "No one shares glucose with this care partner account yet. In MiniMed Mobile: Sync to CareLink › Manage Care Partners, accept it (within 24 hours), then try again.");

    public static SourceStatus Of(SourceAccount a, DateTimeOffset now)
    {
        if (SourceStatuses.Trouble(a, "CareLink") is { } trouble) return trouble;
        return a.State switch
        {
            null or SourceHealth.State.Connecting => SourceStatuses.Connecting,
            SourceHealth.State.Live or SourceHealth.State.Late => SourceStatuses.Coming(a, now),
            SourceHealth.State.NoNewReadings => new(
                a.Last is { } since
                    ? L10n.F($"Nothing new from CareLink since {Clock.Time(since)}: MiniMed Mobile hasn't uploaded. It catches up when it's online.")
                    : L10n.T("CareLink has no glucose yet. MiniMed Mobile sends it once the pump's sensor runs."),
                SourceStatuses.Unknown, SourceFix.TryAgain),
            SourceHealth.State.Offline => SourceStatuses.Offline,
            SourceHealth.State.Unreachable => new(
                L10n.T("No answer from CareLink. Sukrara tries again by itself."), SourceStatuses.NoAnswer, SourceFix.TryAgain),
            SourceHealth.State.SignedOut => new(
                L10n.T("CareLink signed Sukrara out. Another device may have signed in with this login."), SourceStatuses.Lock,
                SourceFix.SignIn),
            SourceHealth.State.RateLimited => new(
                L10n.T("CareLink asked Sukrara to wait. It tries again by itself."), SourceStatuses.Wait),
            SourceHealth.State.NotShared when a.Gone =>
                new(LibreLinkUpStatus.PickedGone, SourceStatuses.Someone, SourceFix.PickAgain),
            SourceHealth.State.NotShared => new(NotShared, SourceStatuses.Someone, SourceFix.TryAgain),
            SourceHealth.State.WarmingUp => new(
                L10n.T("Sensor warming up. Readings start when the pump's warm-up ends."), SourceStatuses.Wait),
            _ => new(Stopped, SourceStatuses.Ended, SourceFix.TryAgain),
        };
    }
}

/// <summary>Settings › Source with MiniMed, and its Connect.</summary>
static class CareLinkRows
{
    /// <summary>It isn't Sukrara's and may change or stop.</summary>
    public static string Note => L10n.T(
        "CareLink is Medtronic's and isn't made for Sukrara: it may change or stop any day. Sukrara tells you when it does.");

    /// <summary>How it goes, the account (<i>Change account…</i>, the sign-in while signed out), whose glucose (a care partner's
    /// account), <i>Sign out of CareLink…</i>.</summary>
    public static IEnumerable<SettingsSection> Sections(SettingsHost host)
    {
        if (host.Sources is not { } all) yield break;
        var (model, a) = (all.CareLink, all.CareLink.Account);
        var mode = model.Mode;
        if (mode == CareLinkModel.Shows.SignIn)
        {
            if ((a.SignInAgain || a.Trouble == AccountTrouble.Lost) && model.Result is null && !model.Busy)
                yield return new([new NoticeRow(new(CareLinkStatus.Of(a, all.Now).Text))]) { Id = "said" };
            foreach (var section in SignIn(host, model)) yield return section;
            yield return AccountRows.Note(Note);
        }
        else yield return new SettingsSection(
        [
            .. a.Waits is { } waits
                ? [AccountRows.Waiting(waits.Name, model.AskAboutWaiting)] : Array.Empty<SettingsRow>(),
            .. mode switch
            {
                CareLinkModel.Shows.Problem =>
                    [new NoticeRow(new(CareLinkStatus.NotShared) { Buttons = [model.RetryAct()] }) { Id = "problem" }],
                // nobody is picked: nothing is asked yet
                CareLinkModel.Shows.Choose => [],
                _ => new SettingsRow[] { CareLinkStatus.Of(a, all.Now).Row(model, host) },
            },
            AccountRows.Account(a, model) with { Detail = a.Follows ? L10n.T("Care partner") : null },
            new TextRow(L10n.T("Region"))
            {
                Value = CareLinkModel.RegionName(model.Us), Picture = new RowPicture.Glyph("\uE774"),
                Settings = ["source.careLinkCountry"],
            },
            .. a.Follows && a.People.Count > 0
                ? [AccountRows.PersonPicker(a, model, all) with { Settings = ["source.careLinkPatient"] }] : Array.Empty<SettingsRow>(),
        ])
        { Id = "account", Footer = Note };
        if (a.SignedIn)
            yield return model.SignOutSection(L10n.T("Sign out of CareLink…"), new Question(
                L10n.T("Sign out of CareLink?"),
                L10n.T("Sukrara ends its CareLink session and gets no glucose until you sign in again or choose another source. The readings already here stay."),
                [new(L10n.T("Sign out"), () => MainActor.Start(model.SignOut))]));
    }

    /// <summary>The region, <i>Sign in to CareLink…</i>, which opens Medtronic's page, and who should use which login here (D8):
    /// one no other device uses, for a new sign-in ends the older one.</summary>
    static IEnumerable<SettingsSection> SignIn(SettingsHost host, CareLinkModel model)
    {
        var problem = CareLinkModel.Problem(model.Result);
        yield return new SettingsSection(
        [
            PickerRow.Of(L10n.T("Region"), [false, true], CareLinkModel.RegionName, model.Us, us => model.Us = us) with
            {
                Greyed = Greyed.During(model.Busy), Settings = ["source.careLinkCountry"],
            },
            .. problem is null ? Array.Empty<SettingsRow>()
                : [new NoticeRow(new(problem, Tone: model.Result == SourceRefusal.Refused ? NoticeTone.Error : NoticeTone.Warning)
                {
                    Buttons = model.Result == SourceRefusal.NoPage
                        ? [new Act(L10n.T("Get WebView2"), () => host.OpenLink(CareLinkModel.WebView2))] : [],
                }) { Id = "problem" }],
            .. model.Busy
                ? [new StatusRow(model.OnPage ? L10n.T("Sign in on Medtronic's page…") : L10n.T("One moment…")) { Id = "busy", Busy = true }]
                : Array.Empty<SettingsRow>(),
        ])
        {
            Id = "form",
            Buttons =
            [
                new Act(L10n.T("Sign in to CareLink…"), () => MainActor.Start(model.SignIn)) { Greyed = Greyed.During(model.Busy) },
                .. model.Busy ? [new Act(L10n.T("Cancel"), model.Cancel)]
                    : model.CanKeep ? [new Act(L10n.T("Keep this account"), model.Keep)] : Array.Empty<Act>(),
            ],
        };
        yield return new SettingsSection(
        [
            new TextRow(L10n.T("Use a login no other device or app uses: a new sign-in ends the older one.")),
            new TextRow(L10n.T("Following someone? Use a care partner account just for Sukrara: they accept it in MiniMed Mobile › Sync to CareLink › Manage Care Partners (up to 5).")),
            new TextRow(L10n.T("Your own pump, and Sukrara on your phone? Pick Sukrara on a phone instead: this PC gets everything from your phone, CareLink's glucose included, with no second sign-in.")),
        ])
        { Id = "who", Title = L10n.T("Which login") };
    }

    /// <summary>Its Connect: Medtronic's page, then <i>Whose glucose?</i> for a care partner of several people, then <i>Signed in
    /// as …</i> up to <i>Reading received</i>. No value shows here.</summary>
    public static IEnumerable<SettingsSection> Connect(SettingsHost host)
    {
        if (host.Sources is not { } all) return [];
        var (model, a) = (all.CareLink, all.CareLink.Account);
        return model.Mode switch
        {
            CareLinkModel.Shows.SignIn =>
            [
                new SettingsSection([])
                {
                    Id = "intro",
                    Intro = L10n.T("Sign in with your CareLink login on Medtronic's page: Sukrara never sees the password. MiniMed Mobile uploads the pump's glucose there; Sukrara reads it about 2 minutes late, 24 hours back, with the boluses and meals given on the pump."),
                },
                .. SignIn(host, model),
            ],
            CareLinkModel.Shows.Choose =>
            [
                AccountRows.Whose(
                    a, model, all, L10n.T("This care partner account follows several people. Pick the one Sukrara shows; you can change it in Settings › Source.")),
            ],
            CareLinkModel.Shows.Problem => [AccountRows.Problem(a, CareLinkStatus.NotShared, model.RetryAct(), model)],
            _ =>
            [
                AccountRows.SignedIn(
                    a, model, L10n.T("Waiting for the first reading from CareLink…"), CareLinkStatus.Of(a, all.Now).Row(model, host),
                    all.Running == SourceKind.MiniMed
                        ? L10n.F($"{all.App.Readings(all.Now.AddDays(-1)).Count} readings from the last 24 hours. The glucose is on the taskbar now.") : null),
            ],
        };
    }
}
