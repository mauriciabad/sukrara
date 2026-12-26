// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>What the panel says while the logic isn't ready: that nobody alerts, why, and what the person can do.</summary>
static class LogicText
{
    public static NoDataText Of(LogicStanding standing)
    {
        var nobody = L10n.T("Until then nothing alerts you on this PC.");
        var again = L10n.T("Install Sukrara again.");
        return standing switch
        {
            LogicStanding.Starting => new(L10n.T("Starting…")),
            LogicStanding.Slow => new(L10n.T("Sukrara is still starting"), nobody),
            LogicStanding.Stopped => new(
                L10n.T("Sukrara stopped monitoring"), $"{L10n.T("It is starting again by itself.")} {nobody}"),
            LogicStanding.Missing => new(
                L10n.T("A part of Sukrara doesn't start"),
                $"{L10n.T("It is the part that reads your glucose and alerts.")} {L10n.T("Sukrara keeps trying.")} {again} {nobody}"),
            LogicStanding.OtherVersion => new(
                L10n.T("Sukrara isn't installed right"),
                $"{L10n.T("Its parts are of different versions.")} {again} {nobody}"),
            _ => throw new ArgumentOutOfRangeException(nameof(standing), standing, "it alerts"),
        };
    }

    /// <summary>Nothing the logic keeps reaches the disk: it goes on in memory and tries again by itself.</summary>
    public static NoticeContent NotSaving(string trouble) => trouble == "full"
        ? new(
            L10n.T("Your PC's storage is full"),
            L10n.T("Sukrara can't save new readings. Alerts still work, but what isn't saved is lost if Sukrara closes."),
            NoticeTone.Error)
        : new(
            L10n.T("Sukrara can't save on this PC"),
            $"{L10n.T("The PC's storage isn't taking new readings. Alerts still work, but what isn't saved is lost if Sukrara closes.")} {L10n.T("Sukrara keeps trying.")}",
            NoticeTone.Error);

    /// <summary>The logic set a damaged file aside and goes on without what was in it; or a history of another version, which that
    /// version shows again.</summary>
    public static NoticeContent Damaged(string what, string? by = null) => by switch
    {
        "anew" => new(
            L10n.T("This version begins a new history"),
            L10n.T("It can't read the one until now. It is kept on this PC: the version before shows it again.")),
        "back" => new(
            L10n.T("Your history is as it was before the update"),
            L10n.T("What came since is kept on this PC: the newer version shows it again.")),
        _ => SetAside(what),
    };

    static NoticeContent SetAside(string what) => new(
        what switch
        {
            "readings" => L10n.T("Some of your readings were damaged"),
            "treatments" => L10n.T("Your treatments were damaged"),
            "alerts" => L10n.T("What the alerts remembered was damaged"),
            _ => L10n.T("A file of Sukrara's was damaged"),
        },
        what switch
        {
            "alerts" => L10n.T("Mutes are gone, and an alert may ring again. A copy was kept on this PC."),
            // the histories: their rows come back behind the start, and again and again while another program has the file open
            "readings" or "pump" => L10n.T(
                "What can still be read comes back by itself, at times only after some minutes. A copy was kept on this PC."),
            _ => L10n.T("Sukrara goes on without what was in it. A copy was kept on this PC."),
        });
}
