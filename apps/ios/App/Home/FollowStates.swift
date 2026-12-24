// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Asked to follow, not answered: who, and the code they may ask for.
struct WaitingView: View {
    let name: String?
    let code: String?
    @Environment(AppModel.self) private var model
    @State private var isAsking = false
    @State private var problem: Problem?

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                PersonPicture(name: name, side: 84).padding(.bottom, 10)
                Text("Waiting for \(Words.person(name)) to allow you").font(.title2.bold())
                Text(
                    "Their glucose appears here as soon as they do. You can use other apps, but don't swipe Sukrara away."
                )
                .foregroundStyle(.secondary)
                if let code {
                    Text("If \(Words.person(name)) asks for a code")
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
        .toolbarVisibility(.hidden, for: .navigationBar)
        .problemAlert($problem)
    }
}

/// Following ended without this person ending it: why, and the way on.
struct FollowEndedView: View {
    let state: LinkFacts.State
    let name: String?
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
            Text("Ask them for a new invite if you should see their glucose. Sukrara doesn't alert you until then.")
        } actions: {
            Button {
                Task { problem = await model.stopFollowing() }
            } label: {
                Text("Start Again").fontWeight(.semibold)
            }
            .mainButton()
        }
        .toolbarVisibility(.hidden, for: .navigationBar)
        .problemAlert($problem)
    }

    private var title: LocalizedStringKey {
        let who = Words.person(name)
        return switch state {
        case .declined: "\(who) didn't allow this phone"
        case .inviteUsed: "Another device used this invite"
        case .inviteExpired: "This invite is too old"
        case .revoked, .none, .requested, .following: "\(who) stopped sharing with this phone"
        }
    }
}

/// Who you follow, how it arrives, and the way out.
struct FollowingView: View {
    @Environment(AppModel.self) private var model
    @State private var isAsking = false
    @State private var problem: Problem?

    var body: some View {
        let who = Words.person(model.glucose.name)
        List {
            Section {
                LabeledContent("Last heard") {
                    Text(
                        verbatim: model.link.heard.map {
                            Words.spokenTimeAndAge(Int64($0.timeIntervalSince1970), now: model.now)
                        }
                            ?? Words.lastHeard(nil, now: model.now))
                }
                LabeledContent("Arrives") { Text(path) }
                if let me = model.link.me { LabeledContent("Your Name") { Text(verbatim: me) } }
                LabeledContent("Can Add Treatments") { Text(model.link.canWrite ? "Yes" : "No") }
            } footer: {
                Text("\(who) decides what you can see and add, in Settings › Sharing on their phone.")
            }
            Section {
                Button("Stop Following", role: .destructive) { isAsking = true }
                    .confirmationDialog(
                        "Stop following \(who)?", isPresented: $isAsking, titleVisibility: .visible
                    ) {
                        Button("Stop Following", role: .destructive) {
                            Task { problem = await model.stopFollowing() }
                        }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text("Their glucose and alerts stop here. To follow again you need a new invite.")
                    }
            }
        }
        .navigationTitle(Text(verbatim: who))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
    }

    private var path: LocalizedStringKey {
        switch model.link.path {
        case .internet: "Through the internet"
        case .nearby: "Over Bluetooth"
        case .offline: "Not now"
        }
    }
}
