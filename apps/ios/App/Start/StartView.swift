// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The first start: one question a page, iOS's own back button, and no way to a silent low by accident. It begins where
/// the facts say, so that one iOS ended goes on.
struct StartView: View {
    @Environment(AppModel.self) private var model
    @State private var way: StartWay
    /// Opened on a page of the debug builds, which stays.
    private let isFixed: Bool

    init(path: [StartStep]? = nil) {
        way = StartWay(path: path ?? [])
        isFixed = path != nil
    }

    var body: some View {
        NavigationStack(path: $way.path) {
            WhosePage()
                .navigationDestination(for: StartStep.self) { step in
                    Group {
                        switch step {
                        case .whereFrom: WhereFromPage(chosen: goOn)
                        case .followSomeone(let whose): FollowSomeonePage(whose: whose, path: $way.path)
                        case .findNearby(let whose): FindNearbyPage(whose: whose)
                        case .scanCode(let whose): ScanCodePage(whose: whose, path: $way.path)
                        case .follow(let invite, let whose): FollowPage(invite: invite, whose: whose)
                        case .openedInvite: OpenedInvitePage()
                        case .account(.lanJuggluco, let whose): JugglucoPage(whose: whose, chosen: goOn)
                        case .account(let kind, let whose): AccountPage(kind: kind, whose: whose, chosen: goOn)
                        case .silentLow: SilentLowPage { way.path.append(.permissions) }
                        case .permissions: PermissionsPage(refused: { way.path.append(.permissionsOff) }, goOn: settled)
                        case .permissionsOff: PermissionsOffPage(goOn: settled)
                        case .sensor(let step):
                            SensorStepPage(step: step) { answer in
                                switch answer {
                                case .next(let next): way.path.append(.sensor(next))
                                // set up before, the app is home by now
                                case .paired: if !model.phone.setUp { way.path.append(.levels) }
                                // this phone can still follow, or read an account
                                case .left: way.path = [.whereFrom]
                                }
                            }
                        case .levels: LevelsPage(goOn: end)
                        case .place(let id, let isOffered):
                            AllPlaces.start(model).first { $0.id == id }?.view(isOffered ? answered : end)
                        }
                    }
                    // the request is out: nothing before it can be answered again
                    .navigationBarBackButtonHidden(model.source.isLinked && way.path.count == 1 && !isFixed)
                }
        }
        .onChange(of: model.wayFacts, initial: true) {
            if !isFixed, way.take(model.wayFacts) { Task { await model.finishSetUp() } }
        }
        .onChange(of: way.path) { old, new in
            if old.contains(.openedInvite), !new.contains(.openedInvite) { model.leaveOpenedInvite() }
        }
    }

    /// The source is chosen.
    private func goOn() { way.chosen(model.source, model.phone) }

    /// The permissions are answered.
    private func settled() {
        if let next = StartStep.afterPermissions(model.source, model.phone) {
            way.path.append(next)
        } else {
            end()
        }
    }

    /// Everything is asked but what the packages ask; then home.
    private func end() {
        let next = AllPlaces.start(model).lazy.filter { $0.offer == nil }.map {
            StartStep.place($0.id, isOffered: false)
        }
        .first { !way.path.contains($0) }
        if let next { way.path.append(next) } else { Task { await model.finishSetUp() } }
    }

    /// What was offered on the first page is done: it may have brought a source.
    private func answered() {
        if model.source.person == nil { way.path = [] } else { goOn() }
    }
}

/// A page of the first start: a question as its title, a line, rows, and the buttons at the bottom.
struct StartPage<Rows: View, Buttons: View>: View {
    let title: Text
    var line: Text?
    /// The line is about safety: not in grey, which is too light for it.
    var isLineSafety = false
    @ViewBuilder let rows: Rows
    @ViewBuilder let buttons: Buttons
    @Environment(AppModel.self) private var model

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    title.font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    if let line { line.foregroundStyle(isLineSafety ? .primary : .secondary) }
                }
                .listRowInsets(EdgeInsets(top: 0, leading: 8, bottom: 0, trailing: 8))
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }
            rows
            // over home, which has it, the same pages are a sheet
            if model.page == .start { WaitingFile() }
        }
        // with large text the end of a page lies under its buttons: this shows that there is more
        .scrollIndicatorsFlash(onAppear: true)
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaBar(edge: .bottom) {
            VStack(spacing: 4) { buttons }
                .padding(.horizontal, 28)
                .padding(.bottom, 8)
        }
    }
}

/// The main button's label: the whole width, and a spinner while it works.
struct MainLabel: View {
    let title: LocalizedStringKey
    /// Where its words are; nil = with most of the app's.
    var table: String?
    var isWorking = false

    var body: some View {
        ZStack {
            Text(title, tableName: table).fontWeight(.semibold).opacity(isWorking ? 0 : 1)
            // white on the button's fill, and no higher than the words
            if isWorking { ProgressView().controlSize(.regular).tint(.white) }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(title, tableName: table))
    }
}

/// The label of a choice: its icon, what it is, a line. In a `NavigationLink` where it opens a page, in a button where it
/// does something here.
struct ChoiceLabel<Icon: View>: View {
    let title: LocalizedStringKey
    var line: LocalizedStringKey?
    @ViewBuilder let icon: Icon

    var body: some View {
        HStack(spacing: 14) {
            icon
            VStack(alignment: .leading, spacing: 2) {
                Text(title).foregroundStyle(.primary)
                if let line { Text(line).font(.subheadline).foregroundStyle(.secondary) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

/// *Whose glucose will Sukrara show?*
private struct WhosePage: View {
    @Environment(AppModel.self) private var model
    @ScaledMetric(relativeTo: .title) private var side: CGFloat = 72

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 20) {
                    Image("sukrara")
                        .resizable()
                        .scaledToFit()
                        .padding(side * 0.16)
                        .foregroundStyle(.white)
                        .frame(width: side, height: side)
                        .background(
                            LinearGradient(colors: [.tileTeal, .tileNavy], startPoint: .top, endPoint: .bottom),
                            in: .rect(cornerRadius: side * 0.24)
                        )
                        .accessibilityHidden(true)
                    Text("Whose glucose will Sukrara show?").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                }
                .listRowInsets(EdgeInsets(top: 0, leading: 8, bottom: 0, trailing: 8))
                .listRowBackground(Color.clear)
            }
            Section { WhoseRows() }
            WaitingFile()
            let offered = AllPlaces.start(model).filter { $0.offer != nil }
            if !offered.isEmpty {
                Section { ForEach(offered) { OfferedRow(place: $0) } }
            }
            Section {
            } footer: {
                Text(
                    "Sukrara isn't a medical device: values can be wrong, late or missing, and alerts may not ring. Check your sensor's app or a meter, and ask your doctor, before you decide on a treatment."
                )
                // `.primary` would be the footer's own grey
                .foregroundStyle(Color.primary)
            }
        }
        .toolbarVisibility(.hidden, for: .navigationBar)
    }
}

/// A package's step, for who wants it.
private struct OfferedRow: View {
    let place: StartPlace

    var body: some View {
        if let offer = place.offer {
            NavigationLink(value: StartStep.place(place.id, isOffered: true)) {
                HStack(spacing: 14) {
                    Image(systemName: offer.symbol).font(.title2).foregroundStyle(Color.accentColor).frame(width: 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(offer.title)
                        Text(offer.line).font(.subheadline).foregroundStyle(.secondary)
                    }
                    .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
                }
                .accessibilityElement(children: .combine)
            }
        }
    }
}

/// Yours, or someone else's: in the first start and where the source is changed.
struct WhoseRows: View {
    var body: some View {
        NavigationLink(value: StartStep.whereFrom) {
            ChoiceLabel(title: "Yours", line: "From your sensor, or an account that has it") {
                Image(systemName: "person.fill").font(.title2).foregroundStyle(Color.accentColor)
                    .frame(width: 40)
            }
        }
        NavigationLink(value: StartStep.followSomeone(.theirs)) {
            ChoiceLabel(title: "Someone else's", line: "Someone you care for, from their Sukrara") {
                Image(systemName: "person.2.fill").font(.title2).foregroundStyle(Color.accentColor)
                    .frame(width: 40)
            }
        }
    }
}
