// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraShare
import SwiftUI

/// Settings › Sharing: who sees your glucose, who asks to, whether it goes out, and the ways to begin and to end it.
struct SharingView: View {
    @Environment(AppModel.self) private var model
    @State private var sheet: InviteSheet.Start?
    @State private var problem: Problem?
    @State private var work = PageWork()
    @State private var isStopping = false
    @State private var isGoingOn = false

    enum Page: Hashable {
        case follower(Follower.ID)
        case name
        case source
        case interval
        case backup, bring, past
    }

    var body: some View {
        Group {
            if let facts = model.sharing {
                switch facts.page {
                case .starting: ProgressView("Starting…").frame(maxWidth: .infinity, maxHeight: .infinity)
                case .locked: locked
                case .stuck: stuck
                case .broken: broken
                case .older: older(facts)
                case .nobody(let isYours): nobody(facts, isYours: isYours)
                case .people: people(facts)
                }
            }
        }
        .navigationTitle("Sharing")
        .navigationBarTitleDisplayMode(.inline)
        .sharingPages()
        .sheet(item: $sheet) { InviteSheet(start: $0) }
        .problemAlert($problem)
        .ends(work)
        // not before: it would go from under their eyes
        .onDisappear { Task { await model.sawWhoLeft() } }
    }

    // MARK: Without anybody

    private func nobody(_ facts: SharingFacts, isYours: Bool) -> some View {
        ContentUnavailableView {
            Label(
                facts.state == .sharing ? "Nobody Follows You Now" : "Nobody Follows You Yet",
                systemImage: "person.2")
        } description: {
            Text(
                "Invite your family, your partner or the school: they see your glucose on their phone or computer, and Sukrara alerts them too."
            )
            if !isYours {
                Text("This iPhone has no glucose of yours to share now.").foregroundStyle(.primary)
            }
        } actions: {
            if isYours {
                Button {
                    sheet = .invite
                } label: {
                    Text("Invite Someone").fontWeight(.semibold)
                }
                .mainButton()
            } else {
                NavigationLink(value: Page.source) { Text("Choose Source").fontWeight(.semibold) }.mainButton()
            }
            // a new iPhone, or a phone before this one
            if facts.state == .never { bringLink.quietButton() }
            if !facts.past.isEmpty { pastLink.quietButton() }
        }
    }

    private var bringLink: some View {
        NavigationLink(value: Page.bring) { Text(.sharing("Bring Followers from Your Last Phone")) }
    }
    private var pastLink: some View { NavigationLink(value: Page.past) { Text(.sharing("Past Followers")) } }

    /// Back from a backup, whose list of followers may be an old one: somebody may have been removed since (#410).
    private func older(_ facts: SharingFacts) -> some View {
        ContentUnavailableView {
            Label("Nobody Gets Your Glucose Now", systemImage: "person.2.slash")
        } description: {
            Text(
                .sharing(
                    "This iPhone was restored from a backup, so its list of followers may be old. Sukrara looks for the newest one, which needs the internet. If another phone shares as you, turn that off."
                ))
        } actions: {
            // whoever was removed since could read again: never the first thing to tap
            if facts.olderIsSought {
                Label {
                    Text(.sharing("Looking for the newest list…"))
                } icon: {
                    ProgressView()
                }
                .font(.subheadline)
                .accessibilityElement(children: .combine)
            }
            Button {
                isGoingOn = true
            } label: {
                Text(.sharing("Use the Old List"))
            }
            .quietButton()
            .greyed(.unless(!facts.olderIsSought, .sharing("Looking for the newest list…")))
            .confirmationDialog(
                Text(.sharing("Share with the old list?")), isPresented: $isGoingOn, titleVisibility: .visible
            ) {
                Button {
                    ask { await model.goOnWithOlderList() }
                } label: {
                    Text(.sharing("Use the Old List"))
                }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text(verbatim: Words.olderList(facts.olderList))
            }
        }
    }

    private var locked: some View {
        ContentUnavailableView {
            Label("Sharing Starts in a Moment", systemImage: "lock")
        } description: {
            Text("After a restart, iPhone opens what Sukrara kept once it is unlocked. Your followers stay allowed.")
        }
    }

    private var stuck: some View {
        ContentUnavailableView {
            Label("Nobody Gets Your Glucose Now", systemImage: "person.2.slash")
        } description: {
            Text(
                "iPhone doesn't let Sukrara read what it kept of your sharing. Sukrara goes on trying. If it stays so, restart the iPhone. Your followers stay allowed."
            )
        }
    }

    private var broken: some View {
        ContentUnavailableView {
            Label("Nobody Gets Your Glucose Now", systemImage: "person.2.slash")
        } description: {
            Text(
                "This iPhone can't read what it kept of your sharing. Restart the iPhone and look here again. If that doesn't help, start again: then everybody needs a new invite."
            )
        } actions: {
            Button {
                isStopping = true
            } label: {
                Text("Start Again").fontWeight(.semibold)
            }
            .mainButton()
            .confirmationDialog("Start sharing again?", isPresented: $isStopping, titleVisibility: .visible) {
                Button("Start Again", role: .destructive) { stop() }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("Whoever followed you gets nothing more until you send them a new invite.")
            }
        }
    }

    // MARK: With somebody

    private func people(_ facts: SharingFacts) -> some View {
        EveryMinute { now in
            List {
                notes(facts)
                gone(facts, now)
                if !facts.requests.isEmpty { requests(facts, now) }
                if !facts.followers.isEmpty { theSwitch(facts, now) }
                followers(facts)
                if !facts.invites.isEmpty { invites(facts, now) }
                SharingNearbySection()
                Section {
                    NavigationLink(value: Page.name) {
                        HStack(spacing: 14) {
                            PersonPicture(
                                name: Words.given(facts.name ?? ""), picture: facts.picture, look: .you, side: 40)
                            Text(verbatim: Words.name(facts.name ?? ""))
                        }
                        .accessibilityElement(children: .combine)
                    }
                } footer: {
                    Text("How your followers see you.")
                }
                if facts.state == .sharing, facts.backup.asksForCloud { offer }
                Section {
                    NavigationLink(value: Page.backup) {
                        LabeledContent("Backup") { Text(verbatim: Words.backup(facts)) }
                    }
                    if !facts.past.isEmpty {
                        NavigationLink(value: Page.past) {
                            LabeledContent {
                                Text(facts.past.count, format: .number)
                            } label: {
                                Text(.sharing("Past Followers"))
                            }
                        }
                    }
                }
                if !facts.hasNobody { stopAll(facts) }
            }
        }
    }

    /// To whoever shared before the first invite asked it. Either answer ends it, and *Backup* changes that answer.
    private var offer: some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(.sharing("Bring Your Followers to a New iPhone")).font(.headline)
                Text(
                    .sharing(
                        "Turned on, what a new iPhone needs for it is in your iCloud Keychain, which nobody but you can read, not even Apple."
                    ))
            }
            .accessibilityElement(children: .combine)
            Button("Turn On") { ask { await model.set(inCloud: true) } }
            Button {
                ask { await model.set(inCloud: false) }
            } label: {
                Text(.sharing("Not Now"))
            }
        }
    }

    /// What the person has to know, or do, before anything else here.
    @ViewBuilder private func notes(_ facts: SharingFacts) -> some View {
        if facts.updateHere {
            Section {
                Label("Update Sukrara on This iPhone", systemImage: "arrow.down.app")
            } footer: {
                Text("Somebody with a newer Sukrara follows you or tried to. It works once this one is updated.")
            }
        }
        switch facts.state {
        case .elsewhere(let reaches):
            Section {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Another phone shares as you").font(.headline)
                    if reaches {
                        Text("Your followers get the glucose of this iPhone too. Changes here have to wait.")
                    } else {
                        Text("Your followers get nothing from this iPhone now.")
                    }
                }
                .accessibilityElement(children: .combine)
                Button("Share from This iPhone") { ask { await model.shareFromHere() } }
            } footer: {
                Text("First turn off sharing on the other phone, or delete Sukrara there.")
            }
        case .notYours:
            Section {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Nothing goes out now").font(.headline)
                    Text(
                        "This iPhone has no glucose of yours. Your followers stay allowed, and get it again once it has."
                    )
                }
                .accessibilityElement(children: .combine)
                NavigationLink(value: Page.source) { Text("Source") }
            }
        case .starting, .never, .unreadable, .older, .sharing: EmptyView()
        }
    }

    /// Whom the person may still count on, and shouldn't.
    @ViewBuilder private func gone(_ facts: SharingFacts, _ now: Date) -> some View {
        if !facts.left.isEmpty {
            Section {
                ForEach(facts.left) { one in
                    PersonRow(
                        name: one.name, picture: one.picture, title: Words.left(one),
                        line: Words.moment(one.at, now: now))
                }
            } footer: {
                Text(verbatim: Words.whatLeftMeans(facts.left))
            }
        }
        if !facts.lost.isEmpty {
            Section {
                VStack(alignment: .leading, spacing: 4) {
                    Text(verbatim: Words.lost(facts.lost)).font(.headline)
                    Text(verbatim: Words.whyLost(facts.lost))
                }
                .accessibilityElement(children: .combine)
                bringLink
                Button("Don't Remind Me") { Task { await model.forgetLost() } }
            }
        }
    }

    private func requests(_ facts: SharingFacts, _ now: Date) -> some View {
        Section("Waiting for You") {
            ForEach(facts.requests) { request in
                Button {
                    sheet = .request(request)
                } label: {
                    PersonRow(
                        name: request.name, picture: request.picture, title: Words.asks(request),
                        line: Words.used(request, now: now))
                }
                .tint(.primary)
            }
        }
    }

    private func theSwitch(_ facts: SharingFacts, _ now: Date) -> some View {
        Section {
            AskedToggle(isOn: facts.isOn, problem: $problem) {
                await model.set(sharing: $0)
            } label: {
                Text("Share Your Glucose")
                if facts.lock == nil { Text(verbatim: Words.goesOut(facts, now: now)) }
            }
            .greyed(why(facts.lock))
            NavigationLink(value: Page.interval) {
                LabeledContent {
                    Text(verbatim: Words.uploads(every: facts.every))
                } label: {
                    Text(.sharing("Upload Interval"))
                }
            }
        } footer: {
            if facts.lock == nil { Text(verbatim: Words.whileClosed(facts, model.source)) }
        }
    }

    private func followers(_ facts: SharingFacts) -> some View {
        Section {
            ForEach(facts.followers) { follower in
                NavigationLink(value: Page.follower(follower.id)) {
                    PersonRow(
                        name: follower.name, picture: follower.picture, title: Words.name(follower.name),
                        line: Words.may(follower))
                }
                .modifier(StopsSharing(follower: follower, count: facts.followers.count, swipes: facts.lock == nil))
            }
            Button {
                sheet = .invite
            } label: {
                Label("Invite Someone", systemImage: "person.badge.plus")
            }
            .greyedInList(why(facts.lockForNew))
        } header: {
            if !facts.followers.isEmpty { Text("Followers") }
        } footer: {
            if !facts.followers.isEmpty {
                Text("Each of them sees your glucose, treatments, alerts and sensor.")
            }
        }
    }

    private func invites(_ facts: SharingFacts, _ now: Date) -> some View {
        Section("Invites Not Used Yet") {
            ForEach(facts.invites) { invite in
                Button {
                    sheet = .again(invite)
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: Words.invite(for: invite.label))
                        Text(verbatim: Words.works(until: invite.ends, now: now))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    .accessibilityElement(children: .combine)
                }
                .tint(.primary)
            }
        }
    }

    private func stopAll(_ facts: SharingFacts) -> some View {
        Section {
            Button("Stop Sharing with Everyone", role: .destructive) { isStopping = true }
                .greyedInList(why(facts.lock))
                .confirmationDialog(
                    "Stop sharing with everyone?", isPresented: $isStopping, titleVisibility: .visible
                ) {
                    Button("Stop Sharing", role: .destructive) { stop() }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(verbatim: Words.stoppingAll)
                }
        }
    }

    private func stop() { ask { await model.stopSharing() } }

    private func ask(_ what: @escaping () async -> Problem?) { work.run(what) { problem = $0 } }

    private func why(_ lock: SharingLock?) -> Greyed? {
        Greyed(lock) { ask { await model.set(sharing: true) } }
    }
}

extension Greyed {
    /// What sharing can't do now; the switch, when it is that, is turned on from here.
    init?(_ lock: SharingLock?, turnOn: @escaping () -> Void) {
        guard let lock else { return nil }
        self.init(
            reason: Words.lock(lock), fix: lock == .off ? Fix(label: "Turn On Sharing", open: turnOn) : nil)
    }
}

extension View {
    /// The pages behind Settings › Sharing and Settings › Backup.
    func sharingPages() -> some View {
        navigationDestination(for: SharingView.Page.self) { page in
            switch page {
            case .follower(let id): FollowerView(id: id)
            case .name: HowYouAppearView()
            case .source: SourceView()
            case .interval: UploadIntervalView()
            case .backup: BackupView()
            case .bring: BringFollowersView()
            case .past: PastFollowersView()
            }
        }
    }

    /// A list draws a disabled button's words as plain text: dimmed here, as a greyed row is.
    func greyedInList(_ why: Greyed?) -> some View { opacity(why == nil ? 1 : 0.45).greyed(why) }
}

/// Somebody in a list: their picture, who or what, and a second line.
struct PersonRow: View {
    let name: String
    var picture: Avatar?
    let title: String
    let line: String

    var body: some View {
        HStack(spacing: 14) {
            PersonPicture(name: Words.given(name), picture: picture, side: 40)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: title)
                Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
            }
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .accessibilityElement(children: .combine)
    }
}

/// A switch of something that has to be asked: it stands as it was moved while the answer is on its way, and goes back
/// when it is no.
struct AskedToggle<Name: View>: View {
    let isOn: Bool
    @Binding var problem: Problem?
    let ask: (Bool) async -> Problem?
    @ViewBuilder let label: Name
    @State private var asked: Bool?

    var body: some View {
        Toggle(
            isOn: Binding(
                get: { asked ?? isOn },
                set: { new in
                    guard asked == nil else { return }
                    asked = new
                    Task {
                        problem = await ask(new)
                        asked = nil
                    }
                })
        ) { label }
    }
}

/// *Stop Sharing* with one person, from their row or their page: asked first, for they are told.
struct StopsSharing: ViewModifier {
    let follower: Follower
    let count: Int
    /// The row has it behind a swipe, and with a touch and hold.
    var swipes = false
    /// Their page has a button of its own.
    var isAsking: Binding<Bool>?
    @Environment(AppModel.self) private var model
    @State private var isAskingHere = false
    @State private var problem: Problem?

    func body(content: Content) -> some View {
        content
            .swipeActions { if swipes { button } }
            .contextMenu { if swipes { button } }
            .confirmationDialog(
                "Stop sharing with \(Words.name(follower.name))?", isPresented: isAsking ?? $isAskingHere,
                titleVisibility: .visible
            ) {
                Button("Stop Sharing", role: .destructive) { Task { problem = await model.remove(follower) } }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text(verbatim: Words.stopping(follower, of: count))
            }
            .problemAlert($problem)
    }

    /// Not `role: .destructive`: iOS would take the row away before the person has answered.
    private var button: some View {
        Button("Stop Sharing", systemImage: "person.badge.minus") { isAskingHere = true }.tint(.red)
    }
}
