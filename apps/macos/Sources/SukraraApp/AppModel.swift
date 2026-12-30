// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare

/// The state every surface of the menu bar app renders, composed of small controllers. One instance, owned by
/// `AppDelegate`. Data comes in through `apply(…)` (the follower runtime); the controllers exist only when the
/// launch plan allows their service (an offline run has no alert controller, no updater, no login item).
@Observable
public final class AppModel {
    public let plan: LaunchPlan
    /// The monitored readings of the last 24 hours, oldest first: the followed wearer's, Juggluco's on this network or
    /// the Nightscout site's.
    private(set) var readings: [Reading] = [] {
        didSet {
            cardReadings = Self.graph(readings, delay: sourceDelay, start: sourceStartEvery)
            panelReadings = Self.graph(chartReadings, delay: sourceDelay, start: sourceStartEvery)
        }
    }
    /// The source's stored history of the last `historySpan` (the store keeps every reading; the views read only this
    /// much), loaded when monitoring starts and again when the panel opens: the panel's chart scrolls through its last
    /// 31 days, every surface's slots are counted over it (`slots`), the Glucose Report reads all of it. The export's
    /// *All time* reads the store itself (`storedReadings`).
    private(set) var history: [Reading] = [] {
        didSet {
            historyVersion += 1
            panelReadings = Self.graph(chartReadings, delay: sourceDelay, start: sourceStartEvery)
        }
    }
    /// Counts the history's loads (a source's stored days read, or dropped): the Glucose Report counts again.
    private(set) var historyLoads = 0
    /// When the stored history of the source in use was read into `history` (it may be empty); nil = not yet.
    @ObservationIgnored private var historyRead: Date?
    /// `readings` and `allReadings` as the card draws them, made once per change: the panel's chart redraws on every
    /// scroll step and must not convert a month of readings each time.
    private var cardReadings: [GraphReading] = []
    private var panelReadings: [GraphReading] = []
    /// Counts the changes of `history`: a trend worked out off the main thread lands only on the history it was for.
    @ObservationIgnored private var historyVersion = 0
    /// Every slot's numbers over `allReadings`, counted on each new reading, history load and card settings change:
    /// the menu bar, panel and widgets show the same rings.
    private(set) var slots: SlotNumbers?
    /// Juggluco on this network (nil when the plan doesn't allow it: dev, fixture and snapshot runs).
    @ObservationIgnored let lan: (any LanSourcing)?
    /// What the Juggluco source last said.
    private(set) var lanSnapshot = LanSnapshot.off
    /// Juggluco's address and secret while it is the source (nil = another source).
    var lanConfig: LanConfig? {
        didSet {
            let wasMonitoring = monitoring
            syncLan()
            countNoData()
            guard monitoring != wasMonitoring else { return }
            // switched off: its readings (and its sensor) leave the card and the alerts at once
            monitoringChanged(from: wasMonitoring)
            applySource()
            feedWidget()
        }
    }
    @ObservationIgnored private var lanSent: LanConfig?
    /// The Nightscout source (nil when the plan doesn't allow it: dev, fixture and snapshot runs).
    @ObservationIgnored let nightscout: (any NightscoutSourcing)?
    /// What the Nightscout source last said.
    private(set) var nightscoutSnapshot = NightscoutSnapshot.off
    /// The site, token and treatments switch while Nightscout is the source (nil otherwise, or no site yet).
    var nightscoutConfig: NightscoutConfig? {
        didSet {
            guard nightscoutConfig != oldValue else { return }
            let wasMonitoring = monitoring
            publishPump()  // another site is another person's pump: gone at once
            followPumpPerson()
            syncNightscout()
            countNoData()
            applyTreatments()
            guard monitoring != wasMonitoring else { return }
            monitoringChanged(from: wasMonitoring)
            applySource()
            feedWidget()
        }
    }
    @ObservationIgnored private var nightscoutSent: NightscoutConfig?
    @ObservationIgnored private var nightscoutTask: Task<Void, Never>?
    /// Every Nightscout snapshot, after the model took its part (the treatment windows).
    @ObservationIgnored var onNightscout: ((NightscoutSnapshot) -> Void)?
    /// The LibreLinkUp source (nil when the plan doesn't allow it: dev, fixture and snapshot runs).
    @ObservationIgnored let libreLinkUp: (any LibreLinkUpSourcing)?
    /// What the LibreLinkUp source last said.
    private(set) var libreLinkUpSnapshot = LibreLinkUpSnapshot.off
    /// Whom LibreLinkUp reads while it is the source (nil otherwise, or no one picked yet).
    var libreLinkUpConfig: LibreLinkUpConfig? {
        didSet {
            guard libreLinkUpConfig != oldValue else { return }
            let wasMonitoring = monitoring
            syncLibreLinkUp()
            countNoData()
            applyTreatments()
            guard monitoring != wasMonitoring else { return }
            monitoringChanged(from: wasMonitoring)
            applySource()
            feedWidget()
        }
    }
    @ObservationIgnored private var libreLinkUpSent: LibreLinkUpConfig?
    @ObservationIgnored private var libreLinkUpTask: Task<Void, Never>?
    /// Every LibreLinkUp snapshot, after the model took its part (Settings › Source, setup's Connect, the treatment
    /// windows).
    @ObservationIgnored var onLibreLinkUp: ((LibreLinkUpSnapshot) -> Void)?
    /// The Dexcom Share source (nil when the plan doesn't allow it: dev, fixture and snapshot runs).
    @ObservationIgnored let dexcomShare: (any DexcomShareSourcing)?
    /// What the Dexcom Share source last said.
    private(set) var dexcomShareSnapshot = DexcomShareSnapshot.off
    /// The Dexcom account read while Dexcom Share is the source (nil otherwise, or none used yet).
    var dexcomShareConfig: DexcomShareConfig? {
        didSet {
            guard dexcomShareConfig != oldValue else { return }
            let wasMonitoring = monitoring
            syncDexcomShare()
            countNoData()
            applyTreatments()
            guard monitoring != wasMonitoring else { return }
            monitoringChanged(from: wasMonitoring)
            applySource()
            feedWidget()
        }
    }
    @ObservationIgnored private var dexcomShareSent: DexcomShareConfig?
    @ObservationIgnored private var dexcomShareTask: Task<Void, Never>?
    /// Every Dexcom Share snapshot, after the model took its part (the treatment windows).
    @ObservationIgnored var onDexcomShare: ((DexcomShareSnapshot) -> Void)?
    /// The MiniMed source's CareLink channel (nil when the plan doesn't allow it: dev, fixture and snapshot runs).
    @ObservationIgnored let careLink: (any CareLinkSourcing)?
    /// What the CareLink channel last said.
    private(set) var careLinkSnapshot = CareLinkSnapshot.off
    /// Whom CareLink reads while MiniMed is the source (nil otherwise).
    var careLinkConfig: CareLinkConfig? {
        didSet {
            guard careLinkConfig != oldValue else { return }
            let wasMonitoring = monitoring
            syncCareLink()
            countNoData()
            applyTreatments()
            guard monitoring != wasMonitoring else { return }
            monitoringChanged(from: wasMonitoring)
            applySource()
            feedWidget()
        }
    }
    @ObservationIgnored private var careLinkSent: CareLinkConfig?
    @ObservationIgnored private var careLinkTask: Task<Void, Never>?
    /// Every CareLink snapshot, after the model took its part (Settings › Source, setup, the treatment windows).
    @ObservationIgnored var onCareLink: ((CareLinkSnapshot) -> Void)?
    /// Every Juggluco snapshot, after the model took its part (the treatment windows).
    @ObservationIgnored var onLan: ((LanSnapshot) -> Void)?
    /// Medtrum EasyView, a pump source (docs/54 I5; nil when the plan doesn't allow it: dev, fixture and snapshot runs).
    @ObservationIgnored let easyView: (any EasyViewSourcing)?
    /// What the EasyView source last said (Settings › Pump's Medtrum EasyView rows).
    private(set) var easyViewSnapshot = EasyViewSnapshot.off
    @ObservationIgnored private var easyViewTask: Task<Void, Never>?
    /// Every EasyView snapshot, after the model took its part (Settings › Pump, the pump defaults on its first data).
    @ObservationIgnored var onEasyView: ((EasyViewSnapshot) -> Void)?
    /// Where the glucose comes from as answered (`source.kind`, docs/44); nil = not answered yet: the Mac reads what it
    /// is set up to read (following someone wins, Juggluco while nobody is followed, as before the question).
    var sourceKind: SourceKind? {
        didSet {
            guard sourceKind != oldValue else { return }
            let wasMonitoring = monitoring
            publishPump()  // the pump that came with the other source leaves at once (`PumpPerson`)
            followPumpPerson()
            if let last = lastSnapshot { apply(last) } else { syncLan() }
            syncFollowsSomeoneElse()
            syncPumpArrows()
            syncNightscout()
            syncLibreLinkUp()
            syncDexcomShare()
            syncCareLink()
            countNoData()
            applyTreatments()
            if monitoring != wasMonitoring {
                // an online source switched off: its readings and sensor leave the card and the alerts at once
                monitoringChanged(from: wasMonitoring)
                applySource()
                feedWidget()
            }
            onNightscout?(nightscoutSnapshot)
            onLibreLinkUp?(libreLinkUpSnapshot)
            onDexcomShare?(dexcomShareSnapshot)
            onCareLink?(careLinkSnapshot)
        }
    }
    /// Whose glucose, each source's wear length and the manual start (Settings › Source's *Sensor*): the sensor life
    /// of a source that doesn't say all of it (`SensorLives`). A change re-applies the sensor at once.
    var sensorLifeSettings = SensorLifeSettings() {
        didSet {
            guard sensorLifeSettings != oldValue else { return }
            applySensor()
            applySensorEnd()
            feedWidget()
        }
    }
    /// The last follower snapshot, applied again when the source changes.
    @ObservationIgnored private var lastSnapshot: FollowerSnapshot?
    @ObservationIgnored private var lanTask: Task<Void, Never>?
    /// Where `history` was loaded from, and whose it is (`shownIdentity` then).
    @ObservationIgnored private var historySource = HistorySource.none
    @ObservationIgnored private var historyIdentity: String?
    /// Where the histories of identities not read now are kept (`SukraraPaths.kept`, `KeptHistory`; nil = none: tests
    /// and snapshots that don't set one).
    @ObservationIgnored let kept: URL?
    /// The kept histories the identity read now continues (a leave with *Keep it*, then this one read), merged, oldest
    /// first: shown before its own readings (`LinkRules.continuing`), counted in the rings, the report and the export.
    @ObservationIgnored private var continued: [Reading] = []
    /// Their treatments (read-only): the chart's marks and the export, never the alert rules.
    @ObservationIgnored private var continuedTreatments: [Treatment] = []
    /// The kept histories they are from; nil = it can't be read now which they are.
    @ObservationIgnored private var continuedIds: [String]? = []
    /// Counts the changes of what is kept or shown (a leave, a continuation bound, another identity read, a delete):
    /// *Also saved on this Mac* reads the kept histories again.
    private(set) var keptRevision = 0
    private(set) var sensor: SensorInfo?
    /// The wearer's live treatments as the chart's marks, oldest first.
    private(set) var marks: [GraphMark] = []
    /// The wearer's live treatments (the CSV export).
    private(set) var treatments: [Treatment] = []
    private(set) var link: LinkState = .notFollowing
    /// The Bluetooth path to the wearer's phone while following (nil = it doesn't run).
    private(set) var nearby: NearbyState?
    /// How the wearer's readings come now: nearby over Bluetooth, the internet, or neither (nil = not following).
    private(set) var linkPath: LinkPath?
    /// Blocked features put off with Not Now (this launch only; the settings pane keeps the fix).
    var notNowBlocked: Set<BlockedFeature> = []
    /// The wearer's readings feed the card and the alert rules: following, or following with the Keychain retrying.
    private var followMonitoring = false
    /// The Keychain won't read the follower key; the runtime retries (and the alerts go on over the stored readings).
    private(set) var keychainUnreadable = false
    /// The wearer's readings are of another version (THE VERSION RULE): which app to update; nil while they match.
    private(set) var followUpdate: FollowerSession.FollowUpdate?
    /// The wearer's newest source status while following (#265, PROTOCOL-v2 "Source status"); nil before the first.
    private(set) var wearerStatus: WearerStatus? {
        didSet { if wearerStatus?.src != oldValue?.src { syncPumpArrows() } }
    }
    /// Sukrara's page in the Mac App Store, in the app's language (the App Store version's *Update…*; the
    /// website's `STORES.appStore`).
    static var appStorePage: URL {
        let es = (L10n.language ?? Bundle.module.preferredLocalizations.first) == "es"
        return URL(string: "https://apps.apple.com/\(es ? "es" : "us")/app/sukrara/id6833533014?mt=12")!
    }

    /// The Keychain retrying while the wearer's stored readings are still alerted on: the panel shows the card under
    /// its line.
    var alertingOnLastData: Bool { keychainUnreadable && followMonitoring }
    /// The wearer's last 24 hours (while `followMonitoring`).
    @ObservationIgnored private var followReadings: [Reading] = []
    /// The wearer's sensor from the follower snapshots.
    @ObservationIgnored private var followSensor: WearerSensor?
    private var wearerName: String?
    /// The follower's first snapshot arrived (whether this Mac follows someone is known).
    @ObservationIgnored private var followerKnown = false
    /// Juggluco's readings feed the card and the alert rules: the source, and reached at least once.
    private var lanMonitoring: Bool { !followMonitoring && lanSent != nil && lanSnapshot.monitoring }
    /// Juggluco on the network is the source: its log (this Mac's own) is the treatment log.
    var lanActive: Bool { !followMonitoring && sourceKind == .lanJuggluco && lanSent != nil }
    /// Nightscout's readings feed the card and the alert rules: the source, and the site answered at least once.
    private var nightscoutMonitoring: Bool { nightscoutRead && nightscoutSnapshot.monitoring }
    /// What the Nightscout source says is the site's read now (just after a change it is still the one before's).
    private var nightscoutRead: Bool {
        nightscoutActive && nightscoutSent.map { NightscoutSite.parse($0.site).host } == nightscoutSnapshot.host
    }
    /// Nightscout is the source with a site: its log is the treatment log, its state the no-data reason.
    var nightscoutActive: Bool { !followMonitoring && nightscoutSent != nil }
    /// LibreLinkUp's readings feed the card and the alert rules: the source, someone picked, and it answered once.
    private var libreLinkUpMonitoring: Bool { libreLinkUpRead && libreLinkUpSnapshot.monitoring }
    /// What the LibreLinkUp source says is about the person picked (just after a change it is still the one before).
    private var libreLinkUpRead: Bool { libreLinkUpActive && libreLinkUpSent?.patient == libreLinkUpSnapshot.patient }
    /// LibreLinkUp is the source with someone to read: its log is the treatment log, its state the no-data reason.
    var libreLinkUpActive: Bool { !followMonitoring && libreLinkUpSent != nil }
    /// LibreLinkUp is the answered source but reads no one yet (signed out, or no one picked): Connect.
    private var libreLinkUpUnset: Bool {
        libreLinkUp != nil && sourceKind == .libreLinkUp && !followMonitoring && libreLinkUpSent == nil
    }
    /// Dexcom Share's readings feed the card and the alert rules: the source, an account used, and it answered once.
    private var dexcomShareMonitoring: Bool { dexcomShareRead && dexcomShareSnapshot.monitoring }
    /// What the Dexcom Share source says is about the account used (just after a change it is still the one before).
    private var dexcomShareRead: Bool { dexcomShareActive && dexcomShareSent?.account == dexcomShareSnapshot.held }
    /// Dexcom Share is the source with an account: its log is the treatment log, its state the no-data reason.
    var dexcomShareActive: Bool { !followMonitoring && dexcomShareSent != nil }
    /// Dexcom Share is the answered source but reads no account yet: sign in.
    private var dexcomShareUnset: Bool {
        dexcomShare != nil && sourceKind == .dexcomShare && !followMonitoring && dexcomShareSent == nil
    }
    /// CareLink's readings feed the card and the alert rules: MiniMed the source, signed in, and it answered once.
    private var careLinkMonitoring: Bool { !followMonitoring && careLinkSent != nil && careLinkSnapshot.monitoring }
    /// MiniMed is the source and CareLink runs: its logs are the treatment log, its state the no-data reason.
    var careLinkActive: Bool { !followMonitoring && careLinkSent != nil && careLinkSnapshot.running }
    /// MiniMed is the answered source but nobody is signed in to CareLink (or no one picked): sign in.
    private var careLinkUnset: Bool {
        careLink != nil && sourceKind == .miniMed && !followMonitoring && !careLinkActive
    }
    /// The source that should bring readings now, and whose: a follow the wearer allowed, or a source of this Mac's own that
    /// is set up, **whether or not it has answered yet**. *No data* counts for it (`countNoData`). Nil: nothing is set
    /// up, or the person signed out: nothing may ring.
    private var awaited: Awaited? {
        switch sourceKind {
        case nil, .sukrara:
            if followMonitoring || followWaits { return Awaited(kind: .sukrara) }
            return followMonitoring ? nil : lanAwaited
        case .lanJuggluco: return lanAwaited
        case .nightscout:
            return nightscoutSent.map { Awaited(kind: .nightscout, who: NightscoutSite.parse($0.site).root) }
        case .libreLinkUp: return libreLinkUpSent.map { Awaited(kind: .libreLinkUp, who: $0.patient) }
        case .dexcomShare: return dexcomShareSent.map { Awaited(kind: .dexcomShare, who: $0.account) }
        case .miniMed:
            // the settings say it is the source: it counts unless its source says that nobody is signed in, also while the
            // account can't be read, or the source hasn't said a word (macOS asking about the Keychain holds it up)
            guard let sent = careLinkSent else { return nil }
            let s = careLinkSnapshot
            let picked = s.role != .carepartner || !s.patient.isEmpty
            // a care partner account with nobody picked reads no one yet
            guard !s.nobody, picked || !sent.patient.isEmpty else { return nil }
            return Awaited(kind: .miniMed, who: s.username.isEmpty || !picked ? nil : "\(s.username)/\(s.patient)")
        }
    }
    private var lanAwaited: Awaited? {
        lanSent.map { _ in Awaited(kind: .lanJuggluco, who: lanSnapshot.person.isEmpty ? nil : lanSnapshot.person) }
    }
    private struct Awaited: Equatable {
        var kind: SourceKind
        /// The person, site or account ("" = the source has only one; nil = this Mac can't tell yet).
        var who: String? = ""
        /// The same on disk, so what the alerts kept is only ever its own (`AlertController.sourceStarted`).
        var id: String? { who.map { KeptHistory.id(kind, $0) } }

        /// Another source, or another person than `before` for sure. Not known yet on one side: `sourceStarted` compares the
        /// one known with whose the alerts' state is.
        func another(than before: Awaited) -> Bool {
            kind != before.kind || (who != nil && before.who != nil && who != before.who)
        }
    }
    /// The follow this Mac had when Sukrara ended, whose key the Keychain won't give yet, with none of its readings left
    /// (none in the last day).
    private var followWaits: Bool {
        followsSource && lastSnapshot?.keychainUnreadable == true && alerts?.resumesSource == true
    }
    /// What `countNoData` last counted for.
    @ObservationIgnored private var counted: Awaited?
    /// `stop` was called: Sukrara is quitting.
    @ObservationIgnored private var stopping = false
    private var monitoring: Bool {
        followMonitoring || lanMonitoring || nightscoutMonitoring || libreLinkUpMonitoring || dexcomShareMonitoring
            || careLinkMonitoring
    }
    /// How an online source's readings come (the panel's badge, with the source's name): over the internet, or none while
    /// offline; nil when none is the source.
    var onlinePath: (path: LinkPath, site: String)? {
        if nightscoutActive, nightscoutSnapshot.outcome != nil {
            return (nightscoutSnapshot.online ? .internet : .offline, "Nightscout")
        }
        if libreLinkUpActive, libreLinkUpSnapshot.outcome != nil {
            return (libreLinkUpSnapshot.online ? .internet : .offline, "LibreLinkUp")
        }
        if dexcomShareActive, dexcomShareSnapshot.outcome != nil {
            return (dexcomShareSnapshot.online ? .internet : .offline, "Dexcom Share")
        }
        if careLinkActive, careLinkSnapshot.outcome != nil {
            return (careLinkSnapshot.online ? .internet : .offline, "CareLink")
        }
        return nil
    }
    /// This Mac keeps the treatment log itself (every source but another Sukrara: Nightscout's site, LibreLinkUp,
    /// Dexcom Share, Juggluco on the network).
    var ownLogActive: Bool {
        nightscoutActive || libreLinkUpActive || dexcomShareActive || careLinkActive || lanActive
    }
    /// The source reads a stream from another Sukrara (or nothing is answered yet: what the Mac follows). One person,
    /// one link: only then does anything of the link count (its readings, settings, name, path, alerts, reasons).
    var followsSource: Bool { sourceKind == nil || sourceKind == .sukrara }
    /// A follow record found behind another source (a Mac updated from before one person, one link) was asked about
    /// (this launch), or an ended one is being left.
    @ObservationIgnored private var behindHandled = false
    /// A live follow found behind another source: Settings › Source asks *Keep following {name}?* (the source in use as
    /// the one picked). A leave is final, so it is never left without the person's answer.
    @ObservationIgnored var onFollowBehind: ((SourceKind) -> Void)?
    var unit: GlucoseUnit = .mgdl
    /// How the status item looks (Settings › General › Menu bar): this Mac's own, never mirrored.
    var menubarStyle = MenubarStyle()
    /// The card's settings (bands, hours…): this Mac's, or the wearer's mirrored ones (`GraphConfig.load`).
    var graph = GraphConfig() {
        didSet {
            // a loaded config: whether the readings are a pump's is the source's, never the settings' (#289)
            if graph.pumpArrows != pumpArrows { graph.pumpArrows = pumpArrows }
            guard graph != oldValue else { return }
            if graph.usedTrend != oldValue.usedTrend { trendChanged() }
            refreshSlots()
        }
    }
    /// *My infusion sets*: this Mac's own, never mirrored (`PumpSets`).
    var setConfig = SetConfig()
    /// *I use an insulin pump* on this Mac (`source.pump`): *Set changed* is offered while it is on or a pump is attached.
    var pumpUser = false {
        didSet { if pumpUser != oldValue { feedHighCheck() } }
    }
    /// The widgets' card settings: the same, with the Widgets place's own time shown and sensor time left.
    var widgetGraph = GraphConfig() {
        didSet {
            if widgetGraph.pumpArrows != pumpArrows { widgetGraph.pumpArrows = pumpArrows }
            if widgetGraph != oldValue { refreshSlots() }
        }
    }
    /// The readings come from a pump that sends its own arrow (`PumpArrows`, #289): MiniMed (CareLink) is the source, or
    /// the followed wearer's source is (its source status). *Same as your pump* goes by it; `graph` and
    /// `widgetGraph` carry it.
    var pumpArrows: Bool {
        PumpArrows.of(miniMed: sourceKind == .miniMed, wearer: followsSource ? wearerStatus?.src : nil)
    }

    /// The source or the followed wearer's source changed: the configs take whether the readings are a pump's.
    private func syncPumpArrows() {
        let p = pumpArrows
        if graph.pumpArrows != p { graph.pumpArrows = p }
        if widgetGraph.pumpArrows != p { widgetGraph.pumpArrows = p }
    }
    /// "Now" for the card: moved by the freshness ticker at each freshness step, so a value greys and strikes on time.
    private(set) var now: Date
    var notificationPermission: NotificationPermission = .allowed
    /// What macOS had turned down when the person hid the quiet-alerts warning (schema `alerts.quietHidden`,
    /// `QuietWarning`): the panel doesn't warn about it while only that stays down.
    var quietHidden: Set<String> = []
    /// Stores a new `quietHidden` (the app's settings store; Settings › Alerts shows it).
    @ObservationIgnored var onQuietHidden: ((Set<String>) -> Void)?

    /// The panel's notifications warning: notifications off, or turned down in a way the person didn't hide.
    var showsNotificationsWarning: Bool { notificationPermission.needsAttention(hidden: quietHidden) }

    /// The panel's one-time *Where should your alerts ring?* tip was closed (schema `alerts.ringsTipClosed`).
    var ringsTipClosed = false
    /// Stores that it was closed (the app's settings store).
    @ObservationIgnored var onRingsTipClosed: (() -> Void)?

    /// A pump is linked to her own glucose and Alert sources isn't answered (contracts/alerts/SPEC.md §2): the panel asks once, with
    /// *Choose…* (Settings › Alerts) and *Not Now* (for good).
    var showsRingsTip: Bool {
        Self.ringsTip(
            offered: SettingsModel.pumpOffered, closed: ringsTipClosed,
            // one Sukrara can't read rings too, and never links
            linked: pump.source != nil || alarmPump?.unread == true,
            rings: followsSomeoneElse ? nil : alerts?.settings.rings)
    }

    /// The glucose this Mac shows is someone else's for sure (contracts/alerts/SPEC.md §2 "Alert sources", §9): a
    /// followed Sukrara's, or a MiniMed read through a care partner's CareLink account. Her *Alert sources* and the
    /// unexplained-high checklist are then not asked or applied here; any other source may be her own (the Mac doesn't
    /// ask whose glucose).
    var followsSomeoneElse: Bool {
        followMonitoring || (sourceKind == .miniMed && careLinkSnapshot.role == .carepartner)
    }

    private func syncFollowsSomeoneElse() {
        alerts?.setFollowsSomeoneElse(followsSomeoneElse)
        checkRings()
    }

    /// The tip's rule: in a build with the pump, not closed, a pump linked, this Mac's alerts with no answer yet.
    static func ringsTip(offered: Bool, closed: Bool, linked: Bool, rings: Set<AlertRinger>?) -> Bool {
        offered && !closed && linked && rings?.isEmpty == true
    }

    /// The pump in use beside her own glucose, what *Alert sources* is answered about; nil = none, or someone else's glucose.
    var alarmPump: PumpSystem? {
        followsSomeoneElse ? nil : PumpSystem.inUse(chosen: pumpChosen, glucose: sourceKind, read: pump.source?.id)
    }

    /// *Where should your alerts ring?* was answered about another pump than the one in use: the answer goes and the panel asks
    /// again (the app's settings). nil until the app has told the model its source, so a launch never takes an answer away.
    @ObservationIgnored var onRingsStale: (() -> Void)? {
        didSet { checkRings() }
    }

    /// However the pump in use changed (chosen, with the source, with whose glucose shows): an answer about another goes.
    private func checkRings() {
        guard let onRingsStale, let s = alerts?.settings, !s.rings.isEmpty else { return }
        guard let pump = alarmPump, s.ringsPump == pump.rawValue else { return onRingsStale() }
    }

    /// *I use an insulin pump* was on in an earlier version and this one doesn't know which pump it was (`AppDelegate`).
    var pumpAsked = false

    /// The panel's *Choose your pump*: an update from before `source.pump`, nobody answered since and no pump shows (one that
    /// does answers by itself).
    var showsPumpTip: Bool {
        SettingsModel.pumpOffered && pumpAsked && pumpChosen.isEmpty && pump.source == nil && !followsSomeoneElse
    }

    /// *Not Now* on the tip: closed for good (choosing in Settings › Alerts ends it too).
    func closeRingsTip() {
        ringsTipClosed = true
        onRingsTipClosed?()
    }

    /// *Hide Warning* (for what is down now) / *Show Warning* (Settings › Alerts).
    func hideQuietWarning(_ hide: Bool) {
        quietHidden = hide ? notificationPermission.down : []
        onQuietHidden?(quietHidden)
    }

    /// What brings Sukrara back after a crash, and the panel's news of it (#321); nil in a run that never does.
    var stops: StopKeeper?

    /// The panel's news of the last stop at `now`, and whether alerts may have been missed: only with a source set up on
    /// this Mac, answered again or not (`awaited`), and an alert on.
    func stopNews(at now: Date) -> (news: StopNews, missed: Bool)? {
        guard let news = stops?.news(at: now) else { return nil }
        let rings = alerts.map { $0.settings.on && $0.settings.rules.values.contains(where: \.on) } ?? false
        return (news, news.isGap && awaited != nil && rings)
    }

    /// The card guide's tip was closed (*See Examples* or *Not Now*; schema `general.guideTipClosed`).
    var guideTipClosed = false
    /// When Sukrara was first used on this Mac (its data folder's creation: `GuideTip.firstUse`); nil = not known.
    var firstUse: Date?
    /// Stores `guideTipClosed` (the app's settings store).
    @ObservationIgnored var onGuideTipClosed: (() -> Void)?

    /// *See Examples* or *Not Now* on the panel's guide tip: it never shows again.
    func closeGuideTip() {
        guideTipClosed = true
        onGuideTipClosed?()
    }

    /// The panel's card guide tip (#303) shows at `now` (`GuideTip.shows`): a day after the first use, with the card
    /// shown, setup done (`setupDone`), no alert under way and no other notice in the panel.
    func showsGuideTip(at now: Date, setupDone: Bool) -> Bool {
        let update = if case .available = updates?.reminder { true } else { false }
        return GuideTip.shows(
            GuideTip.Facts(
                firstUse: firstUse, closed: guideTipClosed, alerting: !(alerts?.ui.active.isEmpty ?? true),
                otherNotice: showsNotificationsWarning || showsPumpTip || showsRingsTip || !blocked.isEmpty
                    || !(alerts?.failedSteps.isEmpty ?? true) || stops?.news(at: now) != nil
                    || update,
                setupDone: setupDone, cardShown: notMonitoringReason == nil && noDataReason == nil), now: now)
    }

    /// The features macOS blocks now (docs/40), without those put off with Not Now: the panel names the first. The
    /// follow's (Bluetooth) only while it is the source.
    var blocked: [BlockedFeature] {
        BlockedFeature.of(
            link: followsSource ? link : .notFollowing, nearby: followsSource ? nearby : nil,
            login: loginItem?.status
        ).filter {
            $0.canTurnOff || !notNowBlocked.contains($0)
        }
    }

    @ObservationIgnored let alerts: AlertController?
    @ObservationIgnored let updates: Updates?
    @ObservationIgnored let loginItem: LoginItem?
    @ObservationIgnored let follower: (any FollowerService)?
    /// The widgets' data (nil when the plan doesn't allow the widget feed: dev and snapshot runs).
    @ObservationIgnored let widget: WidgetFeed?
    /// What the widget was last given counts a trend's minutes, which it goes on counting by itself.
    @ObservationIgnored private var widgetCountsTrend = false
    /// Counts settings changes, so each one reloads the widgets (`feedWidget`).
    @ObservationIgnored private var widgetSettings = 0
    @ObservationIgnored private let clock: any TimeSource
    @ObservationIgnored private var ticker: Task<Void, Never>?
    @ObservationIgnored private var feeds: [Task<Void, Never>] = []
    /// Every follower snapshot, after the model took its part (the windows and the mirrored alert settings).
    @ObservationIgnored var onSnapshot: ((FollowerSnapshot) -> Void)?
    /// Another source or person shows (`shownIdentity`).
    @ObservationIgnored var onPerson: (() -> Void)?
    /// A snapshot of someone followed, before the alerts take it: the rules get the wearer's settings from it.
    @ObservationIgnored var onWearerSettings: ((FollowerSnapshot) -> Void)?

    /// THE pump hub's state (docs/54 A2; contracts/pump/README.md "The hub"): the chosen source's status and series.
    /// Every pump surface reads it, with `pump.now(…)` for the A1 logic at its own moment.
    private(set) var pump = PumpState.none {
        didSet {
            feedHighCheck()
            if pump.source?.id != oldValue.source?.id { checkRings() }
        }
    }
    /// Every attached pump source's feed (`attachPump`); `pump` is its pick.
    @ObservationIgnored private var pumpHub = PumpHub()
    @ObservationIgnored private var pumpTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var pumpTicker: Task<Void, Never>?

    /// The pump stores (`PumpFileStore`): every update kept, the sources attached when the app last ran replayed at
    /// start (`openPump`) and as they attach. nil = nothing stored (tests, snapshots).
    @ObservationIgnored private let pumpStore: (any PumpStoring)?

    /// `source` feeds the pump hub until `detachPump`; attaching the same id again replaces the first. It starts from
    /// its stored rows and stores every update. Sources come from the launch plan only (the debug synthetic pump on a
    /// fixture run today; I1, I2 later): a test or snapshot run attaches none of the person's.
    /// `after`: a task on its stored rows (a change of person taking them out) that runs first.
    /// `from`: the stores its rows are in, when they aren't the shared ones (`careLinkPumpStore`): a person's own, where only
    /// rows are written, never that a source was attached (a history of nobody's would be there from then on).
    func attachPump(
        _ source: any PumpSource, after: Task<Void, Never>? = nil, from ownStore: (any PumpStoring)? = nil
    ) {
        let info = source.info
        let id = info.id
        pumpTasks[id]?.cancel()
        pumpHub.attach(info)
        publishPump()
        let store = ownStore ?? pumpStore
        pumpTasks[id] = Task { [weak self] in
            await after?.value
            if let store {
                if ownStore == nil { try? await store.attach(info) }
                var replay = try? await store.replay(id, now: self?.pumpNow ?? 0)
                // a followed wearer's other pump starts clean, as on their own phone: one source of theirs carries every
                // pump they ever shared, and an older version could share one that wasn't theirs
                if id == PumpPerson.followed, let was = replay?.status?.model, let model = info.model, was != model {
                    try? await store.forget(id)
                    try? await store.attach(info)
                    replay = nil
                }
                guard let model = self, !Task.isCancelled else { return }
                model.pumpHub.seed(info, replay, now: model.pumpNow)
                model.publishPump()
            }
            for await u in source.updates {
                guard let self, !Task.isCancelled else { return }
                self.pumpHub.apply(u, from: id, now: self.pumpNow)
                self.publishPump()
                try? await store?.store(info, u)
            }
        }
        startPumpTicker()
    }

    /// The MiniMed source's pump (docs/54 I2): CareLink's pump data feeds the hub while CareLink runs as the source,
    /// each answer once. Whose pump it is follows whose glucose (`CareLinkState.whose`): each person's rows are in their own
    /// history's folder (`careLinkPumpStore`), so another person only opens other stores, and theirs come back with them.
    @ObservationIgnored private var careLinkPump: AsyncStream<PumpUpdate>.Continuation?
    @ObservationIgnored private var careLinkPumpSeq = 0
    @ObservationIgnored private var careLinkPumpWhose: String?
    /// Every person's pump stores opened in this run, by their history's id: one per file.
    @ObservationIgnored private var careLinkPumpStores: [String: PumpFileStore] = [:]

    /// The pump stores of the person `whose`: `pump/` in their history's folder. nil = nothing stored (tests, snapshots).
    private func careLinkPumpStore(_ whose: String) -> PumpFileStore? {
        guard pumpStore != nil, let kept else { return nil }
        let id = KeptHistory.id(.miniMed, whose)
        if let store = careLinkPumpStores[id] { return store }
        let store = PumpFileStore(
            directory: KeptHistory.folder(id, in: kept)
                .appending(path: PumpFileStore.folderName, directoryHint: .isDirectory), clock: clock)
        careLinkPumpStores[id] = store
        return store
    }

    private func syncCareLinkPump() {
        let snap = careLinkSnapshot
        let whose = snap.whose.isEmpty ? nil : snap.whose
        if let was = careLinkPumpWhose, let whose, was != whose {
            stopCareLinkPump()
            // only a new answer feeds the new person's pump (the snapshot may still hold the one before's)
            careLinkPumpSeq = snap.pumpSeq
        }
        guard careLinkActive, let whose else {
            if careLinkPump != nil { stopCareLinkPump() }
            return
        }
        if careLinkPump == nil {
            let (stream, cont) = AsyncStream.makeStream(of: PumpUpdate.self)
            careLinkPump = cont
            if careLinkPumpWhose == nil || careLinkPumpSeq == 0 {
                careLinkPumpSeq = snap.pumpSeq - (snap.pump == nil ? 0 : 1)
            }
            attachPump(StreamPump(info: CareLinkPumpMap.info, updates: stream), from: careLinkPumpStore(whose))
        }
        careLinkPumpWhose = whose
        if snap.pumpSeq != careLinkPumpSeq, let u = snap.pump {
            careLinkPumpSeq = snap.pumpSeq
            careLinkPump?.yield(u)
        }
    }

    private func stopCareLinkPump() {
        careLinkPump?.finish()
        careLinkPump = nil
        detachPump(CareLinkPumpMap.info.id)
    }

    /// The Medtrum pump (docs/54 I5): EasyView's pump data feeds the hub while a follower account is signed in and its
    /// pump is known to be the person's whose glucose shows (somebody said so: `PumpPerson`), each update once; signing out
    /// detaches it (its rows stay as history). Another account or person is another pump: the rows of the one before stay under
    /// their own id, never shown with this one's, and come back when it is read again (#323: a change of person deletes nothing).
    @ObservationIgnored private var easyViewPump: AsyncStream<PumpUpdate>.Continuation?
    @ObservationIgnored private var easyViewPumpSeq = 0
    /// The feed of the one read before: its last update is stored once it ended, before the next one's rows are read.
    @ObservationIgnored private var easyViewLeaving: Task<Void, Never>?

    /// What the EasyView source said: the pump hub follows it, then Settings › Pump.
    func apply(easyView snapshot: EasyViewSnapshot) {
        let before = easyViewSnapshot.pumpId
        easyViewSnapshot = snapshot
        if snapshot.pumpId != before { whosePumpChanged() } else { syncEasyViewPump() }
        onEasyView?(snapshot)
    }

    /// The pump the account reads (`EasyViewSnapshot.pumpId`: one per account and person) while it is attached.
    @ObservationIgnored private var easyViewPumpId: String?

    private func syncEasyViewPump() {
        let snap = easyViewSnapshot
        let id = snap.pumpId
        if id != easyViewPumpId || id == nil || !PumpPerson.shows(id!, hubGlucose) {
            if easyViewPump != nil {
                easyViewPump?.finish()
                easyViewPump = nil
                if let easyViewPumpId {
                    easyViewLeaving = pumpTasks[easyViewPumpId]
                    detachPump(easyViewPumpId)
                }
            }
            easyViewPumpId = nil
        }
        for other in pumpHub.feeds.keys where leftByEasyView(other) { detachPump(other) }
        guard let id, PumpPerson.shows(id, hubGlucose) else { return }
        if easyViewPump == nil {
            let (stream, cont) = AsyncStream.makeStream(of: PumpUpdate.self)
            easyViewPump = cont
            easyViewPumpId = id
            // only a new answer feeds the hub (the snapshot may hold the one it already had)
            easyViewPumpSeq = snap.pumpSeq - (snap.pump == nil ? 0 : 1)
            var info = EasyViewPumpMap.info
            info.id = id
            attachPump(StreamPump(info: info, updates: stream), after: easyViewLeaving)
        }
        if snap.pumpSeq != easyViewPumpSeq, let u = snap.pump {
            easyViewPumpSeq = snap.pumpSeq
            easyViewPump?.yield(u)
        }
    }

    /// Whether `id` is an EasyView pump that the account doesn't read any more: a run that ended at the change left it
    /// attached, and the stores replay it at the next start.
    private func leftByEasyView(_ id: String) -> Bool {
        guard let read = easyViewSnapshot.pumpId else { return false }
        return PumpPerson.of(id) == .account && id != read
    }

    /// The pump chosen (schema `source.pump`: "" = not answered, `none` = no pump): EasyView's is read only while it is
    /// Medtrum, or nothing is answered (Android `AppPump.medtrum`); another one chosen, or none, takes it away at once.
    var pumpChosen = "" {
        didSet {
            guard pumpChosen != oldValue else { return }
            whosePumpChanged()
            checkRings()
        }
    }

    /// The pump chosen and what was said of one, as `store` has them; an answer given goes back to it.
    func takePump(from store: any SettingsStoring) {
        pumpUser = store.usesPump
        pumpAnswers = store.pumpAnswers
        pumpChosen = store.value(MacSettings.sourcePump)
        onPumpAnswers = { store.pumpAnswers = $0 }
    }

    /// What the pump hub is told: whose glucose shows, with the pump chosen.
    private var hubGlucose: PumpGlucose { pumpGlucose.heeding(pumpChosen) }

    /// What was said of a pump that can't say whose it is (schema `source.pumpWhose`), by its id; `onPumpAnswers` keeps it.
    var pumpAnswers: [String: WhosePump] = [:] {
        didSet { if pumpAnswers != oldValue { whosePumpChanged() } }
    }
    @ObservationIgnored var onPumpAnswers: (([String: WhosePump]) -> Void)?

    /// The answer to a question that was on screen: it holds only while it is still the question. Another account, or
    /// another person's glucose since it was asked, is another question.
    func answerPump(_ asked: AccountPump, same: Bool) {
        guard let now = accountPump, now.id == asked.id, now.shown == asked.shown else { return }
        answerPump(asked.id, same: same)
    }

    /// Somebody said whose pump `id` is: the person's whose glucose shows (`same`) or someone else's, which takes it off the
    /// hub at once (`whosePumpChanged`). Its rows stay under its own id: they are its person's, and are there again once it is
    /// said to be theirs who shows. Nothing is kept of the answer while this Mac can't tell whose glucose it reads.
    func answerPump(_ id: String, same: Bool) {
        guard let shown = pumpGlucose.shown else { return }
        pumpAnswers = PumpPerson.answered(pumpAnswers, id, person: nil, shown: shown, same: same)
        onPumpAnswers?(pumpAnswers)
    }

    /// The person shown, or what was said of a pump, changed: one that isn't theirs leaves before anything else runs, and
    /// EasyView is asked only for a pump this Mac may show.
    private func whosePumpChanged() {
        publishPump()
        syncEasyViewPump()
        let on = easyViewSnapshot.pumpId.map { PumpPerson.shows($0, hubGlucose) } ?? false
        toEasyView { await $0.set(on: on) }
    }

    /// Runs `step` on the EasyView source after every earlier one.
    private func toEasyView(_ step: @escaping @Sendable (any EasyViewSourcing) async -> Void) {
        guard let easyView else { return }
        let previous = easyViewTask
        easyViewTask = Task {
            await previous?.value
            await step(easyView)
        }
    }

    /// *Sign In* to EasyView (Settings › Pump); nil when this run has no EasyView source.
    func connectEasyView(email: String, password: String, server: String) async -> EasyViewConnectResult? {
        guard let easyView else { return nil }
        await easyViewTask?.value
        return await easyView.connect(email: email, password: password, server: server)
    }

    /// Whose pump among the people the account follows.
    func pickEasyView(_ uid: String) { toEasyView { await $0.pick(uid) } }

    /// *Try Again* on the EasyView source.
    func retryEasyView() { toEasyView { await $0.retry() } }

    /// *Sign Out* of EasyView (confirmed): the account goes, the pump leaves the card; its rows stay as history.
    func signOutEasyView() { toEasyView { await $0.signOut() } }

    /// The site's pump the Nightscout source found (docs/54 I1), attached while Nightscout is the source.
    @ObservationIgnored private var nightscoutPump: PumpSourceInfo?

    /// The Nightscout source's pump attaches (or attaches again with the uploader told apart anew) or leaves the hub.
    private func followNightscoutPump(_ info: PumpSourceInfo?) {
        guard info != nightscoutPump else { return }
        // another site (another person's pump) or none: the last one leaves the hub, its rows kept as history
        if let old = nightscoutPump, old.id != info?.id { detachPump(old.id) }
        nightscoutPump = info
        if let info, let nightscout { attachPump(NightscoutPumpSource(info: info, source: nightscout)) }
    }

    /// The sources attached when the app last ran come back from the stores before they speak (the card has its day).
    func openPump() async {
        guard let store = pumpStore, let infos = try? await store.attached() else { return }
        // MiniMed's aren't in these stores: they come with the person's history (`careLinkPumpStore`)
        for info in infos where pumpTasks[info.id] == nil && info.id != CareLinkPumpMap.info.id {
            let replay = try? await store.replay(info.id, now: pumpNow)
            guard pumpTasks[info.id] == nil else { continue }
            // EasyView said whose pump it reads while these rows were read
            guard !leftByEasyView(info.id) else {
                detachPump(info.id)
                continue
            }
            pumpHub.seed(info, replay, now: pumpNow)
        }
        publishPump()
        startPumpTicker()
    }

    /// Re-picks every minute: an old source hands over to a fresh one without a new update.
    private func startPumpTicker() {
        guard pumpTicker == nil else { return }
        pumpTicker = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                guard let self else { return }
                if self.pumpHub.feeds.count > 1 { self.publishPump() }
            }
        }
    }

    /// Source `id` leaves the hub (attached or only replayed): its stored rows stay, it no longer replays at start.
    func detachPump(_ id: String) {
        pumpTasks[id]?.cancel()
        pumpTasks[id] = nil
        pumpHub.detach(id)
        publishPump()
        if let store = pumpStore { Task { try? await store.detach(id) } }
    }

    private var pumpNow: Int64 { Int64(clock.now.timeIntervalSince1970) }

    /// The follow's pump (PROTOCOL-v2 "Pump"): its newest source and update, attached to the hub while the link is the
    /// source (`syncFollowPump`).
    @ObservationIgnored private var followPump: (info: PumpSourceInfo, latest: PumpUpdate)?
    @ObservationIgnored private var followPumpSource: FollowerPumpSource?

    /// One message from the follow's pump: the `sukrara` source attached, fed, detached or forgotten.
    func apply(pump message: FollowerPump) {
        switch message {
        case .source(let info, let u):
            followPump = (info, u)
            followPumpSource = nil
            syncFollowPump()
            syncPumpAlarms()
        case .update(let u):
            if u.status != nil, let info = followPump?.info { followPump = (info, u) }
            followPumpSource?.send(u)
            if u.status != nil { syncPumpAlarms() }
        case .detach:
            followPump = nil
            dropFollowPump()
            // the wearer has no pump any more: what is up goes (SPEC §8)
            if followsSource { alerts?.pumpAlarms(.noPump) }
        case .forget:
            followPump = nil
            let old = pumpTasks[FollowerPumpFeed.sourceId]
            dropFollowPump()
            alerts?.setPumpFollowing(false)
            // another person's pump: the followed one's rows go before the next one's replay (Android's
            // `PumpHubImpl.forget`); the other sources' are their own people's
            dropFollowRows(after: old)
        }
    }

    /// SPEC §8: the wearer's pump alarms ring here only while this Mac follows a Sukrara (the link is the source and
    /// following); the newest pump event's open alarms feed them.
    private func syncPumpAlarms() {
        // only once the follow's state is known: a pump event before the first snapshot never ends what was up
        guard let alerts, followerKnown else { return }
        alerts.setPumpFollowing(followMonitoring)
        if let pump = followPump, let now = PumpAlarmsNow.of(pump.latest, info: pump.info) { alerts.pumpAlarms(now) }
    }

    /// The follow's pump source is in the hub exactly while the link is the source and the wearer has a pump.
    private func syncFollowPump() {
        guard followsSource, let pump = followPump else { return dropFollowPump() }
        guard followPumpSource == nil else { return }
        let source = FollowerPumpSource(info: pump.info)
        followPumpSource = source
        attachPump(source, after: followDrop)
        source.send(pump.latest)
    }

    /// The followed wearer's rows being taken out of the stores: the source attached next replays after it.
    @ObservationIgnored private var followDrop: Task<Void, Never>?

    private func dropFollowRows(after old: Task<Void, Never>?) {
        guard let store = pumpStore else { return }
        let before = followDrop
        followDrop = Task {
            await before?.value
            await old?.value
            try? await store.forget(FollowerPumpFeed.sourceId)
        }
    }

    private func dropFollowPump() {
        // also a follow's source only replayed at start (`openPump`): no follow, or not the source, no wearer's pump
        let id = FollowerPumpFeed.sourceId
        guard followPumpSource != nil || pumpTasks[id] != nil || pumpHub.feeds[id] != nil else { return }
        followPumpSource?.finish()
        followPumpSource = nil
        detachPump(id)
    }

    #if DEBUG
        /// Snapshots: the pump hub holds `u` from `info` at once (no task, no store).
        func showPump(_ info: PumpSourceInfo, _ u: PumpUpdate) {
            pumpHub.attach(info)
            pumpHub.seed(info, u, now: pumpNow)
            publishPump()
        }
    #endif

    /// Whose glucose shows and where from, for THE rule of whose pump shows (`PumpPerson`): the Mac doesn't ask whose, so
    /// the pump that comes with the glucose is known to be that person's, and another one once somebody says it is.
    var pumpGlucose: PumpGlucose {
        let kind = sourceKind ?? .sukrara
        var g = PumpGlucose(source: kind, shown: shownPerson(kind), answers: pumpAnswers)
        if kind == .nightscout, let site = nightscoutConfig?.site {
            g.site = NightscoutPump.sourceId(root: NightscoutSite.parse(site).root)
        }
        return g
    }

    /// The person `kind` reads now, by the source's own id (`KeptHistory.id`). nil = nobody yet, or this Mac can't tell:
    /// Juggluco on the network is whichever phone answers, and an address says nothing of whose it is.
    private func shownPerson(_ kind: SourceKind) -> String? {
        switch kind {
        case .sukrara: identity(of: .follow)
        case .libreLinkUp: identity(of: .libreLinkUp)
        case .dexcomShare: identity(of: .dexcomShare)
        case .miniMed: identity(of: .careLink)
        case .nightscout: nightscoutConfig.map { Self.nightscoutIdentity($0.site) }
        case .lanJuggluco: nil
        }
    }

    /// The pump EasyView's account reads, beside the person shown now; nil = not signed in, or nobody picked yet.
    var accountPump: AccountPump? {
        guard let id = easyViewSnapshot.pumpId else { return nil }
        let g = pumpGlucose
        return AccountPump(
            id: id, follows: easyViewSnapshot.name.isEmpty ? nil : easyViewSnapshot.name, shown: g.shown,
            shownName: shownName, site: shownSite, said: PumpPerson.said(id, g))
    }

    /// The name of the person shown, as their source says it.
    private var shownName: String? {
        let name: String? =
            switch runningKind {
            case .sukrara: linkName
            case .libreLinkUp: libreLinkUpSnapshot.name
            case .miniMed: careLinkSnapshot.name
            case .nightscout, .lanJuggluco, .dexcomShare, nil: nil
            }
        return name?.isEmpty == false ? name : nil
    }

    /// What an assistant's answer is made from now (`AssistantAnswer`). Its age counts to this moment: `now` moves only when
    /// what the card draws changes.
    var assistantFacts: AssistantFacts {
        var card = cardData
        card.now = clock.now.timeIntervalSince1970
        let night = alerts?.settings.night
        return AssistantFacts(
            whose: glucoseWhose, ready: monitoring && historyRead != nil, card: card, readings: allReadings,
            treatments: treatments, log: treatmentsFrom, config: graph, unit: unit,
            night: (night?.from ?? NightSettings.defaultFrom, night?.to ?? NightSettings.defaultTo),
            automaticInsulin: pump.source != nil || pumpUnheard,
            reason: cardReason.map {
                NoDataText.told($0, now: now.timeIntervalSince1970, lastData: alertingOnLastData, wearer: linkName)
            },
            clockBehind: sourceTrouble?.isClock == true,
            readingsUnread: lacks(.readings))
    }

    /// Whether the source brings what the person logs elsewhere (`applyTreatments`), so that an assistant isn't told that
    /// nothing was logged when this Mac can't know.
    private var treatmentsFrom: AssistantFacts.Log {
        // what this Mac logged is in a file it can't read now (#426)
        if lacks(.log) { return .unread }
        switch runningKind {
        case .sukrara: return .arrives(read: lastSnapshot?.treatmentsRead == true)
        case nil: return .arrives(read: true)
        case .miniMed:
            return Self.careLinkLog(
                careLinkSnapshot.treatmentsRead, newest: careLinkSnapshot.readings.last?.t, now: clock.now)
        case .libreLinkUp, .dexcomShare, .lanJuggluco: return .here
        case .nightscout:
            guard nightscoutConfig?.treatments == true else { return .here }
            let read = nightscoutSnapshot.treatmentsRead
            return .site(read.map { $0.lowerBound.timeIntervalSince1970...$0.upperBound.timeIntervalSince1970 })
        }
    }

    /// MiniMed's: from when its answers speak for the treatments (`spoken`, to 5 min after CareLink last heard of the pump). A reading after
    /// its end came with an answer that spoke for none, the second in a row: what was given since isn't known.
    static func careLinkLog(_ spoken: ClosedRange<Date>?, newest: Date?, now: Date) -> AssistantFacts.Log {
        guard let spoken else { return .arrives(from: now.timeIntervalSince1970, read: true) }
        return .arrives(
            from: spoken.lowerBound.timeIntervalSince1970, read: newest.map { $0 <= spoken.upperBound } ?? true)
    }

    /// Whether some of the history shown is in a file that can't be read now.
    private func lacks(_ part: UnreadFiles.Part) -> Bool {
        continuedIds == nil || UnreadFiles.shared.lacks(part, in: historyFolders, now: clock.now)
    }

    /// Where the history shown is kept: its own folder and those it goes on from.
    private var historyFolders: [URL] {
        var folders: [URL] = []
        if runningKind == .sukrara || runningKind == nil { folders.append(plan.data.paths.appSupport) }
        if let kept, let id = shownIdentity {
            folders += ([id] + (continuedIds ?? [])).map { KeptHistory.folder($0, in: kept) }
        }
        return folders
    }

    /// Whose glucose an assistant is told it is: the person their source names, else the source (the Mac doesn't ask whose).
    /// Never a site's address: whoever has it may read the site.
    var glucoseWhose: AssistantFacts.Whose? {
        if let name = shownName { return .person(name) }
        guard let kind = runningKind else { return nil }
        return .source(LeaveLinkModel.sourceName(kind))
    }

    private var shownSite: String? {
        guard sourceKind == .nightscout, let site = nightscoutConfig?.site else { return nil }
        return NightscoutSite.parse(site).host
    }

    /// What this Mac reads: the answer, else whom it follows; nil = nothing.
    private var runningKind: SourceKind? { sourceKind ?? (link == .notFollowing ? nil : .sukrara) }

    /// The glucose and the pump as they arrive now, for Settings › Source (`SourceNow`: the hubs' answers, never a choice).
    var sourceNow: SourceNow {
        let kind = runningKind
        let at = clock.now
        var n = SourceNow(kind: kind, name: shownName, site: shownSite, pumpState: pump, account: accountPump)
        n.pump = .inUse(chosen: pumpChosen, glucose: kind, read: pump.source?.id)
        func online(_ readings: [Reading], _ health: SourceHealth.State) {
            n.latest = readings.last?.t
            n.glucose = SourceNow.glucose(health: health, hasReadings: !readings.isEmpty)
        }
        switch kind {
        case nil: break
        case .nightscout:
            online(
                nightscoutSnapshot.readings, nightscoutConfig == nil ? .connecting : nightscoutSnapshot.health(at: at))
        case .libreLinkUp: online(libreLinkUpSnapshot.readings, libreLinkUpSnapshot.health(at: at))
        case .dexcomShare: online(dexcomShareSnapshot.readings, dexcomShareHealth)
        case .miniMed: online(careLinkSnapshot.readings, careLinkSnapshot.health(at: at))
        case .lanJuggluco:
            let newest = lanSnapshot.readings.last?.t
            let state: SourceHealth.State =
                switch lanSnapshot.state {
                case .off, .looking: newest == nil ? .connecting : .noNewReadings
                case .connected: Self.silent(newest, at) ? .noNewReadings : .live
                case .another: .actionNeeded
                case .notFound, .unreachable, .unauthorized, .refused, .localNetworkDenied: .unreachable
                }
            online(lanSnapshot.readings, state)
        case .sukrara:
            let newest = followMonitoring ? newestReading?.t : nil
            n.latest = newest
            n.otherSource = wearerStatus.flatMap { FlowSource(rawValue: $0.src) }
            if case .following = link {
                n.glucose = newest == nil ? .waiting : Self.silent(newest, at) ? .broken : .works
                // the phone is heard, and its own source gives nothing: that is what stopped
                if n.glucose != .works, case .source(let s, _) = wearerQuiet, s.problem { n.otherStopped = true }
            }
        }
        return n
    }

    /// Nothing new for so long that something is wrong (`SourceHealth.silentAfter`).
    private static func silent(_ newest: Date?, _ now: Date) -> Bool {
        newest.map { now.timeIntervalSince($0) > SourceHealth.silentAfter } ?? true
    }

    /// The last person `whosePumpChanged` ran for.
    @ObservationIgnored private var pumpShown: String?

    /// Run first by everything that may change whose glucose shows (`apply`): the person before's pump leaves with them.
    private func followPumpPerson() {
        let shown = pumpGlucose.shown
        guard shown != pumpShown else { return }
        pumpShown = shown
        whosePumpChanged()
    }

    private func publishPump() {
        #if DEBUG
            let madeUp: Set<String> = [SyntheticPump.id]
        #else
            let madeUp: Set<String> = []
        #endif
        let s = pumpHub.state(pumpNow, glucose: hubGlucose, madeUp: madeUp)
        guard s != pump else { return }
        pump = s
        // the widget draws the pump card too (docs/54 G7): its snapshot follows the hub; the reload policy decides
        feedWidget()
    }

    init(
        plan: LaunchPlan, clock: any TimeSource = SystemClock(), alerts: AlertController? = nil,
        updates: Updates? = nil, loginItem: LoginItem? = nil, follower: (any FollowerService)? = nil,
        widget: WidgetFeed? = nil, lan: (any LanSourcing)? = nil, nightscout: (any NightscoutSourcing)? = nil,
        libreLinkUp: (any LibreLinkUpSourcing)? = nil, dexcomShare: (any DexcomShareSourcing)? = nil,
        careLink: (any CareLinkSourcing)? = nil, easyView: (any EasyViewSourcing)? = nil, kept: URL? = nil,
        pumpStore: (any PumpStoring)? = nil
    ) {
        self.plan = plan
        self.pumpStore = pumpStore
        self.kept = kept
        self.clock = clock
        self.alerts = alerts
        self.updates = updates
        self.loginItem = loginItem
        self.follower = follower
        self.widget = widget
        self.lan = lan
        self.nightscout = nightscout
        self.libreLinkUp = libreLinkUp
        self.dexcomShare = dexcomShare
        self.careLink = careLink
        self.easyView = easyView
        now = clock.now
        alerts?.setWhy { [weak self] in self?.alertWhy }
        alerts?.onUIChange = { [weak self] in
            self?.feedWidget()
            self?.restartTicker()  // a mute started or ended: its countdown ticks in the tooltip
        }
    }

    /// Starts the follower runtime and feeds its snapshots and the wearer's alerts into the model and the alert rules.
    func run() {
        guard feeds.isEmpty else { return }
        Task { await openPump() }
        if let lan {
            feeds.append(
                Task { [weak self] in
                    for await snapshot in await lan.snapshots() { self?.apply(lan: snapshot) }
                })
        }
        if let nightscout {
            feeds.append(
                Task { [weak self] in
                    for await snapshot in await nightscout.snapshots() { self?.apply(nightscout: snapshot) }
                })
        }
        if let libreLinkUp {
            feeds.append(
                Task { [weak self] in
                    for await snapshot in await libreLinkUp.snapshots() { self?.apply(libreLinkUp: snapshot) }
                })
        }
        if let dexcomShare {
            feeds.append(
                Task { [weak self] in
                    for await snapshot in await dexcomShare.snapshots() { self?.apply(dexcomShare: snapshot) }
                })
        }
        if let careLink {
            feeds.append(
                Task { [weak self] in
                    for await snapshot in await careLink.snapshots() { self?.apply(careLink: snapshot) }
                })
        }
        if let easyView {
            // EasyView is asked only for a pump this Mac may show (`whosePumpChanged`); until then the account alone
            feeds.append(
                Task { [weak self] in
                    for await snapshot in await easyView.snapshots() { self?.apply(easyView: snapshot) }
                })
        }
        guard let follower else { return }
        feeds.append(
            Task { [weak self] in
                for await snapshot in await follower.snapshots() { self?.apply(snapshot) }
            })
        feeds.append(
            Task { [weak self] in
                for await message in await follower.pump() { self?.apply(pump: message) }
            })
        feeds.append(
            Task { [weak self] in
                // the wearer's alerts only while the link is the source (link.json `after`: alerts, escalation)
                for await alert in await follower.alerts() where self?.followsSource == true {
                    self?.alerts?.wearerAlert(alert)
                }
            })
        Task { await follower.start() }
    }

    /// One follower snapshot: the link, readings, sensor and treatments, and whether the wearer's alerts are mirrored.
    func apply(_ snapshot: FollowerSnapshot) {
        let wasMonitoring = monitoring
        lastSnapshot = snapshot
        followPumpPerson()
        link = snapshot.link
        keychainUnreadable = followsSource && snapshot.keychainUnreadable
        followUpdate = followsSource ? snapshot.update : nil
        wearerStatus = followsSource ? snapshot.wearerStatus : nil
        // the follow's path and Bluetooth only while it is the source (Appendix G finding 1)
        nearby = followsSource ? snapshot.nearby : nil
        linkPath = followsSource ? LinkPath.of(snapshot) : nil
        // an unreadable Keychain (retrying) still follows the wearer: keep alerting on their readings, no-data included
        // Juggluco chosen as the source: the follow stays (switching back needs no new invite) but isn't read
        followMonitoring =
            followsSource && (link.isFollowing || (snapshot.keychainUnreadable && !snapshot.readings.isEmpty))
        followReadings = followMonitoring ? snapshot.readings : []
        followSensor = snapshot.sensor
        wearerName = followsSource ? Profile.shownName(snapshot.wearer?.name) : nil
        followerKnown = true
        leaveBehindIfNeeded(snapshot)
        syncLan()
        syncNightscout()
        syncLibreLinkUp()
        syncDexcomShare()
        syncCareLink()
        syncFollowPump()
        syncPumpAlarms()
        monitoringChanged(from: wasMonitoring)
        // what a Mute held back may ring as soon as this Mac mirrors (#395), so first whose glucose it is (their boluses ask nobody
        // here about a set, SPEC §9), their settings, and their log: a treatment quiets it
        syncFollowsSomeoneElse()
        if followMonitoring { onWearerSettings?(snapshot) }
        if followsSource { tellAlerts(snapshot.treatments.filter { !$0.del }) }
        if let alerts { alerts.setMirroring(followMonitoring && alerts.settings.source == .wearer) }
        applyTreatments()
        // only a followed wearer's (or, not following, Juggluco's) readings are shown or alerted on
        applySource()
        // dropped out (the wearer stopped sharing, the follow broke): say so even with the panel shut; the person's
        // own Stop following needs no note
        if wasMonitoring && !monitoring {
            if case .notFollowing = link {
                alerts?.monitoringStopped(nil)
            } else if let reason = notMonitoringReason {
                alerts?.monitoringStopped(reason)
            }
        }
        onSnapshot?(snapshot)  // first: it loads the wearer's mirrored card settings the widget draws with
        feedWidget()
    }

    // MARK: one person, one link

    /// Leaves the link: THE one place this Mac stops following (the leave sheet's *Stop Following*, a request
    /// withdrawn, a follow left behind another source). `keepHistory`: the readings and treatments received stay as
    /// the wearer's kept history (`KeptHistory`), else they go with the rest; `continues`: the next identity read
    /// continues it (the leave sheet's *Keep it*: "for when it reads the same person"). The runtime's
    /// `unfollow(keepHistory:)` tells the wearer (PROTOCOL-v2 `leave`).
    func leaveLink(keepHistory: Bool, continues: Bool = true) async {
        let identity = lastSnapshot?.identity
        await follower?.unfollow(keepHistory: keepHistory)
        if keepHistory, continues, let identity, let kept {
            KeptHistory.awaitNext(KeptHistory.id(.sukrara, identity), in: kept)
        }
        keptRevision += 1
    }

    /// Whose history is shown (`KeptHistory.id`): the followed wearer, the LibreLinkUp person, the Dexcom account, the Nightscout
    /// site or Juggluco on the network (one identity); nil while nothing is read.
    var shownIdentity: String? { identity(of: historySource) }

    static func nightscoutIdentity(_ site: String) -> String {
        KeptHistory.id(.nightscout, NightscoutSite.parse(site).root)
    }

    private func identity(of source: HistorySource) -> String? {
        switch source {
        case .follow: lastSnapshot?.identity.map { KeptHistory.id(.sukrara, $0) }
        case .libreLinkUp:
            libreLinkUpSnapshot.patient.isEmpty ? nil : KeptHistory.id(.libreLinkUp, libreLinkUpSnapshot.patient)
        case .dexcomShare:
            dexcomShareSnapshot.held.isEmpty ? nil : KeptHistory.id(.dexcomShare, dexcomShareSnapshot.held)
        case .careLink:
            careLinkSnapshot.whose.isEmpty ? nil : KeptHistory.id(.miniMed, careLinkSnapshot.whose)
        case .nightscout: nightscoutSent.map { Self.nightscoutIdentity($0.site) }
        case .lan: KeptHistory.id(.lanJuggluco, lanSnapshot.person.isEmpty ? LanPeople.first : lanSnapshot.person)
        case .none: nil
        }
    }

    /// The histories in use: the one shown, and the one the settings say is read, whatever its source says at this moment
    /// (it may not have answered yet, or be down for days).
    private var inUse: Set<String> {
        let read: String? =
            switch sourceKind {
            case .libreLinkUp: libreLinkUpConfig.map { KeptHistory.id(.libreLinkUp, $0.patient) }
            case .dexcomShare: dexcomShareConfig.map { KeptHistory.id(.dexcomShare, $0.account) }
            case .nightscout: nightscoutConfig.map { Self.nightscoutIdentity($0.site) }
            case .miniMed: careLinkConfig == nil || careLinkSnapshot.nobody ? nil : identity(of: .careLink)
            case .lanJuggluco: identity(of: .lan)
            case .sukrara, nil: identity(of: .follow)
            }
        return Set([shownIdentity, read].compactMap { $0 })
    }

    /// MiniMed is the source and whose glucose it reads isn't known yet (the account can't be read, or its source hasn't
    /// spoken): any of its histories may be the one in use.
    private var careLinkUnknown: Bool {
        let s = careLinkSnapshot
        return sourceKind == .miniMed && careLinkConfig != nil && s.whose.isEmpty && s.role == nil && !s.nobody
    }

    /// The kept histories not in use (Settings › Source's *Also saved on this Mac* leaves out those a sign-in listed there
    /// stands for), newest first.
    func keptNotShown() -> [KeptHistory.Info] {
        _ = keptRevision
        guard let kept else { return [] }
        let all = KeptHistory.notShown(with: inUse, in: kept)
        return careLinkUnknown ? all.filter { $0.kind != .miniMed } : all
    }

    /// Settings › Source's *Delete* on a kept history (confirmed there). Never one in use: it may have become that while the
    /// question was open.
    func deleteKept(_ id: String) {
        guard let kept, keptNotShown().contains(where: { $0.id == id }) else { return }
        KeptHistory.delete(id, in: kept)
        // the pump stores stay the ones of their files, emptied
        if let store = careLinkPumpStores[id] { Task { try? await store.removeAll() } }
        keptRevision += 1
        // nor in their sources' memory: one read again starts with nothing
        toLibreLinkUp { await $0.deleted(id) }
        toDexcomShare { await $0.deleted(id) }
        toCareLink { await $0.deleted(id) }
        toNightscout { await $0.deleted(id) }
        toLan { await $0.deleted(id) }
    }

    /// A follow record found behind another source (a Mac updated in the old state: one person, one link says it
    /// can't exist; link.json `behind`). A live one (following, or waiting for the wearer) is asked about once per launch, as picking that
    /// source while following asks (*Keep following {name}?*: *Keep Following* makes the link the source again, *Stop
    /// Following…* the leave questions, the source in use staying): a leave is final and tells the wearer, so it never
    /// happens without the person's answer. One that ended (removed, declined, an invite used or expired, broken) has
    /// no one to keep following: it is left at once, its history kept apart (it continues nothing: the source in use may
    /// read someone else), the settings untouched.
    private func leaveBehindIfNeeded(_ snapshot: FollowerSnapshot) {
        guard !followsSource, !behindHandled, let kind = sourceKind else { return }
        switch LinkRules.behind(linked: linkState) {
        case nil: return
        case .keepFollowing:
            behindHandled = true
            AppLog.app.info("a follow kept behind another source: asking")
            onFollowBehind?(kind)
        case .leave:
            behindHandled = true
            AppLog.app.info("an ended follow kept behind another source: leaving it (history kept)")
            Task { [weak self] in await self?.leaveLink(keepHistory: true, continues: false) }
        }
    }

    /// The link's state as picking a source asks it (`LinkRules.pickAsks`): a follow that runs or waits, one that ended,
    /// or none.
    var linkState: LinkRules.State {
        switch link {
        case .notFollowing: .none
        case .joining, .requested, .following: .active
        case .declined, .inviteUsed, .inviteExpired, .revoked, .broken: .ended
        }
    }

    /// Whether this Mac holds readings or treatments received through the link (the leave sheet asks keep / delete),
    /// and its oldest reading.
    var linkHistory: (held: Bool, since: Date?) {
        let readings = historySource == .follow && !history.isEmpty ? history : (lastSnapshot?.readings ?? [])
        let held = !readings.isEmpty || !(lastSnapshot?.treatments.isEmpty ?? true)
        return (held, readings.first?.t)
    }

    /// The wearer's name as the follow gives it (nil = none yet).
    var linkName: String? { Profile.shownName(lastSnapshot?.wearer?.name) ?? FollowerAdapter.wearerName(link) }

    /// What the Juggluco source said: its readings feed the card and the alerts while it is the source, this Mac's
    /// treatment log the marks, the quiets and the export.
    func apply(lan snapshot: LanSnapshot) {
        let wasMonitoring = monitoring
        // a read-back of Juggluco's history just ended (#299): the history is read again for the metrics and the report
        let readBack = lanSnapshot.bringingBackTo != nil && snapshot.bringingBackTo == nil
        let wasConnected = lanConnected
        lanSnapshot = snapshot
        if wasConnected, !lanConnected { lanLeft = clock.now }
        monitoringChanged(from: wasMonitoring)
        onLan?(snapshot)
        guard !followMonitoring else { return }
        applyTreatments()
        applySource()
        feedWidget()
        if readBack { loadHistory() }
    }

    /// What the Nightscout source said: its readings feed the card and the alerts while it is the source, its
    /// treatment log the marks, the quiets and the export.
    func apply(nightscout snapshot: NightscoutSnapshot) {
        let wasMonitoring = monitoring
        // a history read-back just ended (#299): the 90 days are read again for the metrics, the graph and the report
        let readBack = nightscoutSnapshot.bringingBackTo != nil && snapshot.bringingBackTo == nil
        nightscoutSnapshot = snapshot
        monitoringChanged(from: wasMonitoring)
        onNightscout?(snapshot)
        followNightscoutPump(nightscoutActive ? snapshot.pump : nil)
        guard nightscoutActive else { return }
        applyTreatments()
        applySource()
        feedWidget()
        if readBack { loadHistory() }
    }

    /// A LibreView maintenance window ahead: its one quiet heads-up an hour before (once per window).
    private func announceMaintenance() {
        guard libreLinkUpActive, let w = libreLinkUpSnapshot.upcoming(at: clock.now), w.start != maintenanceScheduled
        else { return }
        maintenanceScheduled = w.start
        alerts?.scheduleMaintenance(w, now: clock.now)
    }

    /// What the LibreLinkUp source said: its readings feed the card and the alerts while it is the source, this Mac's
    /// treatment log the marks, the quiets and the export.
    func apply(libreLinkUp snapshot: LibreLinkUpSnapshot) {
        let wasMonitoring = monitoring
        libreLinkUpSnapshot = snapshot
        followPumpPerson()
        monitoringChanged(from: wasMonitoring)
        onLibreLinkUp?(snapshot)
        announceMaintenance()
        guard libreLinkUpActive || wasMonitoring else { return }
        applyTreatments()
        applySource()
        feedWidget()
    }

    /// What the Dexcom Share source said: its readings feed the card and the alerts while it is the source, this Mac's
    /// treatment log the marks, the quiets and the export.
    func apply(dexcomShare snapshot: DexcomShareSnapshot) {
        let wasMonitoring = monitoring
        dexcomShareSnapshot = snapshot
        followPumpPerson()
        monitoringChanged(from: wasMonitoring)
        onDexcomShare?(snapshot)
        guard dexcomShareActive || wasMonitoring else { return }
        applyTreatments()
        applySource()
        feedWidget()
    }

    /// The sensor started by hand while Dexcom Share is the source (it says nothing of it); nil = not said.
    var dexcomShareSensor: WearerSensor? {
        guard sourceKind == .dexcomShare else { return nil }
        return sensorLifeSettings.life(.dexcomShare, said: nil, now: clock.now.timeIntervalSince1970)?.wearer
    }

    /// How Dexcom Share is doing now, the one answer every surface reads.
    var dexcomShareHealth: SourceHealth.State {
        dexcomShareSnapshot.health(at: clock.now, sensor: dexcomShareSensor)
    }

    /// What MiniMed's CareLink channel said: its readings feed the card and the alerts while MiniMed is the source, the
    /// pump's manual boluses and meals with this Mac's own log the marks, the quiets and the export.
    func apply(careLink snapshot: CareLinkSnapshot) {
        let wasMonitoring = monitoring
        let wasActive = careLinkActive
        careLinkSnapshot = snapshot
        followPumpPerson()
        syncFollowsSomeoneElse()
        monitoringChanged(from: wasMonitoring)
        syncCareLinkPump()
        onCareLink?(snapshot)
        guard careLinkActive || wasActive || wasMonitoring else { return }
        applyTreatments()
        applySource()
        feedWidget()
    }

    /// The readings the card and the alert rules use: following wins over Juggluco and the online sources (never two
    /// people's mixed; only one of them is ever the source).
    private var monitoredReadings: [Reading] {
        if followMonitoring { return followReadings }
        if lanMonitoring { return lanSnapshot.readings }
        if nightscoutMonitoring { return nightscoutSnapshot.readings }
        if careLinkMonitoring { return careLinkSnapshot.readings }
        if dexcomShareMonitoring { return dexcomShareSnapshot.readings }
        return libreLinkUpMonitoring ? libreLinkUpSnapshot.readings : []
    }

    /// The sensor of the same source: the wearer's, the one Juggluco reads, or the one the Nightscout site's newest
    /// Sensor Start / Sensor Change started (with the default warm-up and wear): the card's warm-up and time left, and
    /// the alert rules' sensor window (no data stays quiet once it ended). Your glucose or someone else's alike.
    private var monitoredSensor: WearerSensor? {
        if followMonitoring { return followSensor }
        return sourceSensor?.wearer
    }

    /// The sensor the alert rules know: the monitored one's, and before the source has answered in this run the one it kept,
    /// so one that warms up keeps *No data* quiet after a restart too; one that ended does only once the source has said so
    /// (`word`, #353). Not one that had ended before
    /// the source was set up anew (back in it after three weeks): that one says nothing about now until the source answers
    /// with a sensor or a reading (`heardNow`).
    private var awaitedSensor: WearerSensor? {
        guard let kind = awaited?.kind else { return nil }
        if kind == .sukrara { return followSensor }
        // just after a change the snapshot is still about the person or site before
        if kind == .libreLinkUp && !libreLinkUpRead || kind == .nightscout && !nightscoutRead { return nil }
        let s = sensor(of: kind)?.wearer
        if let s, let anew = alerts?.anew, TimeInterval(s.end) <= anew.timeIntervalSince1970 { return nil }
        return s
    }

    /// The source's identity of `awaitedSensor` (nil = none: a followed phone's is its start).
    private var awaitedID: String? { awaited.flatMap { sensor(of: $0.kind)?.id } }

    /// Its start is the one typed in on this Mac.
    private var awaitedStartTyped: Bool { awaited.flatMap { sensor(of: $0.kind)?.from } == .manual }

    /// `sensorWord` as *Sensor ended* takes it (SPEC §10), so that it and *No data* never both stay quiet: what isn't said
    /// here rings as *No data*.
    private var sensorSaidAt: Int64? {
        switch sensorWord {
        case .holds: .max
        case .asked(let at): at.map { Int64($0.timeIntervalSince1970) }
        }
    }

    /// What stands behind the end of the sensor of the source in use (SPEC §1 "A source that must be asked"; the owner,
    /// 23 December 2026: a new sensor put on while the Mac was off must never pass for "no sensor").
    private var sensorWord: SensorWindow.Word {
        switch awaited?.kind {
        case nil: .holds
        case .libreLinkUp: .asked(libreLinkUpSnapshot.monitoring ? libreLinkUpSnapshot.lastAnswer : nil)
        case .nightscout: .asked(nightscoutSnapshot.monitoring ? nightscoutSnapshot.lastAnswer : nil)
        case .dexcomShare: .asked(dexcomShareSnapshot.monitoring ? dexcomShareSnapshot.lastAnswer : nil)
        case .miniMed: .asked(careLinkSnapshot.monitoring ? careLinkSnapshot.lastAnswer : nil)
        // its stream is held open: connected, it speaks all the time
        case .lanJuggluco:
            lanConnected
                ? .holds
                : .asked(lanSnapshot.monitoring ? [lanLeft, lanSnapshot.theirsAnswered].compactMap { $0 }.max() : nil)
        case .sukrara: followedSensorWord
        }
    }

    /// The followed phone is there, whatever it says after the end (*ended* and *no sensor* too), for as long as it counts as
    /// connected (`WearerStatus`): a phone gone silent since could have a new sensor by now.
    private var followedSensorWord: SensorWindow.Word {
        guard let s = wearerStatus else { return .asked(nil) }
        let connected = 2 * WearerStatus.everyOf(s.every) + WearerStatus.grace
        let wait = Int((alerts?.settings[.noData].threshold ?? 0) * 60)
        return .asked(Date(timeIntervalSince1970: TimeInterval(s.at + max(0, connected - wait))))
    }

    private var lanConnected: Bool { if case .connected = lanSnapshot.state { true } else { false } }
    /// When Juggluco on the network was last connected, once it isn't.
    @ObservationIgnored private var lanLeft: Date?

    /// The sensor of an online or network source by THE rule (contracts/sources/sensor-life.json): the start it said
    /// (Juggluco's, the site's Sensor Start, LibreLinkUp's serial and start) or, for a Nightscout site of your glucose,
    /// the manual start, the newer; with the source's wear length. Nil = unknown, or not one of those sources.
    var sourceSensor: SensorLives.Sensor? {
        if lanMonitoring { return sensor(of: .lanJuggluco) }
        if nightscoutMonitoring { return sensor(of: .nightscout) }
        if libreLinkUpMonitoring { return sensor(of: .libreLinkUp) }
        if dexcomShareMonitoring { return sensor(of: .dexcomShare) }
        return careLinkMonitoring ? sensor(of: .miniMed) : nil
    }

    private func sensor(of kind: SourceKind) -> SensorLives.Sensor? {
        let said: SensorLives.Said?
        switch kind {
        case .lanJuggluco:
            said = lanSnapshot.sensor.map { SensorLives.Said(id: "\($0.start)", start: $0.start) }
        case .nightscout:
            said = nightscoutSnapshot.sensor.map { SensorLives.Said(id: "\($0.start)", start: $0.start) }
        case .libreLinkUp:
            said = libreLinkUpSnapshot.sensor.map { SensorLives.Said(id: $0.serial, start: $0.start) }
        case .dexcomShare: said = nil  // it says nothing of the sensor: the manual start alone
        case .miniMed:
            // CareLink says the end (the time left), never the start: start = end − the wear length
            said = careLinkSnapshot.sensor.map { SensorLives.Said(id: $0.id, end: $0.end) }
        case .sukrara: return nil
        }
        return sensorLifeSettings.life(kind, said: said, now: clock.now.timeIntervalSince1970)
    }

    /// The treatments of the source: the followed wearer's log, or this Mac's own with every other source (with
    /// Nightscout the site's read-only among them): the chart's marks, the alert rules' treatment quiets and the CSV
    /// export. Never the wearer's while another source is in use (Appendix G finding 8).
    private func applyTreatments() {
        let followed = followsSource ? (lastSnapshot?.treatments ?? []).filter { !$0.del } : []
        let live: [Treatment] =
            followMonitoring
            ? followed
            : nightscoutActive
                ? nightscoutSnapshot.treatments.filter { !$0.del }
                : libreLinkUpActive
                    ? libreLinkUpSnapshot.treatments.filter { !$0.del }
                    : dexcomShareActive
                        ? dexcomShareSnapshot.treatments.filter { !$0.del }
                        : careLinkActive
                            // the pump's manual boluses and meals (read-only, D4) beside this Mac's own entries
                            ? (careLinkSnapshot.treatments.filter { !$0.del }
                                + careLinkSnapshot.fromPump.map(\.treatment))
                                .sorted { ($0.t, $0.id) < ($1.t, $1.id) }
                            : lanActive ? lanSnapshot.treatments.filter { !$0.del } : []
        // the alert rules hear the wearer's treatments as before (also before a reading), Nightscout's while it is
        // the source
        let heard = followsSource ? followed : live
        // a continued kept history's entries are marks and export lines only: old, read-only, never quiets
        let shown = continuedTreatments + live
        tellAlerts(heard)
        marks = CardAlertsMapping.marks(shown)
        treatments = shown
        feedHighCheck()
    }

    /// The alert rules hear `log`: its carbs and rapid insulin.
    private func tellAlerts(_ log: [Treatment]) {
        alerts?.treatments(
            log.compactMap { t in
                let kind: TreatmentKind? = t.k == .carbs ? .carbs : t.k == .rapid ? .rapidInsulin : nil
                guard let kind else { return nil }
                return AlertTreatment(kind: kind, at: Date(timeIntervalSince1970: TimeInterval(t.t)))
            })
    }

    /// The unexplained-high checklist's pump (SPEC §9): she uses one (said so, or one is attached) and when the set went
    /// in (the newer of the pump's own change and her *Set changed*; nil = not known).
    private func feedHighCheck() {
        guard pumpLinked else {
            alerts?.setPumpSet(nil)
            return
        }
        let pumpStart = pump.parts.filter { $0.kind == .site }.map(\.start).max()
        let logged = siteEntries.filter { !$0.deleted }.map(\.t).max()
        let start = [pumpStart, logged].compactMap { $0 }.max()
        alerts?.setPumpSet(PumpSetNow(start: start.map { Date(timeIntervalSince1970: TimeInterval($0)) }))
    }

    /// What the source said now, in the one order the alert rules need: the sensor's life before the readings (a warm-up keeps
    /// *No data* quiet), its word about the end after them (an answer with a new reading never says that they stopped).
    private func applySource() {
        applySensor()
        apply(readings: monitoredReadings)
        applySensorEnd()
    }

    /// The card's sensor life and the alert rules' sensor window follow the monitored source.
    private func applySensor() {
        let s = monitoredSensor
        alerts?.sensor(
            awaitedSensor.map {
                SensorWindow(
                    start: Date(timeIntervalSince1970: TimeInterval($0.start)),
                    end: Date(timeIntervalSince1970: TimeInterval($0.end)),
                    warmupEnd: Date(timeIntervalSince1970: TimeInterval($0.warmupEnd)), word: sensorWord)
            })
        sensor = s.map {
            SensorInfo(
                start: TimeInterval($0.start), end: TimeInterval($0.end), warmupEnd: TimeInterval($0.warmupEnd),
                renew: sensorRenew, endedAt: wearerSaidEnded, sourceStart: sourceStart)
        }
    }

    /// *Sensor ended* is told once (SPEC §10), and never before the readings had the time to come after a launch.
    private func applySensorEnd() {
        alerts?.sensorEnd(
            awaitedSensor.map {
                SensorEndNow(
                    end: Int64($0.end), endedAt: wearerSaidEnded.map { Int64($0) },
                    sourceStart: Int64(sourceStart ?? launched), start: Int64($0.start), id: awaitedID ?? "\($0.start)",
                    saidAt: sensorSaidAt, dated: awaited?.kind != .nightscout && !awaitedStartTyped)
            })
    }

    /// When what is read now began to be, or the Mac woke: until its readings had the time to come, a sensor past its end
    /// isn't said to have ended (#343, contracts/sensor/life.json `sourceStart`).
    @ObservationIgnored private(set) var sourceStart: TimeInterval?
    /// When this run began: no source has started yet.
    @ObservationIgnored private lazy var launched = clock.now.timeIntervalSince1970

    /// When the followed phone said its sensor ended (its status `ended`; true until a newer reading), nil = it hasn't, or
    /// another source.
    private var wearerSaidEnded: TimeInterval? {
        guard followMonitoring, let s = wearerStatus, s.st == "ended" else { return nil }
        return TimeInterval(s.at)
    }

    /// Where the monitored source's new sensor is started: the ended sensor's pill names that app (the followed phone:
    /// Sukrara there, *Replace sensor*).
    private var sensorRenew: SensorRenew {
        if followMonitoring { return .here }
        if lanMonitoring { return .juggluco }
        if nightscoutMonitoring { return .itsApp }
        if libreLinkUpMonitoring { return .libreApp }
        if dexcomShareMonitoring { return .dexcomApp }
        // MiniMed: the pump reads its sensor (a new one is started on the pump)
        return careLinkMonitoring || sourceKind == .miniMed ? .pump : .here
    }

    /// Monitoring started, stopped or moved to the other source: the alert rules forget the old one and the history
    /// is loaded from the new one.
    private func monitoringChanged(from wasMonitoring: Bool) {
        if monitoring && !wasMonitoring { alerts?.monitoringStopped(nil) }  // back: the "stopped" note goes
        let source: HistorySource =
            followMonitoring
            ? .follow
            : lanMonitoring
                ? .lan
                : nightscoutMonitoring
                    ? .nightscout
                    : libreLinkUpMonitoring
                        ? .libreLinkUp
                        : dexcomShareMonitoring ? .dexcomShare : careLinkMonitoring ? .careLink : .none
        // stopped, or straight from Juggluco to a wearer (or back): the episodes were about the other readings
        if wasMonitoring && (!monitoring || (historySource != .none && source != historySource)) {
            alerts?.resetMonitoring()
        }
        countNoData()
        guard source != historySource || (source != .none && identity(of: source) != historyIdentity) else { return }
        historySource = source
        historyRead = nil
        sourceStart = clock.now.timeIntervalSince1970
        history = []
        historyLoads += 1
        continued = []
        continuedTreatments = []
        continuedIds = []
        keptRevision += 1
        loadHistory()
        onPerson?()
    }

    /// THE one place that arms *No data* (SPEC §1 "The source's start", #353): it counts from the moment a source is set up,
    /// never only from its first answer. So it holds for every source alike, after a restart, back in a source used before
    /// and for another person. Another source or person: everything starts anew, from now, never from the last reading of
    /// the one before. Called after every change of what is read (`awaited`).
    private func countNoData() {
        // quitting switches every source off: that ends nothing, the next run goes on from what was saved
        guard !stopping else { return }
        let now = awaited
        if let counted, now?.another(than: counted) ?? true { alerts?.resetMonitoring() }
        counted = now
        guard let now else { return }
        alerts?.sourceStarted(now.id)
        if heardNow { alerts?.sourceAnswered() }
    }

    /// The source in use has said something of now: a reading, or its sensor. An online one's empty answer hasn't: the
    /// sensor it kept from the last time it was read is still the only one known.
    private var heardNow: Bool {
        if nightscoutMonitoring { return nightscoutSnapshot.heard }
        if libreLinkUpMonitoring { return libreLinkUpSnapshot.heard }
        if dexcomShareMonitoring { return dexcomShareSnapshot.heard }
        if careLinkMonitoring { return careLinkSnapshot.heard }
        return monitoring
    }

    /// Hands the switch's state to the Juggluco source: on with its config while nobody is followed, else off.
    /// Waits for the follower's first snapshot (when there is a follower), so a launch while following never starts
    /// Juggluco first.
    private func syncLan() {
        guard lan != nil else { return }
        let waiting = follower != nil && !followerKnown && sourceKind != .lanJuggluco
        let want = followMonitoring || waiting ? nil : lanConfig
        guard want != lanSent else { return }
        lanSent = want
        toLan { await $0.set(want) }
    }

    /// Hands Nightscout's config to its source while it is the source (and nobody followed is read), else off; waits
    /// for the follower's first snapshot like Juggluco.
    private func syncNightscout() {
        guard nightscout != nil else { return }
        let waiting = follower != nil && !followerKnown && sourceKind != .nightscout
        let want = followMonitoring || waiting || sourceKind != .nightscout ? nil : nightscoutConfig
        guard want != nightscoutSent else { return }
        nightscoutSent = want
        toNightscout { await $0.set(want) }
    }

    /// Runs `step` on the Nightscout source after every earlier one.
    private func toNightscout(_ step: @escaping @Sendable (any NightscoutSourcing) async -> Void) {
        guard let nightscout else { return }
        let previous = nightscoutTask
        nightscoutTask = Task {
            await previous?.value
            await step(nightscout)
        }
    }

    /// The same person's Nightscout site moved: its readings, log and pump rows go on under the new address.
    func moveNightscout(from: String, to: String) async {
        nightscoutSent = nil
        toNightscout { await $0.move(from: from, to: to) }
        await nightscoutTask?.value
        let was = NightscoutPump.sourceId(root: NightscoutSite.parse(from).root)
        let now = NightscoutPump.sourceId(root: NightscoutSite.parse(to).root)
        followNightscoutPump(nil)
        guard was != now, let pumpStore, let taken = try? await pumpStore.take(was) else { return }
        var info = taken.info
        info.id = now
        try? await pumpStore.put(info, taken.rows)
    }

    /// The sources' secrets the app holds (Nightscout's token, Juggluco's) read from the Keychain now, when it wouldn't give
    /// them before (`KeptSecret`); one the person refused only when they ask (`byPerson`).
    @ObservationIgnored var readSecrets: ((_ byPerson: Bool) -> Void)?

    /// *Try Again* on the online source in use (the panel's button).
    func retrySource() {
        if nightscoutActive { return retryNightscout() }
        if libreLinkUpActive { return retryLibreLinkUp() }
        if dexcomShareActive { return retryDexcomShare() }
        if careLinkActive { retryCareLink() }
    }

    /// Try Again on the Nightscout source. `byPerson` (here and on the others): their button, not the network or the Mac
    /// coming back, which never bring back a Keychain question they refused.
    func retryNightscout(byPerson: Bool = true) {
        readSecrets?(byPerson)
        guard nightscoutSent != nil else { return }
        toNightscout { await $0.retry() }
    }

    /// *Bring Back Your History* on the Nightscout source (the person's ask: everything the site has; #299, #302).
    func bringBackNightscout() {
        guard nightscoutSent != nil else { return }
        toNightscout { await $0.bringBack() }
    }

    /// *Stop* on its running read-back (it sticks).
    func stopNightscoutBringBack() {
        guard nightscoutSent != nil else { return }
        toNightscout { await $0.stopBringingBack() }
    }

    /// *Also saved on this Mac*'s *Forget* (Nightscout not the source): the site's readings and log kept apart.
    func forgetNightscout() async {
        toNightscout { await $0.forget() }
        await nightscoutTask?.value
        keptRevision += 1
    }

    /// Writes one of this Mac's treatments into Nightscout's log (the Treatments window and Add Treatment).
    func writeNightscout(_ treatment: Treatment) async -> Bool {
        guard nightscoutActive, let nightscout else { return false }
        return await nightscout.write(treatment)
    }

    /// Hands whom LibreLinkUp reads to its source while it is the source (and nobody followed is read), else off;
    /// waits for the follower's first snapshot like Juggluco.
    private func syncLibreLinkUp() {
        guard libreLinkUp != nil else { return }
        let waiting = follower != nil && !followerKnown && sourceKind != .libreLinkUp
        let want = followMonitoring || waiting || sourceKind != .libreLinkUp ? nil : libreLinkUpConfig
        guard want != libreLinkUpSent else { return }
        libreLinkUpSent = want
        toLibreLinkUp { await $0.set(want) }
    }

    /// Runs `step` on the LibreLinkUp source after every earlier one.
    private func toLibreLinkUp(_ step: @escaping @Sendable (any LibreLinkUpSourcing) async -> Void) {
        guard let libreLinkUp else { return }
        let previous = libreLinkUpTask
        libreLinkUpTask = Task {
            await previous?.value
            await step(libreLinkUp)
        }
    }

    /// Try Again on the LibreLinkUp source.
    func retryLibreLinkUp(byPerson: Bool = true) {
        guard libreLinkUpSent != nil else { return }
        toLibreLinkUp { await $0.retry(byPerson: byPerson) }
    }

    /// Connect's *Sign In* (after every earlier step on the source); nil when this run has no LibreLinkUp source.
    func connectLibreLinkUp(email: String, password: String) async -> LluConnectResult? {
        guard let libreLinkUp else { return nil }
        await libreLinkUpTask?.value
        return await libreLinkUp.connect(email: email, password: password)
    }

    /// Connect's *Try Again* (no one shared, new terms): whom the saved account follows, read again.
    func recheckLibreLinkUp(saved: String?) async -> LluConnectResult? {
        guard let libreLinkUp else { return nil }
        await libreLinkUpTask?.value
        return await libreLinkUp.recheck(saved: saved)
    }

    /// Settings › Source's *Sign Out* (confirmed): the account goes, the readings and the log stay.
    func signOutLibreLinkUp() {
        toLibreLinkUp { await $0.signOut() }
        // signed out while another source is read: the person read is kept apart (listed in Also saved on this Mac)
        let task = libreLinkUpTask
        Task { [weak self] in
            await task?.value
            self?.keptRevision += 1
        }
    }

    /// Writes one of this Mac's treatments into LibreLinkUp's log (the Treatments window and Add Treatment).
    func writeLibreLinkUp(_ treatment: Treatment) async -> Bool {
        guard libreLinkUpActive, let libreLinkUp else { return false }
        return await libreLinkUp.write(treatment)
    }

    /// Hands the Dexcom account to its source while Dexcom Share is the source (and nobody followed is read), else off;
    /// waits for the follower's first snapshot like Juggluco.
    private func syncDexcomShare() {
        guard dexcomShare != nil else { return }
        let waiting = follower != nil && !followerKnown && sourceKind != .dexcomShare
        let want = followMonitoring || waiting || sourceKind != .dexcomShare ? nil : dexcomShareConfig
        guard want != dexcomShareSent else { return }
        dexcomShareSent = want
        toDexcomShare { await $0.set(want) }
    }

    /// Runs `step` on the Dexcom Share source after every earlier one.
    private func toDexcomShare(_ step: @escaping @Sendable (any DexcomShareSourcing) async -> Void) {
        guard let dexcomShare else { return }
        let previous = dexcomShareTask
        dexcomShareTask = Task {
            await previous?.value
            await step(dexcomShare)
        }
    }

    /// Try Again on the Dexcom Share source (never before a wait Dexcom asked for: the source holds it).
    func retryDexcomShare(byPerson: Bool = true) {
        guard dexcomShareSent != nil else { return }
        toDexcomShare { await $0.retry(byPerson: byPerson) }
    }

    /// *Sign In* (after every earlier step on the source); nil when cancelled, or in a run without the source.
    func connectDexcomShare(region: DexcomShare.Region, name: String, password: String) async -> DexcomShareResult? {
        guard let dexcomShare else { return nil }
        await dexcomShareTask?.value
        return await dexcomShare.connect(region: region, name: name, password: password)
    }

    /// *Try Again* while the account has no glucose.
    func checkDexcomShare() async -> DexcomShareResult? {
        guard let dexcomShare else { return nil }
        await dexcomShareTask?.value
        return await dexcomShare.check()
    }

    /// The answer to *Is it the same person?*; nil = *Cancel*.
    func settleDexcomShare(same: Bool?) async {
        guard let dexcomShare else { return }
        await dexcomShareTask?.value
        if let same { await dexcomShare.adopt(same: same) } else { await dexcomShare.drop() }
        // somebody else's: the history read before is kept apart (listed in Also saved on this Mac)
        keptRevision += 1
    }

    /// Settings › Source's *Sign Out* (confirmed): the account goes, the readings and the log stay.
    func signOutDexcomShare() {
        toDexcomShare { await $0.signOut() }
        let task = dexcomShareTask
        Task { [weak self] in
            await task?.value
            self?.keptRevision += 1
        }
    }

    /// Writes one of this Mac's treatments into Dexcom Share's log (the Treatments window and Add Treatment).
    func writeDexcomShare(_ treatment: Treatment) async -> Bool {
        guard dexcomShareActive, let dexcomShare else { return false }
        return await dexcomShare.write(treatment)
    }

    /// Hands whom CareLink reads to the MiniMed source while it is the source (and nobody followed is read), else off.
    private func syncCareLink() {
        guard careLink != nil else { return }
        let waiting = follower != nil && !followerKnown && sourceKind != .miniMed
        let want = followMonitoring || waiting || sourceKind != .miniMed ? nil : careLinkConfig
        guard want != careLinkSent else { return }
        careLinkSent = want
        toCareLink { await $0.set(want) }
    }

    /// Runs `step` on the CareLink channel after every earlier one.
    private func toCareLink(_ step: @escaping @Sendable (any CareLinkSourcing) async -> Void) {
        guard let careLink else { return }
        let previous = careLinkTask
        careLinkTask = Task {
            await previous?.value
            await step(careLink)
        }
    }

    /// Try Again on the CareLink channel.
    func retryCareLink(byPerson: Bool = true) {
        guard careLinkSent != nil else { return }
        toCareLink { await $0.retry(byPerson: byPerson) }
    }

    /// The sign-in's first half: Medtronic's page for `country`; nil when this run has no CareLink source.
    func beginCareLink(country: String) async -> CareLinkBegin? {
        guard let careLink else { return nil }
        await careLinkTask?.value
        return await careLink.begin(country: country)
    }

    /// The sign-in's second half: what the browser came back with (nil = closed).
    func finishCareLink(callback: URL?) async -> CareLinkConnectResult? {
        guard let careLink else { return nil }
        await careLinkTask?.value
        return await careLink.finish(callback: callback)
    }

    /// *Try Again* after no one shared with a care partner account.
    func recheckCareLink(saved: String?) async -> CareLinkConnectResult? {
        guard let careLink else { return nil }
        await careLinkTask?.value
        return await careLink.recheck(saved: saved)
    }

    /// *Sign Out of CareLink* (confirmed): the session ends, the tokens go; the readings and logs stay.
    func signOutCareLink() {
        toCareLink { await $0.signOut() }
        let task = careLinkTask
        Task { [weak self] in
            await task?.value
            self?.keptRevision += 1
        }
    }

    /// Writes one of this Mac's treatments into the MiniMed source's own log (the pump's stay read-only).
    func writeCareLink(_ treatment: Treatment) async -> Bool {
        guard careLinkActive, let careLink else { return false }
        return await careLink.write(treatment)
    }

    /// Runs `step` on the Juggluco source after every earlier one (switching, Try Again and stop stay in order).
    private func toLan(_ step: @escaping @Sendable (any LanSourcing) async -> Void) {
        guard let lan else { return }
        let previous = lanTask
        lanTask = Task {
            await previous?.value
            await step(lan)
        }
    }

    /// Writes one of this Mac's treatments into Juggluco's log (the Treatments window and Add Treatment).
    func writeLan(_ treatment: Treatment) async -> Bool {
        guard lanActive, let lan else { return false }
        return await lan.write(treatment)
    }

    /// *Use the Other Now* while Juggluco reads two sensors: `serial`'s readings count from now on.
    func useOtherLanSensor(_ serial: String) {
        guard lanSent != nil else { return }
        toLan { await $0.use(serial) }
    }

    /// *Is it the same person?* answered about the other Juggluco at `host`.
    func answerLan(_ answer: LanAnswer, host: String) {
        toLan { await $0.answer(answer, host: host) }
        let task = lanTask
        Task { [weak self] in
            await task?.value
            self?.keptRevision += 1
        }
    }

    /// Try Again on the Juggluco source.
    func retryLan(byPerson: Bool = true) {
        readSecrets?(byPerson)
        guard lanSent != nil else { return }
        toLan {
            if byPerson { await $0.sendsSecretAgain() }
            await $0.retry()
        }
    }

    /// *Bring Back Your History* on the Juggluco source (everything Juggluco holds, or on from where it stopped; #299).
    func bringBackLan() {
        guard lanSent != nil else { return }
        toLan { await $0.bringBack() }
    }

    /// *Stop* on its running read-back (it sticks).
    func stopLanBringBack() {
        guard lanSent != nil else { return }
        toLan { await $0.stopBringingBack() }
    }

    /// Hands the card's current input to the widgets: every follower snapshot, every alert badge change, and the unit
    /// or card settings changing (`settingsChanged`: the widget redraws at once, a settings change is rare and
    /// deliberate). The widget ages the value by itself, so the freshness ticker feeds it only when a trend's minutes end.
    func feedWidget(settingsChanged: Bool = false) {
        guard let widget else { return }
        if settingsChanged { widgetSettings += 1 }
        let data = cardData
        widgetCountsTrend = data.alerts.byTrend
        let look = self.look  // the menu bar's face: the same value text and state the widget shows
        let reason = noDataReason
        let pumpShown = WidgetReloadPolicy.pump(data.pump)
        let state =
            "\(monitoring ? "monitoring" : "idle") \(look.state.rawValue) \(WidgetReloadPolicy.badge(data.alerts))"
            + " settings \(widgetSettings) reason \(reason.map { String(describing: $0) } ?? "none") \(pumpShown.state)"
        widget.update(
            WidgetSnapshot(
                writtenAt: clock.now.timeIntervalSince1970, data: data, config: widgetGraph, unit: unit, reason: reason),
            shown: .init(value: (look.text ?? "—") + pumpShown.value, state: state))
    }

    public convenience init(plan: LaunchPlan) { self.init(plan: plan, clock: SystemClock()) }

    // MARK: inputs

    /// New readings (the stored history at launch, then each new one). The alert rules get the newest, also an old
    /// one: "no data" is measured from it.
    func apply(readings new: [Reading]) {
        // the kept history the identity continues stays where it has a reading (its last 24 hours here)
        let cutoff = clock.now.addingTimeInterval(-86_400)
        let keptDay = continued.lastIndex { $0.t < cutoff }.map { Array(continued[($0 + 1)...]) } ?? continued
        let sorted = LinkRules.continuing(kept: keptDay, current: new.sorted { $0.t < $1.t })
        // readings leaving the last 24 hours join the history, so its span stays whole while the panel stays shut
        if historySource != .none, let first = sorted.first?.t {
            let after = history.last?.t ?? .distantPast
            history += readings.filter { $0.t < first && $0.t > after }
            let oldest = clock.now.addingTimeInterval(-Self.historySpan)
            if let firstKept = history.firstIndex(where: { $0.t >= oldest }), firstKept > 0 {
                history.removeFirst(firstKept)
            }
        }
        readings = withTrend(sorted)
        now = clock.now
        // an own source's readings are here because it answered; a follow's may be the stored ones (`AlertController.reading`)
        if let latest = readings.last {
            alerts?.reading(latest, stale: cardReadings.last?.stale, answered: !followMonitoring)
        }
        refreshSlots()
        restartTicker()
    }

    /// THE one place the Mac works out the trend (contracts/trend, #204): every reading the card, the menu bar, the
    /// widgets, the alerts, the report and read aloud get has the trend of its own time, from the readings before it
    /// with the *Trend arrow* in use (`graph.usedTrend`: this Mac's, or the wearer's mirrored one). Sorted by time.
    private func withTrend(_ list: [Reading]) -> [Reading] {
        TrendRate.annotate(list, graph.usedTrend)
    }

    /// `withTrend` off the main thread, for the history (a month: 0.04 s in a release build, 0.8 s in a debug one; on
    /// the main thread it stalled the panel as it opened, #181): the same function, so the same trends.
    @concurrent nonisolated private static func withTrendInBackground(_ list: [Reading], _ use: TrendUse) async
        -> [Reading]
    {
        TrendRate.annotate(list, use)
    }

    /// The *Trend arrow* setting changed: every arrow follows at once (the history's as soon as it is worked out); the
    /// alert rules judge from the next reading (contracts/alerts/SPEC.md §2 "Fast alerts read the trend").
    private func trendChanged() {
        readings = withTrend(readings)
        feedWidget()
        trendHistory()
    }

    /// The history's trends with the setting in use, worked out off the main thread; again when the history changed
    /// meanwhile (a reading joined it), dropped when the setting changed again (its own pass follows).
    private func trendHistory() {
        let use = graph.usedTrend, list = history, version = historyVersion
        Task { [weak self] in
            let annotated = await Self.withTrendInBackground(list, use)
            guard let self, self.graph.usedTrend == use else { return }
            guard self.historyVersion == version else { return self.trendHistory() }
            self.history = annotated
            self.feedWidget()
        }
    }

    /// The newest reading with its trend (Settings › Readings › Trend arrow's preview).
    var newestReading: Reading? { readings.last }

    func apply(sensor info: SensorInfo?) {
        sensor = info
        restartTicker()
    }

    // MARK: what the surfaces show

    /// The card's data at `now`, from the stores only (never made-up values on a release build).
    var cardData: CardData {
        CardData(
            readings: cardReadings,
            marks: marks, sensor: sensor,
            alerts: cardAlerts, now: now.timeIntervalSince1970, slots: slots, pause: cardPause,
            pump: PumpCard.of(
                pump, now: Int64(now.timeIntervalSince1970), params: pumpParams,
                // each unit once: with the pump's bolus details, only its boluses came from the reservoir
                boluses: PumpList.given(
                    rapid: marks.filter { $0.k == "rapid" }.map { (t: Int64($0.t), units: $0.a) }, boluses: pump.boluses
                ),
                sites: siteEntries))
    }

    /// Her *Set changed* entries (live, synced or this Mac's), the site badge's clock.
    var siteEntries: [SiteEntry] { treatments.compactMap(SiteEntry.init) }

    /// What a set change records now: her sets (or, with none here, the ones the log says) and the one used last.
    var setChoice: SetChoice { PumpSets.choice(config: pumpParams.sets, entries: siteEntries) }

    /// The set she wears now, as the card counts it; nil = no change known.
    func wornSet(now: Int64) -> PumpPart? { PumpCard.site(pump, now: now, params: pumpParams, sites: siteEntries) }

    /// The person shown uses a pump, so a set change can be logged for them: theirs is linked (`pump`: the hub gives only
    /// the one known to be theirs, `PumpPerson`), or (following) their log
    /// has one from the last month, or (this Mac's own source) *I use an insulin pump* says so.
    var logsSetChanges: Bool {
        if pump.source != nil { return true }
        guard followsSource else { return pumpUser }
        let from = Int64(now.timeIntervalSince1970) - 31 * 86_400
        return siteEntries.contains { !$0.deleted && $0.t >= from }
    }

    /// Her set's badge now, as the card has it (the panel's *Log Set Change*); nil = no change known.
    var setBadge: PumpPartLine? {
        PumpCard.sitePart(pump, now: Int64(now.timeIntervalSince1970), params: pumpParams, sites: siteEntries)
            .flatMap { PumpPartLine.of([$0]).first }
    }

    /// *Set changed* belongs here: a pump is attached, or she said she uses one.
    var pumpLinked: Bool { pumpUser || pump.source != nil }

    /// The pump logic's settings: Settings › Pump's (`GraphConfig.pump`), the day starting when THE night window ends
    /// (`alerts.night.to`, docs/50 "The infusion set").
    var pumpParams: PumpParams {
        var p = graph.pump.params(dayStartMin: alerts?.settings.night.to ?? NightSettings.defaultTo)
        // her list is this Mac's person's: the set someone else wears says its own days
        p.sets = followsSomeoneElse ? SetConfig() : setConfig
        return p
    }

    /// The card's alert decision: the engine's state, or while mirroring the wearer's alerts the same rules over the
    /// latest reading (this Mac's engine then runs only no data).
    var cardAlerts: CardAlerts {
        var shown = decidedAlerts
        if shown.status == .needed(.high), pumpUnheard { shown.status = .none }
        return shown
    }

    /// A pump is used by the person whose glucose shows (chosen, or only signs of one: the update's question, a set change in
    /// the log) and nothing is heard of it: it may correct highs by itself, so no surface asks for insulin
    /// (contracts/alerts/SPEC.md §2 "Automatic doses"; with data the renderer answers, `StatusBadge.shown`). Android's
    /// `AppGraph.pumpUnheard`.
    var pumpUnheard: Bool {
        guard pump.source == nil || pump.status == nil else { return false }
        if alarmPump != nil || showsPumpTip { return true }
        guard followsSomeoneElse || pumpChosen != PumpSystem.none else { return false }
        let from = Int64(now.timeIntervalSince1970) - 31 * 86_400
        return siteEntries.contains { !$0.deleted && $0.t >= from }
    }

    private var decidedAlerts: CardAlerts {
        guard let alerts, alerts.mirroring else {
            return CardAlertsMapping.of(
                alerts?.ui ?? .idle, settings: alerts?.settings, marks: marks, now: now, shown: graph.lastShown)
        }
        // more than any source sends in the 5 min a fall is judged by
        let recent = readings.suffix(20).map(GlucoseSample.init)
        return CardAlertsMapping.mirrored(
            recent: recent, settings: alerts.settings, marks: marks, sideMutes: alerts.mirroredSideMutes(at: now),
            muteAll: alerts.ui.muteAllUntil, now: now, shown: graph.lastShown)
    }

    /// The panel card's data: `cardData` with the stored history before the snapshot's readings, so the chart
    /// scrolls and zooms through up to 31 days (`ChartView.maxSpan`, the phone's home too).
    var panelData: CardData {
        var data = cardData
        guard !history.isEmpty else { return data }
        data.readings = panelReadings
        return data
    }

    /// The stored history and the last 24 hours, oldest first (the report, the export, the Treatments window).
    var allReadings: [Reading] { Self.joined(history, readings) }

    /// `history` up to where `live` starts, then `live`.
    nonisolated static func joined(_ history: [Reading], _ live: [Reading]) -> [Reading] {
        guard let first = live.first?.t else { return history }
        return history.prefix { $0.t < first } + live
    }

    /// `allReadings` of the chart's last 31 days (`ChartView.maxSpan`): the panel's card and the slots.
    private var chartReadings: [Reading] { readings(since: now.addingTimeInterval(-ChartView.maxSpan)) }

    /// `allReadings` from `oldest` on (the history cut by binary search, never copied whole: 90 days are ~130,000).
    func readings(since oldest: Date) -> [Reading] {
        var lo = 0
        var hi = history.count
        while lo < hi {
            let mid = (lo + hi) / 2
            if history[mid].t < oldest { lo = mid + 1 } else { hi = mid }
        }
        return Self.joined(Array(history[lo...]), readings)
    }

    /// `readings` as the card draws them, each old from its `GraphReading.stale` (its cadence and `delay`, #216).
    static func graph(_ readings: [Reading], delay: TimeInterval = 60, start: TimeInterval? = nil) -> [GraphReading] {
        Freshness.withStale(readings.map(GraphReading.init), delay: delay, start: start)
    }

    /// How late this Mac's source brings a reading (sources.json `delay_s`; following someone: a Sukrara stream's):
    /// the card turns a value old once the next one is overdue (`Freshness.staleAfter`).
    var sourceDelay: TimeInterval { TimeInterval((sourceKind ?? .sukrara).delaySeconds) }

    /// How often this Mac's source says its readings come (sources.json `start_every_s`: MiniMed's 5 min), until its
    /// readings show it: right after setup a 5-minute value isn't struck at 5 min.
    var sourceStartEvery: TimeInterval? { (sourceKind ?? .sukrara).startEverySeconds.map(TimeInterval.init) }

    /// Counts every slot's numbers once per new reading (the card surfaces only look them up): over the chart's 31
    /// days, a window longer than they reach over the history's last 90 days (`historySpan`; the readings made only then).
    private func refreshSlots() {
        let chart = monitoring ? panelReadings : []
        let reachesOlder = history.first.map { $0.t < now.addingTimeInterval(-ChartView.maxSpan) } ?? false
        let new =
            chart.isEmpty
            ? nil
            : SlotNumbers.of(
                chart, now: now.timeIntervalSince1970, configs: [graph, widgetGraph],
                all: reachesOlder
                    ? { Self.graph(self.allReadings, delay: self.sourceDelay, start: self.sourceStartEvery) } : nil)
        if new != slots { slots = new }
    }

    /// How far back `history` reaches: the longest period a view shows (the Glucose Report's 90 days; the slots' and
    /// the chart's are shorter). The store keeps everything (`ReadingsFileStore`), its open part at least this much.
    nonisolated static let historySpan = TimeInterval(GlucoseReport.periods.max() ?? 90) * 86_400

    /// Loads the monitored source's stored history (`historySpan`) with the kept histories it continues: when
    /// monitoring starts and each time the panel opens. The identity read now continues a kept history left waiting
    /// for it.
    @discardableResult func loadHistory() -> Task<Void, Never>? {
        let source = historySource
        let identity = shownIdentity
        historyIdentity = identity
        guard source != .none else {
            history = []
            historyLoads += 1
            refreshSlots()
            return nil
        }
        let kept = self.kept
        let now = clock.now
        let since = now.addingTimeInterval(-Self.historySpan)
        let read = sourceReader(source)
        return Task { [weak self] in
            let loaded = await read(since)
            let (before, marks, ids) = await Self.continuation(of: identity, in: kept, since: since, now: now)
            guard let self, self.historySource == source, self.historyIdentity == identity else { return }
            self.continuedIds = ids
            if !before.isEmpty { self.keptRevision += 1 }  // a continuation bound: no longer listed apart
            if before != self.continued || marks != self.continuedTreatments {
                self.continued = before
                self.continuedTreatments = marks
                self.applyTreatments()
                self.apply(readings: self.monitoredReadings)
            }
            let use = self.graph.usedTrend
            let current = self.history, version = self.historyVersion
            let sorted = await Self.withTrendInBackground(
                LinkRules.continuing(kept: before.filter { $0.t >= since }, current: loaded), use)
            let isNew = await Self.differ(sorted, current)
            guard self.historySource == source, self.historyIdentity == identity else { return }
            guard self.historyVersion == version, self.graph.usedTrend == use else {
                // a reading came meanwhile: what was read is dropped, and read again until it was there once
                if self.historyRead == nil { self.loadHistory() }
                return
            }
            self.historyRead = self.clock.now
            guard isNew else { return }
            self.history = sorted
            self.historyLoads += 1
            self.refreshSlots()
            self.feedWidget()
        }
    }

    /// The history read again before a period is told (an assistant's question), unless it was just now: the days this Mac
    /// missed go from a followed phone straight to the disk, and nothing else asks for them until the panel opens.
    func refreshHistory() async {
        // a reading that comes meanwhile drops a load
        for _ in 0..<3 {
            guard let historyRead, abs(clock.now.timeIntervalSince(historyRead)) > 60 else { return }
            await loadHistory()?.value
        }
    }

    /// The kept histories `identity` continues (binding the one a leave left waiting), their readings from `since` on
    /// merged oldest first, their treatments, and which they are (`continuedIds`); read off the main thread.
    @concurrent nonisolated private static func continuation(
        of identity: String?, in kept: URL?, since: Date, now: Date
    ) async -> ([Reading], [Treatment], [String]?) {
        guard let identity, let kept else { return ([], [], []) }
        KeptHistory.continueAwaiting(by: identity, in: kept)
        var readings: [Reading] = []
        var treatments: [Treatment] = []
        let listed = KeptHistory.listed(in: kept, now: now)
        // one that still waits couldn't be written, or read a moment ago
        let isKnown = listed.isWhole && !listed.all.contains(where: \.awaitingNext)
        let all = KeptHistory.continuing(identity, among: listed.all)
        for info in all {
            let theirs = await KeptHistory.readings(info.id, in: kept, since: since)
            readings = LinkRules.continuing(kept: readings, current: theirs)
            treatments += await KeptHistory.treatments(info, in: kept, now: now)
        }
        return (readings, treatments, isKnown ? all.map(\.id) : nil)
    }

    /// Reads `source`'s store from a time on (nothing for none).
    private func sourceReader(_ source: HistorySource) -> @Sendable (Date) async -> [Reading] {
        let follower = self.follower
        let lan = self.lan
        let nightscout = self.nightscout
        let libreLinkUp = self.libreLinkUp
        let dexcomShare = self.dexcomShare
        let careLink = self.careLink
        return { since in
            switch source {
            case .follow: await follower?.readings(since: since) ?? []
            case .lan: await lan?.readings(since: since) ?? []
            case .nightscout: await nightscout?.readings(since: since) ?? []
            case .libreLinkUp: await libreLinkUp?.readings(since: since) ?? []
            case .dexcomShare: await dexcomShare?.readings(since: since) ?? []
            case .careLink: await careLink?.readings(since: since) ?? []
            case .none: []
            }
        }
    }

    /// Every stored reading of the monitored source from `since` on, with the kept histories it continues before them,
    /// oldest first, read off the main thread (the export's *All time*: years, never held by the app). Without a
    /// stored history (snapshots, tests), the history and the last 24 hours held.
    func storedReadings(since: Date) async -> [Reading] {
        let source = historySource
        guard source != .none else { return allReadings.filter { $0.t >= since } }
        let read = sourceReader(source)
        let identity = historyIdentity
        let kept = self.kept
        let live = readings
        return await Self.stored(read: read, identity: identity, kept: kept, since: since, live: live)
    }

    @concurrent nonisolated private static func stored(
        read: @Sendable (Date) async -> [Reading], identity: String?, kept: URL?, since: Date, live: [Reading]
    ) async -> [Reading] {
        var before: [Reading] = []
        if let identity, let kept {
            for info in KeptHistory.continuing(identity, in: kept) {
                let theirs = await KeptHistory.readings(info.id, in: kept, since: since)
                before = LinkRules.continuing(kept: before, current: theirs)
            }
        }
        let stored = LinkRules.continuing(kept: before, current: await read(since))
        // a reading of the last 24 hours not stored yet (the store writes behind the snapshot) still goes in
        let after = stored.last?.t ?? .distantPast
        return stored + live.filter { $0.t > after && $0.t >= since }
    }

    /// Whether a freshly loaded month differs from the one shown, compared off the main thread.
    @concurrent nonisolated private static func differ(_ a: [Reading], _ b: [Reading]) async -> Bool { a != b }

    /// Nobody is followed and nothing is on its way (not following, declined, revoked, invite used, broken).
    var needsFollow: Bool {
        switch link {
        case .following, .requested, .joining: false
        default: true
        }
    }

    /// What THE kinds' order is decided from now (`KindOrder`, Add Treatment's focused field): the newest reading while
    /// fresh (the alerts' 15 min), the low alert's threshold in force (the night one inside its window; the defaults
    /// before the alerts exist), whether or not that alert is on, and the alerts ringing (up, not quiet). A Mac reads
    /// no pens: no pen read.
    var kindFacts: KindFacts {
        let fresh = readings.last.flatMap { now.timeIntervalSince($0.t) <= AlertEngine.freshness ? $0.mgdl : nil }
        let rules = (alerts?.settings ?? AlertSettings()).at(now, in: .current)
        let ringing = alerts?.ui.active.values.filter { $0.quiet == nil }.map(\.kind.rawValue) ?? []
        return KindFacts(
            reading: fresh, lowBelow: rules[.low].threshold, ringing: Set(ringing), pump: pump.source != nil)
    }

    var look: GlucoseLook { GlucoseCard.face(cardData, unit: unit, surface: .menubarTitle) }

    var menubarTitle: MenubarTitle {
        let data = cardData
        return MenubarTitle.of(
            look: GlucoseCard.face(data, unit: unit, surface: .menubarTitle), data: data, config: graph,
            style: menubarStyle,
            spoken: GlucoseCard.accessibilityLabel(cardData, unit: unit, surface: .menubarTitle, config: graph),
            alerts: alerts?.ui ?? .idle, reason: notMonitoringReason)
    }

    /// The menu bar title text (tests, VoiceOver fallbacks).
    public var statusTitle: String { menubarTitle.text }

    /// Why there's no value to show and what can be done (#72; Android's no-data reasons), or nil while a value can be
    /// shown. Before the first reading the app says so instead of "no data" — and no no-data alarm is armed. Once a
    /// value is hidden (20 min and more without a reading) it says why under the card: the wearer's phone is silent,
    /// or Juggluco can't be reached.
    public var noDataReason: NoDataReason? {
        if plan.isOffline && plan.mode != .fixture { return .offlineBuild }
        // shown over the stored readings too: with the Keychain unreadable no new reading can arrive, and the alerts
        // go on over the last ones (no data included) while the runtime retries
        // the link's reasons only while it is the source (Appendix G finding 14)
        let ownSource =
            !followsSource || lanMonitoring || ownLogActive || libreLinkUpUnset || dexcomShareUnset || careLinkUnset
        if keychainUnreadable, !ownSource { return .broken(.keyUnreadable) }
        if case .broken(let why) = link, !ownSource { return .broken(why) }
        // every new reading of the wearer's is dropped until one of the apps updates: said over the last value too
        if followMonitoring, let followUpdate { return .updateToFollow(thisApp: followUpdate == .thisApp) }
        // over the last value too: nothing new can be read, or what is new is dropped and the last value's age reads wrong
        if let trouble = sourceTrouble { return trouble }
        guard readings.isEmpty else {
            guard look.state == .noReadings else { return nil }
            if followMonitoring { return .wearer(wearerQuiet) }
            if nightscoutMonitoring { return Self.nightscoutWait(nightscoutSnapshot, now: clock.now) }
            if libreLinkUpMonitoring { return Self.libreLinkUpWait(libreLinkUpSnapshot, now: clock.now) }
            if dexcomShareMonitoring { return Self.dexcomShareWait(dexcomShareSnapshot, dexcomShareHealth) }
            if careLinkMonitoring { return Self.careLinkWait(careLinkSnapshot, now: clock.now) }
            return lanMonitoring ? Self.lanWait(lanSnapshot.state) : nil
        }
        if !followMonitoring, lanSent != nil, let wait = Self.lanWait(lanSnapshot.state) { return wait }
        if nightscoutActive, let wait = Self.nightscoutWait(nightscoutSnapshot, now: clock.now) { return wait }
        if libreLinkUpActive, let wait = Self.libreLinkUpWait(libreLinkUpSnapshot, now: clock.now) { return wait }
        if dexcomShareActive, let wait = Self.dexcomShareWait(dexcomShareSnapshot, dexcomShareHealth) { return wait }
        if careLinkActive, let wait = Self.careLinkWait(careLinkSnapshot, now: clock.now) { return wait }
        // a sensor warming up before any reading: the card's warm-up, not a reason
        if nightscoutActive, nightscoutSnapshot.health(at: clock.now) == .warmingUp { return nil }
        if libreLinkUpActive, libreLinkUpSnapshot.health(at: clock.now) == .warmingUp { return nil }
        if dexcomShareActive, dexcomShareHealth == .warmingUp { return nil }
        if careLinkActive, careLinkSnapshot.health(at: clock.now) == .warmingUp { return nil }
        if careLinkUnset { return .careLink(careLinkSnapshot.signInAgain ? .signedOut : .notSignedIn) }
        if libreLinkUpUnset { return .libreLinkUp(.notSignedIn) }
        switch sourceKind {
        case .nightscout: return nightscoutActive ? nil : .nightscout(.noSite)
        case .libreLinkUp: return .libreLinkUp(.notSignedIn)
        case .dexcomShare:
            // signed in without glucose, and not used yet: that is what is missing, not a sign-in
            let s = dexcomShareSnapshot
            return .dexcomShare(
                s.signInAgain ? .signedOut : s.account.isEmpty || s.pending != nil ? .notSignedIn : .noGlucose)
        case .lanJuggluco: return Self.lanWait(lanSnapshot.state) ?? .juggluco(.looking)
        case .miniMed: return careLinkActive ? nil : .careLink(.notSignedIn)
        case .sukrara: break
        case nil:
            // no source: left a link with nothing picked (or never answered), and nothing followed
            if followerKnown, link == .notFollowing { return .noSource }
        }
        switch link {
        case .notFollowing, .joining: return .notFollowing
        case .requested: return .waitingApproval
        case .following: return .wearer(wearerQuiet)
        case .declined: return .declined
        case .inviteUsed: return .inviteUsed
        case .inviteExpired: return .inviteExpired
        case .revoked: return .revoked
        case .broken(let why): return .broken(why)
        }
    }

    /// What is wrong on this Mac with its own online source (`SourceTrouble`): its account can't be read from the
    /// Keychain or is no longer there, another Juggluco answers and waits for *Is it the same person?* (#323), or this Mac's clock is behind (#353; Android's *Phone clock is behind*, #50).
    private var sourceTrouble: NoDataReason? {
        if lanActive, case .another = lanSnapshot.state { return .juggluco(.another) }
        if nightscoutActive { return SourceTrouble.of(nightscoutSnapshot) }
        if libreLinkUpActive { return SourceTrouble.of(libreLinkUpSnapshot) }
        if dexcomShareActive { return SourceTrouble.of(dexcomShareSnapshot) }
        return careLinkActive ? SourceTrouble.of(careLinkSnapshot) : nil
    }

    /// What the wearer's phone and its source say while no reading comes (#265, contracts/sources/status.json): the
    /// phone isn't heard, or it is and its source says why. Heard = the newest reading or status, never past now.
    var wearerQuiet: WearerQuiet {
        let at = Int(clock.now.timeIntervalSince1970)
        let reading = followReadings.last.map { Int($0.t.timeIntervalSince1970) }
        let heard = WearerStatus.heard(reading: reading, status: wearerStatus, now: at)
        return WearerQuiet.of(status: wearerStatus, heardAt: heard, now: at)
    }

    /// The reason in words when it takes the card's place (no reading to draw, an offline run, a broken link), else
    /// nil: the panel's first line, the menu bar's tooltip and VoiceOver.
    public var notMonitoringReason: String? {
        // the Keychain retrying over stored readings: the line says so above the card (`alertingOnLastData`)
        cardReason.map {
            NoDataText.of($0, now: now.timeIntervalSince1970, lastData: alertingOnLastData, wearer: linkName).title
        }
    }

    /// The reason that takes the card's place.
    private var cardReason: NoDataReason? {
        guard let reason = noDataReason else { return nil }
        return switch reason {
        case .offlineBuild, .broken: reason
        default: readings.isEmpty ? reason : nil
        }
    }

    /// Why the Nightscout site gives no reading now (contracts/sources/health.json), nil while it is live.
    static func nightscoutWait(_ snapshot: NightscoutSnapshot, now: Date) -> NoDataReason? {
        switch snapshot.health(at: now) {
        case .connecting: .nightscout(.connecting)
        // warming up: the card says it (the sensor's life), nothing is wrong
        case .live, .late, .warmingUp: nil
        case .noNewReadings:
            snapshot.readings.last.map { .nightscout(.silent(since: $0.t.timeIntervalSince1970)) }
                ?? .nightscout(.noGlucose)
        case .offline: .nightscout(.offline)
        case .unreachable: .nightscout(.unreachable(host: snapshot.host))
        case .signedOut: .nightscout(.signedOut)
        case .rateLimited: .nightscout(.rateLimited)
        // LibreLinkUp's own states: a site never reaches them
        case .actionNeeded, .notShared, .stopped, .maintenance: .nightscout(.unreachable(host: snapshot.host))
        }
    }

    /// The maintenance window whose heads-up this run has scheduled (its start): once per window.
    @ObservationIgnored private var maintenanceScheduled: Date?

    /// Why no data comes when it isn't an error (the no-data alert's words, contracts/alerts/copy.json `why`):
    /// LibreLinkUp is the source and LibreView is down for maintenance, its end when Abbott's status page gives one; a
    /// follower reading another version than the wearer's (docs/48), which app updates.
    var alertWhy: AlertText.Why? {
        // a follower reading another version than the wearer's: which app updates (docs/48)
        if followMonitoring, let followUpdate { return .update(thisApp: followUpdate == .thisApp) }
        // a follower: which side is quiet, the wearer's phone or its source (#265, copy.json `why: wearer_*`)
        if followMonitoring {
            let quiet = wearerQuiet
            if case .source(let s, _) = quiet, s.st == "maintenance" {
                return .maintenance(
                    ends: s.until.map { SukraraCore.Clock.time(Date(timeIntervalSince1970: TimeInterval($0))) })
            }
            return quiet.alert.map { .wearer(from: $0) }
        }
        guard libreLinkUpActive, libreLinkUpSnapshot.health(at: clock.now) == .maintenance else { return nil }
        return .maintenance(
            ends: libreLinkUpSnapshot.maintenanceUntil(at: clock.now).map { SukraraCore.Clock.time($0) })
    }

    /// LibreView's maintenance while LibreLinkUp is the source: the card's pause (its value's place and the graph's
    /// age pill say it instead of "No reading since"), nil otherwise.
    var cardPause: CardPause? {
        guard libreLinkUpActive, libreLinkUpSnapshot.health(at: now) == .maintenance else { return nil }
        return CardPause(until: libreLinkUpSnapshot.maintenanceUntil(at: now)?.timeIntervalSince1970)
    }

    /// The panel's warn-ahead line: a LibreView maintenance window for LibreLinkUp's region from 12 h before it.
    func maintenanceAhead(at now: Date) -> String? {
        guard libreLinkUpActive else { return nil }
        return MaintenanceAhead.panel(libreLinkUpSnapshot, now: now)
    }

    /// Why LibreLinkUp gives no reading now (contracts/sources/health.json with its own states), nil while it is live.
    static func libreLinkUpWait(_ snapshot: LibreLinkUpSnapshot, now: Date) -> NoDataReason? {
        switch snapshot.health(at: now) {
        case .connecting: .libreLinkUp(.connecting)
        // warming up: the card says it (the sensor's life), nothing is wrong
        case .live, .late, .warmingUp: nil
        case .noNewReadings:
            snapshot.readings.last.map { .libreLinkUp(.silent(since: $0.t.timeIntervalSince1970)) }
                ?? .libreLinkUp(.noGlucose)
        case .offline: .libreLinkUp(.offline)
        case .unreachable: .libreLinkUp(.unreachable)
        case .signedOut: snapshot.email.isEmpty ? .libreLinkUp(.notSignedIn) : .libreLinkUp(.signedOut)
        case .rateLimited: .libreLinkUp(.rateLimited)
        case .actionNeeded: .libreLinkUp(.terms)
        case .notShared: snapshot.pickedGone ? .libreLinkUp(.pickedGone) : .libreLinkUp(.notShared)
        case .stopped: .libreLinkUp(.stopped)
        case .maintenance: .libreLinkUp(.maintenance(until: snapshot.maintenanceUntil(at: now)?.timeIntervalSince1970))
        }
    }

    /// Why Dexcom Share gives no reading now, from its `health` (contracts/sources/health.json), nil while it is live.
    static func dexcomShareWait(_ snapshot: DexcomShareSnapshot, _ health: SourceHealth.State) -> NoDataReason? {
        switch health {
        case .connecting: .dexcomShare(.connecting)
        // warming up: the card says it (the sensor started by hand), nothing is wrong
        case .live, .late, .warmingUp: nil
        case .noNewReadings:
            snapshot.readings.last.map { .dexcomShare(.silent(since: $0.t.timeIntervalSince1970)) }
                ?? .dexcomShare(.noGlucose)
        case .offline: .dexcomShare(.offline)
        case .signedOut: snapshot.name.isEmpty ? .dexcomShare(.notSignedIn) : .dexcomShare(.signedOut)
        case .rateLimited: .dexcomShare(.rateLimited)
        case .stopped: .dexcomShare(.stopped)
        // the last three are other services' states
        case .unreachable, .actionNeeded, .notShared, .maintenance: .dexcomShare(.unreachable)
        }
    }

    /// Why MiniMed's CareLink channel gives no reading now (contracts/sources/health.json; docs/51 "States and
    /// exits"), nil while it is live.
    static func careLinkWait(_ snapshot: CareLinkSnapshot, now: Date) -> NoDataReason? {
        switch snapshot.health(at: now) {
        case .connecting: .careLink(.connecting)
        // warming up: the card says it (the sensor's life), nothing is wrong
        case .live, .late, .warmingUp: nil
        case .noNewReadings:
            snapshot.quietSince.map { .careLink(.silent(since: $0.timeIntervalSince1970)) } ?? .careLink(.noGlucose)
        case .offline: .careLink(.offline)
        case .unreachable: .careLink(.unreachable)
        case .signedOut: snapshot.username.isEmpty ? .careLink(.notSignedIn) : .careLink(.signedOut)
        case .rateLimited: .careLink(.rateLimited)
        case .notShared:
            snapshot.choose ? .careLink(.choose) : snapshot.pickedGone ? .careLink(.pickedGone) : .careLink(.notShared)
        case .stopped, .actionNeeded, .maintenance: .careLink(.stopped)
        }
    }

    /// Why Juggluco gives no reading (nil when it is off).
    static func lanWait(_ state: LanState) -> NoDataReason? {
        switch state {
        case .off: nil
        case .looking: .juggluco(.looking)
        case .notFound: .juggluco(.notFound)
        case .connected: .juggluco(.firstReading)
        case .another: .juggluco(.another)
        case .unreachable(let host): .juggluco(.unreachable(host: host))
        case .unauthorized: .juggluco(.refusedSecret)
        case .refused(let typed): .juggluco(.notHomeNetwork(typed: typed))
        case .localNetworkDenied: .juggluco(.localNetworkDenied)
        }
    }

    // MARK: freshness ticker

    /// Wakes at the next freshness step of the newest reading (fresh → late → stale → old), when a trend's minutes end for want
    /// of readings, at the sensor's end and at each minute of its warm-up, so the title and card change exactly then. No
    /// `Timer`: one task, replaced on every new reading.
    private func restartTicker() {
        ticker?.cancel()
        let byTrend = cardAlerts.byTrend
        if widgetCountsTrend, !byTrend { feedWidget() }
        let nowT = clock.now.timeIntervalSince1970
        guard
            let next = Self.nextWake(
                latest: readings.last?.t.timeIntervalSince1970, stale: cardReadings.last?.stale, sensor: sensor,
                muteAllUntil: alerts?.ui.muteAllUntil?.timeIntervalSince1970, byTrend: byTrend, now: nowT)
        else { return }
        let wait = max(0.5, next - nowT)
        ticker = Task { [weak self] in
            try? await Task.sleep(for: .seconds(wait), tolerance: .seconds(1))
            guard !Task.isCancelled, let self else { return }
            self.now = self.clock.now
            self.refreshSlots()  // counted at the card's now: the panel takes them as they are (`CardData.metrics`)
            self.restartTicker()
        }
    }

    /// The next moment the title changes by itself: a freshness step, the sensor's end, the warm-up's next whole
    /// minute (its figure counts down without readings), or the Mute all countdown's next minute (the tooltip's
    /// "Alerts muted for N min"), or the moment the newest reading is too old for the trend whose minutes the pill counts
    /// (`byTrend`): this Mac's own rules wake then too, and no rules here do while it mirrors the wearer's alerts (#388). nil =
    /// nothing more will change.
    static func nextWake(
        latest: TimeInterval?, stale: TimeInterval? = nil, sensor: SensorInfo?, muteAllUntil: TimeInterval? = nil,
        byTrend: Bool = false, now: TimeInterval
    ) -> TimeInterval? {
        var times = [Freshness.nextChangeAt(latest, now: now, stale: stale)].compactMap { $0 }
        if byTrend, let latest { times += [latest + TrendRate.clearMaxAge + 1].filter { $0 > now } }
        if let until = muteAllUntil, until > now, until < muteAllForever.timeIntervalSince1970 {
            // minutes left round up: the figure drops as each whole minute before the end passes
            let left = until - now
            let step = left.truncatingRemainder(dividingBy: 60)
            times.append(now + (step > 0 ? step : 60) + 0.5)
        }
        if let s = sensor {
            if s.end > now {
                times.append(s.end + 0.5)
            } else if let heard = s.heard(latest: latest), heard + SensorTiming.stoppedAfter >= now {
                // past its end (#343): the badge's next minute (hour, day), and the moment its readings have stopped
                let since = now - s.end
                let unit: TimeInterval = since >= 86_400 ? 86_400 : since >= 3600 ? 3600 : 60
                times.append(s.end + ((since / unit).rounded(.down) + 1) * unit + 0.5)
                times.append(heard + SensorTiming.stoppedAfter + 1)
            }
            if s.start <= now, s.warmupEnd + 15 * 60 > now, latest.map({ $0 < s.start }) ?? true {
                // the figure rounds the time left up to whole minutes: it changes as each minute before the end passes
                let left = s.warmupEnd - now
                times.append(left > 0 ? now + left.truncatingRemainder(dividingBy: 60) + 0.5 : s.warmupEnd + 15 * 60)
            }
        }
        return times.min()
    }

    /// The Mac woke or the clock changed: re-read the time, re-check the alerts.
    func networkCameBack() {
        if let follower { Task { await follower.reconnect() } }
        // Juggluco's stream died with the network too: look again now, not after the backoff
        retryLan(byPerson: false)
        retryNightscout(byPerson: false)
        retryLibreLinkUp(byPerson: false)
        retryDexcomShare(byPerson: false)
        retryCareLink(byPerson: false)
        if easyViewSnapshot.signedIn { retryEasyView() }
    }

    /// The Mac's network path changed: the online sources say *No internet* while it is down and ask again when it's
    /// back.
    func network(online: Bool) {
        toNightscout { await $0.network(online: online) }
        toLibreLinkUp { await $0.network(online: online) }
        toDexcomShare { await $0.network(online: online) }
        toCareLink { await $0.network(online: online) }
        toEasyView { await $0.network(online: online) }
    }

    /// The clock changed (also small NTP corrections): re-read the time and re-check the alerts; the connections stay. A
    /// source that said this Mac's clock is behind looks at it again.
    func systemTimeChanged() {
        now = clock.now
        alerts?.tick()
        restartTicker()
        toNightscout { await $0.timeChanged() }
        toLibreLinkUp { await $0.timeChanged() }
        toDexcomShare { await $0.timeChanged() }
    }

    /// The clock's look changed (24-hour time, time zone): the card's times and the widgets are drawn again. In another zone
    /// the night alerts have other hours from this moment on (#385), and the heads-up that waits names other times.
    func clockStyleChanged() {
        now = clock.now
        alerts?.tick()
        maintenanceScheduled = nil
        announceMaintenance()
        feedWidget(settingsChanged: true)
    }

    /// The Mac woke: the time moved and the sockets are likely dead; reconnect now instead of after the watchdog.
    func didWake() {
        // no reading came while it slept: that says nothing about the sensor
        sourceStart = clock.now.timeIntervalSince1970
        applySensor()
        applySensorEnd()
        systemTimeChanged()
        feedWidget()
        networkCameBack()
    }

    /// Stops what this model started and returns once the follower runtime and the Juggluco source have stopped
    /// (their sockets closed, their state saved), so quitting doesn't cut them off halfway.
    func stop() async {
        stopping = true
        ticker?.cancel()
        feeds.forEach { $0.cancel() }
        feeds = []
        pumpTicker?.cancel()
        pumpTasks.values.forEach { $0.cancel() }
        pumpTasks = [:]
        alerts?.stop()
        lanSent = nil
        toLan { await $0.set(nil) }
        nightscoutSent = nil
        toNightscout { await $0.set(nil) }
        libreLinkUpSent = nil
        toLibreLinkUp { await $0.set(nil) }
        dexcomShareSent = nil
        toDexcomShare { await $0.set(nil) }
        careLinkSent = nil
        toCareLink { await $0.set(nil) }
        toEasyView { await $0.set(on: false) }
        await lanTask?.value
        await nightscoutTask?.value
        await libreLinkUpTask?.value
        await dexcomShareTask?.value
        await careLinkTask?.value
        await easyViewTask?.value
        await follower?.stop()
    }
}

/// Where the history was loaded from.
private enum HistorySource {
    case none, follow, lan, nightscout, libreLinkUp, dexcomShare, careLink
}

/// A pump source fed by the app (`AppModel.syncCareLinkPump`).
private struct StreamPump: PumpSource {
    let info: PumpSourceInfo
    let updates: AsyncStream<PumpUpdate>
}

/// The Nightscout source's pump as a pump source (docs/54 I1): its description, and its updates while the hub reads.
struct NightscoutPumpSource: PumpSource {
    let info: PumpSourceInfo
    let source: any NightscoutSourcing

    var updates: AsyncStream<PumpUpdate> {
        let source = source
        return AsyncStream { continuation in
            let task = Task {
                for await u in await source.pumpUpdates() { continuation.yield(u) }
                continuation.finish()
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }
}
