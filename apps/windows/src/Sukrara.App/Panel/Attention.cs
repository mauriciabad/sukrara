// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>One thing that needs attention. <c>Id</c>: the same one after a change is the same control, so the keyboard's
/// focus stays while a countdown ticks.</summary>
abstract record AttentionItem(string Id);

/// <summary>A line with its symbol, what it means and its ways out.</summary>
/// <param name="Glyph">In Windows' icon font.</param>
sealed record AttentionBlock(string Id, string Glyph, string Title) : AttentionItem(Id)
{
    public string? Text { get; init; }
    public ValueList<Act> Buttons { get; init; } = [];
}

/// <summary>A warning, a question asked once or a tip.</summary>
sealed record AttentionNotice(string Id, NoticeContent Content) : AttentionItem(Id);

/// <summary>The ways out that are somewhere else.</summary>
sealed record AttentionLinks
{
    /// <summary>Opens a page of the window, at a place in it.</summary>
    public required Action<PageId, string?> Go { get; init; }
    /// <summary>Opens a page of Windows' Settings.</summary>
    public required Action<string> OpenLink { get; init; }
    /// <summary>Opens the field for a typed length of <i>Mute all</i>, under these.</summary>
    public required Action CustomMute { get; init; }
    /// <summary>Puts a text on the clipboard.</summary>
    public required Action<string> Copy { get; init; }
    /// <summary>Opens setup where it was left; null = no step of it is left.</summary>
    public Action? OpenSetup { get; init; }
}

/// <summary>What stands between the overview and <i>Add treatment</i>, in the panel and on Home (PanelView.swift): why there
/// is no value, what needs attention and the alerts, in the Mac's order. Every state has its way out right here: not
/// monitoring → why and what to do; Mute all → its countdown and <i>Unmute</i>; a side muted → its line and <i>Unmute</i>;
/// <i>Repeat less</i> → <i>Repeat as usual</i>; notifications off → Windows' page; an update → <i>Install</i> /
/// <i>Later</i>.</summary>
static class AttentionContent
{
    public static ValueList<AttentionItem> Of(AppModel model, AttentionLinks links, DateTimeOffset now) =>
    [
        .. Reason(model, links), .. Notices(model, links), .. Alerts(model, links, now), .. Last(model, links),
    ];

    static Act Button(string title, Action act) => new(title, act);

    /// <summary>Windows' own page of what fills the disk.</summary>
    const string StorageSettings = "ms-settings:storagesense";

    static AttentionNotice Say(string id, NoticeContent content, params ReadOnlySpan<Act> buttons) =>
        new(id, content with { Buttons = ValueList.Create(buttons) });

    // MARK: why there is no value

    /// <summary>In the overview's place, or under one whose value is hidden; while the key to follow is read again the alerts
    /// go on over the last readings, which stay in sight.</summary>
    static IEnumerable<AttentionItem> Reason(AppModel model, AttentionLinks links)
    {
        if (model.NoDataReason is not { } reason || model.Reason is not { } text) yield break;
        Act[] ways = text.Action is { } title && Way(model, reason.Action, links) is { } open ? [Button(title, open)] : [];
        // THE VERSION RULE's own notice
        if (reason is NoDataReason.UpdateToFollow)
        {
            yield return Say("reason", new NoticeContent(text.Title, text.Body, NoticeTone.Update), ways);
            yield break;
        }
        var glyph = model.AlertingOnLastData ? "\uE895"                       // two circling arrows
            : reason.TroubleGlyph ?? (reason.IsMaintenance ? "\uE823" : "\uE7BA"); // a clock; a warning
        yield return new AttentionBlock("reason", glyph, text.Title) { Text = text.Body, Buttons = [.. ways] };
    }

    /// <summary>What a reason's button does; null = nothing in this version can.</summary>
    static Action? Way(AppModel model, NoDataReason.Offer? offer, AttentionLinks links) => offer switch
    {
        null => null,
        NoDataReason.Offer.Clock => () => links.OpenLink(SourceTrouble.ClockSettings),
        NoDataReason.Offer.Retry => () => MainActor.Start(model.RetrySource),
        NoDataReason.Offer.Update => model.Updates is { } updates ? updates.CheckNow : null,
        // follow someone, or the source's own page: both are on Settings › Source
        _ => () => links.Go(PageId.Settings, SettingsPane.Source.RawValue),
    };

    // MARK: what needs attention

    static IEnumerable<AttentionItem> Notices(AppModel model, AttentionLinks links)
    {
        // a LibreView maintenance window ahead for LibreLinkUp's region: one quiet line, under the glucose
        if (model.MaintenanceAhead is { } ahead) yield return new AttentionBlock("maintenance", "\uE823", ahead);
        if (links.OpenSetup is { } setup)
            yield return new AttentionBlock("setup", "\uE9D5", L10n.T("Setup isn't finished"))
            {
                Buttons = [Button(L10n.T("Finish setup…"), setup)],
            };
        // it goes by itself, and can't be closed
        if (model.NotSaving is { } unsaved)
            yield return Say("saves", unsaved, model.DiskFull ? [Button(L10n.T("Free up space"), () => links.OpenLink(StorageSettings))] : []);
        if (SettingsTrouble.Of(model.SettingsFile) is { } trouble) yield return new AttentionNotice("settings", trouble);
        if (model.Damaged is { } damaged) yield return Say("damaged", damaged, Button(L10n.T("OK"), model.CloseDamaged));
        if (model is { ShowsNotificationsWarning: true, Notifications.Permission: { } permission })
        {
            var open = Button(L10n.T("Open notification settings"), () => links.OpenLink(AlertsRangesPane.NotificationSettings));
            // only what is turned down can be hidden, never notifications off
            yield return permission.Off
                ? Say("notifications", new NoticeContent(permission.Title), open)
                : Say(
                    "notifications", new NoticeContent(permission.Title), open,
                    Button(L10n.T("Hide warning"), () => model.HideQuietWarning(true)));
        }
        if (model.ShowsRingsTip)
            yield return Say(
                "rings", new NoticeContent(
                    L10n.T("Where should your alerts ring?"),
                    L10n.T("Your pump, its app and Sukrara can all ring for the same low. Choose where you want to hear it."),
                    NoticeTone.Tip),
                Button(L10n.T("Choose…"), () => links.Go(PageId.Settings, SettingsPane.Alerts.RawValue)),
                Button(L10n.T("Not now"), model.CloseRingsTip));
        if (model.Blocked is [var blocked, ..])
            yield return Say(
                "blocked", new NoticeContent(blocked.Title, blocked.Text),
                Button(blocked.Allow, () => links.OpenLink(blocked.SettingsPage)),
                blocked.CanTurnOff
                    ? Button(L10n.T("Turn off"), () => model.LoginItem?.Set(false))
                    : Button(L10n.T("Not now"), () => model.PutOff(blocked)));
        if (model.Alerts is { FailedSteps: { Count: > 0 } failed })
            yield return Say(
                "failed", new NoticeContent(
                    L10n.T("An alert couldn't be shown"),
                    L10n.T("Windows refused its notification, so Sukrara posted it again plain. The next alert tries again.")),
                Button(L10n.T("Copy report"), () => links.Copy(AlertReport.Text(failed))));
        if (model.StopNews is var (news, missed))
            yield return Say(
                "stopped", new NoticeContent(
                    StopText.Title(news), StopText.Text(news, missed), missed ? NoticeTone.Warning : NoticeTone.Note),
                Button(L10n.T("OK"), () => model.Stops?.CloseNews()));
    }

    static IEnumerable<AttentionItem> Alerts(AppModel model, AttentionLinks links, DateTimeOffset now)
    {
        if (model.AskFailed) yield return new AttentionNotice("ask-failed", AlertBlocks.AskFailed);
        if (model.Alerts is not { } alerts) yield break;
        foreach (var block in AlertBlocks.Of(
            alerts.Ui, now, model.Ask, () => links.Go(PageId.Settings, SettingsPane.Alerts.RawValue), links.CustomMute))
            yield return block;
    }

    /// <summary>An update, and the card guide's tip (#303): below every notice and the alerts.</summary>
    static IEnumerable<AttentionItem> Last(AppModel model, AttentionLinks links)
    {
        if (model.Updates is { Reminder: { } update } updates)
            yield return new AttentionBlock("update", "\uE896", update.Ready
                ? L10n.F($"Sukrara {update.Version} is ready to install")
                : update.Version.Length == 0 ? L10n.T("A new version of Sukrara is available")
                : L10n.F($"Sukrara {update.Version} is available"))
            {
                Buttons =
                [
                    Button(L10n.T("Install…"), updates.CheckNow) with { Hint = L10n.T("Shows what's new and installs it") },
                    Button(L10n.T("Later"), updates.Later),
                ],
            };
        if (model.ShowsIconTip)
            yield return Say(
                "icon", new NoticeContent(
                    L10n.T("Windows hides Sukrara's icon"),
                    L10n.T("Your glucose is only on the icon, which is behind the ^. Drag it from there onto the taskbar, or turn it on in Windows' settings under “Other system tray icons”."),
                    NoticeTone.Tip),
                Button(L10n.T("Taskbar settings…"), () => links.OpenLink(MenubarSection.TaskbarSettings)),
                Button(L10n.T("Not now"), model.CloseIconTip));
        if (model.ShowsGuideTip(setupDone: links.OpenSetup is null))
            yield return Say(
                "guide", new NoticeContent(GuideText.Title, GuideText.Tip, NoticeTone.Tip),
                Button(L10n.T("See examples"), () =>
                {
                    model.CloseGuideTip();
                    links.Go(PageId.Guides, null);
                }),
                Button(L10n.T("Not now"), model.CloseGuideTip));
    }
}

/// <summary>What went wrong with the file the settings are kept in, in words, for the panel, Home and Settings.</summary>
static class SettingsTrouble
{
    /// <summary>What there is to say now; null = all is well.</summary>
    public static NoticeContent? Of(FileSettingsStore? file) => file switch
    {
        // a restart would bring the old value back
        { Unsaved: not null } => new NoticeContent(
            L10n.T("Your last change to the settings isn't saved"),
            L10n.T("It works until Sukrara closes, then the one before comes back. Make room on the disk and try again."),
            NoticeTone.Error)
        { Buttons = [new Act(L10n.T("Save again"), file.SaveAgain)] },
        { Lost: { } lost } => Lost(lost) with { Buttons = [new Act(L10n.T("OK"), file.CloseLost)] },
        _ => null,
    };

    /// <summary>The settings were damaged and set aside.</summary>
    static NoticeContent Lost(FileSettingsStore.Loss lost) => lost.Restored
        ? new(
            L10n.T("The settings were damaged: Sukrara uses the ones from before"),
            L10n.T("The last change you made may be missing. Check your alerts."))
        : new(
            L10n.T("The settings were damaged: they are back to Sukrara's defaults"),
            L10n.T("Set up your source, your ranges and your alerts again."), NoticeTone.Error);
}

/// <summary>Mute all for a typed length ("2 h 30 min", "90"), within the schema's range.</summary>
static class CustomMuteAll
{
    static int Least => (int)SettingsSpec.MuteAll.Min;
    static int Most => (int)SettingsSpec.MuteAll.Max;

    /// <summary>"Enter 1 min–24 h, e.g. 1 h 30 min".</summary>
    public static string Note => L10n.F($"Enter {Durations.Text(Least)}–{Durations.Text(Most)}, e.g. 1 h 30 min");

    /// <summary>The minutes typed; null = it isn't a length it takes.</summary>
    public static int? Minutes(string text) =>
        Durations.Parse(text) is { } m && m >= Least && m <= Most ? m : null;
}
