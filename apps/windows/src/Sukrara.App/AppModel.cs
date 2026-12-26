// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>What the windows, the tray icon, the taskbar's glucose and the notifications know of the logic, and all
/// they ask of it (the Mac's AppModel.swift, whose names it keeps). The logic reads the sources, decides the alerts and
/// keeps the history; it can be in this process or in another one, so only plain values cross here, and whatever can
/// fail or take time answers with a task that says how it went. What the person sets is written in
/// <see cref="Settings"/>, never asked for here; the logic hears of it through <see cref="SettingsChanged"/>.
/// <para>What is abstract is the logic's to say. The rest is worked out here from it, the same whoever says it. Used on
/// the UI thread; <see cref="Changed"/> says when to read again.</para></summary>
abstract partial class AppModel : TreatmentActions
{
    static readonly Log log = new("app");

    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");

    protected AppModel(LaunchPlan plan, SettingsStoring settings)
    {
        (Plan, Settings) = (plan, settings);
        // whose settings and which pump is the logic's to say, and it isn't there yet
        ReadSettings(wearer: null, pumpArrows: false);
    }

    public LaunchPlan Plan { get; }
    public SettingsStoring Settings { get; }

    // MARK: start and stop

    /// <summary>Starts reading and alerting. Once.</summary>
    public abstract void Run();

    /// <summary>Stops what <see cref="Run"/> started, saves its state and gives back what would ring without the app.
    ///</summary>
    public abstract Task Stop();

    /// <summary>Windows ends the app as soon as this returns: the person signs out or the PC shuts down. What must be
    /// true afterwards is done in it, waiting for nothing that needs the UI thread.</summary>
    public abstract void SessionEnds();

    /// <summary>The PC goes to sleep; Windows waits a second at most for what this does.</summary>
    public abstract void WillSleep();

    /// <summary>The PC woke: the time moved on and the connections are likely dead. The source is asked before any
    /// alarm about the time asleep.</summary>
    public abstract void DidWake();

    /// <summary>The clock was set, or the time zone or its format changed: everything timed is looked at
    /// again.</summary>
    public abstract void SystemTimeChanged();

    /// <summary>The PC got a way out to the internet, or lost it.</summary>
    public abstract void NetworkChanged(bool online);

    // MARK: changes

    /// <summary>Something here changed: once a turn of the UI thread, however much changed in it. A listener that fails
    /// is logged and the others are still told: no surface can take the alerts down with it.</summary>
    public event Action? Changed;

    bool telling;

    /// <summary>For the logic: something a surface shows changed.</summary>
    protected void Touch()
    {
        if (telling) return;
        telling = true;
        ui.Post(_ =>
        {
            telling = false;
            Tell();
        }, null);
    }

    void Tell()
    {
        foreach (var listener in Changed?.GetInvocationList() ?? [])
        {
            try { ((Action)listener)(); }
            catch (Exception e) { log.Error($"{listener.Method.DeclaringType?.Name} didn't show a change", e); }
        }
    }

    // MARK: the card

    /// <summary>"Now" for the card: it moves at each step of the newest reading's age, so a value greys and strikes on
    /// time.</summary>
    public abstract DateTimeOffset Now { get; }

    /// <summary>What the card shows now: every surface draws from this and nothing else.</summary>
    public abstract CardData CardData { get; }

    /// <summary>The window's and the panel's card: <see cref="CardData"/> with up to 31 days of readings, so the chart
    /// scrolls and zooms.</summary>
    public abstract CardData PanelData { get; }

    /// <summary>The newest reading with its trend; null = none.</summary>
    public abstract Reading? NewestReading { get; }

    /// <summary>The readings held from <paramref name="since"/> on, oldest first, each with its own trend: 90 days back
    /// at most.</summary>
    public abstract ValueList<Reading> Readings(DateTimeOffset since);

    /// <summary>Every stored reading from <paramref name="since"/> on (the export's <i>All time</i>: years, never
    /// held).</summary>
    public abstract Task<ValueList<Reading>> StoredReadings(DateTimeOffset since);

    /// <summary>Counts how often the history changed other than by a new reading (another source, the days before arrived):
    /// the report counts anew.</summary>
    public abstract int HistoryLoads { get; }

    /// <summary>A person opened the panel or the window: a click, a key, the Start menu. Never when Windows or Sukrara itself
    /// brings one to the front: whoever is told so takes it that somebody is looking.</summary>
    public abstract void Opened();

    /// <summary>Why there is no value to show and what can be done, or null while one can be shown. Said also over the
    /// last value when nothing newer can come.</summary>
    public abstract NoDataReason? NoDataReason { get; }

    /// <summary>The follower key can't be read now, and the alerts go on over the wearer's stored readings: the card
    /// stays, under the line that says so.</summary>
    public abstract bool AlertingOnLastData { get; }

    /// <summary>The LibreView maintenance window LibreLinkUp's region has ahead, or is in; null = none, or another
    /// source.</summary>
    public abstract MaintenanceWindow? Maintenance { get; }

    /// <summary><see cref="NoDataReason"/> in the panel's words: the reason in a line, why in a sentence, and the title
    /// of what can be done.</summary>
    public virtual NoDataText? Reason => NoDataReason is { } reason
        ? NoDataText.Of(reason, Now.TimeIntervalSince1970, AlertingOnLastData, LinkName) : null;

    /// <summary>The reason in a line while there is no reading to draw, and in an offline run or with a broken link
    /// also over one; else null: the panel's first line, the tray icon's tooltip and Narrator.</summary>
    public string? NotMonitoringReason =>
        NoDataReason is { } reason
        && (reason is NoDataReason.OfflineBuild or NoDataReason.Broken || NewestReading == null) ? Reason?.Title : null;

    /// <summary>The reason stands in the card's place, not above it: the card stays while the alerts go on over the
    /// last readings.</summary>
    public bool ReasonReplacesCard => NotMonitoringReason != null && !AlertingOnLastData;

    // MARK: the alerts

    /// <summary>The alerts as they are now; null = this run can't alert.</summary>
    public abstract AlertsNow? Alerts { get; }

    /// <summary>Where the logic's notifications are shown; null = this run shows none. The app sets it before
    /// <see cref="Run"/>.</summary>
    public AlertNotifying? Notifier { get; set; }

    /// <summary>Why no data comes when it isn't an error (a LibreView maintenance, another version, whose side is
    /// quiet): the words of <i>No data</i>'s notification; null = nothing known.</summary>
    public abstract AlertText.Why? AlertWhy { get; }

    /// <summary>Mutes, unmutes, reminds less. False = it didn't happen: what was to ring still rings. Asked
    /// before anything alerts, it ends only once it was heard, which may be never.</summary>
    public abstract Task<bool> Perform(AlertAction action);

    /// <summary>The same from a click, whose answer nobody waits for: <see cref="AskFailed"/> says how the last one
    /// went.</summary>
    public void Ask(AlertAction action) => MainActor.Start(async () =>
    {
        var failed = !await Perform(action);
        if (AskFailed == failed) return;
        AskFailed = failed;
        Touch();
    });

    /// <summary>The last <see cref="Ask"/> didn't happen: the alerts are as they were, and the panel says so until one
    /// does.</summary>
    public bool AskFailed { get; private set; }

    /// <summary>Settings › Alerts' <i>Send test alert</i>: a real notification titled "Test". False = it couldn't be
    /// shown.</summary>
    public abstract Task<bool> SendTestAlert(AlertKind kind);

    /// <summary>Has Windows ask the person now whether Sukrara may show important notifications; a run without notifications
    /// asks nothing.</summary>
    public virtual void AskImportantNotifications() { }

    /// <summary>Why <i>Send test alert</i> can't show one in this run; null = it can.</summary>
    public virtual string? NoTestAlert =>
        Alerts == null ? L10n.T("This version can't alert yet")
        : Notifier == null ? L10n.T("This is a trial run with made-up data: it shows no notifications") : null;

    // MARK: the source

    /// <summary>A source is set up that should bring readings now, whether or not it has answered yet: a stop of
    /// Sukrara may have cost an alert.</summary>
    public abstract bool Awaits { get; }

    /// <summary>The glucose and the pump as they arrive now, for Settings › Source.</summary>
    public abstract SourceNow SourceNow { get; }

    /// <summary>How the readings come now; null = nothing says so yet.</summary>
    public abstract PathNow? Path { get; }

    /// <summary><i>Try again</i> on the source in use. False = there was nothing to ask.</summary>
    public abstract Task<bool> RetrySource();

    /// <summary>The glucose shown is someone else's for sure: <i>Alert sources</i> and the unexplained-high checklist
    /// aren't asked here (contracts/alerts/SPEC.md §2, §9).</summary>
    public abstract bool FollowsSomeoneElse { get; }

    /// <summary>This PC keeps the treatment log itself (every source but another Sukrara).</summary>
    public abstract bool OwnLogActive { get; }

    /// <summary>Where the glucose comes from as answered; null = not answered yet, and what is followed is
    /// read.</summary>
    public SourceKind? SourceKind => Core.SourceKind.FromRawValue(Settings.Value(WindowsSettings.SourceKind));

    /// <summary>The source is another Sukrara, or nothing is answered yet. One person, one link: only then does
    /// anything of the link count.</summary>
    public bool FollowsSource => SourceKind is null or Core.SourceKind.Sukrara;

    // MARK: one person, one link

    /// <summary>Whom this PC follows, and how that is going.</summary>
    public abstract LinkState Link { get; }

    /// <summary>The follower key can't be read; it is tried again by itself.</summary>
    public abstract bool KeychainUnreadable { get; }

    /// <summary>Windows doesn't let Sukrara use Bluetooth while someone is followed over it.</summary>
    public abstract bool BluetoothBlocked { get; }

    /// <summary>The wearer's name as the follow gives it; null = none yet.</summary>
    public abstract string? LinkName { get; }

    /// <summary>How this PC appears to the wearer; null = nobody is followed.</summary>
    public abstract Profile? Me { get; }

    /// <summary>Changes that. False = it couldn't be stored; one the wearer hasn't received yet is sent again by
    /// itself.</summary>
    public abstract Task<bool> SetProfile(Profile me);

    /// <summary>The wearer's settings their phone shares; null = nobody is followed, or they haven't arrived.</summary>
    public abstract WearerSettings? Wearer { get; }

    /// <summary>Whether this PC holds readings or treatments received through the link, and its oldest reading: what
    /// the leave question asks about.</summary>
    public abstract (bool Held, DateTimeOffset? Since) LinkHistory { get; }

    /// <summary>Stops following, for good: following again takes a new invite. THE one way out of a link. False = this
    /// PC still follows.</summary>
    /// <param name="keepHistory">What was received stays as that person's kept history; else it is deleted.</param>
    public abstract Task<bool> LeaveLink(bool keepHistory);

    /// <summary>Nobody is followed and nothing is on its way.</summary>
    public bool NeedsFollow => Link is not (LinkState.Following or LinkState.Requested or LinkState.Joining);

    // MARK: treatments

    /// <summary>The treatment log as the Treatments page shows it.</summary>
    public abstract TreatmentsNow TreatmentLog { get; }

    /// <summary>A new entry, a changed one or a deleted one (a tombstone) goes into the log. False = nobody confirmed that it
    /// is in it: not allowed, it couldn't be stored, or the answer never came. Sent again it is the same entry.</summary>
    public abstract Task<bool> Send(Treatment treatment);

    // MARK: the pump

    /// <summary>THE pump hub's state: the pump known to be the shown person's, and its series.</summary>
    public abstract PumpState Pump { get; }

    /// <summary>A pump is used by the person whose glucose shows, or may be, and nothing is heard of it: it may correct highs by
    /// itself, so no surface asks for insulin (contracts/alerts/SPEC.md §2 "Automatic doses"; with data the renderer answers,
    /// <c>StatusBadge</c>).</summary>
    public virtual bool PumpUnheard => false;

    /// <summary>The answer to <i>Is this Ana's pump?</i>. False = it wasn't kept: another account or person is asked
    /// about by now.</summary>
    public abstract Task<bool> AnswerPump(AccountPump asked, bool same);
}
