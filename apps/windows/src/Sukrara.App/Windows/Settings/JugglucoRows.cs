// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Net;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>An address of a home network as a person types it, the only kind Juggluco is ever read at: plain http goes nowhere
/// else (JugglucoApi.swift's <c>LanAddress</c>). The logic checks it again.</summary>
static class HomeAddress
{
    /// <summary>Juggluco's web server.</summary>
    public const int Port = 17580;

    /// <summary>"192.168.1.23", with a port that isn't Juggluco's own; null = not one: a name (it could lead anywhere), a public
    /// address, no address at all.</summary>
    public static string? Of(string typed)
    {
        var parts = typed.Trim().Split(':');
        if (parts.Length > 2) return null;
        // four plain numbers: IPAddress also reads "3232235799" and "0300.0250.1.1"
        var numbers = parts[0].Split('.').Select(Number).ToArray();
        if (numbers.Length != 4 || numbers.Any(n => n is null or > 255)) return null;
        var port = parts.Length == 1 ? Port : Number(parts[1]);
        if (port is not (> 0 and <= IPEndPoint.MaxPort) || !Private(numbers[0]!.Value, numbers[1]!.Value)) return null;
        var address = string.Join('.', numbers.Select(n => n!.Value.ToString(CultureInfo.InvariantCulture)));
        return port == Port ? address : string.Create(CultureInfo.InvariantCulture, $"{address}:{port}");
    }

    static int? Number(string text) =>
        text.Length <= 5 && int.TryParse(text, NumberStyles.None, CultureInfo.InvariantCulture, out var n)
            && (text.Length == 1 || text[0] != '0') ? n : null;

    /// <summary>RFC 1918: 10/8, 172.16/12, 192.168/16.</summary>
    static bool Private(int a, int b) => a == 10 || a == 172 && b is >= 16 and <= 31 || a == 192 && b == 168;
}

/// <summary>Juggluco on this network as the source (JugglucoRows.swift; docs/67 "Juggluco on this network"): the phones found and
/// the one chosen, its API secret, whose it is (#323), its two sensors (#374), the history. Here a phone is only ever read because
/// the person chose it; the Mac takes the one it finds.</summary>
sealed class JugglucoModel(SourceSettings all)
{
    static readonly AccountKind kind = SourceKind.LanJuggluco;

    string? address;

    public SourceAccount Account => all.App.Account(kind) ?? new(kind);

    /// <summary>The address as typed, else the one that is read.</summary>
    public string Address
    {
        get => address ?? Account.Name ?? "";
        set
        {
            (address, Refused) = (value, null);
            all.Change();
        }
    }

    /// <summary>A new API secret as typed; empty = the one it has stays.</summary>
    public SecretText Secret { get; } = new();
    /// <summary>Why the phone wasn't taken.</summary>
    public SourceRefusal? Refused { get; private set; }
    /// <summary>A phone is being asked.</summary>
    public bool Busy { get; private set; }
    /// <summary>The network is being looked at.</summary>
    public bool Looking { get; private set; }
    /// <summary>Why it couldn't be.</summary>
    public SourceRefusal? NotLooked { get; private set; }
    /// <summary>Counts how often a phone asked for its secret: the cursor goes there.</summary>
    public int SecretAsked { get; private set; }

    public void Edited()
    {
        Refused = null;
        all.Change();
    }

    /// <summary><i>Look for Juggluco</i>: only this starts a look, never the page by itself.</summary>
    public async Task Look()
    {
        if (Looking) return;
        (Looking, NotLooked) = (true, null);
        all.Change();
        NotLooked = (await all.App.LookAround(kind)).Why;
        Looking = false;
        all.Change();
    }

    /// <summary>One of the phones found: it is read, unless it asks for a secret nobody has typed.</summary>
    public void Choose(FoundPhone phone)
    {
        address = phone.Address;
        if (phone.Secret && Secret.IsEmpty && !(Account.Token && Account.Name == phone.Address))
        {
            (Refused, SecretAsked) = (SourceRefusal.Refused, SecretAsked + 1);
            all.Change();
        }
        else Connect();
    }

    /// <summary><i>Connect</i>, and Enter: an address outside the home network is never asked anything.</summary>
    public void Connect()
    {
        if (HomeAddress.Of(Address) is { } home) MainActor.Start(() => Take(home, Secret.IsEmpty ? null : Secret.Text, same: null));
        else
        {
            Refused = SourceRefusal.NotHome;
            all.Change();
        }
    }

    /// <summary>The phone needs no secret any more.</summary>
    public void RemoveSecret()
    {
        if (Account.Name is { } phone) MainActor.Start(() => Take(phone, "", same: null));
    }

    async Task Take(string phone, string? secret, bool? same)
    {
        if (Busy) return;
        (Busy, Refused) = (true, null);
        all.Change();
        var went = await all.App.UseSite(kind, phone, secret, treatments: false, same);
        (Busy, Refused) = (
            false, went.Why == SourceRefusal.Whose && same is null || went.Why == SourceRefusal.Changed ? null : went.Why);
        if (went.Done)
        {
            address = null;
            Secret.Forget();
        }
        // its secret is what is missing, or wrong
        else if (went.Why == SourceRefusal.Refused) SecretAsked++;
        all.Change();
        if (went.Done) AskOnce();
        // the logic knows of a history that nobody was asked about
        else if (went.Why == SourceRefusal.Whose && same is null) AskWhose(phone, secret);
        // what was answered is asked anew while a history is here
        else all.Overtaken(went, same is null || !all.App.HoldsHistory ? null : () => AskWhose(phone, secret));
    }

    /// <summary>The same question before a phone is read at all, for the history of whoever was read before, here or from another
    /// source. <i>Cancel</i> leaves what was typed.</summary>
    void AskWhose(string phone, string? secret)
    {
        Action Answer(bool same) => StillSo.Answer(() => (all.Here, Account.Name), () => Take(phone, secret, same), Connect);
        var question = Question.Whose(
            Account.Held is null ? SourceSettings.WhoseText : AnotherText(phone), same: Answer(true), another: Answer(false));
        all.Ask(all.App.KeepsApart ? question : question.DeletesTheOther());
    }

    string AnotherText(string phone) => all.App.KeepsApart
        ? L10n.F($"Another Juggluco answers at {phone}, and it has none of the sensors this PC has read. If it's the same person's, on a new phone for example, the history on this PC goes on with it. If it's someone else's, the history stays apart.")
        : L10n.F($"Another Juggluco answers at {phone}, and it has none of the sensors this PC has read. If it's the same person's, on a new phone for example, the history on this PC goes on with it. If it's someone else's, the history is deleted first: two people's glucose never mix.");

    /// <summary>The page was left.</summary>
    public void Forget()
    {
        Secret.Forget();
        (address, Refused, NotLooked) = (null, null, null);
    }

    public Task Retry() => all.Do(all.App.Retry(kind));
    public void BringBack(bool on) => MainActor.Start(() => all.Do(all.App.BringBack(kind, on)));

    // MARK: whose it is (#323)

    /// <summary>The phone last asked about by itself.</summary>
    string? askedOf;

    /// <summary>Another Juggluco answers: asked once by itself while its page is open, not after a <i>Cancel</i>.</summary>
    public void AskOnce()
    {
        if (Account.Waits is { Declined: false } waits && askedOf != waits.Id) AskWhose();
    }

    /// <summary><i>Is it the same person?</i> Juggluco says neither whose phone it is on nor its own name, only its sensors', and
    /// this one has none that this PC has read.</summary>
    public void AskWhose()
    {
        if (Account.Waits is not { } waits) return;
        askedOf = waits.Id;
        var question = Question.Whose(
            AnotherText(waits.Name),
            same: all.AboutWaiting(kind, () => all.Pick(kind, waits.Id, same: true, again: AskWhose), AskWhose),
            another: all.AboutWaiting(kind, () => all.Pick(kind, waits.Id, same: false, again: AskWhose), AskWhose),
            cancelled: all.AboutWaiting(kind, () => all.Pick(kind, null, null), null));
        all.Ask(all.App.KeepsApart ? question : question.DeletesTheOther());
    }

    // MARK: two sensors (#374)

    /// <summary>The sensor whose readings count, and the other one Juggluco reads now; null = there is one.</summary>
    public (string Counts, string Other)? Two => Account is { People.Count: 2, Reads: { } counts } a
        && a.People.Any(p => p.Id == counts) ? (counts, a.People.First(p => p.Id != counts).Id) : null;

    /// <summary>Two sensors never read quite the same, and a change by hand leaves no gap between them.</summary>
    public void AskForTheOther(string other)
    {
        void Again()
        {
            // it may count already, or have stopped
            if (Two?.Other == other) AskForTheOther(other);
        }
        all.Ask(new Question(
        L10n.F($"Use {other} now?"),
        L10n.T("Two sensors never read quite the same. For some minutes after the change the arrow can be wrong, and so can Falling fast and Rising fast."),
            [new(L10n.T("Use it now"), StillSo.Answer(
                () => Two, () => all.Pick(kind, other, same: true, again: Again), Again))]));
    }

    // MARK: words

    /// <summary>Why the phone wasn't taken, in words.</summary>
    public string? Problem => Refused switch
    {
        null or SourceRefusal.Cancelled => null,
        SourceRefusal.NotHome => L10n.F(
            $"{Address.Trim()} isn't a home-network address (like 192.168.1.23). Sukrara asks nothing of it."),
        SourceRefusal.Refused => Account.Token || !Secret.IsEmpty
            ? L10n.T("Juggluco refused the API secret. Type the one set in Juggluco.")
            : L10n.T("This phone asks for its API secret. Type the one set in Juggluco."),
        SourceRefusal.NotJuggluco => L10n.F($"Something else answers at {Address.Trim()}, not Juggluco."),
        SourceRefusal.Unreachable => L10n.F(
            $"No answer from {Address.Trim()}. Check that Juggluco's web server is on with Local only off, and that the phone is on this network."),
        SourceRefusal.Offline => NoNetwork,
        _ => LibreLinkUpModel.SignInFailed,
    };

    public static string NoNetwork => L10n.T("This PC isn't on any network.");
}

/// <summary>How the phone's Juggluco goes, in words.</summary>
static class JugglucoStatus
{
    public static SourceStatus Of(SourceAccount a, DateTimeOffset now, DateTimeOffset? ready = null)
    {
        if (SourceStatuses.Trouble(a, "Juggluco") is { } trouble) return trouble;
        var phone = a.Name ?? "";
        return a.State switch
        {
            null or SourceHealth.State.Connecting => new(L10n.F($"Connecting to {phone}…"), SourceStatuses.Asking),
            SourceHealth.State.Live or SourceHealth.State.Late => new(
                L10n.F($"Reading Juggluco at {phone} · last reading {SourceStatuses.Ago(a.Last, now)}"),
                a.State == SourceHealth.State.Late ? SourceStatuses.Late : SourceStatuses.Comes),
            SourceHealth.State.NoNewReadings => new(
                a.Last is { } last
                    ? L10n.F($"Nothing new from Juggluco: its last reading was {SourceStatuses.Ago(last, now)}. Check the phone.")
                    : L10n.T("Waiting for the first reading from Juggluco"),
                SourceStatuses.Unknown, SourceFix.TryAgain),
            SourceHealth.State.Offline => new(
                L10n.T("This PC isn't on any network.") + " " + L10n.T("Sukrara catches up when you're back."),
                SourceStatuses.NoNetwork),
            SourceHealth.State.SignedOut => new(
                L10n.T("Juggluco refused the API secret. Type the one set in Juggluco."), SourceStatuses.Lock, SourceFix.TryAgain),
            SourceHealth.State.Stopped => new(
                L10n.F($"Something else answers at {phone}, not Juggluco."), SourceStatuses.Ended, SourceFix.TryAgain),
            SourceHealth.State.WarmingUp => SourceStatuses.WarmingUp(ready, now),
            _ => new(
                L10n.F($"Can't reach Juggluco at {phone}. Retrying…"), SourceStatuses.NoAnswer, SourceFix.TryAgain),
        };
    }
}

/// <summary>Settings › Source with Juggluco on this network, and its Connect.</summary>
static class JugglucoRows
{
    static string Unencrypted => L10n.T(
        "In Juggluco: Settings › Web server, with Local only off. Plain http on your home network only: readings travel unencrypted between the phone and this PC.");

    /// <summary>How it goes, the phone and its secret, the phones there are, the history, and <i>Forget this phone…</i>.</summary>
    public static IEnumerable<SettingsSection> Sections(SettingsHost host)
    {
        if (host.Sources is not { } all) yield break;
        var (model, a) = (all.Juggluco, all.Juggluco.Account);
        foreach (var section in State(host, model, a, all)) yield return section;
        // until there is one, those there are come first
        yield return a.SignedIn ? Phone(model, a) : Phones(model);
        yield return a.SignedIn ? Phones(model) : Phone(model, a);
        yield return AccountRows.Note(Unencrypted);
        if (!a.SignedIn) yield break;
        yield return new SettingsSection([HistoryRow.Of(
            a.Fill, L10n.T("Every reading Juggluco has, never twice"), L10n.T("Juggluco didn't answer: it tries again later"),
            L10n.T("Read every reading Juggluco has again, never twice"), model.BringBack,
            L10n.T("Juggluco's history comes back by itself"))])
        { Id = "history" };
        yield return new SettingsSection([])
        {
            Id = "sign-out",
            Buttons =
            [
                new Act(L10n.T("Forget this phone…"), () => all.AskToForget(
                    SourceKind.LanJuggluco, L10n.T("Forget this phone?"),
                    L10n.T("Sukrara forgets its address and Juggluco's API secret, and gets no glucose until you choose a phone or another source. The readings already here stay."),
                    L10n.T("Forget"), () => all.Do(all.App.SignOut(SourceKind.LanJuggluco)))),
            ],
        };
    }

    /// <summary>Another Juggluco that waits for an answer, how the one chosen goes, and the second sensor.</summary>
    static IEnumerable<SettingsSection> State(SettingsHost host, JugglucoModel model, SourceAccount a, SourceSettings all)
    {
        ValueList<SettingsRow> rows =
        [
            .. a.Waits is { } waits
                ? [new NoticeRow(new(
                    L10n.F($"Another Juggluco answers at {waits.Name}. Nothing of it is read until you say if it's the same person's."))
                {
                    Buttons = [new Act(L10n.T("Answer…"), model.AskWhose)],
                }) { Id = "waits" }] : Array.Empty<SettingsRow>(),
            .. a.SignedIn && !model.Busy ? [Status(host, model, a, all)] : Array.Empty<SettingsRow>(),
            .. model.Two is { } two
                ? [new StatusRow(L10n.F(
                    $"Juggluco reads two sensors. Sukrara uses {two.Counts} until it stops, then {two.Other}."))
                {
                    Id = "two", Picture = new RowPicture.Glyph(SourceStatuses.Comes),
                    Buttons = [new Act(L10n.T("Use the other now"), () => model.AskForTheOther(two.Other))],
                }] : Array.Empty<SettingsRow>(),
        ];
        if (rows.Count > 0) yield return new(rows) { Id = "status" };
    }

    static StatusRow Status(SettingsHost host, JugglucoModel model, SourceAccount a, SourceSettings all)
    {
        var status = JugglucoStatus.Of(a, all.Now, host.WarmUntil(SourceKind.LanJuggluco));
        return new(status.Text)
        {
            Id = "status",
            Picture = new RowPicture.Glyph(status.Symbol),
            Busy = a.Trouble is null && a.State is null or SourceHealth.State.Connecting,
            Buttons = status.Fix == SourceFix.None ? [] : [new Act(L10n.T("Try again"), () => MainActor.Start(model.Retry))],
        };
    }

    /// <summary>The address and the API secret, what is wrong with them, and <i>Connect</i>.</summary>
    static SettingsSection Phone(JugglucoModel model, SourceAccount a) => new(
    [
        new FieldRow(L10n.T("Address"), model.Address, text => model.Address = text)
        {
            Id = "address", Submit = model.Connect, Locked = model.Busy, Settings = ["source.jugglucoAddress"],
            Picture = new RowPicture.Service(AppService.Juggluco),
        },
        new SecretRow(L10n.T("API secret"), model.Secret, model.Edited)
        {
            Id = "secret", Submit = model.Connect, Asked = model.SecretAsked, Locked = model.Busy,
            Detail = a.Token && model.Secret.IsEmpty ? L10n.T("Saved. Leave it empty to keep it.")
                : model.Refused == SourceRefusal.Refused ? null : L10n.T("Empty: Juggluco asks for none."),
        },
        .. model.Problem is { } problem
            ? [new NoticeRow(new(problem, Tone: model.Refused == SourceRefusal.NotHome ? NoticeTone.Error : NoticeTone.Warning)) { Id = "problem" }]
            : Array.Empty<SettingsRow>(),
        .. model.Busy ? [new StatusRow(L10n.T("Connecting…")) { Id = "busy", Busy = true }] : Array.Empty<SettingsRow>(),
    ])
    {
        Id = "phone",
        Title = L10n.T("The phone with Juggluco"),
        Buttons =
        [
            new Act(L10n.T("Connect"), model.Connect)
            {
                Greyed = Greyed.During(model.Busy)
                    ?? Greyed.Unless(model.Address.Trim().Length > 0, L10n.T("Type the address"))
                    ?? Greyed.Unless(
                        !a.SignedIn || !model.Secret.IsEmpty || HomeAddress.Of(model.Address) != a.Name,
                        L10n.T("This is the phone Sukrara reads")),
            },
            .. a is { SignedIn: true, Token: true }
                ? [new Act(L10n.T("Remove API secret"), model.RemoveSecret) { Greyed = Greyed.During(model.Busy) }] : Array.Empty<Act>(),
        ],
    };

    /// <summary>The phones the last look found, each read only once it is chosen, and <i>Look for Juggluco</i>.</summary>
    static SettingsSection Phones(JugglucoModel model)
    {
        var a = model.Account;
        return new SettingsSection(
        [
            .. (a.Found ?? []).Select(phone => new PickRow(phone.Address, () => model.Choose(phone))
            {
                Id = $"phone-{phone.Address}", InUse = phone.Address == a.Name,
                Detail = phone.Secret ? L10n.T("Juggluco · asks for its API secret") : "Juggluco",
                Picture = new RowPicture.Service(AppService.Juggluco), Greyed = Greyed.During(model.Busy),
            }),
            .. model.Looking
                ? [new StatusRow(L10n.T("Looking for Juggluco on this network…")) { Id = "looking", Busy = true }]
                : model.NotLooked is { } why
                ? [new NoticeRow(new(why == SourceRefusal.Offline ? JugglucoModel.NoNetwork : LibreLinkUpModel.SignInFailed)) { Id = "not-looked" }]
                : a.Found is { Count: 0 }
                ? [new NoticeRow(new(
                    L10n.T("No Juggluco found on this network"),
                    L10n.T("Turn on its web server on the phone, with Local only off, or type the address."))) { Id = "none-found" }]
                : Array.Empty<SettingsRow>(),
        ])
        {
            Id = "phones",
            Title = L10n.T("On this network"),
            Footer = L10n.T("Looking asks each device on this network whether it is Juggluco. Nothing is read from a phone before you choose it."),
            Buttons =
            [
                new Act(a.Found is null ? L10n.T("Look for Juggluco") : L10n.T("Look again"), () => MainActor.Start(model.Look))
                {
                    Greyed = Greyed.During(model.Looking),
                },
            ],
        };
    }

    /// <summary>Its Connect: the phones there are, or the address of one; then how it goes until its first reading.</summary>
    public static IEnumerable<SettingsSection> Connect(SettingsHost host)
    {
        if (host.Sources is not { } all) yield break;
        var (model, a) = (all.Juggluco, all.Juggluco.Account);
        if (a.HasReading()) yield return new([SourceStatuses.Received()]) { Id = "status" };
        else foreach (var section in State(host, model, a, all)) yield return section;
        yield return Phones(model);
        yield return Phone(model, a);
        yield return AccountRows.Note(Unencrypted);
    }
}
