// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>Someone and what is between them and this PC: their picture, what is asked or said, and its ways out. The invite,
/// the phone nearby, the codes to compare, the wait and the follow that began are all one of these.</summary>
/// <param name="Name">Whose the picture is.</param>
sealed record PersonRow(string Title, string Name, Avatar? Avatar) : SettingsRow(Title)
{
    public ValueList<string> Text { get; init; } = [];
    /// <summary>Under it, quieter.</summary>
    public string? Note { get; init; }
    /// <summary>What Narrator says for <see cref="Note"/>, where it would read a code as a number.</summary>
    public string? NoteSpoken { get; init; }
    /// <summary>The digits both devices show, large.</summary>
    public string? Code { get; init; }
    /// <summary>It goes on by itself: a ring turns.</summary>
    public bool Waits { get; init; }
    /// <summary>It is done: a check on the picture.</summary>
    public bool Check { get; init; }
    /// <summary>The name and picture this PC will have; null = not asked here.</summary>
    public IdentityDraft? Me { get; init; }
    /// <summary>The first one isn't pressed by Enter: following, and saying that two codes are the same, take a click.
    /// </summary>
    public ValueList<Act> Buttons { get; init; } = [];
    /// <summary>The first one is the way on, in the accent colour; false = neither answer is to be suggested.</summary>
    public bool Suggests { get; init; } = true;
    /// <summary>What Esc does too; null = nothing.</summary>
    public Act? Escape { get; init; }

    /// <summary>A code as it is written ("123 456") and as Narrator says it, digit by digit.</summary>
    public static string Spaced(string code) => code.Length == 6 ? $"{code[..3]} {code[3..]}" : code;
    public static string Spelled(string code) => string.Join(' ', code.AsEnumerable());
}

/// <summary>The states of a follow in the follow step and in Settings › Source (FollowStatusViews.swift).</summary>
static class FollowStatusViews
{
    /// <summary>The wearer by name; without one, somebody.</summary>
    static string Who(string? name) => Profile.ShownName(name) ?? L10n.T("this person");

    /// <summary>While they haven't answered, what this PC reads goes on; null = it reads nothing else.</summary>
    static ValueList<string> Meanwhile(AppModel app, string who) => app.GoesOn is { } source
        ? [L10n.F($"Until {who} answers, {source} goes on, with its alerts.")] : [];

    static Act Cancel(FollowModel follow) => new(L10n.T("Cancel"), () => MainActor.Start(follow.Cancel));

    /// <summary>A join by link waiting for the wearer: <i>Waiting for Marta to allow you</i>, the match code as one quiet line
    /// (their phone asks for it only when another device tried the same link), and <i>Cancel</i>, which takes the request back.
    /// </summary>
    public static PersonRow WaitingForWearer(FollowModel follow, LinkState.Requested link, AppModel app)
    {
        var who = Who(link.Wearer);
        var code = link.Code;
        return new PersonRow(L10n.F($"Waiting for {who} to allow you"), who, app.LinkAvatar)
        {
            Id = "waiting",
            Waits = true,
            Text = Meanwhile(app, who),
            Note = code.Length > 0 ? L10n.F($"If {who} asks for a code: {code}") : null,
            NoteSpoken = code.Length > 0 ? L10n.F($"If {who} asks for a code: {PersonRow.Spelled(code)}") : null,
            Buttons = [Cancel(follow)],
        };
    }

    /// <summary>A join nearby (PROTOCOL-v2 "Nearby pairing"): <i>Asking Marta's phone…</i>, then the six digits both devices
    /// show with <i>Same code</i> and <i>Different code</i>, then the wait. Nothing of the wearer's is used before <i>Same
    /// code</i>.</summary>
    public static PersonRow PairingCode(FollowModel follow, LinkState.Requested link, AppModel app)
    {
        var (who, avatar) = (Who(link.Wearer), app.LinkAvatar);
        return link.Pairing switch
        {
            { Code: { } code, Confirmed: false } => new PersonRow(L10n.F($"Does {who}'s phone show this code?"), who, avatar)
            {
                Id = "pairing",
                Code = code,
                Suggests = false,
                Text =
                [
                    L10n.F(
                        $"Choose “Same code” only if every digit matches: another phone nearby could pretend to be {who}."),
                ],
                Buttons =
                [
                    new Act(L10n.T("Same code"), () => MainActor.Start(() => follow.ConfirmNearby(code, same: true)))
                    {
                        Greyed = Greyed.During(follow.Asking),
                    },
                    new Act(L10n.T("Different code"), () => MainActor.Start(() => follow.ConfirmNearby(code, same: false)))
                    {
                        Greyed = Greyed.During(follow.Asking),
                    },
                ],
            },
            { Code: { } code } => new PersonRow(L10n.F($"Same code. Waiting for {who} to allow you."), who, avatar)
            {
                Id = "pairing",
                Code = code,
                Waits = true,
                Text = Meanwhile(app, who),
                Buttons = [Cancel(follow)],
            },
            _ => new PersonRow(L10n.F($"Asking {who}'s phone…"), who, avatar)
            {
                Id = "pairing",
                Waits = true,
                Text = Meanwhile(app, who),
                Buttons = [Cancel(follow)],
            },
        };
    }

    /// <summary>The wearer allowed this PC: it takes the wait's place by itself.</summary>
    public static PersonRow FollowingNow(string? wearer, Avatar? avatar) =>
        new(L10n.F($"You follow {Who(wearer)}"), Who(wearer), avatar)
        {
            Id = "following",
            Check = true,
            Text = [L10n.T("Their glucose shows on the taskbar now.")],
        };

    /// <summary>A follow that ended, said in the follow step with its way on (a new link goes in the field under it); null = no
    /// such end.</summary>
    public static string? Ended(LinkState link, string? name)
    {
        var who = Profile.ShownName(name) ?? L10n.T("the person who invited you");
        return link switch
        {
            LinkState.Declined => L10n.F($"{who} didn't allow you. Ask them for a new link and paste it here."),
            LinkState.InviteUsed => L10n.F(
                $"Another device used this invite from {who} first. Ask them for a new link and paste it here."),
            LinkState.InviteExpired => L10n.F(
                $"The invite from {who} expired before they allowed you. Ask them for a new link and paste it here."),
            LinkState.Revoked => L10n.F($"{who} stopped sharing with you. Paste a new link to follow again."),
            LinkState.Broken(var why) => L10n.F($"Following stopped: {why.Text}"),
            _ => null,
        };
    }
}
