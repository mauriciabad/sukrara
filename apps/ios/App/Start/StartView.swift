// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The first start: one question a page, iOS's own back button, and no way to a silent low by accident. It begins where
/// the facts say, so that one iOS ended goes on.
struct StartView: View {
    @Environment(AppModel.self) private var model
    @State private var path: [StartStep]
    /// Opened on a page of the debug builds, which stays.
    private let isFixed: Bool
    @State private var hasBegun = false

    init(path: [StartStep]? = nil) {
        self.path = path ?? []
        isFixed = path != nil
    }

    var body: some View {
        NavigationStack(path: $path) {
            WhosePage()
                .navigationDestination(for: StartStep.self) { step in
                    Group {
                        switch step {
                        case .whereFrom: WhereFromPage(chosen: goOn)
                        case .followSomeone(let whose): FollowSomeonePage(whose: whose, path: $path)
                        case .scanCode(let whose): ScanCodePage(whose: whose, path: $path)
                        case .follow(let invite, let whose): FollowPage(invite: invite, whose: whose)
                        case .openedInvite: OpenedInvitePage()
                        case .account(let kind, let whose): AccountPage(kind: kind, whose: whose, chosen: goOn)
                        case .silentLow: SilentLowPage { path.append(.permissions) }
                        case .permissions: PermissionsPage(refused: { path.append(.permissionsOff) }, goOn: settled)
                        case .permissionsOff: PermissionsOffPage(goOn: settled)
                        case .sensor(let step):
                            SensorStepPage(step: step) { answer in
                                switch answer {
                                case .next(let next): path.append(.sensor(next))
                                // set up before, the app is home by now
                                case .paired: if !model.phone.setUp { path.append(.levels) }
                                // this phone can still follow, or read an account
                                case .left: path = [.whereFrom]
                                }
                            }
                        case .levels: LevelsPage()
                        }
                    }
                    // the request is out: nothing before it can be answered again
                    .navigationBarBackButtonHidden(model.source.isLinked && path.count == 1 && !isFixed)
                }
        }
        .onChange(of: model.isReady && model.knowsPhone, initial: true) { _, isKnown in
            guard isKnown, !hasBegun, !isFixed else { return }
            hasBegun = true
            // whoever was quicker than iOS goes on from there
            if path.isEmpty || path == [.openedInvite] { begin() }
        }
        .onChange(of: model.openedInvite, initial: true) {
            if !isFixed { path = StartStep.path(path, with: model.openedInvite) }
        }
        .onChange(of: path) { old, new in
            if old.contains(.openedInvite), !new.contains(.openedInvite) { model.leaveOpenedInvite() }
        }
        // asked, also when the answer came after *Back*: the request is out, and the way on is after it
        .onChange(of: model.link.state) { if case .requested = model.link.state { goOn() } }
    }

    /// A link may have started the app: its invite lies on top.
    private func begin() {
        if let steps = StartStep.resumed(model.source, model.phone) {
            path = StartStep.path(steps, with: model.openedInvite)
        } else {
            Task { await model.finishSetUp() }
        }
    }

    /// The source is chosen. After *Follow* there is no way back to another one: the request is sent, and home has its
    /// *Cancel Request*.
    private func goOn() {
        guard let next = StartStep.afterSource(model.source, model.phone) else { return }
        if model.source.isLinked { path = [next] } else { path.append(next) }
    }

    /// The permissions are answered.
    private func settled() {
        if let next = StartStep.afterPermissions(model.source) {
            path.append(next)
        } else {
            Task { await model.finishSetUp() }
        }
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
    var isWorking = false

    var body: some View {
        ZStack {
            Text(title).fontWeight(.semibold).opacity(isWorking ? 0 : 1)
            // white on the button's fill, and no higher than the words
            if isWorking { ProgressView().controlSize(.regular).tint(.white) }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(title))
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
