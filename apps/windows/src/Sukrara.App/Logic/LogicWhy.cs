// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;
using static Sukrara.Core.NoDataReason;

namespace Sukrara.App;

/// <summary>THE table from what the logic says of the source and the link to why there is no value: it says facts, by the
/// names of contracts/sources, and <see cref="NoDataReason"/> has the reasons this app has words for.</summary>
static class LogicWhy
{
    /// <summary>The reason; null = nothing to say.</summary>
    /// <param name="why">The facts.</param>
    /// <param name="chosen">Where the glucose comes from; null = not answered.</param>
    /// <param name="source">That source as it is set up.</param>
    /// <param name="link">The link, while another Sukrara is the source or nothing is answered.</param>
    /// <param name="heard">When the source last answered.</param>
    public static NoDataReason? Of(
        FromLogic.Why why, SourceKind? chosen, LogicSource? source, LinkState link, long? heard)
    {
        if (why.ClockBehind is > 0 and var minutes) return new ClockBehind(minutes, why.ClockPut is > 0);
        if (why.Update != null) return new UpdateToFollow(ThisApp: why.Update == "this");
        var word = why.Problem ?? why.State;
        if (chosen is null or SourceKind.Sukrara) return OfLink(why, word, link, chosen == null, heard);
        if (Fine(word)) return null;
        if (chosen == SourceKind.LanJuggluco)
            return OfJuggluco(word, source, why.Since) is { } wait ? new Juggluco(wait) : null;
        var signedIn = source?.Account != null;
        double? until = why.Until;
        return (chosen, word) switch
        {
            (SourceKind.Nightscout, _) => new NoDataReason.Nightscout(word switch
            {
                _ when !signedIn => new NightscoutWait.NoSite(),
                "connecting" => new NightscoutWait.Connecting(),
                "offline" => new NightscoutWait.Offline(),
                "signedOut" => new NightscoutWait.SignedOut(),
                "rateLimited" => new NightscoutWait.RateLimited(),
                "noNewReadings" when why.Since is { } since => new NightscoutWait.Silent(since),
                "noNewReadings" => new NightscoutWait.NoGlucose(),
                _ => new NightscoutWait.Unreachable(NightscoutSite.Parse(source!.Account!).Host),
            }),
            (SourceKind.LibreLinkUp, _) => new NoDataReason.LibreLinkUp(word switch
            {
                _ when !signedIn => new LibreLinkUpWait.NotSignedIn(),
                "connecting" => new LibreLinkUpWait.Connecting(),
                "offline" => new LibreLinkUpWait.Offline(),
                "signedOut" => new LibreLinkUpWait.SignedOut(),
                "rateLimited" => new LibreLinkUpWait.RateLimited(),
                "actionNeeded" => new LibreLinkUpWait.Terms(),
                "notShared" when source!.People?.Count > 0 => new LibreLinkUpWait.PickedGone(),
                "notShared" => new LibreLinkUpWait.NotShared(),
                "stopped" => new LibreLinkUpWait.Stopped(),
                "maintenance" => new LibreLinkUpWait.Maintenance(until),
                "noNewReadings" when why.Since is { } since => new LibreLinkUpWait.Silent(since),
                "noNewReadings" => new LibreLinkUpWait.NoGlucose(),
                _ => new LibreLinkUpWait.Unreachable(),
            }),
            (SourceKind.DexcomShare, _) => new NoDataReason.DexcomShare(word switch
            {
                _ when !signedIn => new DexcomShareWait.NotSignedIn(),
                "connecting" => new DexcomShareWait.Connecting(),
                "offline" => new DexcomShareWait.Offline(),
                "signedOut" => new DexcomShareWait.SignedOut(),
                "rateLimited" => new DexcomShareWait.RateLimited(),
                "stopped" => new DexcomShareWait.Stopped(),
                "noNewReadings" when why.Since is { } since => new DexcomShareWait.Silent(since),
                "noNewReadings" => new DexcomShareWait.NoGlucose(),
                _ => new DexcomShareWait.Unreachable(),
            }),
            _ => new NoDataReason.CareLink(word switch
            {
                _ when !signedIn => new CareLinkWait.NotSignedIn(),
                "connecting" => new CareLinkWait.Connecting(),
                "offline" => new CareLinkWait.Offline(),
                "signedOut" => new CareLinkWait.SignedOut(),
                "rateLimited" => new CareLinkWait.RateLimited(),
                "notShared" when source!.People?.Count > 0 => new CareLinkWait.PickedGone(),
                "notShared" => new CareLinkWait.NotShared(),
                "stopped" => new CareLinkWait.Stopped(),
                "noNewReadings" when why.Since is { } since => new CareLinkWait.Silent(since),
                "noNewReadings" => new CareLinkWait.NoGlucose(),
                _ => new CareLinkWait.Unreachable(),
            }),
        };
    }

    /// <summary>The phone with Juggluco that was chosen; null = it answers, and the card says how old its newest is.</summary>
    static JugglucoWait? OfJuggluco(string word, LogicSource? source, long? since) => source switch
    {
        // the one chosen doesn't answer, and another does: nothing of that one is read
        { Waits: not null } => new JugglucoWait.Another(),
        null or { Account: null } => new JugglucoWait.Unchosen(),
        { Account: var phone } => word switch
        {
            "connecting" => new JugglucoWait.Looking(),
            "signedOut" => new JugglucoWait.RefusedSecret(),
            "noNewReadings" => since is null ? new JugglucoWait.FirstReading() : null,
            _ => new JugglucoWait.Unreachable(phone),
        },
    };

    /// <summary>The states that bring readings; the card itself says a sensor's warm-up.</summary>
    static bool Fine(string word) => word is "live" or "late" or "warmingUp";

    static NoDataReason? OfLink(FromLogic.Why why, string word, LinkState link, bool unanswered, long? heard) => link switch
    {
        LinkState.Following when Fine(word) => null,
        // which side of theirs is quiet, in the words a follower has for it
        LinkState.Following when why.Theirs is { } side and not "phone" =>
            new NoDataReason.Wearer(new WearerQuiet.Source(
                new WearerStatus(side, word, At: (int)(heard ?? 0), Until: (int?)why.Until), HeardAt: heard ?? 0)),
        LinkState.Following => new NoDataReason.Wearer(new WearerQuiet.Silent(why.Since)),
        LinkState.NotFollowing when unanswered => new NoSource(),
        LinkState.NotFollowing or LinkState.Joining => new NotFollowing(),
        LinkState.Requested => new WaitingApproval(),
        LinkState.Declined => new Declined(),
        LinkState.InviteUsed => new InviteUsed(),
        LinkState.InviteExpired => new InviteExpired(),
        LinkState.Revoked => new Revoked(),
        LinkState.Broken(var problem) => new Broken(problem),
        _ => throw new ArgumentOutOfRangeException(nameof(link), link, "a link without a reason"),
    };

    /// <summary>What <paramref name="m"/> says of the link.</summary>
    public static LinkState Link(FromLogic.Link m) => m.State switch
    {
        "notFollowing" => new LinkState.NotFollowing(),
        "joining" => new LinkState.Joining(),
        "requested" => new LinkState.Requested(m.Code ?? "", m.Name, m.Pairing),
        "following" => new LinkState.Following(m.Name, m.CanWrite),
        "declined" => new LinkState.Declined(),
        "inviteUsed" => new LinkState.InviteUsed(),
        "inviteExpired" => new LinkState.InviteExpired(),
        "revoked" => new LinkState.Revoked(),
        // also a state this version has no word for: nobody may think that someone is followed
        _ => new LinkState.Broken(m.Problem ?? LinkProblem.StateDamaged),
    };
}
