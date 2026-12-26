// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

// What the surfaces show, worked out from what the logic says and the settings: the same whichever logic runs.
abstract partial class AppModel
{
    // MARK: the settings in use

    public GlucoseUnit Unit { get; private set; }

    /// <summary>The card's settings: this PC's, or the wearer's mirrored ones.</summary>
    public GraphConfig Graph { get; private set; } = new();

    /// <summary>How the glucose on the taskbar looks: this PC's own, never mirrored.</summary>
    public MenubarStyle MenubarStyle { get; private set; } = new();

    /// <summary><i>My infusion sets</i>: this PC's own, never mirrored. Setting it changes what is in use; who changes
    /// the list stores it.</summary>
    public SetConfig SetConfig
    {
        get;
        set
        {
            if (field == value) return;
            field = value;
            Touch();
        }
    } = new();

    /// <summary>The readings come from a pump that sends its own arrow (<c>PumpArrows</c>, #289).</summary>
    public abstract bool PumpArrows { get; }

    int settingsAsked;

    /// <summary>A setting has a new value. Callable from any thread: many written together are taken up once.</summary>
    public void SettingsTouched()
    {
        if (Interlocked.Exchange(ref settingsAsked, 1) == 1) return;
        ui.Post(_ =>
        {
            Volatile.Write(ref settingsAsked, 0);
            SettingsChanged();
        }, null);
    }

    /// <summary>The settings in use changed: a stored one, or what the logic says of them (<see cref="Wearer"/>,
    /// <see cref="PumpArrows"/>).</summary>
    protected virtual void SettingsChanged()
    {
        ReadSettings(Wearer, PumpArrows);
        Touch();
    }

    void ReadSettings(WearerSettings? wearer, bool pumpArrows)
    {
        Unit = Settings.Unit;
        Graph = GraphConfig.Load(Settings, wearer) with { PumpArrows = pumpArrows };
        MenubarStyle = new MenubarStyle(Settings);
        SetConfig = Settings.SetConfig;
    }

    /// <summary>The file the settings are kept in: whether the last change is in it, and whether it was found damaged.
    /// The panel and Settings say it; null = they are only in memory.</summary>
    public FileSettingsStore? SettingsFile => Settings as FileSettingsStore;

    // MARK: the value

    /// <summary>The value, its trend and what stands for it when there is none, as the taskbar shows it.</summary>
    public GlucoseLook Look => GlucoseCard.Face(CardData, Unit, CardSurface.MenubarTitle);

    /// <summary>The value's sentence, the same on every surface (the tooltip, Narrator, reading aloud).</summary>
    public string Spoken => GlucoseCard.AccessibilityLabel(CardData, Unit, CardSurface.MenubarTitle, Graph);

    /// <summary>What the glucose on the taskbar or floating shows, in the person's style.</summary>
    public MenubarTitle MenubarTitle => App.MenubarTitle.Of(
        Look, CardData, Graph, MenubarStyle, Spoken, Alerts?.Ui ?? AlertUIState.Idle, NotMonitoringReason);

    public TrayTitle TrayTitle => App.TrayTitle.Of(Look, CardData, Graph, Spoken, Muted, NotMonitoringReason);

    /// <summary>All alerts or a side's are muted on this PC (not one a treatment keeps quiet).</summary>
    bool Muted => Alerts?.Ui is { } ui
        && (ui.MuteAllUntil != null || ui.Quiets.Any(q => q.Quiet is QuietReason.SideMuted));

    /// <summary>The readings come with a rate of their own; false = there is no arrow of the sensor's to
    /// take.</summary>
    public bool ArrowArrives => TrendRate.Arrives(Readings(Now.AddingTimeInterval(-TrendRate.ArrivesWithin)), Now);

    /// <summary>The panel's line about a LibreView maintenance ahead, from 12 h before it; null = none.</summary>
    public string? MaintenanceAhead => Maintenance is { } w ? App.MaintenanceAhead.Panel(w, Now) : null;

    // MARK: treatments

    /// <summary>Gives the Treatments page the log as it is now.</summary>
    public void Sync(TreatmentsModel page)
    {
        var log = TreatmentLog;
        page.Actions = this;
        page.Pulled = log.Pulled;
        page.FromPump = log.FromPump;
        page.Note = log.TokenOnlyReads ? L10n.T("This token can only read: your treatments stay on this PC") : null;
        page.IsFollowing = FollowsSource && Link.IsFollowing;
        page.Wearer = page.IsFollowing ? LinkName : null;
        page.Sync(log.Entries, log.Deliveries.ToValueMap(d => d.Key, d => d.Value switch
        {
            TreatmentDelivery.Sending => TreatmentDeliveryState.Sending,
            TreatmentDelivery.Sent => TreatmentDeliveryState.Sent,
            TreatmentDelivery.Accepted => TreatmentDeliveryState.Accepted,
            // never taken for one that arrived
            _ => TreatmentDeliveryState.Failed,
        }), log.CanWrite);
    }

    /// <summary>What THE kinds' order is decided from now (<c>KindOrder</c>, Add treatment's focused field): the newest
    /// reading while fresh, the low alert's threshold in force whether or not that alert is on, and the alerts ringing.
    /// A computer reads no pens.</summary>
    public KindFacts KindFacts
    {
        get
        {
            var newest = NewestReading;
            var fresh = newest != null && Now.TimeIntervalSince(newest.T) <= AlertEngine.Freshness;
            var rules = (Alerts?.Settings ?? new AlertSettings()).At(Now, TimeZoneInfo.Local);
            var ringing = Alerts?.Ui.Active.Values.Where(a => a.Quiet == null).Select(a => a.Kind.RawValue) ?? [];
            return new KindFacts(
                fresh ? newest!.Mgdl : null, rules[AlertKind.Low].Threshold, ringing.ToValueSet(),
                Pump: Pump.Source != null);
        }
    }

    // MARK: the pump and the infusion set

    /// <summary><i>I use an insulin pump</i> (<c>source.pump</c>).</summary>
    public bool PumpUser => Settings.UsesPump;

    /// <summary>A pump is attached, or she said she uses one.</summary>
    public bool PumpLinked => PumpUser || Pump.Source != null;

    /// <summary>The pump in use beside her own glucose, what <i>Alert sources</i> is answered about; null = none, or
    /// someone else's glucose.</summary>
    public PumpSystem? AlarmPump => FollowsSomeoneElse ? null
        : PumpSystem.InUse(Settings.Value(WindowsSettings.SourcePump), SourceKind, Pump.Source?.Id);

    /// <summary>The pump logic's settings, the day starting when THE night window ends.</summary>
    public PumpParams PumpParams => Graph.Pump.Params(Alerts?.Settings.Night.To ?? NightSettings.DefaultTo) with
    {
        // her list is this PC's person's: the set someone else wears says its own days
        Sets = FollowsSomeoneElse ? new SetConfig() : SetConfig,
    };

    /// <summary>Her <i>Set changed</i> entries, the site badge's clock.</summary>
    public ValueList<SiteEntry> SiteEntries => [.. TreatmentLog.Entries.Select(SiteEntry.Of).OfType<SiteEntry>()];

    /// <summary>What a set change records now: her sets (or, with none here, the ones the log says) and the one used
    /// last.</summary>
    public SetChoice SetChoice => PumpSets.Choice(PumpParams.Sets, SiteEntries);

    /// <summary>The set she wears at <paramref name="now"/> (epoch s), as the card counts it; null = no change known.
    ///</summary>
    public PumpPart? WornSet(long now) => PumpCard.Site(Pump, now, PumpParams, SiteEntries);

    /// <summary>The person shown uses a pump, so a set change can be logged for them: theirs is linked, or (following)
    /// their log has one from the last month, or (this PC's own source) <i>I use an insulin pump</i> says so.</summary>
    public bool LogsSetChanges
    {
        get
        {
            if (Pump.Source != null) return true;
            if (!FollowsSource) return PumpUser;
            var from = Now.ToUnixTimeSeconds() - 31 * 86_400;
            return SiteEntries.Any(e => !e.Deleted && e.T >= from);
        }
    }

    /// <summary>Her set's badge now, as the card has it (the panel's <i>Log set change</i>); null = no change known.
    ///</summary>
    public PumpPartLine? SetBadge =>
        PumpCard.SitePart(Pump, Now.ToUnixTimeSeconds(), PumpParams, SiteEntries) is { } part
            ? PumpPartLine.Of([part]).FirstOrDefault() : null;
}
