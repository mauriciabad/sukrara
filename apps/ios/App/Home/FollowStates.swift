// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Asked to follow, not answered: who, and the code they may ask for.
struct WaitingView: View {
    let who: Followed
    let code: String?
    @Environment(AppModel.self) private var model
    @State private var isAsking = false
    @State private var problem: Problem?

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                PersonPicture(name: who.name, picture: model.link.picture, side: 84).padding(.bottom, 10)
                Text(title).font(.title2.bold()).accessibilityAddTraits(.isHeader)
                Text(line).foregroundStyle(.secondary)
                if let code {
                    Text("If \(Words.person(who)) asks for a code")
                        .foregroundStyle(.secondary)
                        .padding(.top, 16)
                    Text(verbatim: code)
                        .font(.title.monospacedDigit().weight(.semibold))
                        .speechSpellsOutCharacters()
                }
                Button("Cancel Request") { isAsking = true }
                    .quietButton()
                    .padding(.top, 24)
                    .confirmationDialog("Cancel the request?", isPresented: $isAsking, titleVisibility: .visible) {
                        Button("Cancel Request", role: .destructive) {
                            Task { problem = await model.stopFollowing() }
                        }
                        Button("Keep Waiting", role: .cancel) {}
                    }
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 36)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .waitingFileBelow()
        .toolbarVisibility(.hidden, for: .navigationBar)
        .problemAlert($problem)
    }

    private var title: LocalizedStringKey {
        switch who.whose {
        case .theirs: "Waiting for \(Words.person(who)) to allow you"
        case .yours: "Allow this iPhone on your other phone"
        }
    }

    private var line: LocalizedStringKey {
        switch who.whose {
        case .theirs:
            "Their glucose appears here as soon as they do. You can use other apps, but don't swipe Sukrara away."
        case .yours:
            "Your glucose appears here as soon as you do. You can use other apps, but don't swipe Sukrara away."
        }
    }
}

/// Following ended without this person ending it: why, and the way on.
struct FollowEndedView: View {
    let state: LinkFacts.State
    let who: Followed
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    var body: some View {
        ContentUnavailableView {
            Label {
                Text(title)
            } icon: {
                Image(systemName: "person.crop.circle.badge.xmark")
            }
        } description: {
            switch who.whose {
            case .theirs:
                Text("Ask them for a new invite if you should see their glucose. Sukrara doesn't alert you until then.")
            case .yours:
                Text("Create a new invite there to see your glucose here. Sukrara doesn't alert you until then.")
            }
        } actions: {
            Button {
                Task { problem = await model.stopFollowing() }
            } label: {
                Text("Start Again").fontWeight(.semibold)
            }
            .mainButton()
        }
        .waitingFileBelow()
        .toolbarVisibility(.hidden, for: .navigationBar)
        .problemAlert($problem)
    }

    private var title: LocalizedStringKey {
        let who = Words.sentence(who)
        return switch state {
        case .declined: "\(who) didn't allow this phone"
        case .inviteUsed: "Another device used this invite"
        case .inviteExpired: "This invite is too old"
        case .broken: "Following stopped on this iPhone"
        case .revoked, .none, .requested, .following: "\(who) stopped sharing with this phone"
        }
    }
}

/// Who you follow, how it arrives, and the way out.
struct FollowingView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var isAsking = false
    @State private var problem: Problem?

    var body: some View {
        let who = model.followed
        List {
            Section {
                LabeledContent("Last Heard") {
                    EveryMinute { now in
                        Text(
                            verbatim: model.link.heard.map {
                                Words.spokenTimeAndAge(Int64($0.timeIntervalSince1970), now: now)
                            }
                                ?? Words.lastHeard(nil, now: now))
                    }
                }
                LabeledContent("Arrives") { Text(path) }
                NavigationLink {
                    HowYouAppearView()
                } label: {
                    LabeledContent("How You Appear") { Text(verbatim: model.link.me ?? "") }
                }
                LabeledContent("Can Add Treatments") { Text(model.link.canWrite ? "Yes" : "No") }
            } footer: {
                switch who.whose {
                case .theirs:
                    Text(
                        "\(Words.sentence(who)) decides what you can see and add, in Settings › Sharing on their phone."
                    )
                case .yours:
                    Text("You decide what this iPhone sees and adds, in Settings › Sharing on your other phone.")
                }
            }
            FollowedNearbySection()
            TheirSourceSections()
            Section {
                Button("Stop Following", role: .destructive) { isAsking = true }
                    .confirmationDialog(
                        "Stop following \(Words.person(who))?", isPresented: $isAsking, titleVisibility: .visible
                    ) {
                        Button("Stop Following", role: .destructive) {
                            Task { problem = await model.stopFollowing() }
                        }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text("Glucose and alerts stop here. To follow again you need a new invite.")
                    }
            }
        }
        .navigationTitle(Text(verbatim: Words.pageTitle(who)))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
        // it ended meanwhile, here or on their phone: home says how, and there is nobody left on this page
        .onChange(of: model.link.state) { if model.link.state != .following { dismiss() } }
    }

    private var path: LocalizedStringKey {
        switch model.link.path {
        case .internet: "Through the internet"
        case .nearby: "Over Bluetooth"
        case .offline: "Offline"
        }
    }
}
