// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>The field for an invite link, with the ways in beside typing: a link or a picture dropped on it.</summary>
/// <param name="Continue">What Enter does too.</param>
sealed record LinkRow(string Title, string Text, Action<string> Set, Act Continue) : SettingsRow(Title)
{
    /// <summary>A text, a link or a picture's file was dropped on it.</summary>
    public required Action<string> DropText { get; init; }
    public required Action<string> DropPicture { get; init; }
}

/// <summary>Something that takes a moment, and its way out.</summary>
sealed record WaitRow(string Title, Act Cancel) : SettingsRow(Title);

/// <summary>Following someone, in the setup and on Settings › Source › <i>Follow someone</i> (FollowStep.swift): paste, drop or
/// open an invite link, scan its QR code with the PC's camera or in a picture, or pair with a phone nearby. A link is looked up
/// first and shows who invites, with <i>Follow</i> and <i>Cancel</i>; nothing is sent before <i>Follow</i>.</summary>
static class FollowStep
{
    /// <summary>The step as a page. Phones nearby are looked for while it is on screen.</summary>
    public static SettingsForm Form(SettingsHost host) => host is { Follow: { } follow, App: { } app }
        ? new SettingsForm(Sections(follow, app, host)) { OnScreen = follow.OnScreen } : new SettingsForm([]);

    static ValueList<SettingsSection> Sections(FollowModel follow, AppModel app, SettingsHost host) =>
    [
        // first: under the rest it could be out of sight
        .. follow.Failure is { } why
            ? [Alone("failure", new NoticeRow(why.Notice(app.Updates is { } updates ? updates.CheckNow : null)))]
            : Array.Empty<SettingsSection>(),
        .. Now(follow, app, host),
    ];

    static SettingsSection Alone(string id, params ReadOnlySpan<SettingsRow> rows) => new(ValueList.Create(rows)) { Id = id };

    static IEnumerable<SettingsSection> Now(FollowModel follow, AppModel app, SettingsHost host)
    {
        if (follow.Invite is { } invite)
        {
            yield return Alone("invite", InviteConfirm(follow, app, host, invite));
            yield break;
        }
        switch (follow.Link)
        {
            case LinkState.Following f:
                yield return Alone("following", FollowStatusViews.FollowingNow(f.Wearer, app.LinkAvatar));
                yield break;
            case LinkState.Requested { Pairing: not null } r:
                yield return Alone("pairing", FollowStatusViews.PairingCode(follow, r, app));
                yield break;
            case LinkState.Requested r:
                yield return Alone("waiting", FollowStatusViews.WaitingForWearer(follow, r, app));
                yield break;
        }
        if (follow.Scanner is { } scanner)
        {
            yield return Alone("scanner", QRScannerView.Row(scanner, follow, host));
            yield break;
        }
        // declined, used by another device, removed: why, above the field the new link goes in
        if (FollowStatusViews.Ended(follow.Link, app.LinkName) is { } ended)
            yield return Alone("ended", new NoticeRow(new NoticeContent(ended, app.GoesOn is { } source
                ? L10n.F($"{source} goes on as before.") : null)
            {
                // it was never this PC's source: there is nothing to stop, only to have read
                Buttons = app.GoesOn is null ? [] : [new Act(L10n.T("OK"), () => MainActor.Start(follow.Cancel))],
            }));
        if (follow.Reading || follow.LookingUp || follow.Asking || follow.Link is LinkState.Joining)
            yield return Alone(
                "looking", new WaitRow(
                    follow.Reading ? L10n.T("Reading the picture…")
                        : follow.Asking ? L10n.T("Asking to follow…") : L10n.T("Looking up the invite…"),
                    new Act(L10n.T("Cancel"), () => MainActor.Start(follow.Cancel))));
        yield return ByLink(follow, host);
        // last: one that comes by itself moves nothing that somebody is typing in or about to press
        yield return Alone("nearby", follow.Nearby is { } phone ? NearbyPairing(follow, app, host, phone) : Search(app, follow));
    }

    static SettingsSection ByLink(FollowModel follow, SettingsHost host)
    {
        var cant = follow.CantFollow is { } why ? new Greyed(why)
            : Greyed.During(follow.Reading || follow.LookingUp || follow.Asking || follow.Link is LinkState.Joining);
        return new SettingsSection(
        [
            new LinkRow(
                L10n.T("Invite link"), follow.LinkText, follow.Type, new Act(
                    L10n.T("Continue"), () => MainActor.Start(follow.LookUp))
                {
                    Greyed = cant ?? Greyed.Unless(follow.LinkText.Trim().Length > 0, L10n.T("Paste the invite link")),
                })
            {
                Detail = L10n.T(
                    "Paste or drop the invite link from their phone (Sukrara › Share › Invite). It starts with https://sukrara.mauri.app/join#"),
                DropText = text => MainActor.Start(() => follow.Read(InviteLink.Of(text) ?? text)),
                DropPicture = file => MainActor.Start(() => Picture(follow, file)),
                Greyed = follow.CantFollow is { } not ? new Greyed(not) : null,
            },
            new TextRow(L10n.T("QR code"))
            {
                Detail = L10n.T("Hold their phone up to this PC's camera, or choose a picture of the code"),
                Picture = new RowPicture.Glyph("\uED14"),
                Buttons =
                [
                    new Act(L10n.T("Scan QR code…"), follow.StartScanning)
                    {
                        Greyed = cant, Hint = L10n.T("Read the invite QR code on their phone with this PC's camera"),
                    },
                    new Act(L10n.T("Choose picture…"), () => MainActor.Start(async () =>
                    {
                        if (await host.PickPicture() is { } file) await Picture(follow, file);
                    })) { Greyed = cant },
                ],
            },
        ])
        { Id = "link" };
    }

    static Task Picture(FollowModel follow, string file) => follow.ReadPicture(() => QRImport.Read(file));

    /// <summary>How a phone nearby comes to be shown here, and why none can.</summary>
    static TextRow Search(AppModel app, FollowModel follow) => new(L10n.T("Phone nearby"))
    {
        Detail = L10n.T("Open Sukrara › Share › Pair nearby on their phone, beside this PC: it shows here by itself"),
        Picture = new RowPicture.Glyph("\uE702"),
        Greyed = follow.CantFollow is { } why ? new Greyed(why) : app.NearbySearch switch
        {
            NearbyState.Off => new Greyed(L10n.T("Bluetooth is off")),
            NearbyState.Refused => new Greyed(L10n.T("Windows doesn't let Sukrara use Bluetooth")),
            NearbyState.Missing => new Greyed(L10n.T("This PC has no Bluetooth")),
            _ => null,
        },
    };

    /// <summary>One person, one link: what the wearer's yes changes for somebody who reads another source now, and that nothing
    /// changes before it.</summary>
    static ValueList<string> Replaces(AppModel app, string who) => app.GoesOn is { } source
        ?
        [
            L10n.F(
                $"{source} goes on until {who} allows this PC. Then the glucose, the alerts and the settings come from their Sukrara."),
        ]
        : [];

    /// <summary>Asks first whether it is the same person whose history this PC holds, where another person's would delete it.
    /// Closing the question asks nobody anything. It is about one invite or one phone: once another one is there it closes,
    /// and its answer is nobody's; and about the history that is here: with another one by then it is asked anew
    /// (<see cref="StillSo"/>).</summary>
    /// <param name="stands">What it is about is still the one on the page.</param>
    /// <param name="go">Asks them to be followed; true = what was answered counts no more.</param>
    /// <param name="anew">It was answered, or sent, once: with nothing left to ask it isn't sent again by itself.</param>
    static void SayWhose(
        FollowModel follow, AppModel app, SettingsHost host, string who, Func<bool> stands, Func<bool?, Task<bool>> go,
        bool anew = false)
    {
        void Anew()
        {
            if (stands()) SayWhose(follow, app, host, who, stands, go, anew: true);
        }
        async Task Go(bool? same)
        {
            if (stands() && await go(same)) Anew();
        }
        if (!follow.MustSayWhose && (app.KeepsApart || !app.HoldsHistory))
        {
            if (anew) follow.SayChanged();
            else MainActor.Start(() => Go(null));
            return;
        }
        Action Said(bool same) => StillSo.Answer(() => host.Sources?.Here, () => Go(same), again: Anew);
        host.Ask(Question.Whose(
            L10n.F(
                $"This PC has a history of glucose and treatments. If {who} is the same person, it goes on with theirs. If it is someone else, it is deleted once {who} allows this PC: two people's glucose never mix."),
            same: Said(true), another: Said(false)).DeletesTheOther() with
        { Until = follow.While(stands) });
    }

    /// <summary>The invite was found: who invites (the name and picture in it) and to what, how this PC will appear to them,
    /// <i>Follow</i> and <i>Cancel</i> (Esc). The name and picture are the inviter's own words, so the note says to follow only
    /// someone known.</summary>
    static PersonRow InviteConfirm(FollowModel follow, AppModel app, SettingsHost host, InviteFound invite)
    {
        var name = Profile.ShownName(invite.By);
        var who = name ?? L10n.T("the person who invited you");
        var cancel = new Act(L10n.T("Cancel"), follow.CancelInvite);
        return new PersonRow(L10n.F($"Follow {who}?"), who, invite.Avatar)
        {
            Id = "invite",
            Text =
            [
                L10n.F(
                    $"{who} invited you to see their glucose. Follow asks {who} to allow this PC; nothing is shared until they do."),
                .. invite.CanWrite ? [L10n.T("The invite lets you add treatments too.")] : Array.Empty<string>(),
                .. Replaces(app, who),
            ],
            Note = L10n.T("This name and picture come from the invite. Follow only if you know who sent you this link."),
            Me = follow.Draft,
            Buttons =
            [
                new Act(L10n.T("Follow"), () => SayWhose(
                    follow, app, host, who, () => ReferenceEquals(follow.Invite, invite), same => follow.ConfirmInvite(invite, same))) { Greyed = follow.Draft.Greyed },
                cancel,
            ],
            Escape = cancel,
        };
    }

    /// <summary>A phone nearby offers to be followed. One of another version (docs/48) says who updates instead.</summary>
    static PersonRow NearbyPairing(FollowModel follow, AppModel app, SettingsHost host, NearbyOffer phone)
    {
        var who = Profile.ShownName(phone.Wearer) ?? L10n.T("this person");
        var row = new PersonRow(L10n.F($"{who}'s phone is nearby"), who, phone.Avatar) { Id = $"nearby {phone.Id}" };
        var later = new Act(L10n.T("Not now"), () => follow.PutOff(phone));
        return phone.Update switch
        {
            null => row with
            {
                Text = Replaces(app, who),
                Me = follow.Draft,
                Buttons =
                [
                    new Act(L10n.T("Ask to follow"), () => SayWhose(
                        follow, app, host, who, () => follow.Nearby?.Id == phone.Id, same => follow.AskNearby(phone, same))) { Greyed = follow.Draft.Greyed },
                    later,
                ],
            },
            NearbyUpdate.ThisApp => row with
            {
                Text = [L10n.T("Update Sukrara"), L10n.F($"Until then, this PC can't pair with {who}.")],
                Buttons =
                [
                    .. app.Updates is { } updates ? [new Act(L10n.T("Update…"), updates.CheckNow)] : Array.Empty<Act>(),
                    later,
                ],
            },
            _ => row with { Text = [L10n.T("Needs to update Sukrara")], Buttons = [later] },
        };
    }
}
