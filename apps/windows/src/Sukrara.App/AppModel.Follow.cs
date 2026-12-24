// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>What following someone needs of the logic (docs/67 <c>invite</c>, <c>join</c>, <c>offers</c>…), beside the link
/// itself (<see cref="Link"/>, <see cref="Me"/>, <see cref="LeaveLink"/>). The followed Sukrara becomes the source by itself,
/// one person, one link, and only once the wearer allows this PC: a source in use goes on until then, with its alerts.
/// </summary>
abstract partial class AppModel : FollowActions
{
    /// <summary>Why nobody can be followed from this run now; null = it can.</summary>
    public virtual string? CantFollow => ReadsGlucose ? null : L10n.T("This version can't read glucose yet");

    /// <summary>The wearer's picture, also of one who hasn't answered yet; null = the grey initial.</summary>
    public abstract Avatar? LinkAvatar { get; }

    /// <summary>Their source and how it is doing, as their phone last said it (#265); null = nobody is followed, or it hasn't
    /// said yet.</summary>
    public abstract WearerStatus? TheirStatus { get; }

    /// <summary>Who hasn't been told yet that this PC stopped following them ("" = the name isn't known): it goes by itself
    /// once online. null = nobody.</summary>
    public abstract string? UntoldLeave { get; }

    /// <summary>The phones nearby that offer to be followed, while they are looked for.</summary>
    public abstract ValueList<NearbyOffer> Nearby { get; }

    /// <summary>How the search for a phone over Bluetooth stands; null = nobody searches, or one is connected.</summary>
    public abstract NearbyState? NearbySearch { get; }

    public abstract Task<(InviteFound? Found, FollowFailure? Why)> LookUp(string link);
    public abstract Task<FollowFailure?> Join(Profile me, bool? same);
    public abstract Task<FollowFailure?> JoinNearby(NearbyOffer phone, Profile me, bool? same);
    public abstract Task<FollowFailure?> ConfirmNearby(string code, bool same);
    public abstract Task<bool> CancelJoin();
    public abstract void SearchNearby(bool on);

    /// <summary><i>Reconnect now</i>: over the internet and to the phone nearby. False = it wasn't asked.</summary>
    public abstract Task<bool> Reconnect();

    /// <summary>The name of the source that goes on while a follow waits for the wearer's answer; null = none is in use but
    /// the link itself.</summary>
    public string? GoesOn => !FollowsSource && SourceKind is { } kind ? SourceChoiceModel.Title(kind) : null;

    /// <summary>This PC holds somebody's readings or treatments: before another person's come, it is asked whose they are.
    /// </summary>
    public bool HoldsHistory => NewestReading != null || TreatmentLog.Entries.Count > 0 || Sources.Any(s => s.Held != null)
        || LinkHistory is (true, not null);

    /// <summary>Whether this PC is linked, for what choosing another source asks (<see cref="LinkRules"/>). A request beside a
    /// source in use, or one that was declined there, is no link yet: nothing comes from it.</summary>
    public LinkRules.State Linked => Link switch
    {
        _ when !FollowsSource => LinkRules.State.None,
        LinkState.NotFollowing => LinkRules.State.None,
        { IsActive: true } => LinkRules.State.Active,
        _ => LinkRules.State.Ended,
    };
}
