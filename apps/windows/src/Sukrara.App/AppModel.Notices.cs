// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

// What the panel tells beside the card: what Windows blocks, what went wrong, and the questions asked once.
abstract partial class AppModel
{
    // MARK: Windows' own parts, made by AppServices (null = this run has none)

    /// <summary><i>Start with Windows</i>.</summary>
    public LoginItem? LoginItem { get; init => field = Heard(value, l => l.Changed += Touch); }

    /// <summary>What installs new versions.</summary>
    public Updates? Updates { get; init => field = Heard(value, u => u.Changed += Touch); }

    /// <summary>What brings Sukrara back after a crash, and the panel's news of it (#321).</summary>
    public StopKeeper? Stops { get; init => field = Heard(value, s => s.Changed += Touch); }

    static T? Heard<T>(T? part, Action<T> listen) where T : class
    {
        if (part != null) listen(part);
        return part;
    }

    /// <summary>The panel's news of the last stop, and whether alerts may have been missed: only with a source set up
    /// on this PC and an alert on.</summary>
    public (StopNews News, bool Missed)? StopNews
    {
        get
        {
            if (Stops?.News(DateTimeOffset.Now) is not { } news) return null;
            var rings = Alerts?.Settings is { On: true } s && s.Rules.Any(r => r.On);
            return (news, news.IsGap && Awaits && rings);
        }
    }

    /// <summary>The features Windows blocks now (docs/40), without those put off with <i>Not now</i>: the panel names
    /// the first.</summary>
    public IReadOnlyList<BlockedFeature> Blocked =>
        [.. BlockedFeature.Of(BluetoothBlocked, LoginItem?.State).Where(f => f.CanTurnOff || !notNow.Contains(f))];

    readonly HashSet<BlockedFeature> notNow = [];

    /// <summary><i>Not now</i> on a blocked feature: until the next launch; its settings page keeps the fix.</summary>
    public void PutOff(BlockedFeature feature)
    {
        notNow.Add(feature);
        Touch();
    }

    // MARK: notifications

    /// <summary>Asks Windows again what it lets through (<see cref="Notifications"/>): the person may come from its
    /// settings.</summary>
    public virtual void CheckNotifications() { }

    /// <summary>What Windows lets through of Sukrara's notifications; null = this run shows none, or it isn't read yet.
    ///</summary>
    public NotificationState? Notifications
    {
        get;
        set
        {
            if (field == value) return;
            field = value;
            // what came back on leaves the hidden warning, so turning it off again later warns again
            if (value != null) QuietHidden = QuietWarning.Kept(value.Permission.Down, QuietHidden);
            Touch();
        }
    }

    /// <summary>What was off when the person hid the quiet-alerts warning: the panel doesn't warn while only that stays
    /// off.</summary>
    public ValueSet<string> QuietHidden
    {
        get => QuietWarning.Decode(Settings.Value(WindowsSettings.QuietHidden));
        private set
        {
            if (value == QuietHidden) return;
            Settings.Set(QuietWarning.Encode(value), WindowsSettings.QuietHidden);
            Touch();
        }
    }

    /// <summary>The panel's notifications warning: they are off, or turned down in a way the person didn't
    /// hide.</summary>
    public bool ShowsNotificationsWarning => Notifications?.Permission.NeedsAttention(QuietHidden) == true;

    /// <summary><i>Hide warning</i> (for what is off now) and <i>Show warning</i> (Settings › Alerts).</summary>
    public void HideQuietWarning(bool hide) => QuietHidden = hide ? Notifications?.Permission.Down ?? [] : [];

    // MARK: asked or told once

    readonly List<NoticeContent> damaged = [];

    /// <summary>A file the logic keeps was damaged and set aside, in words: the first of those the person hasn't read yet; null
    /// = none.</summary>
    public NoticeContent? Damaged => damaged.FirstOrDefault();

    protected void SayDamaged(NoticeContent what)
    {
        if (!damaged.Contains(what)) damaged.Add(what);
        Touch();
    }

    /// <summary>The person has read <see cref="Damaged"/>: the next one's turn.</summary>
    public void CloseDamaged()
    {
        if (damaged.Count > 0) damaged.RemoveAt(0);
        Touch();
    }

    /// <summary>Nothing the logic keeps reaches the disk, in words; null = all is saved. It goes by itself.</summary>
    public virtual NoticeContent? NotSaving => null;

    /// <summary>Whether that is for want of room.</summary>
    public virtual bool DiskFull => false;

    /// <summary>A pump is linked to her own glucose and <i>Alert sources</i> isn't answered (contracts/alerts/SPEC.md
    /// §2): the panel asks where the alerts should ring.</summary>
    public bool ShowsRingsTip =>
        !Settings.Value(WindowsSettings.AlertRingsTipClosed) && !FollowsSomeoneElse && Alerts?.Settings.Rings.Count == 0
        // one Sukrara can't read rings too, and never links
        && (Pump.Source != null || AlarmPump?.Unread == true);

    /// <summary><i>Not now</i> on it: closed for good (choosing in Settings › Alerts ends it too).</summary>
    public void CloseRingsTip() => Close(WindowsSettings.AlertRingsTipClosed);

    /// <summary>Whether Windows keeps Sukrara's icon behind the ^; null = this run, or this Windows, doesn't say.</summary>
    public HiddenIcon? Icon { get; init; }

    /// <summary>The icon is the only place of the glucose, and it is hidden: nobody sees a number (docs/65 "Out of the ^").
    /// </summary>
    public bool ShowsIconTip =>
        Settings.Value(WindowsSettings.GlucosePlace) == GlucosePlace.IconOnly.RawValue
        && !Settings.Value(WindowsSettings.IconTipClosed) && Icon?.Now == true;

    /// <summary><i>Not now</i> on it: closed for good.</summary>
    public void CloseIconTip() => Close(WindowsSettings.IconTipClosed);

    /// <summary>When Sukrara was first used on this PC (<c>GuideTip.FirstUse</c>); null = not known.</summary>
    public DateTimeOffset? FirstUse { get; init; }

    /// <summary>The panel's card guide tip (#303) shows: a day after the first use, with the card shown, no alert under
    /// way and no other notice in the panel.</summary>
    /// <param name="setupDone">The first-run steps are done.</param>
    public bool ShowsGuideTip(bool setupDone) => GuideTip.Shows(
        new GuideTip.Facts
        {
            FirstUse = FirstUse,
            Closed = Settings.Value(WindowsSettings.GuideTipClosed),
            SetupDone = setupDone,
            Alerting = Alerts?.Ui.Active.Count > 0,
            OtherNotice = ShowsNotificationsWarning || ShowsRingsTip || ShowsIconTip || Blocked.Count > 0 || StopNews != null
                || Alerts?.FailedSteps.Count > 0 || Updates?.Reminder != null || AskFailed || Damaged != null || NotSaving != null
                || SettingsFile is { } file && (file.Unsaved != null || file.Lost != null),
            CardShown = NoDataReason == null,
        }, Now);

    /// <summary><i>See examples</i> or <i>Not now</i> on it: it never shows again.</summary>
    public void CloseGuideTip() => Close(WindowsSettings.GuideTipClosed);

    void Close(SettingSpec<bool> tip)
    {
        Settings.Set(true, tip);
        Touch();
    }
}
