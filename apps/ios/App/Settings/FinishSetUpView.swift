// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import WidgetKit

extension SetUpItem {
    var title: LocalizedStringResource {
        switch self {
        case .levels: .settings("Check Your Alert Levels")
        case .night: .settings("Night Alerts")
        case .share: .settings("Share with Someone")
        case .history: .settings("Bring Your History Back")
        case .widget: .settings("Add a Widget")
        case .pens: .settings("Insulin Pens")
        case .set: .settings("Infusion Set")
        }
    }

    var line: LocalizedStringResource {
        switch self {
        case .levels: .settings("At what glucose this iPhone alerts you")
        case .night: .settings("Other levels and alarms while you sleep")
        case .share: .settings("They see your glucose, and get its alerts")
        case .history: .settings("Older readings, from a file")
        case .widget: .settings("Your glucose on the Home Screen and the Lock Screen")
        case .pens: .settings("Hold a pen to the iPhone to log its doses")
        case .set: .settings("Choose yours, for reminders to change it")
        }
    }

    var icon: IconTile {
        switch self {
        case .levels: IconTile(mark: .symbol("bell.fill"), colour: .tileRed)
        case .night: IconTile(mark: .symbol("moon.fill"), colour: .tileNavy)
        case .share: IconTile(mark: .symbol("person.2.fill"), colour: .tileGreen)
        case .history: IconTile(mark: .symbol("clock.arrow.circlepath"), colour: .tileGrey)
        case .widget: IconTile(mark: .symbol("square.grid.2x2.fill"), colour: .tileBlue)
        case .pens: IconTile(mark: .own("dia-pen"), colour: .tileBlue)
        case .set: IconTile(mark: .own("dia-set"), colour: .tilePurple)
        }
    }
}

extension AppModel {
    /// What *Finish Setting Up* goes by. `hasWidget`: what iOS said.
    func setUpFacts(hasWidget: Bool? = nil) -> SetUpFacts {
        SetUpFacts(
            kept: doors.settings.kept, phone: phone, source: source, settingsFromThem: alerts.settingsFromThem,
            nightIsOn: alerts.rules.night.on, sharing: sharing, hasWidget: hasWidget,
            canImport: fileDesk != nil && importRefusal == nil, readsPens: SetUpPlace.row(.pens, self) != nil,
            hasSet: pump.source != nil && SetUpPlace.row(.set, self) != nil)
    }
}

/// A page that a package brings, if it can be used here now.
enum SetUpPlace {
    static func row(_ page: SettingsPage, _ model: AppModel) -> SettingsRow? {
        // *Finish Setting Up* is a row too, and this is asked for it
        AllPlaces.settings(model, without: SettingsPlaces.self)
            .first { $0.place == .at(page) && $0.why == nil && $0.view != nil }
    }
}

/// *Finish Setting Up*, as iOS has it: what was put off or never asked, each with its page. A row goes once it is done, or
/// once its page was opened: all of it is in Settings too.
struct FinishSetUpView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase
    @State private var hasWidget: Bool?
    @State private var removed: SetUpItem?

    var body: some View {
        let open = model.setUpFacts(hasWidget: hasWidget).open
        List {
            Section {
                ForEach(open) { item in
                    // by its value: the row goes while its page is open
                    NavigationLink(value: item) {
                        HelpRow(title: Text(item.title), line: Text(item.line), icon: item.icon)
                    }
                    .swipeActions {
                        if item.canClose {
                            Button(.settings("Not Now")) {
                                model.doors.settings.close(item)
                                removed = item
                            }
                            .tint(.tileGrey)
                        }
                    }
                }
            } footer: {
                if !open.isEmpty {
                    Text(.settings("All of this is in Settings too. Swipe left on what you don't need."))
                }
            }
        }
        .overlay {
            if open.isEmpty {
                ContentUnavailableView {
                    Label(.settings("All Set Up"), systemImage: "checkmark.circle")
                } description: {
                    Text(.settings("Everything can be changed in Settings."))
                }
            }
        }
        .navigationDestination(for: SetUpItem.self) { SetUpPage(item: $0) }
        .animation(.default, value: open)
        .safeAreaBar(edge: .bottom) {
            if let removed {
                UndoneBar(text: Text(removed.title)) {
                    model.doors.settings.bringBack(removed)
                    self.removed = nil
                }
            }
        }
        .task(id: removed) {
            try? await Task.sleep(for: .seconds(8))
            if !Task.isCancelled { removed = nil }
        }
        .navigationTitle(Text(.settings("Finish Setting Up")))
        .navigationBarTitleDisplayMode(.inline)
        .task(id: phase) {
            hasWidget = (try? await WidgetCenter.shared.currentConfigurations()).map { !$0.isEmpty }
        }
    }
}

/// The page of one of them.
private struct SetUpPage: View {
    let item: SetUpItem
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Group {
            switch item {
            case .levels: LevelsPage(goOn: { dismiss() })
            case .night: NightFromSetUp(model: model)
            case .share: SharingView()
            case .history: FilesView()
            case .widget: WidgetsView()
            case .pens: SetUpPlace.row(.pens, model)?.view?()
            case .set: SetUpPlace.row(.set, model)?.view?()
            }
        }
        // opened: seen
        .onDisappear { model.doors.settings.close(item) }
    }
}

/// *Night Alerts* without the page of all alerts before it.
private struct NightFromSetUp: View {
    @State private var draft: AlertsDraft

    init(model: AppModel) { draft = AlertsDraft(model) }

    var body: some View { NightAlertsView(draft: draft).alertsPages(draft).changesAlerts(draft) }
}

/// What was just taken away, with the way back.
struct UndoneBar: View {
    let text: Text
    let undo: () -> Void

    var body: some View {
        HStack {
            text.lineLimit(1)
            Spacer()
            Button(.settings("Undo"), action: undo).fontWeight(.semibold)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 14)
        .glassEffect(.regular, in: .capsule)
        .padding(.horizontal)
        .padding(.bottom, 8)
        .transition(.move(edge: .bottom).combined(with: .opacity))
    }
}

/// Home's card while the alert levels were never confirmed.
struct LevelsCard: View {
    @Environment(AppModel.self) private var model
    @State private var isOpen = false

    var body: some View {
        let rules = model.alerts.rules
        let unit = model.look.unit
        Block(
            title: Text(.settings("Check Your Alert Levels")),
            line: Text(
                .settings(
                    "This iPhone alerts below \(Words.levelValue(.low, rules[.low].threshold, unit)) and from \(Words.levelValue(.high, rules[.high].threshold, unit)). Nobody has confirmed it yet."
                ))
        ) {
            Image(systemName: "bell.badge").foregroundStyle(.tint)
        } buttons: {
            ButtonPair {
                Button {
                    isOpen = true
                } label: {
                    WideLabel(verbatim: String(localized: .settings("Check")), colour: .accentColor)
                }
                .blockButton(.accentColor)
                Button {
                    model.doors.settings.askLater(at: model.now)
                } label: {
                    WideLabel(verbatim: String(localized: .settings("Not Now")))
                }
                .blockButton()
            }
        }
        .sheet(isPresented: $isOpen) {
            NavigationStack {
                LevelsPage(goOn: { isOpen = false })
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(.settings("Close"), systemImage: "xmark", role: .close) { isOpen = false }
                        }
                    }
            }
        }
    }
}
