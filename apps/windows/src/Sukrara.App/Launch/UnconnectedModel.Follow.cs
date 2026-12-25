// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

partial class UnconnectedModel
{
    static readonly Task<FollowFailure?> notNow = Task.FromResult<FollowFailure?>(FollowFailure.Unanswered);

    public override Avatar? LinkAvatar => null;
    public override WearerStatus? TheirStatus => null;
    public override string? UntoldLeave => null;
    public override ValueList<NearbyOffer> Nearby => [];
    public override NearbyState? NearbySearch => null;

    public override Task<(InviteFound? Found, FollowFailure? Why)> LookUp(string link) =>
        Task.FromResult<(InviteFound?, FollowFailure?)>((null, FollowFailure.Unanswered));
    public override Task<FollowFailure?> Join(Profile me, bool? same) => notNow;
    public override Task<FollowFailure?> JoinNearby(NearbyOffer phone, Profile me, bool? same) => notNow;
    public override Task<FollowFailure?> ConfirmNearby(string code, bool same) => notNow;
    public override Task<bool> CancelJoin() => no;
    public override void SearchNearby(bool on) { }
    public override Task<bool> Reconnect() => no;
}
