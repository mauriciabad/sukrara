// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What opens windows: the exe's half of the coordinator.</summary>
interface WindowOpening
{
    /// <summary>Opens the window on a page, at a place in it (null = where it was).</summary>
    void Go(PageId page, string? where = null);
    void OpenPanel();
    /// <summary>Shows the small window of a treatment form, or brings it to the front.</summary>
    void Show(AddTreatmentForm form);
    void CloseAddTreatment();
    /// <summary>Shows the follow step: in the setup while that is open or never was walked, else in the settings.</summary>
    void OpenFollow();
}

/// <summary>Connects the windows to the running app (WindowCoordinator.swift): one model per kind of page over the one
/// settings store, fed by <see cref="AppModel"/>. Used on the UI thread.</summary>
sealed class WindowCoordinator
{
    readonly AppModel model;
    readonly WindowOpening windows;

    /// <param name="sound">Whether this PC's sound can be heard.</param>
    /// <param name="pcName">What someone followed sees this PC as until another name is typed; null = its own.</param>
    public WindowCoordinator(
        AppModel model, WindowOpening windows, Func<PcSoundState>? sound = null, string? pcName = null)
    {
        (this.model, this.windows, source) = (model, windows, model.SourceKind);
        Settings = new SettingsModel(
            model.Settings, version: AppBuild.Version, distribution: model.Plan.Distribution, build: AppBuild.Current)
        {
            Following = () => model.Link.IsFollowing,
            ReadsGlucose = () => model.ReadsGlucose,
            CardData = () => model.NewestReading is null ? null : model.CardData,
            NewestReading = () => model.NewestReading,
            PumpArrows = () => model.PumpArrows,
            ArrowArrives = () => model.ArrowArrives,
            PumpState = () => model.Pump,
            PumpParams = () => model.PumpParams,
            FollowsSomeoneElse = () => model.FollowsSomeoneElse,
            Need = window => model.CardData.Slots?.Need(window),
            StoreTrouble = () => SettingsTrouble.Of(model.SettingsFile),
            Notifications = () => model.Notifications,
            Sound = sound ?? (() => PcSoundState.On),
            CheckNotifications = model.CheckNotifications,
            ShowQuietWarning = () => model.HideQuietWarning(false),
        };
        Settings.Alerts.PumpNow = () => model.AlarmPump?.RawValue ?? "";
        Treatments = new TreatmentsModel([], canWrite: false, model)
        {
            // its 31 calendar days (32 × 24 h hold them), never the whole 90 days
            Readings = () => model.Readings(DateTimeOffset.Now.AddDays(-(TreatmentsModel.ShownDays + 1))),
            Unit = () => model.Unit,
            Arrows = () => model.Graph.DrawnArrows,
            Pump = () => model.Pump,
            SetChoice = () => model.SetChoice,
        };
        AddTreatment = new TreatmentWindows(model, Treatments)
        {
            Show = windows.Show,
            CloseWindow = windows.CloseAddTreatment,
            AddSet = () =>
            {
                Sets!.Asked = new InfusionSetModel.Sheet.Add();
                windows.Go(PageId.Settings, SettingsPane.InfusionSet.RawValue);
            },
            OpenPump = () => windows.Go(PageId.Pump),
            OpenLog = () => windows.Go(PageId.Treatments),
        };
        Sets = new InfusionSetModel(model, Treatments, model.Settings)
        {
            LogChange = () => AddTreatment.OpenSetChange(),
            EditChange = t => AddTreatment.OpenSetChange(t),
        };
        Sets.Changed += Settings.Refresh;
        Following = new FollowModel(model, pcName ?? Environment.MachineName);
        Following.Changed += Settings.Refresh;
        Leave = new LeaveLinkModel(model, Settings);
        Leave.Changed += Settings.Refresh;
        Sources = new SourceSettings(model, Settings) { MayRead = kind => Leave.Pick(kind, LeaveOrigin.Settings) };
        Leave.Take = (kind, same) => Sources.Take(kind, same);
        model.Changed += Update;
        Update();
    }

    public SettingsModel Settings { get; }
    public TreatmentsModel Treatments { get; }
    public TreatmentWindows AddTreatment { get; }
    /// <summary>Settings › Infusion set: her sets, and what is asked to open there.</summary>
    public InfusionSetModel Sets { get; }
    /// <summary>Following someone.</summary>
    public FollowModel Following { get; }
    /// <summary>Leaving whoever is followed.</summary>
    public LeaveLinkModel Leave { get; }
    /// <summary>The sources: what is typed, chosen and asked about them.</summary>
    public SourceSettings Sources { get; }

    /// <summary>What an answer to a notification opens or changes here.</summary>
    public void Follow(NotificationResponder answers)
    {
        answers.OpenPanel = windows.OpenPanel;
        answers.UpdateSukrara = () => model.Updates?.CheckNow();
        answers.LogSetChange = () => MainActor.Start(AddTreatment.LogSetChange);
        answers.HighCheckOff = () => Settings.Alerts.Update(s => s with { HighCheck = false });
        answers.AddTreatment = side => AddTreatment.OpenAddTreatment(answering: side.MainKind);
    }

    /// <summary>What the logic says now reaches the windows' models.</summary>
    void Update()
    {
        // one person, one link: nothing of the link while another source is in use
        Settings.Wearer = model.FollowsSource ? model.Wearer : null;
        model.Sync(Treatments);
        BeginLink();
        TakeFirstPump();
        ForgetStaleRings();
        // it says that something changed, which is the settings' refresh too
        Following.Update();
    }

    /// <summary>The source this PC read last, over a restart too.</summary>
    SourceKind? source;

    /// <summary>Another Sukrara became the source, where another one or none was: whose settings these are starts as theirs. At
    /// that moment, not as it was asked: until the wearer allows this PC, what it read goes on with its own settings and
    /// alerts.</summary>
    void BeginLink()
    {
        var before = source;
        source = model.SourceKind;
        if (source == SourceKind.Sukrara && before != SourceKind.Sukrara) Settings.SettingsFrom = SettingsFrom.Wearer;
    }

    /// <summary>A pump of this PC's own source spoke (docs/54 I1, I2): while nobody has said which pump they use, it is the
    /// answer, once (the pump defaults: the treatments' mute lines off). <i>No pump</i> is an answer too.</summary>
    void TakeFirstPump()
    {
        if (model.FollowsSource || model.Settings.Value(WindowsSettings.SourcePump).Length > 0) return;
        if (model.Pump.Source is { } source && PumpSystem.Of(source.Id) is { } spoke) Settings.UsePump(spoke);
    }

    /// <summary><i>Where should your alerts ring?</i> was answered about another pump than the one in use, however that
    /// changed: the answer goes and it is asked again. Not before the logic has its alerts, so a launch never takes an answer
    /// away.</summary>
    void ForgetStaleRings()
    {
        if (model.Alerts is null || Settings.Alerts.Settings is not { Rings.Count: > 0 } s) return;
        if (model.AlarmPump is not { } pump || s.RingsPump != pump.RawValue) Settings.ForgetRings();
    }

    /// <summary>A link opened on this PC (<see cref="AppLink"/>): the widget's quick <i>Add treatment</i>, the panel, or an
    /// invite. One that isn't Sukrara's does nothing.</summary>
    /// <returns>Whether it opened something: an invite can't be used by a version that reads no glucose.</returns>
    public bool Open(string link)
    {
        switch (AppLink.Of(link))
        {
            case AppLink.NewTreatment:
                if (model.TreatmentLog.CanWrite) AddTreatment.OpenAddTreatment();
                else windows.Go(PageId.Treatments);
                return true;
            case AppLink.Panel:
                windows.OpenPanel();
                return true;
            case AppLink.Page { Id: var page }:
                windows.Go(page);
                return true;
            case AppLink.Invite { Link: var invite }:
                if (!model.ReadsGlucose)
                {
                    windows.Go(PageId.Settings, SettingsPane.Source.RawValue);
                    return false;
                }
                // it is looked up and shown: only the person's *Follow* follows
                windows.OpenFollow();
                MainActor.Start(() => Following.Open(invite));
                return true;
            default:
                return false;
        }
    }
}

/// <summary>Where a link opened on this PC goes.</summary>
abstract record AppLink
{
    AppLink() { }

    /// <summary><c>sukrara://treatment/new</c>: the widget's quick Add treatment.</summary>
    public sealed record NewTreatment : AppLink;
    /// <summary><c>sukrara://open</c>: the widget with no data asks for the app.</summary>
    public sealed record Panel : AppLink;
    /// <summary><c>sukrara://treatments</c>…: a page of the window, from the taskbar button's list.</summary>
    public sealed record Page(PageId Id) : AppLink;
    /// <summary>An invite link (<c>https://sukrara.mauri.app/join#…</c>, <c>sukrara:join#…</c> or any other
    /// <c>sukrara:</c> link), checked by the follow step before it reaches the relays.</summary>
    public sealed record Invite(string Link) : AppLink;

    /// <summary>null: not Sukrara's (a web link elsewhere than the invite page).</summary>
    public static AppLink? Of(string link)
    {
        if (!Uri.TryCreate(link, UriKind.Absolute, out var url)) return null;
        if (url.Scheme == SukraraIDs.UrlScheme)
            return (url.Host, url.AbsolutePath) switch
            {
                ("treatment", "/new") => new NewTreatment(),
                ("open", "" or "/") => new Panel(),
                ("treatments", "" or "/") => new Page(PageId.Treatments),
                ("report", "" or "/") => new Page(PageId.Report),
                ("settings", "" or "/") => new Page(PageId.Settings),
                _ => new Invite(link),
            };
        return url.Scheme == Uri.UriSchemeHttps && url.Host == SukraraIDs.Site && url.AbsolutePath == "/join"
            ? new Invite(link) : null;
    }
}

/// <summary>Links that arrive before the windows exist (one that starts the app comes first): they wait, in order, and each
/// opens once the launch is done (#110).</summary>
sealed class LinkInbox
{
    readonly List<string> pending = [];
    bool launched;

    public ValueList<string> Pending => [.. pending];

    /// <summary>The links to open now: Sukrara's among <paramref name="links"/> once launched, none before.</summary>
    public ValueList<string> Receive(params IReadOnlyList<string> links)
    {
        ValueList<string> ours = [.. links.Where(l => AppLink.Of(l) != null)];
        if (launched) return ours;
        pending.AddRange(ours);
        return [];
    }

    /// <summary>The launch is done: the links that waited.</summary>
    public ValueList<string> Launched()
    {
        launched = true;
        ValueList<string> now = [.. pending];
        pending.Clear();
        return now;
    }
}
