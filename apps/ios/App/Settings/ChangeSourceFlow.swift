// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Another source, from Settings: the first start's own pages in a sheet. The source in use goes on behind it, and closing
/// the sheet half-way changes nothing.
struct ChangeSourceFlow: View {
    enum Start: String, Identifiable {
        case whose
        /// This iPhone's sensor is chosen and not paired yet.
        case sensor

        var id: Self { self }
    }

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var path: [StartStep]

    init(start: Start, path: [StartStep] = []) {
        self.path = start == .sensor ? [.sensor(.scan(atOnce: true))] : path
    }

    var body: some View {
        NavigationStack(path: $path) {
            List { Section { WhoseRows() } }
                .navigationTitle("Whose glucose?")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { close }
                .navigationDestination(for: StartStep.self) { page($0) }
        }
        // asked: the request waits on home, or beside the source in use
        .onChange(of: model.link.state) { if case .requested = model.link.state { dismiss() } }
    }

    /// On the first page only: the others have iOS's way back, and the sheet goes away with a swipe down.
    private var close: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
    }

    @ViewBuilder private func page(_ step: StartStep) -> some View {
        switch step {
        case .whereFrom: WhereFromPage(chosen: scan)
        case .followSomeone(let whose): FollowSomeonePage(whose: whose, path: $path)
        case .scanCode(let whose): ScanCodePage(whose: whose, path: $path)
        case .follow(let invite, let whose): FollowPage(invite: invite, whose: whose)
        case .account(let kind, let whose): AccountPage(kind: kind, whose: whose) { dismiss() }
        case .permissions:
            PermissionsPage(
                refused: { path.append(.permissionsOff) }, goOn: { path.append(.sensor(.scan(atOnce: true))) })
        case .permissionsOff: PermissionsOffPage { path.append(.sensor(.scan(atOnce: true))) }
        case .sensor(let step):
            SensorStepPage(step: step) { answer in
                switch answer {
                case .next(let next): path.append(.sensor(next))
                case .paired: dismiss()
                case .left: path = [.whereFrom]
                }
            }
        // only the first start asks these
        case .silentLow, .levels: EmptyView()
        }
    }

    /// *Sukrara reads your sensor* is chosen.
    private func scan() {
        let isPaired = model.source.pairing == .paired
        if isPaired { dismiss() } else {
            path.append(model.phone.bluetooth == .notAsked ? .permissions : .sensor(.scan(atOnce: true)))
        }
    }
}
