// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// One follower: what they may do, since when, and the end of it.
struct FollowerView: View {
    let id: Follower.ID
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var isStopping = false
    @State private var problem: Problem?

    var body: some View {
        let facts = model.sharing
        Group {
            if let facts, let follower = facts.followers.first(where: { $0.id == id }) { page(facts, follower) }
        }
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
        // removed here, or they left: nobody is left on this page
        .onChange(of: facts?.followers.contains { $0.id == id }) { _, isThere in if isThere != true { dismiss() } }
    }

    private func page(_ facts: SharingFacts, _ follower: Follower) -> some View {
        let name = Words.name(follower.name)
        let lock = Greyed(facts.lock) {}
        return List {
            Section {
                VStack(spacing: 8) {
                    PersonPicture(name: Words.given(follower.name), side: 84)
                    Text(verbatim: name).font(.title2.bold()).accessibilityAddTraits(.isHeader)
                }
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            if let updatesThere = follower.updatesThere {
                Section {
                    Label(
                        updatesThere ? "\(name) needs to update Sukrara" : "Update Sukrara on This iPhone",
                        systemImage: "arrow.down.app")
                } footer: {
                    if updatesThere {
                        Text("Their Sukrara is older than this one. Until they update it, they may get nothing.")
                    } else {
                        Text("Theirs is newer than this one. Until you update it, they may get nothing.")
                    }
                }
            }
            Section {
                AskedToggle(isOn: follower.canAdd, problem: $problem) {
                    await model.set(canAdd: $0, for: follower)
                } label: {
                    Text("Can Add Treatments")
                }
                .greyed(lock)
            } footer: {
                Text("The carbs, insulin and notes they add appear in your log.")
            }
            Section {
                LabeledContent("Follows You Since") {
                    Text(follower.since, format: .dateTime.day().month(.wide).year())
                }
            } footer: {
                Text(
                    "Sukrara can't know whether \(name) has looked at it. To be sure that it works, ask them for the time of the last reading: it is the same on both phones."
                )
            }
            Section {
                Button("Stop Sharing", role: .destructive) { isStopping = true }
                    .greyedInList(lock)
                    .modifier(
                        StopsSharing(follower: follower, count: facts.followers.count, isAsking: $isStopping))
            }
        }
    }
}

/// How the followers see you: kept with ✓.
struct SharedNamePage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var work = PageWork()
    @State private var problem: Problem?
    @FocusState private var isTyping: Bool

    var body: some View {
        let now = model.sharing?.name ?? ""
        let new = SharedName.clean(name)
        List {
            Section {
                TextField("Your Name", text: $name)
                    .textContentType(.givenName)
                    .submitLabel(.done)
                    .focused($isTyping)
                    .onSubmit(keep)
                    .greyed(Greyed(model.sharing?.lock) {})
            } footer: {
                if new.isEmpty {
                    Text("Your followers need a name to know whose glucose it is.")
                } else {
                    Text("Your followers see it as soon as you change it.")
                }
            }
        }
        .navigationTitle("Your Name")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !new.isEmpty, new != now {
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm, action: keep).tint(.prominent)
                }
            }
        }
        .onAppear {
            name = now
            isTyping = model.sharing?.lock == nil
        }
        .problemAlert($problem)
        .ends(work)
    }

    private func keep() {
        let new = SharedName.clean(name)
        guard !new.isEmpty else { return }
        guard new != model.sharing?.name else { return dismiss() }
        work.run {
            await model.set(name: new)
        } then: {
            problem = $0
            if $0 == nil { dismiss() }
        }
    }
}
