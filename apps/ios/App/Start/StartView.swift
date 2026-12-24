// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The steps of the first start. A follower: invite, silent mode, permissions, home. Someone with a sensor: where from,
/// silent mode, permissions, the scan (and the Libre app, if it has the sensor), levels, home.
enum StartStep: Hashable {
    case whereFrom
    case followSomeone
    case scanCode
    case follow(InviteFacts)
    case silentLow(Whose)
    case permissions(Whose)
    case permissionsOff(Whose)
    case scanSensor
    case libreAppHasIt
    case stopLibreApp
    case levels

    /// What comes when the permissions are settled: a follower is done.
    static func afterPermissions(_ whose: Whose) -> StartStep? { whose == .yours ? .scanSensor : nil }
}

/// The first start: one question a page, iOS's own back button, and no way to a silent low by accident.
struct StartView: View {
    @Environment(AppModel.self) private var model
    @State private var path: [StartStep]

    init(path: [StartStep] = []) { self.path = path }

    var body: some View {
        NavigationStack(path: $path) {
            WhosePage(path: $path)
                .navigationDestination(for: StartStep.self) { step in
                    switch step {
                    case .whereFrom: WhereFromPage(path: $path)
                    case .followSomeone: FollowSomeonePage(path: $path)
                    case .scanCode: ScanCodePage(path: $path)
                    case .follow(let invite): FollowPage(invite: invite, path: $path)
                    case .silentLow(let whose): SilentLowPage(whose: whose, path: $path)
                    case .permissions(let whose): PermissionsPage(whose: whose, path: $path)
                    case .permissionsOff(let whose): PermissionsOffPage(whose: whose, path: $path)
                    case .scanSensor: ScanSensorPage(path: $path)
                    case .libreAppHasIt: LibreAppHasItPage(path: $path)
                    case .stopLibreApp: StopLibreAppPage(path: $path)
                    case .levels: LevelsPage()
                    }
                }
        }
        // the invite's link starts at *Follow Ana?*
        .onChange(of: model.opened, initial: true) {
            guard let invite = model.opened else { return }
            path = [.follow(invite)]
            model.opened = nil
        }
    }
}

/// A page of the first start: a question as its title, a line, rows, and the buttons at the bottom.
struct StartPage<Rows: View, Buttons: View>: View {
    let title: Text
    var line: Text?
    @ViewBuilder let rows: Rows
    @ViewBuilder let buttons: Buttons

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    title.font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    if let line { line.foregroundStyle(.secondary) }
                }
                .listRowInsets(EdgeInsets(top: 0, leading: 8, bottom: 0, trailing: 8))
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }
            rows
        }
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
            if isWorking { ProgressView() }
        }
        .frame(maxWidth: .infinity)
    }
}

/// A row that leads on: its icon, what it is, a line.
struct ChoiceRow<Icon: View>: View {
    let title: LocalizedStringKey
    var line: LocalizedStringKey?
    let action: () -> Void
    @ViewBuilder let icon: Icon

    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                icon
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).foregroundStyle(.primary)
                    if let line { Text(line).font(.subheadline).foregroundStyle(.secondary) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
                Image(systemName: "chevron.forward")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(.tertiary)
                    .accessibilityHidden(true)
            }
            .contentShape(.rect)
        }
        .tint(.primary)
    }
}

/// *Whose glucose will Sukrara show?*
private struct WhosePage: View {
    @Binding var path: [StartStep]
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
            Section {
                ChoiceRow(title: "Yours", line: "From your sensor, or an account that has it") {
                    path.append(.whereFrom)
                } icon: {
                    Image(systemName: "person.fill").font(.title2).foregroundStyle(Color.accentColor).frame(width: 40)
                }
                ChoiceRow(title: "Someone else's", line: "Someone you care for, from their Sukrara") {
                    path.append(.followSomeone)
                } icon: {
                    Image(systemName: "person.2.fill").font(.title2).foregroundStyle(Color.accentColor).frame(width: 40)
                }
            } footer: {
                Text("You can change it any time in Settings › Source.")
            }
            Section {
            } footer: {
                Text(
                    "Sukrara isn't a medical device: values can be wrong, late or missing, and alerts may not ring. Check your sensor's app or a meter, and ask your doctor, before you decide on a treatment."
                )
            }
        }
        .toolbarVisibility(.hidden, for: .navigationBar)
    }
}
