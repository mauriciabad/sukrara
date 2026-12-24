// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

// Following someone, over the pipe (docs/67).
sealed partial class LogicModel
{
    /// <summary>The phones nearby, as the logic last said them.</summary>
    ValueList<NearbyOffer> offers = [];
    /// <summary>The follow step is on screen: a logic that starts anew is told so again.</summary>
    bool searches;

    public override string? CantFollow => Ready ? null : LogicText.Of(Standing).Title;

    static Avatar? Picture(JsonElement? wire) => Avatar.FromWire(wire);

    public override Avatar? LinkAvatar => Picture(states.Link?.Avatar);
    public override WearerStatus? TheirStatus => Link.IsFollowing ? states.Link?.Status : null;
    public override string? UntoldLeave => states.Link?.Untold;
    public override ValueList<NearbyOffer> Nearby => offers;
    public override NearbyState? NearbySearch => nearby;

    void TakeOffers(FromLogic.Offers said) => offers =
    [
        .. said.List.Select(o => new NearbyOffer(o.Id, o.Name, Picture(o.Avatar), o.Update switch
        {
            null => null,
            "this" => NearbyUpdate.ThisApp,
            // also a word this version doesn't know: nobody is asked in vain
            _ => NearbyUpdate.Wearer,
        })),
    ];

    /// <summary>The logic is ready, or gone.</summary>
    void FollowStanding()
    {
        if (!Ready) offers = [];
        else if (searches) Tell(new ToLogic.SearchNearby(true));
    }

    public override async Task<(InviteFound? Found, FollowFailure? Why)> LookUp(string link)
    {
        var answer = await guard.Ask(new ToLogic.Invite(link), LongAnswerWithin);
        return answer is FromLogic.Ok ok && ok.Answer<LogicAnswer.Invite>() is { } invite
            ? (new InviteFound(invite.By, Picture(invite.Avatar), invite.Scope == "write"), null) : (null, Why(answer) ?? FollowFailure.Unanswered);
    }

    public override Task<FollowFailure?> Join(Profile me, bool? same)
    {
        var profile = LogicProfile.Of(me);
        return Following(new ToLogic.Join(profile.Name, profile.Avatar, same, HistoryNow));
    }

    public override Task<FollowFailure?> JoinNearby(NearbyOffer phone, Profile me, bool? same)
    {
        var profile = LogicProfile.Of(me);
        return Following(new ToLogic.JoinNearby(phone.Id, profile.Name, profile.Avatar, same, HistoryNow));
    }

    public override Task<FollowFailure?> ConfirmNearby(string code, bool same) =>
        Following(new ToLogic.SameCode(code, same));

    async Task<FollowFailure?> Following(ToLogic.Ask question) => Why(await guard.Ask(question, LongAnswerWithin));

    /// <summary>The logic's word for why, as the follow step says it; null = it was done.</summary>
    static FollowFailure? Why(FromLogic answer) => answer switch
    {
        FromLogic.Ok => null,
        FromLogic.Failed { Reason: var why } => why switch
        {
            "notAnInvite" => FollowFailure.InvalidLink,
            "notFound" => FollowFailure.NotFound,
            "expired" => FollowFailure.Expired,
            "used" => FollowFailure.Used,
            "mismatch" => FollowFailure.FingerprintMismatch,
            "offline" => FollowFailure.Offline,
            "following" => FollowFailure.AlreadyFollowing,
            "updateThis" => FollowFailure.UpdateToJoin,
            "updateWearer" => FollowFailure.InviterUpdates,
            "key" => FollowFailure.Keychain,
            "whose" => FollowFailure.Whose,
            "changed" => FollowFailure.Changed,
            // also "noInvite": it started anew since, and the link is still in the field
            _ => FollowFailure.Unanswered,
        },
        _ => FollowFailure.Unanswered,
    };

    public override Task<bool> CancelJoin() => Done(new ToLogic.CancelJoin());

    public override void SearchNearby(bool on)
    {
        searches = on;
        if (!on) offers = [];
        if (Ready) Tell(new ToLogic.SearchNearby(on));
    }

    /// <summary><i>Try again</i> on the followed Sukrara, whether or not anybody ever answered where the glucose comes
    /// from.</summary>
    public override Task<bool> Reconnect() => Done(new ToLogic.Retry(Core.SourceKind.Sukrara), LongAnswerWithin);
}
