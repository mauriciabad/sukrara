// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What an update leaves with Windows when Sukrara quits for it (Windows only, docs/66-windows-distribution.md "The
/// notice"): "Sukrara was updated and isn't monitoring your glucose", for <see cref="Ahead"/> later. The new version takes it
/// away only once it watches again (<see cref="Watches"/>). One that doesn't open, hangs or is blocked by Windows can't, and
/// neither can one that opens and gets no glucose: then Windows shows it, with the way back.
/// <para>It has an id of its own, so <see cref="LastWord"/>, which a quit takes away, never touches it. Windows shows it
/// because the app has shown one before: <see cref="LastWord.Opened"/> sees to that.</para></summary>
sealed class UpdateNotice(NotificationPosting center, TimeSource clock, AlertText? text = null)
{
    public const string Id = "app.mauri.sukrara.update-notice";
    public const string MattersId = "app.mauri.sukrara.update-matters";
    /// <summary>With the button that puts the version before back, and without it: this PC has no copy of it.</summary>
    public const string Category = "app.mauri.sukrara.update-notice";
    public const string PageCategory = "app.mauri.sukrara.update-notice.page";

    /// <summary>How long the new version has to watch again (s): a slow PC unpacks, starts it and hears from the source in
    /// this time. The person is without alerts and without a word no longer than this.</summary>
    public const double Ahead = 5 * 60;

    /// <summary>What the button opens: a name Windows knows only while there is a version to go back to
    /// (<c>VersionBefore</c>). It starts the updater, so it needs neither a network nor a Sukrara that opens.</summary>
    public const string BackScheme = "sukrara-before";

    /// <summary>The same where the Microsoft Store updates Sukrara: open it, or go on in the Store.</summary>
    public const string StoreCategory = "app.mauri.sukrara.update-notice.store";
    public const string StorePage = "ms-windows-store://pdp/?ProductId=" + SukraraIDs.StoreID;

    static readonly Log log = new("update");
    readonly AlertText text = text ?? AlertText.Preferred();

    /// <summary>Sukrara quits now for an update. <paramref name="canGoBack"/>: the version that runs is kept on this
    /// PC.</summary>
    public void Leave(bool canGoBack) => Leave(text.UpdateNoticeBody, canGoBack ? Category : PageCategory);

    /// <summary>Sukrara closes now for the Microsoft Store to update it: the person's wish, or Windows'.</summary>
    public void LeaveForTheStore() => Leave(text.UpdateNoticeStoreBody, StoreCategory);

    void Leave(string body, string category) => center.Add(
        new NotificationRequest(
            Id, new(text.UpdateNoticeTitle, body, InterruptionLevel.Alarm)
            {
                Category = category,
                // until it is answered: no other alert comes
                Sound = AlertSound.Alarm,
            },
            At: clock.Now.AddingTimeInterval(Ahead)),
        error => { if (error != null) log.Error($"the notice for an update that doesn't watch isn't scheduled: {error}"); });

    /// <summary>There is a version that cures something that keeps this one from alerting: an ordinary notification, once. A click
    /// opens the panel, where the update waits.</summary>
    /// <param name="version">null = not known which.</param>
    /// <param name="again">After <see cref="MattersLater"/>, in its place: shown, and not heard a second time.</param>
    public void Matters(string? version, bool again = false) =>
        Matters(text.UpdateMattersBody(version), again ? AlertSound.None : AlertSound.System);

    /// <summary>The same while the Microsoft Store may not have that version yet: what to do until then.</summary>
    public void MattersLater() => Matters(text.UpdateMattersLaterBody, AlertSound.System);

    void Matters(string body, AlertSound sound) => center.Add(
        new NotificationRequest(MattersId, new(text.UpdateMattersTitle, body, InterruptionLevel.Active) { Sound = sound }),
        error => { if (error != null) log.Error($"that an update matters isn't shown: {error}"); });

    /// <summary>The version that runs is the one <see cref="Matters"/> spoke of, however it got here.</summary>
    public void Cured() => center.RemoveDelivered(MattersId);

    /// <summary>The new version watches: nothing to tell, also when it was told already.</summary>
    public void Take()
    {
        center.RemoveScheduled(Id);
        center.RemoveDelivered(Id);
    }

    /// <summary>Its buttons, for <see cref="Notifier.Categories"/>. Windows opens them itself.</summary>
    public static IEnumerable<NotificationCategory> Categories(AlertText text)
    {
        var page = new NotificationAction("page", text.UpdateNoticeHelp) { Link = new("https://sukrara.mauri.app/windows/#back") };
        var back = new NotificationAction("back", text.UpdateNoticeBack) { Link = new(BackScheme + ":") };
        // a link, so that Windows starts whichever version is installed by then
        var open = new NotificationAction("open", text.OpenSukrara) { Link = new(SukraraIDs.Link.Panel) };
        var store = new NotificationAction("store", text.UpdateNoticeStore) { Link = new(StorePage) };
        return
        [
            new(Category, [back, page], Dismissal: false), new(PageCategory, [page], Dismissal: false),
            new(StoreCategory, [open, store], Dismissal: false),
        ];
    }

    // MARK: the rules

    /// <summary>What to leave it with; null = nothing to leave it for (<see cref="IsWanted"/>), or nothing to show it.</summary>
    public static UpdateNotice? For(AppModel? model, NotificationPosting? center) =>
        model != null && center != null && IsWanted(model) ? new UpdateNotice(center, new SystemClock()) : null;

    /// <summary>Whether an update has anything to leave a notice for: a source is set up, and this version alerts and may
    /// notify. Without them nobody was being watched here before it either.</summary>
    public static bool IsWanted(AppModel model) => model.Awaits && CanAlert(model);

    /// <summary>Whether this run watches: the source works, or a reading came since it began, and its alerts can be shown. A
    /// window that opened says nothing of that, nor do readings of before.</summary>
    /// <param name="since">When this run began.</param>
    public static bool Watches(AppModel model, DateTimeOffset since) =>
        IsWanted(model) && (model.SourceNow.Glucose == FlowNow.Works || model.NewestReading?.T >= since);

    static bool CanAlert(AppModel model) => model is { Alerts: not null, Notifications.Permission.Off: false };

    /// <summary>Whether an alert is up, or waits to ring again: Sukrara doesn't restart then. Not <i>No data</i>: there is no
    /// glucose to miss, and an update may be what brings it back. The pump's alarms ring once, and are over with it.</summary>
    public static bool AlertIsUp(AppModel model) =>
        model.Alerts?.Ui.Active.Keys.Any(g => g != AlertGroup.NoData) == true;
}
