// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What Settings › Source and setup know of the sources, and ask of them (docs/67 <c>sources</c>, <c>choose</c>,
/// <c>signIn</c>…). The sources are the logic's: it asks them, keeps their passwords and their histories. Nothing typed is
/// kept here: a password goes into one <see cref="SignIn"/> and is forgotten.</summary>
abstract partial class AppModel
{
    /// <summary>This run can read glucose at all: false = there is nothing to choose a source for.</summary>
    public virtual bool ReadsGlucose => true;

    /// <summary>The sources this run can read, one each, as they are set up and as they go. One that isn't here can't be
    /// chosen yet.</summary>
    public abstract ValueList<SourceAccount> Sources { get; }

    /// <summary>The accounts of the pumps that have one of their own (EasyView's for a Medtrum Nano), the same way.</summary>
    public abstract ValueList<SourceAccount> PumpAccounts { get; }

    /// <summary>The histories kept of people whose glucose isn't shown now, newest first.</summary>
    public abstract ValueList<KeptPerson> Kept { get; }

    /// <summary>The sensor of the source in use, as its life is counted (contracts/sources/sensor-life.json); null = not
    /// known.</summary>
    public abstract SensorLives.Sensor? SourceSensor { get; }

    /// <summary>Shows a service's own sign-in page; null = this run doesn't open any.</summary>
    public SignInBrowsing? SignInPages { get; set; }

    /// <summary>Another person's history stays on this PC, apart, and comes back when they are read again. False = what this
    /// PC holds is deleted as soon as another person is read: the question before it says so.</summary>
    public abstract bool KeepsApart { get; }

    /// <summary><paramref name="kind"/> as it is set up; null = this run can't read it.</summary>
    public SourceAccount? Account(AccountKind kind) =>
        Sources.Concat(PumpAccounts).FirstOrDefault(a => a.Kind == kind);

    /// <summary><paramref name="kind"/> is set up, its site, account or person: picking it is reading it.</summary>
    public bool Connected(SourceKind kind) =>
        !kind.Connects || Account(kind) is { SignedIn: true, SignInAgain: false, Reads: not null };

    /// <summary>The glucose comes from <paramref name="kind"/> from now on.</summary>
    /// <param name="same">It is the same person's: what this PC holds goes on with it. False = it is someone else's; null =
    /// nobody was asked.</param>
    public abstract Task<SourceAnswer> Choose(SourceKind kind, bool? same);

    /// <summary>One try to sign in. What is read now goes on until the account is taken.</summary>
    public abstract Task<SourceAnswer> SignIn(AccountKind kind, SignInWith with);

    /// <summary>Takes back the sign-in on its way, or the one just done: nothing of it is kept, and the account is as it was
    /// before.</summary>
    public abstract Task<SourceAnswer> CancelSignIn(AccountKind kind);

    /// <summary>The page of a source one signs in to on its own site; null = the answer says why not.</summary>
    public abstract Task<(SignInPage? Page, SourceAnswer Answer)> PageToSignIn(AccountKind kind, string? region);

    /// <summary>Forgets the account, or the site and its token: nothing more of it arrives. The readings stay.</summary>
    public abstract Task<SourceAnswer> SignOut(AccountKind kind);

    /// <summary><i>Try again</i>: asks <paramref name="kind"/> now, whom the account follows too.</summary>
    public abstract Task<SourceAnswer> Retry(AccountKind kind);

    /// <summary>Reads <paramref name="id"/>: one of <see cref="SourceAccount.People"/>, or the one a sign-in found and that
    /// waits. null = the one that waits is forgotten, and whoever was read stays.</summary>
    /// <param name="same">It is the same person as before; null = nobody was asked, for nothing is held of another.</param>
    public abstract Task<SourceAnswer> Pick(AccountKind kind, string? id, bool? same);

    /// <summary>The address a source is read at: a Nightscout site, or a phone with Juggluco on this network.</summary>
    /// <param name="token">null = the one it has stays; empty = none from now on.</param>
    /// <param name="treatments">They cross both ways (Nightscout).</param>
    /// <param name="same">As in <see cref="Pick"/>: the site moved, or it is someone else's.</param>
    public abstract Task<SourceAnswer> UseSite(AccountKind kind, string url, string? token, bool treatments, bool? same);

    /// <summary>Looks once for the phones of <paramref name="kind"/> on this PC's network: <see cref="SourceAccount.Found"/>.
    /// Done when it has looked everywhere, with or without one.</summary>
    public abstract Task<SourceAnswer> LookAround(AccountKind kind);

    /// <summary><i>Bring back your history</i>, and <i>Stop</i>.</summary>
    public abstract Task<SourceAnswer> BringBack(AccountKind kind, bool on);

    /// <summary>Deletes a kept history (<see cref="KeptPerson.Id"/>), for good.</summary>
    public abstract Task<SourceAnswer> DeleteKept(string id);
}

/// <summary>What a person signs in to: a source, or a pump with an account of its own, by its name in
/// contracts/sources/sources.json.</summary>
[JsonConverter(typeof(AccountKindJson))]
readonly record struct AccountKind(string Id)
{
    public static implicit operator AccountKind(SourceKind kind) => new(kind.RawValue);
    public static implicit operator AccountKind(PumpSystem pump) => new(pump.RawValue);

    /// <summary>The source it is; null = a pump's, or one this version doesn't know.</summary>
    public SourceKind? Source => SourceKind.FromRawValue(Id);

    public override string ToString() => Id;
}

sealed class AccountKindJson : JsonConverter<AccountKind>
{
    public override AccountKind Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
        new(reader.GetString() ?? throw new JsonException("null"));

    public override void Write(Utf8JsonWriter writer, AccountKind kind, JsonSerializerOptions options) =>
        writer.WriteStringValue(kind.Id);
}

static class SourceConnecting
{
    extension(SourceKind kind)
    {
        /// <summary>It has an account, a site or a phone to connect before anything comes. Another Sukrara is
        /// followed.</summary>
        public bool Connects => kind != SourceKind.Sukrara;
    }
}

/// <summary>How something asked of a source went.</summary>
/// <param name="Why">null = it was done.</param>
readonly record struct SourceAnswer(SourceRefusal? Why = null)
{
    public bool Done => Why is null;

    public static readonly SourceAnswer Ok = new();

    public static implicit operator SourceAnswer(SourceRefusal why) => new(why);
}

/// <summary>Why something asked of a source wasn't done, by docs/67's words.</summary>
enum SourceRefusal
{
    /// <summary>The email, the password or the token isn't right, or its page said no.</summary>
    Refused,
    /// <summary>The account is locked for a while (<see cref="SourceAccount.Locked"/>): a new try makes it longer.</summary>
    Locked,
    Offline, Unreachable,
    /// <summary>The person has to accept new terms in the service's own app.</summary>
    Terms,
    RateLimited,
    /// <summary>Signed in, and nobody shares with this account.</summary>
    NoOne,
    /// <summary>The service changed and no longer answers Sukrara.</summary>
    Stopped,
    Maintenance,
    /// <summary>It doesn't serve the region chosen.</summary>
    NoRegion,
    /// <summary>It isn't an address of a home network: nothing was asked of it.</summary>
    NotHome,
    /// <summary>Another history was here by the time the answer came: it counts for nothing, and nothing changed.</summary>
    Changed,
    /// <summary>Something else than Juggluco answers there.</summary>
    NotJuggluco,
    /// <summary>It would be another person's, and nobody was asked: nothing changed.</summary>
    Whose,
    /// <summary>The person closed the page.</summary>
    Cancelled,
    /// <summary>The service's page can't be shown on this PC.</summary>
    NoPage,
    /// <summary>It couldn't be kept on this PC, or the logic isn't there, or it doesn't know how: nothing changed.</summary>
    Failed,
}

/// <summary>What one try to sign in takes: never kept, never written down.</summary>
/// <param name="Region">The service's own name for where the account lives; null = it has none.</param>
sealed record SignInWith(string Account, string Password, string? Region = null)
{
    /// <summary>For a source one signs in to on its own page: the address the page ended at.</summary>
    public string? RedirectedTo { get; init; }

    public override string ToString() => "(not shown)";
}

/// <summary>A page to sign in on.</summary>
/// <param name="Redirect">How the address begins that it ends at.</param>
sealed record SignInPage(string Url, string Redirect)
{
    public override string ToString() => "(not shown)";
}

/// <summary>A source, or a pump's own account, as it is set up and as it goes: the logic's word, no more.</summary>
sealed record SourceAccount(AccountKind Kind)
{
    /// <summary>The account or the site as it is shown to the person; null = not signed in.</summary>
    public string? Name { get; init; }
    public bool SignedIn => Name is not null;

    /// <summary>How it goes (contracts/sources/health.json); null = nothing to say: not set up, or a word this version doesn't
    /// know.</summary>
    public SourceHealth.State? State { get; init; }
    /// <summary>It says that it needs a new sign-in.</summary>
    public bool SignInAgain => State == SourceHealth.State.SignedOut;
    /// <summary>What is wrong on this PC with what is kept of it.</summary>
    public AccountTrouble? Trouble { get; init; }
    /// <summary>When a wait ends (a maintenance, a service that asked to wait); null = not known.</summary>
    public DateTimeOffset? Until { get; init; }
    /// <summary>Its next maintenance.</summary>
    public MaintenanceWindow? Ahead { get; init; }
    /// <summary>Its newest reading, or the pump's newest word.</summary>
    public DateTimeOffset? Last { get; init; }

    /// <summary>Whom the account can show, to choose from. Empty = it is one person's own. Juggluco's: the two sensors it reads
    /// now, by their names; empty with one.</summary>
    public ValueList<SourcePerson> People { get; init; } = [];
    /// <summary>Whom it reads (one of <see cref="People"/>, the account's own person, or the site); null = nobody yet.
    /// Juggluco's: the sensor whose readings count.</summary>
    public string? Reads { get; init; }
    /// <summary>Their name.</summary>
    public string? ReadsName => People.FirstOrDefault(p => p.Id == Reads)?.Name is { Length: > 0 } name ? name : null;
    /// <summary>The one read stopped sharing with the account, and others didn't.</summary>
    public bool Gone => Reads != null && People.Count > 0 && People.All(p => p.Id != Reads);
    /// <summary>Whom a sign-in found and that waits for the person's word; null = nobody.</summary>
    public SourceWaits? Waits { get; init; }
    /// <summary>Whose readings or treatments this PC holds from it, also after a sign-out: anyone else is asked about first.
    /// null = nobody's.</summary>
    public string? Held { get; init; }

    /// <summary>Where the account lives, by the service's own name.</summary>
    public string? Region { get; init; }
    /// <summary>The account follows someone (CareLink's care partner), it isn't the wearer's own.</summary>
    public bool Follows { get; init; }
    /// <summary>An account that may not be tried before a time.</summary>
    public LockedAccount? Locked { get; init; }

    /// <summary>A token is kept for the site.</summary>
    public bool Token { get; init; }
    /// <summary>Treatments cross both ways.</summary>
    public bool Treatments { get; init; } = true;
    /// <summary>The token can only read.</summary>
    public bool ReadOnly { get; init; }
    /// <summary>The phones the last look found on this network; null = nobody has looked.</summary>
    public ValueList<FoundPhone>? Found { get; init; }
    /// <summary>What the read-back of the history does.</summary>
    public HistoryFill Fill { get; init; } = new(FillStatus.None);
}

/// <summary>Someone an account can show.</summary>
sealed record SourcePerson(string Id, string Name);

/// <summary>Another account or person that a sign-in found.</summary>
/// <param name="Name">As the service has them, or the account's own name.</param>
/// <param name="Glucose">false = it has no glucose yet.</param>
/// <param name="Other">This PC holds someone's readings or treatments, and they may be another person's.</param>
/// <param name="Declined">The person was asked and didn't say: it isn't asked by itself again.</param>
sealed record SourceWaits(string Id, string Name, bool Glucose, bool Other, bool Declined = false);

/// <summary>A phone on this network whose Juggluco answered.</summary>
/// <param name="Address">"192.168.1.23", with a port that isn't the usual one.</param>
/// <param name="Secret">It asks for its API secret.</param>
sealed record FoundPhone(string Address, bool Secret);

sealed record LockedAccount(string Account, string? Region, DateTimeOffset Until);

/// <summary>What is wrong on this PC with an account it keeps.</summary>
enum AccountTrouble
{
    /// <summary>Windows doesn't give it back now; it is tried again by itself.</summary>
    Unreadable,
    /// <summary>It is gone or damaged: sign in again.</summary>
    Lost,
}

/// <summary>The history of someone whose glucose isn't shown now.</summary>
/// <param name="Name">As their source had it; null = it names nobody.</param>
sealed record KeptPerson(string Id, SourceKind? Kind, string? Name, DateTimeOffset At);

/// <summary>How a source's read-back of its history stands (#299).</summary>
enum FillStatus { None, Running, Fills, Stopped, Retrying }

/// <param name="To">How far back a running one has got.</param>
sealed record HistoryFill(FillStatus Status, DateTimeOffset? To = null);
