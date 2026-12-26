// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Another source, from Settings: the first start's own pages in a sheet. The source in use goes on behind it, and closing
/// the sheet half-way changes nothing.
struct ChangeSourceFlow: View {
    enum Start: Hashable, Identifiable {
        case whose
        /// This iPhone's sensor is chosen and not paired yet.
        case sensor
        /// One of another brand; nil = which one is asked.
        case otherSensor(OtherSensorFamily?)
        /// A link was opened.
        case invite

        var id: Self { self }
    }

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var path: [StartStep]
    private let start: Start
    /// `invite`: whose, once it is looked up. The model forgets it with the answer, and the page is still there then.
    @State private var invite: InviteFacts?

    init(start: Start, path: [StartStep] = []) {
        self.start = start
        self.path =
            switch start {
            case .sensor: [.sensor(.scan(atOnce: true))]
            case .otherSensor(let family): [.sensor(family.map { .setUp($0) } ?? .others)]
            default: path
            }
    }

    var body: some View {
        NavigationStack(path: $path) {
            first
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { close }
                .navigationDestination(for: StartStep.self) { page($0) }
        }
        .onAppear { model.isChangingSource = true }
        .onDisappear { model.isChangingSource = false }
        .takesFiles()
        .onChange(of: model.openedInvite, initial: true) { take(model.openedInvite) }
        .onChange(of: path) { old, new in
            if old.contains(.openedInvite), !new.contains(.openedInvite) { model.leaveOpenedInvite() }
        }
        // asked: the request waits on home, or beside the source in use
        .onChange(of: model.asked) { if model.asked != nil { dismiss() } }
    }

    @ViewBuilder private var first: some View {
        if start != .invite {
            List { Section { WhoseRows() } }.navigationTitle("Whose glucose?")
        } else if let invite {
            // another link may be opened meanwhile: a page of its own
            FollowPage(invite: invite, whose: .theirs).id(invite)
        } else {
            OpenedInvitePage().onDisappear { model.leaveOpenedInvite() }
        }
    }

    private func take(_ opened: OpenedInvite?) {
        guard start == .invite else { return path = StartStep.path(path, with: opened) }
        switch opened {
        case .found(let found): invite = found
        case .lookingUp, .failed: invite = nil
        // not wanted; an answered one ends the sheet by the link's state
        case nil: if invite == nil { dismiss() }
        }
    }

    /// On the first page only: the others have iOS's way back, and the sheet goes away with a swipe down.
    private var close: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
    }

    @ViewBuilder private func page(_ step: StartStep) -> some View {
        switch step {
        case .whereFrom: WhereFromPage(chosen: scan)
        case .followSomeone(let whose): FollowSomeonePage(whose: whose, path: $path)
        case .findNearby(let whose): FindNearbyPage(whose: whose)
        case .scanCode(let whose): ScanCodePage(whose: whose, path: $path)
        case .follow(let invite, let whose): FollowPage(invite: invite, whose: whose)
        case .openedInvite: OpenedInvitePage()
        case .account(.lanJuggluco, let whose): JugglucoPage(whose: whose) { dismiss() }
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
        case .silentLow, .levels, .place: EmptyView()
        }
    }

    /// *Sukrara reads your sensor* is chosen.
    private func scan() {
        let isPaired = model.source.pairing == .paired
        if isPaired {
            dismiss()
        } else {
            path.append(model.phone.bluetooth == .notAsked ? .permissions : .sensor(.scan(atOnce: true)))
        }
    }
}
