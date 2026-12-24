// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>The made-up wearers of a fixture run, to try every state of following: the invite of any well-formed link is
/// Ana's, who allows after some seconds, and Marta's phone nearby offers to be followed. A link whose code begins with a word of
/// <see cref="failures"/> fails so, and one with <c>declined</c>, <c>usedLater</c> or <c>slow</c> is answered so; one with
/// <c>whose</c> wants to know first whether it is the same person.
/// <c>SUKRARA_LINK</c> starts the run in a state: <c>none</c>, <c>waiting</c>, <c>pairing</c>, <c>declined</c>, <c>used</c>,
/// <c>expired</c>, <c>revoked</c>, <c>broken</c>, <c>beside</c> (LibreLinkUp is read, and nobody followed), <c>besideWaiting</c>,
/// <c>besideDeclined</c>.</summary>
sealed partial class FixtureModel
{
    static readonly Avatar anas = Avatar.V1(6, "dots", 45, 11), martas = Avatar.V1(3, "drop", 90, 5);

    static readonly Dictionary<string, FollowFailure> failures = new(StringComparer.Ordinal)
    {
        ["notfound"] = FollowFailure.NotFound,
        ["expired"] = FollowFailure.Expired,
        ["offline"] = FollowFailure.Offline,
        ["mismatch"] = FollowFailure.FingerprintMismatch,
        ["newer"] = FollowFailure.UpdateToJoin,
        ["older"] = FollowFailure.InviterUpdates,
        ["key"] = FollowFailure.Keychain,
    };

    /// <summary>Whom <see cref="link"/> is about.</summary>
    string? wearer = Name;
    Avatar? wearersPicture = anas;
    string? untold;
    ValueList<NearbyOffer> nearbyPhones = [];
    /// <summary>The code of the link looked up last, and what goes on after it.</summary>
    string invited = "";
    MainTask? following, looking;

    /// <summary>The state <c>SUKRARA_LINK</c> names.</summary>
    internal FixtureModel LinkedAs(string? asked)
    {
        if (asked is null or "") return this;
        wearer = "Ana";
        const string beside = "beside";
        if (asked.StartsWith(beside, StringComparison.Ordinal))
        {
            new SourceSpec(Core.SourceKind.LibreLinkUp).Store(Settings);
            asked = asked[beside.Length..].ToLowerInvariant();
        }
        link = asked switch
        {
            "none" or "" => new LinkState.NotFollowing(),
            "waiting" => new LinkState.Requested("4821", wearer, null),
            "pairing" => new LinkState.Requested("", wearer, new LinkState.PairingCheck("482913", false)),
            "declined" => new LinkState.Declined(),
            "used" => new LinkState.InviteUsed(),
            "expired" => new LinkState.InviteExpired(),
            "revoked" => new LinkState.Revoked(),
            "broken" => new LinkState.Broken(LinkProblem.KeyUnreadable),
            _ => throw new ArgumentException($"SUKRARA_LINK={asked}: unknown"),
        };
        if (FollowsSource) Tried = ReasonOf(link);
        return this;
    }

    static NoDataReason? ReasonOf(LinkState link) => link switch
    {
        LinkState.Following => null,
        LinkState.Requested => new NoDataReason.WaitingApproval(),
        LinkState.Declined => new NoDataReason.Declined(),
        LinkState.InviteUsed => new NoDataReason.InviteUsed(),
        LinkState.InviteExpired => new NoDataReason.InviteExpired(),
        LinkState.Revoked => new NoDataReason.Revoked(),
        LinkState.Broken(var why) => new NoDataReason.Broken(why),
        _ => new NoDataReason.NoSource(),
    };

    /// <summary>What was answered about the history here; it counts only once somebody is followed.</summary>
    bool? samePerson;

    /// <summary>A source in use goes on until somebody is followed; with none, the link is it as soon as it is asked for.
    /// </summary>
    void LinkIs(LinkState now)
    {
        link = now;
        if (now.IsFollowing && !FollowsSource && samePerson == false)
            (log, deliveries) = (ValueMap<string, Treatment>.Empty, ValueMap<string, TreatmentDelivery>.Empty);
        if (now.IsFollowing || now.IsActive && SourceKind is null) SourceSpec.Sukrara.Store(Settings);
        if (FollowsSource) Tried = ReasonOf(now);
        SettingsChanged();
    }

    public override Avatar? LinkAvatar => link is LinkState.NotFollowing ? null : wearersPicture;
    public override WearerStatus? TheirStatus => !link.IsFollowing ? null : new WearerStatus(
        "sensor", Tried is null ? "live" : "bluetoothOff", (int)now.ToUnixTimeSeconds(), "libre3");
    public override string? UntoldLeave => untold;
    public override ValueList<NearbyOffer> Nearby => nearbyPhones;
    public override NearbyState? NearbySearch => looking is null ? null : NearbyState.Searching;

    public override async Task<(InviteFound? Found, FollowFailure? Why)> LookUp(string link)
    {
        invited = link[(link.IndexOf('#') + 1)..];
        await sleep(1.5, CancellationToken.None);
        foreach (var (word, why) in failures)
            if (invited.StartsWith(word, StringComparison.Ordinal)) return (null, why);
        return (new InviteFound("Ana", anas, CanWrite: true), null);
    }

    public override async Task<FollowFailure?> Join(Profile me, bool? same)
    {
        if (same is null && invited.StartsWith("whose", StringComparison.Ordinal)) return FollowFailure.Whose;
        (this.me, samePerson) = (me, same);
        (wearer, wearersPicture) = ("Ana", anas);
        await sleep(0.5, CancellationToken.None);
        LinkIs(new LinkState.Requested("4821", "Ana", null));
        if (!invited.StartsWith("slow", StringComparison.Ordinal))
            Later(5, () => LinkIs(invited switch
            {
                _ when invited.StartsWith("declined", StringComparison.Ordinal) => new LinkState.Declined(),
                _ when invited.StartsWith("usedLater", StringComparison.Ordinal) => new LinkState.InviteUsed(),
                _ => new LinkState.Following("Ana", CanWrite: true),
            }));
        return null;
    }

    public override void SearchNearby(bool on)
    {
        looking?.Cancel();
        looking = null;
        nearbyPhones = [];
        if (on)
            looking = MainActor.Start(async stop =>
            {
                await sleep(4, stop);
                nearbyPhones = [new("1", "Marta", martas, null), new("2", "Joan", null, NearbyUpdate.Wearer)];
                Touch();
            });
        Touch();
    }

    public override async Task<FollowFailure?> JoinNearby(NearbyOffer phone, Profile me, bool? same)
    {
        (this.me, samePerson) = (me, same);
        (wearer, wearersPicture) = (phone.Wearer, phone.Avatar);
        await sleep(0.2, CancellationToken.None);
        LinkIs(new LinkState.Requested("", wearer, new LinkState.PairingCheck(null, false)));
        Later(2.5, () => LinkIs(new LinkState.Requested("", wearer, new LinkState.PairingCheck("482913", false))));
        return null;
    }

    public override Task<FollowFailure?> ConfirmNearby(string code, bool same)
    {
        LinkIs(same ? new LinkState.Requested("", wearer, new LinkState.PairingCheck(code, true)) : new LinkState.NotFollowing());
        if (same) Later(4, () => LinkIs(new LinkState.Following(wearer, CanWrite: false)));
        return Task.FromResult<FollowFailure?>(null);
    }

    public override Task<bool> CancelJoin()
    {
        following?.Cancel();
        if (!link.IsFollowing) LinkIs(new LinkState.NotFollowing());
        return Task.FromResult(true);
    }

    public override async Task<bool> Reconnect()
    {
        await sleep(1, CancellationToken.None);
        return online;
    }

    void Later(double seconds, Action then)
    {
        following?.Cancel();
        following = MainActor.Start(async stop =>
        {
            await sleep(seconds, stop);
            then();
        });
    }

    public override async Task<bool> LeaveLink(bool keepHistory)
    {
        await sleep(0.5, CancellationToken.None);
        // offline nobody can be told yet
        untold = online ? null : wearer;
        if (FollowsSource)
        {
            Settings.Set("", WindowsSettings.SourceKind);
            Tried = new NoDataReason.NoSource();
        }
        link = new LinkState.NotFollowing();
        SettingsChanged();
        return true;
    }
}
#endif
