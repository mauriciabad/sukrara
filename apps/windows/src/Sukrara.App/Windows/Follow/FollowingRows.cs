// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>Settings › Source's rows of the followed Sukrara (GeneralPane.swift's <c>FollowingRows</c>): whose, how the readings
/// arrive, their own source, how this PC appears, and every way in and out.</summary>
static class FollowingRows
{
    public static ValueList<SettingsSection> Sections(SettingsHost host)
    {
        if (host is not { App: { } app, Follow: { } follow, Leave: { } leave }) return [];
        return
        [
            new SettingsSection([.. Rows(app, follow, host)]) { Id = "following" },
            .. app.Linked != LinkRules.State.None && app.Link is not (LinkState.Requested or LinkState.Joining)
                ?
                [
                    new SettingsSection([])
                    {
                        Id = "stop",
                        Buttons =
                        [
                            new Act(L10n.T("Stop following…"), () => leave.StopFollowing(LeaveOrigin.Settings))
                            {
                                Destructive = true,
                            },
                        ],
                    },
                ]
                : Array.Empty<SettingsSection>(),
        ];
    }

    static IEnumerable<SettingsRow> Rows(AppModel app, FollowModel follow, SettingsHost host)
    {
        switch (app.Link)
        {
            case LinkState.Following f:
                foreach (var row in Following(app, follow, host, f)) yield return row;
                break;
            case LinkState.Requested { Pairing: not null } r:
                yield return FollowStatusViews.PairingCode(follow, r, app);
                break;
            case LinkState.Requested r:
                yield return FollowStatusViews.WaitingForWearer(follow, r, app);
                break;
            case LinkState.Joining:
                yield return new WaitRow(
                    L10n.T("Looking up the invite…"), new Act(L10n.T("Cancel"), () => MainActor.Start(follow.Cancel)));
                break;
            case LinkState.NotFollowing:
                yield return new TextRow(L10n.T("Not following anyone"))
                {
                    Detail = L10n.T("With an invite from their phone, their glucose, treatments, alerts and settings come here."),
                    Buttons = Ways(L10n.T("Follow…"), follow, host),
                };
                break;
            default:
                yield return new NoticeRow(new NoticeContent(EndText(app.Link)))
                {
                    Id = "ended",
                };
                yield return new TextRow(L10n.T("Follow someone"))
                {
                    Detail = L10n.T("A new invite takes the place of the one that ended."),
                    Buttons = Ways(L10n.T("Follow again…"), follow, host),
                };
                break;
        }
        // also while another one is followed: it goes by itself once online
        if (app.UntoldLeave is { } untold) yield return Untold(untold);
    }

    static TextRow Untold(string name) =>
        new(L10n.T("Not told yet")) { Detail = UntoldText(name), Picture = new RowPicture.Glyph("\uE724") };

    /// <summary>What Settings › Source says of a follow while another source is the one in use: one that waits for the wearer or
    /// ended without a yes, with the way to it, and who hasn't been told yet that this PC left. Empty = nothing to say.
    /// </summary>
    public static ValueList<SettingsSection> Beside(SettingsHost host)
    {
        if (host is not { App: { FollowsSource: false } app, Follow: { } }) return [];
        var who = Profile.ShownName(app.LinkName) ?? L10n.T("this person");
        var title = app.Link switch
        {
            LinkState.Requested { Pairing: { Confirmed: false } } => L10n.F($"{who}'s phone is nearby"),
            LinkState.Requested => L10n.F($"Waiting for {who} to allow you"),
            LinkState.NotFollowing or LinkState.Joining or LinkState.Following => null,
            var ended => FollowStatusViews.Ended(ended, app.LinkName),
        };
        ValueList<SettingsRow> rows =
        [
            .. title is null ? Array.Empty<SettingsRow>() :
            [
                new PageRow(title, () => host.Model.Open(new SettingsPage.Follow()))
                {
                    Id = "beside", Picture = new RowPicture.Glyph("\uE8EA"),
                    Detail = app.Link is LinkState.Requested ? L10n.F($"Until {who} answers, {app.GoesOn!} goes on, with its alerts.")
                        : L10n.F($"{app.GoesOn!} goes on as before."),
                },
            ],
            .. app.UntoldLeave is { } untold ? [Untold(untold)] : Array.Empty<SettingsRow>(),
        ];
        return rows.Count == 0 ? [] : [new SettingsSection(rows) { Id = "beside" }];
    }

    /// <summary>The follow step, and the same with the scanner open.</summary>
    static ValueList<Act> Ways(string title, FollowModel follow, SettingsHost host)
    {
        var cant = follow.CantFollow is { } why ? new Greyed(why) : null;
        void Open() => host.Model.Open(new SettingsPage.Follow());
        return
        [
            new Act(title, Open) { Greyed = cant },
            new Act(L10n.T("Scan QR code…"), () =>
            {
                follow.StartScanning();
                Open();
            }) { Greyed = cant },
        ];
    }

    static IEnumerable<SettingsRow> Following(AppModel app, FollowModel follow, SettingsHost host, LinkState.Following link)
    {
        var who = Profile.ShownName(link.Wearer) ?? L10n.T("this person");
        yield return new PersonRow(L10n.F($"Following {who}"), who, app.LinkAvatar)
        {
            Id = "who",
            Text =
            [
                app.NewestReading is { } last ? L10n.F($"Last reading at {At(app, last)}") : L10n.T("No reading yet"),
                link.CanWrite ? L10n.T("Can add treatments") : L10n.T("Can't add treatments (they decide)"),
            ],
        };
        // another version on either side (docs/48): in the words the panel has for it
        if (app is { NoDataReason: NoDataReason.UpdateToFollow, Reason: { } reason })
            yield return new NoticeRow(new NoticeContent(reason.Title, reason.Body, NoticeTone.Update)
            {
                Buttons = reason.Action is { } title && app.Updates is { } updates ? [new Act(title, updates.CheckNow)] : [],
            })
            { Id = "version" };
        yield return Way(app, follow);
        if (app.BluetoothBlocked)
            yield return new NoticeRow(new NoticeContent(
                BlockedFeature.BluetoothFollowing.Title, BlockedFeature.BluetoothFollowing.Text)
            {
                Buttons = [new Act(BlockedFeature.BluetoothFollowing.Allow, () => host.OpenLink(BlockedFeature.BluetoothFollowing.SettingsPage))],
            })
            { Id = "bluetooth" };
        foreach (var row in TheirSource(app)) yield return row;
        if (app.Me is { } me)
            yield return new TextRow(L10n.T("How you appear"))
            {
                Value = me.Name,
                Detail = L10n.F($"The name and picture {who} sees for this PC"),
                Buttons = [new Act(L10n.T("Edit…"), host.EditProfile)],
            };
    }

    /// <summary>The time, with the day once it is another one.</summary>
    static string At(AppModel app, Reading last) =>
        last.T.LocalDateTime.Date == app.Now.LocalDateTime.Date ? Clock.Time(last.T) : Clock.DateTime(last.T);

    /// <summary>How the readings arrive, and <i>Reconnect now</i>.</summary>
    static TextRow Way(AppModel app, FollowModel follow)
    {
        var badge = app.Path is { } path ? new PathBadge(path) : null;
        var bluetooth = app.NearbySearch switch
        {
            NearbyState.Searching => L10n.T("Looking for the phone over Bluetooth"),
            NearbyState.Off => L10n.T("Bluetooth is off"),
            NearbyState.Refused => L10n.T("Windows doesn't let Sukrara use Bluetooth"),
            _ => null,
        };
        string?[] lines = [badge?.Help, bluetooth, follow.ReconnectFailed ? L10n.T("It couldn't be asked now. Try again.") : null];
        return new TextRow(L10n.T("Connection"))
        {
            Value = badge?.Word,
            Detail = string.Join("\n", lines.OfType<string>()),
            Buttons =
            [
                new Act(L10n.T("Reconnect now"), () => MainActor.Start(follow.Reconnect))
                {
                    Hint = L10n.T("Reconnect over the internet and to the phone over Bluetooth now"),
                    Greyed = Greyed.During(follow.Reconnecting),
                },
            ],
        };
    }

    /// <summary>Their source and sensor, as their phone says them (#265): where a quiet reading comes from.</summary>
    static IEnumerable<SettingsRow> TheirSource(AppModel app)
    {
        if (app.TheirStatus is not { } status) yield break;
        var words = new StatusWords();
        if (words.Name(status.Src) is not { } name) yield break;
        yield return new TextRow(words.RowSource)
        {
            Value = name,
            Detail = words.State(status, t => Clock.Time(DateTimeOffset.FromUnixTimeSeconds(t))),
        };
        if (StatusWords.Sensor(status.Sensor) is { } sensor) yield return new TextRow(words.RowSensor) { Value = sensor };
    }

    /// <summary>The wearer hasn't been told yet that this PC stopped following (<paramref name="name"/> "" = unknown).
    /// </summary>
    public static string UntoldText(string name) => name.Length == 0
        ? L10n.T(
            "The person you followed hasn't been told yet that you stopped. Sukrara tells them once this PC is online.")
        : L10n.F(
            $"{name} hasn't been told yet that you stopped following. Sukrara tells them once this PC is online.");

    static string EndText(LinkState link) => link switch
    {
        LinkState.Declined => L10n.T("They declined. Ask them for a new invite."),
        LinkState.InviteUsed => L10n.T("Another device used this invite. Ask for a new one."),
        LinkState.InviteExpired => L10n.T("The invite expired before they answered. Ask them for a new one."),
        LinkState.Revoked => L10n.T("They stopped sharing with this PC."),
        LinkState.Broken(var why) => L10n.F($"Following stopped: {why.Text}"),
        _ => throw new ArgumentOutOfRangeException(nameof(link), link, "a follow that hasn't ended"),
    };
}
