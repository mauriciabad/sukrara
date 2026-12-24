// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SwiftUI

/// The dropdown under the status item. Every state it shows has its way out right here: not monitoring → why (and
/// Finish setup); Mute all → countdown + Unmute; a side muted → its line + Unmute; Remind less → Remind as usual;
/// notifications off → Open Notification Settings; an update → Download / Later. Under them, like a menu: Add
/// Treatment… (Return; dimmed with the reason when this Mac can't log), Treatments…, Settings… (⌘,), so a left click
/// reaches every window without the right-click menu.
struct PanelView: View {
    let model: AppModel
    /// The window layer's entry points (nil in a render without windows).
    var links: PanelLinks?
    /// Where the chart starts looking (snapshots; the app opens on now).
    let scroll: ChartScroll
    /// Mute all's Custom… field is open: Return belongs to it, not to Add Treatment….
    @State private var customMute = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(model: AppModel, links: PanelLinks? = nil, scroll: ChartScroll = ChartScroll()) {
        self.model = model
        self.links = links
        self.scroll = scroll
    }

    static let cardSize = CGSize(width: 340, height: 196)

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            VStack(alignment: .leading, spacing: 10) {
                #if DEBUG
                    if model.plan.mode == .fixture {
                        Label(L10n.t("Synthetic data (dev build)"), systemImage: "flask")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                #endif
                let reason = model.noDataReason
                // the Keychain retrying: the alerts go on over the last readings, so they stay on screen under its line
                let retrying = model.alertingOnLastData
                let block = reason.map { reason in
                    ReasonView(
                        reason: reason,
                        text: NoDataText.of(
                            reason, now: context.date.timeIntervalSince1970, lastData: retrying, wearer: model.linkName),
                        act: links.flatMap { reasonAction(reason.action, $0) },
                        retrying: retrying)
                }
                if retrying, let block { block }
                if model.notMonitoringReason == nil || retrying {
                    PanelCard(model: model, links: links, scroll: scroll)
                }
                // a low of unknown age: the card shows the last reading, so the alert's own words come first under
                // it, before any other notice
                if let alerts = model.alerts, let low = alerts.heldLow {
                    HeldLowNotice(alerts: alerts, low: low, unit: model.unit, now: context.date)
                }
                // why there's no value and what to do: in the card's place, or under a card whose value is hidden
                if !retrying, let block { block }
                // a LibreView maintenance window ahead for LibreLinkUp's region: one quiet line, under the glucose
                if let ahead = model.maintenanceAhead(at: context.date) { MaintenanceAheadRow(text: ahead) }
                if let links {
                    // a reason about the link offers its own way out (Follow Someone…, Following Settings…)
                    let linkAction = reason?.action == .follow || reason?.action == .following
                    SetupRows(links: links, needsFollow: model.needsFollow && !linkAction)
                }
                if model.showsNotificationsWarning { notificationsWarning }
                if model.showsPumpTip, let links { pumpTip(links) }
                if model.showsRingsTip, let links { ringsTip(links) }
                if let blocked = model.blocked.first { blockedWarning(blocked) }
                if let failed = model.alerts?.failedSteps, !failed.isEmpty { alertNotShownWarning(failed) }
                if let stop = model.stopNews(at: context.date) { stoppedNote(stop.news, missed: stop.missed) }
                if let alerts = model.alerts {
                    NightRow(alerts: alerts, open: links.map { l in { l.openSettingsPane(.alerts) } })
                    AlertBlocks(
                        alerts: alerts, now: context.date, custom: $customMute,
                        path: model.linkPath.map {
                            PathBadge(path: $0, open: links.map { l in { l.openSettingsPane(.source) } })
                        }
                            ?? model.onlinePath.map {
                                PathBadge(
                                    path: $0.path, site: $0.site,
                                    open: links.map { l in { l.openSettingsPane(.source) } })
                            })
                }
                if let updates = model.updates { UpdateRow(updates: updates) }
                // the card guide's tip (#303): below every notice and the alerts, only while none of them shows
                if let links, model.showsGuideTip(at: context.date, setupDone: links.setup.flow.isComplete) {
                    guideTip(links)
                }
                if let links {
                    ActionRows(
                        links: links, add: AddTreatmentAvailability(model), returnAdds: !customMute,
                        pump: model.pumpLinked, sets: model.logsSetChanges, set: model.setBadge)
                }
            }
            .padding(14)
            .frame(width: Self.cardSize.width + 28, alignment: .leading)
            // the update notice comes and goes with its own motion (the reason it shows changes in place)
            .animation(
                reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35),
                value: model.noDataReason?.isUpdate == true)
        }
    }

    /// What a reason's button does: follow someone, or open the settings pane that holds its exit.
    private func reasonAction(_ action: NoDataReason.Action?, _ links: PanelLinks) -> (() -> Void)? {
        switch action {
        case nil: nil
        case .follow: links.openFollow
        case .following, .source: { links.openSettingsPane(.source) }
        case .juggluco, .nightscout, .libreLinkUp, .dexcomShare, .careLink: { links.openSettingsPane(.source) }
        case .update: links.updateSukrara
        case .clock: SourceTrouble.openClockSettings
        case .retry: { model.retrySource() }
        }
    }

    /// The recessed module behind the card (12 pt corners; black 18 % in dark mode, white 50 % in light mode; an
    /// outline with Increase Contrast).
    static func module(scheme: ColorScheme, increased: Bool) -> some View {
        RoundedRectangle(cornerRadius: 12, style: .continuous)
            .fill(scheme == .dark ? Color.black.opacity(0.18) : Color.white.opacity(0.5))
            .overlay {
                if increased {
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .strokeBorder(Color(nsColor: .separatorColor), lineWidth: 1)
                }
            }
    }

    /// An update from before *Choose pump*: the pump question again, said once here until it is answered (*No Pump* too).
    private func pumpTip(_ links: PanelLinks) -> some View {
        Notice(
            L10n.t("Choose your pump"),
            text: L10n.t("Until you do, the insulin pump's settings and your infusion set stay off.")
        ) {
            HStack {
                Button(L10n.t("Choose…")) {
                    links.openSettingsPane(.source)
                    links.setup.settings.choose(.pump)
                }
                Button(L10n.t("No Pump")) {
                    withAnimation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35)) {
                        links.setup.settings.usePump(nil)
                    }
                }
            }
        }
        .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .top)))
    }

    /// A pump linked, Alert sources not answered (SPEC §2): once, *Choose…* opens Settings › Alerts, *Not Now* closes
    /// it for good.
    private func ringsTip(_ links: PanelLinks) -> some View {
        Notice(
            L10n.t("Where should your alerts ring?"),
            text: L10n.t(
                "Your pump, its app and Sukrara can all ring for the same low. Choose where you want to hear it.")
        ) {
            HStack {
                Button(L10n.t("Choose…")) { links.openSettingsPane(.alerts) }
                Button(L10n.t("Not Now")) {
                    withAnimation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35)) {
                        model.closeRingsTip()
                    }
                }
            }
        }
        .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .top)))
    }

    /// An alert macOS refused (posted again plain, or not at all): said here with *Copy Report* (the steps and macOS's
    /// errors, no value) until an alert of that group is posted.
    private func alertNotShownWarning(_ failed: Set<String>) -> some View {
        Notice(
            L10n.t("An alert couldn't be shown"),
            text: L10n.t(
                "macOS refused its notification, so Sukrara posted it again plain. The next alert tries again.")
        ) {
            Button(L10n.t("Copy Report")) { AlertReport.copy(failed) }
        }
    }

    /// Sukrara stopped by its own fault (or was closed from outside for a while) and is back (#321): when, since when it
    /// works again, and whether alerts may have been missed. For a day, or until *OK*.
    private func stoppedNote(_ news: StopNews, missed: Bool) -> some View {
        Notice(StopText.title(news), text: StopText.text(news, missed: missed), tone: missed ? .warning : .note) {
            Button(L10n.t("OK")) {
                withAnimation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35)) {
                    model.stops?.closeNews()
                }
            }
        }
        .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .top)))
    }

    /// A feature macOS blocks (docs/40): what it costs, the way to allow it, and Turn Off or Not Now beside it.
    private func blockedWarning(_ feature: BlockedFeature) -> some View {
        Notice(feature.title, text: feature.text) {
            HStack {
                Button(feature.allow) {
                    switch feature {
                    case .bluetoothFollowing: BlockedFeature.openBluetoothSettings()
                    case .openAtLogin: model.loginItem?.openSettings()
                    }
                }
                if feature.canTurnOff {
                    Button(L10n.t("Turn Off")) { model.loginItem?.set(false) }
                } else {
                    Button(L10n.t("Not Now")) { model.notNowBlocked.insert(feature) }
                }
            }
        }
    }

    /// The card guide's tip (#303, `GuideTip`): *See Examples* opens it, *Not Now* closes the tip; either is for good.
    private func guideTip(_ links: PanelLinks) -> some View {
        Notice(
            GuideText.tipTitle,
            text: GuideText.tip,
            tone: .tip
        ) {
            HStack {
                Button(L10n.t("See Examples")) {
                    model.closeGuideTip()
                    links.openGuide()
                }
                Button(L10n.t("Not Now")) {
                    withAnimation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35)) {
                        model.closeGuideTip()
                    }
                }
            }
        }
        .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .top)))
    }

    /// Notifications off (only the fix), or banners / sound turned down: the fix, or *Hide Warning* for someone who
    /// chose it (another device beside them rings); Settings › Alerts shows it hidden, with *Show Warning*.
    private var notificationsWarning: some View {
        let down = model.notificationPermission.down
        return Notice(Self.notificationsTitle(model.notificationPermission)) {
            HStack {
                Button(L10n.t("Open Notification Settings")) { AlertsRangesPane.openNotificationSettings() }
                if !down.isEmpty {
                    Button(L10n.t("Hide Warning")) {
                        NSHapticFeedbackManager.defaultPerformer.perform(.generic, performanceTime: .now)
                        withAnimation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35)) {
                            model.hideQuietWarning(true)
                        }
                    }
                }
            }
        }
        .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .top)))
    }

    /// What is off, in the warning's words.
    static func notificationsTitle(_ permission: NotificationPermission) -> String {
        if permission == .denied || permission == .notAsked {
            return L10n.t("Notifications are off: alerts can't reach you.")
        }
        let down = permission.down
        return switch (down.contains(NotificationPermission.banners), down.contains(NotificationPermission.sound)) {
        case (true, true): L10n.t("Alert banners and sounds are off: alerts may go unnoticed.")
        case (true, false): L10n.t("Alert banners are off: alerts may go unnoticed.")
        default: L10n.t("Alert sounds are off: alerts may go unnoticed.")
        }
    }
}

/// The panel's card: the one renderer's picture (`GlucoseCard.picture`, one drawing per frame) with the chart's
/// gestures, VoiceOver's actions, the Now button and the status pill over it. Its own view, so a scroll or a pinch
/// redraws the card alone, not the panel's rows (#181, 2026-11-14: "the scroll in the graph is choppy").
struct PanelCard: View {
    let model: AppModel
    var links: PanelLinks?
    /// Where the chart looks (scrolled / zoomed through time; nil end = now).
    @State private var scroll: ChartScroll
    /// The chart's y range, Now pill and way back to now, gliding (`ChartEase`).
    @State private var ease = ChartEase()
    /// Something glides: the card redraws every frame until it settles.
    @State private var gliding = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    /// The screen's pixels per point: the card is drawn at it (sharp on any display, no wasted pixels on a 1x one).
    @Environment(\.displayScale) private var displayScale

    /// `scroll`: where the chart starts looking (snapshots; the app opens on now).
    init(model: AppModel, links: PanelLinks?, scroll: ChartScroll = ChartScroll()) {
        self.model = model
        self.links = links
        _scroll = State(initialValue: scroll)
    }

    var body: some View { card }

    @ViewBuilder private var card: some View {
        let data = model.panelData
        let bounds = chart(data)
        TimelineView(.animation(paused: !gliding)) { frame in
            let at = frame.date.timeIntervalSince1970
            cardImage(
                data, view: ease.view(scroll, default: bounds.default, now: data.now, at: at),
                motion: ease.motion(at: at))
        }
        .onChange(of: target(data), initial: true) { _, new in
            ease.retarget(y: new.y, away: new.away, at: Date().timeIntervalSince1970, instant: reduceMotion)
            gliding = !ease.settled(at: Date().timeIntervalSince1970)
        }
        // the pump card's motion (docs/54 G7): the active insulin counts, the slots move; springs, off under reduced
        // motion; no haptic (the card changes on its own, not from a touch)
        .onChange(of: data.pump) { old, new in
            ease.pump(from: old, to: new, at: Date().timeIntervalSince1970, instant: reduceMotion)
            gliding = !ease.settled(at: Date().timeIntervalSince1970)
        }
        .task(id: ease) {
            try? await Task.sleep(for: .seconds(Glide.settle + 0.05))
            if !Task.isCancelled { gliding = false }
        }
        // the panel opens at now again
        .onDisappear {
            scroll = ChartScroll()
            ease = ChartEase()
        }
    }

    /// Where the chart is going: the visible window's own y range and whether it is away from now.
    private struct Target: Equatable {
        var y: ClosedRange<Double>?
        var away: Bool
    }

    private func target(_ data: CardData) -> Target {
        Target(
            y: GlucoseCard.yRange(
                surface: .menubarCard, config: model.graph, readings: data.readings, end: scroll.end ?? data.now,
                span: scroll.span), away: scroll.away)
    }

    /// Back to now and the place's own window, end and length gliding there together.
    private func goBack(_ data: CardData) {
        guard scroll.away else { return }
        let b = chart(data)
        ease.goBack(
            from: scroll.end ?? b.now, span: scroll.span(b.default), at: Date().timeIntervalSince1970,
            instant: reduceMotion)
        scroll = ChartScroll()
    }

    @ViewBuilder private func cardImage(_ data: CardData, view: ChartView?, motion: CardMotion?) -> some View {
        let increased = contrast == .increased
        let rects = GlucoseCard.picture(
            surface: .menubarCard, size: PanelView.cardSize, config: model.graph, data: data, unit: model.unit,
            dark: scheme == .dark, scale: displayScale, view: view, contrast: increased, motion: motion)
        if let image = rects.image {
            // the picture is `overflow` larger on every side (a ring's flowers, the value's digits reach past the card):
            // laid out at the card's size, drawn over the panel's margin, nothing cut (#181)
            Image(decorative: image, scale: displayScale)
                .padding(-rects.overflow)
                .frame(width: PanelView.cardSize.width, height: PanelView.cardSize.height)
                .accessibilityElement()
                .accessibilityLabel(
                    GlucoseCard.accessibilityLabel(data, unit: model.unit, surface: .menubarCard, config: model.graph)
                )
                .modifier(
                    ChartActions(scroll: $scroll, chart: chart(data), hasChart: rects.plot != nil) { goBack(data) }
                )
                .overlay(alignment: .topLeading) {
                    if let plot = rects.plot {
                        ChartGestures(
                            scroll: { dx, _ in moveChart(by: dx, plotWidth: plot.width, data) },
                            zoom: { factor, x in
                                zoomChart(factor, at: (x * PanelView.cardSize.width - plot.minX) / plot.width, data)
                            },
                            smartZoom: { x in
                                let b = chart(data)
                                scroll.smartZoom(
                                    anchor: Double((x * PanelView.cardSize.width - plot.minX) / plot.width),
                                    default: b.default, first: b.first, now: b.now)
                            }
                        )
                        .frame(width: PanelView.cardSize.width, height: PanelView.cardSize.height)
                    }
                }
                .overlay(alignment: .topLeading) { pill(rects.pillStatus, at: rects.pill) }
                .overlay(alignment: .topLeading) { pumpSpot(rects.pumpShape, label: L10n.t("Active insulin")) }
                .overlay(alignment: .topLeading) { pumpSpot(rects.pumpBadges, label: L10n.t("Pump parts")) }
                .overlay(alignment: .topLeading) {
                    if let now = rects.now, scroll.away {
                        Button {
                            goBack(data)
                        } label: {
                            Color.clear.contentShape(Capsule()).frame(width: now.width, height: now.height)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(L10n.t("Back to Now"))
                        .help(L10n.t("Back to Now"))
                        .offset(x: now.minX, y: now.minY)
                    }
                }
                // the module reaches 6 pt past the card, into the panel's margin (the card keeps its size)
                .background(PanelView.module(scheme: scheme, increased: increased).padding(-6))
        }
    }

    /// The card's active-insulin shape and badge stack as a button to the Pump page (S3); VoiceOver reads it as one.
    @ViewBuilder private func pumpSpot(_ rect: CGRect?, label: String) -> some View {
        if let rect, let links {
            Button(action: links.openPump) {
                Color.clear.contentShape(Rectangle()).frame(width: rect.width, height: rect.height)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(label)
            .accessibilityHint(L10n.t("Opens the Pump page"))
            .help(L10n.t("Pump"))
            .offset(x: rect.minX, y: rect.minY)
        }
    }

    /// The bounds a gesture works within: the place's own length, the oldest reading, now.
    private func chart(_ data: CardData) -> ChartActions.Bounds {
        ChartActions.Bounds(
            default: GlucoseCard.chartSpan(surface: .menubarCard, config: model.graph) ?? 12 * 3600,
            first: data.readings.first?.t ?? data.now, now: data.now)
    }

    private func moveChart(by dx: CGFloat, plotWidth: CGFloat, _ data: CardData) {
        let b = chart(data)
        let span = scroll.span(b.default)
        // the content follows the fingers: moving it right shows earlier readings
        scroll.by(-Double(dx) * span / Double(max(plotWidth, 1)), minEnd: b.first + span, now: b.now)
    }

    private func zoomChart(_ factor: CGFloat, at x: CGFloat, _ data: CardData) {
        let b = chart(data)
        scroll.zoom(Double(factor), anchor: Double(x), default: b.default, first: b.first, now: b.now)
    }

    /// The card's pill as a control over the spot the renderer drew it: Eat carbs / Take insulin opens Add Treatment
    /// (THE kinds' order focuses the field the alert asks for), a mute pill opens its ways out (the same as the blocks
    /// below). `status` = the alert whose pill it drew (`Picture.pillStatus`), never the raw one: over the pump's pill or
    /// the ended sensor's there is no button.
    @ViewBuilder private func pill(_ status: AlertStatus, at rect: CGRect?) -> some View {
        let canAdd = AddTreatmentAvailability(model) == .available && links != nil
        let action = PillAction.of(status, canAdd: canAdd, muteAll: model.alerts?.ui.muteAllUntil != nil)
        if action != .none, let rect {
            let spot = Color.clear.contentShape(Capsule()).frame(width: rect.width, height: rect.height)
            Group {
                switch action {
                case .treat(let kind):
                    Button {
                        links?.treat()
                    } label: {
                        spot
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(kind == .carbs ? L10n.t("Eat carbs") : L10n.t("Take insulin"))
                    .accessibilityHint(L10n.t("Add Treatment"))
                case .quiet(let side):
                    if let alerts = model.alerts {
                        Menu {
                            QuietMenu(alerts: alerts, side: side, now: Date())
                        } label: {
                            spot
                        }
                        .menuStyle(.button)
                        .buttonStyle(.plain)
                        .menuIndicator(.hidden)
                        .accessibilityLabel(L10n.t("Show Alert Options"))
                    }
                case .muteAll:
                    if let alerts = model.alerts {
                        Menu {
                            Button(L10n.t("Unmute")) { alerts.perform(.unmuteAll) }
                            MuteAllLengths(alerts: alerts, now: Date(), custom: .constant(false), offerCustom: false)
                        } label: {
                            spot
                        }
                        .menuStyle(.button)
                        .buttonStyle(.plain)
                        .menuIndicator(.hidden)
                        .accessibilityLabel(L10n.t("Show Alert Options"))
                    }
                case .none: EmptyView()
                }
            }
            .help(L10n.t("Show what you can do"))
            .offset(x: rect.minX, y: rect.minY)
        }
    }
}

/// VoiceOver's way through the chart: Earlier, Later, Zoom Out, Zoom In and Back to Now as the card's actions.
private struct ChartActions: ViewModifier {
    struct Bounds { var `default`, first, now: TimeInterval }
    @Binding var scroll: ChartScroll
    let chart: Bounds
    let hasChart: Bool
    /// Back to now (gliding there).
    let back: () -> Void

    func body(content: Content) -> some View {
        if hasChart {
            content
                .accessibilityAction(named: L10n.t("Earlier")) {
                    scroll.page(forward: false, default: chart.default, first: chart.first, now: chart.now)
                }
                .accessibilityAction(named: L10n.t("Later")) {
                    scroll.page(forward: true, default: chart.default, first: chart.first, now: chart.now)
                }
                .accessibilityAction(named: L10n.t("Zoom Out")) {
                    scroll.step(out: true, default: chart.default, first: chart.first, now: chart.now)
                }
                .accessibilityAction(named: L10n.t("Zoom In")) {
                    scroll.step(out: false, default: chart.default, first: chart.first, now: chart.now)
                }
                .accessibilityAction(named: L10n.t("Back to Now"), back)
        } else {
            content
        }
    }
}

/// What the window layer opens from the panel (each closes the panel first).
struct PanelLinks {
    let setup: SetupModel
    /// Whether this Mac may log (`AddTreatmentAvailability`).
    let treatments: TreatmentsModel
    let openSetup: () -> Void
    let openFollow: () -> Void
    /// Add Treatment, its field THE kinds' order's first.
    let openAddTreatment: () -> Void
    let openTreatments: () -> Void
    let openReport: () -> Void
    let openSettings: () -> Void
    /// Settings on one pane (a no-data reason's way out: Following, Juggluco in General).
    let openSettingsPane: (SettingsModel.Pane) -> Void
    /// THE VERSION RULE's *Update…*: Sparkle's check (the GitHub version) or Sukrara's App Store page.
    var updateSukrara: () -> Void = {}
    /// The card's *Eat carbs* / *Take insulin*: Add Treatment, on *Treatment* whatever waits on *Set*.
    var treat: () -> Void = {}
    /// The Pump page (the card's badges and shape, *Pump…*) and *Log Set Change*.
    var openPump: () -> Void = {}
    var logSetChange: () -> Void = {}
    /// The *Graph and Metrics* window (#303; the panel's guide tip).
    var openGuide: () -> Void = {}
}

/// A no-data reason in the panel: another version is the app's update notice (`UpdateNotice`, the Follow window's
/// too), every other reason a `ReasonBlock`.
private struct ReasonView: View {
    let reason: NoDataReason
    let text: NoDataText
    var act: (() -> Void)?
    /// The Keychain retrying (the circling arrows).
    var retrying = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if reason.isUpdate {
            UpdateNotice(title: text.title, text: text.body ?? "", update: text.action == nil ? nil : act)
                // as wide as the card's module above it (6 pt into the panel's margin)
                .padding(.horizontal, -6)
                .transition(UpdateNotice.transition(reduceMotion: reduceMotion))
        } else {
            ReasonBlock(
                text: text, act: act,
                symbol: reason.action == .follow
                    ? "person.badge.plus" : reason.action == .retry ? "arrow.clockwise" : "gearshape",
                icon: retrying ? "arrow.triangle.2.circlepath" : reason.symbol)
        }
    }
}

extension NoDataReason {
    /// Another version (THE VERSION RULE): shown as the update notice.
    fileprivate var isUpdate: Bool {
        if case .updateToFollow = self { return true }
        return false
    }

    /// The reason's own symbol, the same as Settings › Source's status line.
    fileprivate var symbol: String {
        troubleSymbol ?? (isMaintenance ? "clock" : GlucoseCard.noReadingsSymbol)
    }
}

/// Why there's no value and what to do about it (#72; Android's no-data reasons): the reason in a line with the "no
/// readings" symbol, why in a sentence, and its action as a button. VoiceOver reads the reason and why as one element,
/// then the button.
private struct ReasonBlock: View {
    let text: NoDataText
    var act: (() -> Void)?
    var symbol = "person.badge.plus"
    /// The reason's own symbol (the Keychain retrying: the circling arrows).
    var icon = GlucoseCard.noReadingsSymbol

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            VStack(alignment: .leading, spacing: 2) {
                Label(text.title, systemImage: icon)
                    .font(.callout.weight(.medium))
                if let body = text.body {
                    Text(body)
                        .font(.callout)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, 28)
                }
            }
            .accessibilityElement(children: .combine)
            if let action = text.action, let act {
                Button(action, systemImage: symbol, action: act)
                    .padding(.leading, 28)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Whether the panel's Add Treatment… can open, and why not in words (on the row, its tooltip and VoiceOver hint):
/// each follow state names what would change it.
enum AddTreatmentAvailability: Equatable {
    case available
    /// Following nobody: there's no wearer to log for.
    case notFollowing
    /// Access asked, the wearer hasn't allowed this Mac yet.
    case waiting(wearer: String?)
    /// Following, but the wearer hasn't turned on "Can add treatments" for this Mac.
    case notWriter(wearer: String?)
    /// The wearer stopped sharing with this Mac.
    case revoked
    /// The link is over (declined, invite used elsewhere, broken): a new invite is needed.
    case ended
    /// The Keychain won't read the follower key (retrying): nothing can be signed until it does.
    case keyUnreadable

    /// The panel's: this Mac's own log with an online source, else the link, or the Keychain retrying.
    init(_ model: AppModel) {
        if model.ownLogActive {
            self = .available
            return
        }
        self = model.keychainUnreadable ? .keyUnreadable : AddTreatmentAvailability(link: model.link)
    }

    init(link: LinkState) {
        switch link {
        case .following(let wearer, let canWrite): self = canWrite ? .available : .notWriter(wearer: wearer)
        case .requested(_, let wearer, _): self = .waiting(wearer: wearer)
        case .joining: self = .waiting(wearer: nil)
        case .revoked: self = .revoked
        case .declined, .inviteUsed, .inviteExpired, .broken: self = .ended
        case .notFollowing: self = .notFollowing
        }
    }

    var reason: String? {
        switch self {
        case .available: nil
        case .notFollowing: L10n.t("Follow someone to add treatments.")
        case .waiting(let w?): L10n.t("Waiting for \(w) to approve this Mac")
        case .waiting(nil): L10n.t("Waiting for them to approve this Mac")
        case .notWriter(let w?): L10n.t("\(w) hasn't turned on “Can add treatments” for this Mac")
        case .notWriter(nil): L10n.t("They haven't turned on “Can add treatments” for this Mac")
        case .revoked: L10n.t("They stopped sharing with this Mac")
        case .ended: L10n.t("Not following anyone: ask for a new invite")
        case .keyUnreadable: L10n.t("Can't add treatments until the key to follow them can be read")
        }
    }
}

/// What pressing the card's pill does: Eat carbs / Take insulin → Add Treatment (where this Mac may log; the kind names
/// the pill for VoiceOver); a side's mute → its ways out; Mute all's → Unmute / Change Time.
enum PillAction: Equatable {
    case treat(Treatment.Kind)
    case quiet(AlertSide)
    case muteAll
    case none

    /// `muteAll`: Mute all is on, so a paused side's way out is Mute all's (Unmute / Change Time).
    static func of(_ status: AlertStatus, canAdd: Bool, muteAll: Bool = false) -> PillAction {
        if muteAll, case .paused = status { return .muteAll }
        return switch status {
        case .none: .none
        case .needed(let side): canAdd ? .treat(side == .low ? .carbs : .rapid) : .none
        case .taken(let side, _, _), .paused(let side, _): .quiet(side == .low ? .low : .high)
        case .muted: .muteAll
        }
    }
}

/// The panel's menu-like rows: Add Treatment… (the default button: Return), Treatments…, Settings… ⌘,.
private struct ActionRows: View {
    let links: PanelLinks
    let add: AddTreatmentAvailability
    /// Return chooses Add Treatment… (off while a text field in the panel takes Return).
    var returnAdds = true
    /// A pump is linked: *Pump…*.
    var pump = false
    /// The person shown uses a pump: *Log Set Change*, with the set's days (the card's badge).
    var sets = false
    var set: PumpPartLine?

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Divider().padding(.bottom, 4)
            Button {
                links.openAddTreatment()
            } label: {
                PanelRowLabel(
                    title: L10n.t("Add Treatment…"), symbol: "plus.circle", shortcut: add == .available ? "↩" : nil)
            }
            .keyboardShortcut(add == .available && returnAdds ? .defaultAction : nil)
            .greyed(add.reason.map { Greyed(reason: $0) }, reason: .written)
            if let reason = add.reason {
                Text(reason)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .padding(.leading, 32)
                    .accessibilityHidden(true)  // already the row's hint
            }
            if sets {
                Button(action: links.logSetChange) {
                    PanelRowLabel(
                        title: L10n.t("Log Set Change"), symbol: "bandage", shortcut: nil,
                        set: (pod: set?.pod == true, days: set))
                }
                .help(L10n.t("Logs a set change now and opens it, to correct or delete it"))
                .accessibilityHint(set?.spoken ?? "")
                .greyed(add.reason.map { Greyed(reason: $0) }, reason: .written)
            }
            Button(action: links.openTreatments) {
                PanelRowLabel(title: L10n.t("Treatments…"), symbol: "list.bullet", shortcut: nil)
            }
            if pump {
                Button(action: links.openPump) {
                    PanelRowLabel(title: L10n.t("Pump…"), symbol: "drop", shortcut: nil)
                }
            }
            Button(action: links.openReport) {
                PanelRowLabel(title: L10n.t("Glucose Report…"), symbol: "chart.bar.doc.horizontal", shortcut: nil)
            }
            Divider().padding(.vertical, 4)
            Button(action: links.openSettings) {
                PanelRowLabel(title: L10n.t("Settings…"), symbol: "gearshape", shortcut: "⌘,")
            }
            .keyboardShortcut(",", modifiers: .command)
        }
        .buttonStyle(PanelRowStyle())
    }
}

/// A menu item's look: symbol, title, the shortcut on the trailing edge (hidden from VoiceOver: it reads the
/// shortcut from the button itself).
private struct PanelRowLabel: View {
    let title: String
    let symbol: String
    let shortcut: String?
    /// The set's row: the card's own icon instead of the symbol, and the days left at the end (nil: no change known).
    var set: (pod: Bool, days: PumpPartLine?)?
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        HStack(spacing: 8) {
            Group {
                if let set, let cg = PumpPartLine.setIcon(pod: set.pod, size: 18, scale: 3) {
                    Image(nsImage: Self.template(cg, size: 18))
                } else {
                    Image(systemName: symbol)
                }
            }
            .frame(width: 18).accessibilityHidden(true)
            Text(title)
            Spacer(minLength: 8)
            if let days = set?.days {
                Text(days.text).fontWeight(.semibold).monospacedDigit()
                    .foregroundStyle(
                        PumpPartLine.color(days.level, dark: scheme == .dark).map { Color(cgColor: $0) } ?? .secondary
                    )
                    .accessibilityHidden(true)  // the row's hint says it
            }
            if let shortcut { Text(shortcut).foregroundStyle(.secondary).accessibilityHidden(true) }
        }
        .contentShape(Rectangle())
    }

    private static func template(_ cg: CGImage, size: CGFloat) -> NSImage {
        let image = NSImage(cgImage: cg, size: NSSize(width: size, height: size))
        image.isTemplate = true
        return image
    }
}

/// Full-width rows highlighted on hover and press like menu items, dimmed when disabled.
private struct PanelRowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View { Row(configuration: configuration) }

    private struct Row: View {
        let configuration: ButtonStyleConfiguration
        @Environment(\.isEnabled) private var isEnabled
        @Environment(\.isFocused) private var isFocused
        @State private var hovering = false

        var body: some View {
            // hover or Full Keyboard Access focus, in the system's menu selection colours
            let lit = (hovering || isFocused) && isEnabled
            configuration.label
                .padding(.horizontal, 6)
                .padding(.vertical, 4)
                .frame(maxWidth: .infinity, alignment: .leading)
                .foregroundStyle(lit ? Color(nsColor: .selectedMenuItemTextColor) : .primary)
                .background(
                    RoundedRectangle(cornerRadius: 5)
                        .fill(lit ? Color(nsColor: .selectedContentBackgroundColor) : .clear)
                        .opacity(configuration.isPressed ? 0.8 : 1)
                )
                .opacity(isEnabled ? 1 : 0.45)
                .onHover { hovering = $0 }
        }
    }
}

/// "Finish setup…" while a setup step is skipped or not reached; "Follow Someone…" when the walk is done but this
/// Mac follows nobody (after Stop following, a decline, a revoke).
private struct SetupRows: View {
    let links: PanelLinks
    let needsFollow: Bool

    var body: some View {
        if !links.setup.flow.isComplete {
            Button(L10n.t("Finish Setup…"), systemImage: "checklist", action: links.openSetup)
        } else if needsFollow {
            Button(L10n.t("Follow Someone…"), systemImage: "person.badge.plus", action: links.openFollow)
        }
    }
}

/// While the night alerts apply (#38): "Night alerts until 7:00" with Change… (Settings › Alerts, where its switch and
/// hours are). Nothing in the day.
private struct NightRow: View {
    let alerts: AlertController
    let open: (() -> Void)?

    var body: some View {
        if let until = alerts.ui.nightUntil {
            HStack {
                Label(MuteCopy.nightUntil(until: Clock.time(until)), systemImage: "moon.zzz")
                Spacer()
                if let open {
                    Button(L10n.t("Change…"), action: open)
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                        .accessibilityLabel(L10n.t("Night alerts: Change"))
                }
            }
        }
    }
}

/// A low of unknown age in the wearer's Dexcom app, or an old one that app still shows (SPEC §1): the notification's words,
/// and *Mute* while the low side has no row of its own below (`AlertBlocks`). It leaves with the next reading, or when its
/// alert ends.
private struct HeldLowNotice: View {
    let alerts: AlertController
    let low: AlertFiring
    let unit: GlucoseUnit
    let now: Date

    var body: some View {
        if let n = low.reading, low.doubt == .stillShown || now.timeIntervalSince(n.at) <= AlertEngine.freshness {
            let words = AlertText(language: .current, unit: unit)
            Notice(words.headline(low), text: words.body(low, now: now), tone: .error, boxed: true) {
                if !alerts.ui.quiets.contains(where: { $0.side == .low }) {
                    HStack { QuietMenu(alerts: alerts, side: .low, now: now) }
                        .fixedSize()
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                }
            }
        }
    }
}

/// Mute all and each side's quiet, with countdowns (`MuteCopy`) and their exits: Unmute (a side's Mute) or Alert Me
/// Anyway (a treatment or falling-back quiet), Remind as Usual / Remind Less, and the lengths to change or start a
/// mute; Mute all: Unmute and Change Time, or Mute All Alerts with a typed Custom… length.
private struct AlertBlocks: View {
    let alerts: AlertController
    let now: Date
    @Binding var custom: Bool
    /// How the readings come, at the end of the mute row (the owner, 2026-11-15); nil = not following.
    var path: PathBadge?

    var body: some View {
        let ui = alerts.ui
        if let until = ui.muteAllUntil, let line = MuteCopy.allLine(until: until, now: now) {
            // the line above its exits (as a side's): beside them, "1 h left" broke between "1" and "h"
            VStack(alignment: .leading, spacing: 4) {
                Label(line, systemImage: "bell.slash.fill")
                // what it covers: nothing still sounds here, and no other device is muted
                Text(L10n.t("Very low and no data included, on this Mac only"))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                HStack {
                    Button(L10n.t("Unmute")) { alerts.perform(.unmuteAll) }
                        .accessibilityLabel(L10n.t("Alerts: Unmute"))
                    Menu(L10n.t("Change Time")) {
                        MuteAllLengths(alerts: alerts, now: now, custom: $custom, offerCustom: true)
                    }
                    .fixedSize()
                    .accessibilityLabel(L10n.t("Alerts: Change time"))
                    if let path {
                        Spacer(minLength: 8)
                        path
                    }
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
        }
        ForEach(ui.quiets, id: \.kind) { q in
            VStack(alignment: .leading, spacing: 4) {
                if let reason = q.quiet, let line = MuteCopy.line(reason, side: q.side, now: now) {
                    Label(line, systemImage: "bell.slash")
                }
                if q.relaxMin > 0 {
                    Label(MuteCopy.sideLess(q.side, intervalMin: q.relaxMin), systemImage: "bell.badge.waveform")
                }
                HStack {
                    QuietMenu(alerts: alerts, side: q.side, now: now)
                }
                .fixedSize()
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
        }
        if ui.muteAllUntil == nil {
            HStack {
                Menu(L10n.t("Mute All Alerts")) {
                    MuteAllLengths(alerts: alerts, now: now, custom: $custom, offerCustom: true)
                }
                .fixedSize()
                if let path {
                    Spacer(minLength: 8)
                    path
                }
            }
        }
        if custom { CustomMuteAll(alerts: alerts, done: { custom = false }) }
    }
}

/// How the wearer's readings come now, at the end of the mute row (the owner, 2026-11-15: "know if the connection is
/// through nearby Bluetooth or internet"): the Bluetooth mark with *Nearby*, the globe with *Internet*, both in the
/// text's colour (the owner: "the normal text color, not colored"), or *Offline* in red, as Apple Watch marks its
/// iPhone or Wi-Fi link (a shape per path, never colour alone). A click opens Settings
/// › Following, where the Bluetooth line and its fixes are; VoiceOver reads it in words.
struct PathBadge: View {
    let path: LinkPath
    /// The site the readings come from (Nightscout), said in place of *Internet*.
    var site: String? = nil
    var open: (() -> Void)?

    var body: some View {
        let label = HStack(spacing: 4) {
            switch path {
            case .nearby: BluetoothGlyph().frame(width: 12, height: 12)
            case .internet: Image(systemName: "globe")
            case .offline: Image(systemName: "network.slash")
            }
            Text(word)
        }
        .font(.caption)
        .foregroundStyle(path == .offline ? AnyShapeStyle(.red) : AnyShapeStyle(.secondary))
        Button(action: { open?() }, label: { label })
            .buttonStyle(.plain)
            .allowsHitTesting(open != nil)
            .fixedSize()
            .help(help)
            .accessibilityLabel(help)
    }

    private var word: String {
        switch path {
        case .nearby: L10n.t("Nearby")
        case .internet: site ?? L10n.t("Internet")
        case .offline: L10n.t("Offline")
        }
    }

    private var help: String {
        switch path {
        case .nearby: L10n.t("Readings come over Bluetooth from their phone nearby")
        case .internet:
            site.map { L10n.t("Readings come from \($0) over the internet") }
                ?? L10n.t("Readings come over the internet")
        case .offline: L10n.t("No connection: new readings can't arrive")
        }
    }
}

/// A side's ways out, as buttons (the panel) or menu items (the pill's menu): Unmute / Alert Me Anyway, Remind as
/// Usual / Remind Less, and Change Time / Mute with the mute lengths.
struct QuietMenu: View {
    let alerts: AlertController
    let side: AlertSide
    let now: Date

    var body: some View {
        let q = alerts.ui.quiets.first { $0.side == side }
        let sideMuted: Bool = {
            if case .sideMuted = q?.quiet { return true }
            return false
        }()
        if let q, let quiet = q.quiet, MuteCopy.line(quiet, side: side, now: now) != nil {
            if sideMuted {
                Button(L10n.t("Unmute")) { alerts.perform(.unmute(side)) }
            } else if case .allMuted = quiet {
                EmptyView()
            } else {
                // a treatment or falling back keeps it quiet: the engine lifts that cover for this episode
                Button(L10n.t("Alert Me Anyway")) { alerts.perform(.unmute(side)) }
            }
        }
        if let q, q.relaxMin > 0 {
            Button(L10n.t("Remind as Usual")) { alerts.perform(.remindAsUsual(side)) }
        } else if q?.canRelax == true {
            Button(L10n.t("Remind Less")) { alerts.perform(.remindLess(side)) }
        }
        Menu(sideMuted ? L10n.t("Change Time") : L10n.t("Mute")) {
            ForEach(AlertLimits.mutePresets, id: \.self) { minutes in
                Button(MuteCopy.choice(minutes)) { alerts.perform(.mute(side, minutes: minutes)) }
            }
        }
        .accessibilityLabel(
            sideMuted
                ? L10n.t("\(MuteCopy.sideName(side)): Change time")
                : L10n.t("\(MuteCopy.sideName(side)): Mute"))
    }
}

/// Mute all's lengths: For 30 min … For 8 h, Until You Turn It Off, and Custom… (a typed length).
struct MuteAllLengths: View {
    let alerts: AlertController
    let now: Date
    @Binding var custom: Bool
    let offerCustom: Bool

    var body: some View {
        ForEach(AlertLimits.muteAllPresets.filter { $0 > 0 }, id: \.self) { minutes in
            Button(MuteCopy.choice(minutes)) {
                alerts.perform(.muteAll(until: now.addingTimeInterval(TimeInterval(minutes * 60))))
            }
        }
        Button(MuteCopy.menuForever()) { alerts.perform(.muteAll(until: muteAllForever)) }
        if offerCustom {
            Divider()
            Button(L10n.t("Custom…")) { custom = true }
        }
    }
}

/// Mute all for a typed length ("2 h 30 min", "90"), within the schema's range; Escape or Cancel closes it.
private struct CustomMuteAll: View {
    let alerts: AlertController
    let done: () -> Void
    @State private var text = ""
    @State private var invalid = false
    @FocusState private var focused: Bool

    private var range: ClosedRange<Int> { Int(SettingsSpec.muteAll.min)...Int(SettingsSpec.muteAll.max) }
    private var note: String {
        L10n.t("Enter \(Durations.text(range.lowerBound))–\(Durations.text(range.upperBound)), e.g. 1 h 30 min")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(L10n.t("Mute alerts for")).accessibilityHidden(true)
                TextInput(
                    label: L10n.t("Mute alerts for"),
                    text: Binding(
                        get: { text },
                        set: {
                            text = $0
                            invalid = false
                        })
                )
                .focused($focused)
                .onSubmit(commit)
                .accessibilityHint(note)
            }
            Text(note).font(.caption).foregroundStyle(invalid ? Color.red : Color.secondary)
            DialogButtons(
                L10n.t("Mute"), greyed: .unless(!text.isEmpty, L10n.t("Type for how long")), cancel: done,
                confirm: commit)
        }
        .onAppear { focused = true }
    }

    private func commit() {
        guard let m = Durations.parse(text), range.contains(m) else {
            invalid = true
            return
        }
        alerts.perform(.muteAll(until: Date().addingTimeInterval(TimeInterval(m * 60))))
        done()
    }
}

/// The reminder of an update a scheduled check found (gentle reminders: Sparkle's window comes up by itself only right
/// after launch or when the Mac was idle, never over what the person is doing). *Install…* brings the updater's window
/// with the notes and *Install Update* / *Install and Relaunch*; *Later* hides the row until the next check.
private struct UpdateRow: View {
    let updates: Updates

    var body: some View {
        if case .available(let version, let ready) = updates.reminder {
            HStack {
                Label(
                    ready
                        ? L10n.t("Sukrara \(version) is ready to install") : L10n.t("Sukrara \(version) is available"),
                    systemImage: "arrow.down.circle")
                Spacer()
                Button(L10n.t("Later")) { updates.later() }
                Button(L10n.t("Install…")) { updates.checkNow() }
                    .accessibilityHint(L10n.t("Shows what's new and installs it"))
            }
        }
    }
}
