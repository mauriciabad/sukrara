// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Another way to follow, beside the invite's link: whoever has the glucose is here too.
struct FindNearbyRow: View {
    let whose: Whose

    var body: some View {
        NavigationLink(value: StartStep.findNearby(whose)) {
            HStack(spacing: 14) {
                IconTile(mark: .symbol("antenna.radiowaves.left.and.right"), colour: .tileNavy)
                VStack(alignment: .leading, spacing: 2) {
                    Text(near: "Find Their Phone Nearby")
                    Text(near: "Without a link").font(.subheadline).foregroundStyle(.secondary)
                }
                .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
            }
            .accessibilityElement(children: .combine)
        }
    }
}

/// Looks for a phone that lets somebody ask, while this page is open. Nothing is sent to anybody before *Ask to Follow*.
struct FindNearbyPage: View {
    let whose: Whose
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var name = ""
    @State private var work = PageWork()
    @State private var problem: Problem?
    /// Somebody was followed or asked when the page came.
    @State private var isTaken = false

    var body: some View {
        let link = model.link
        Group {
            if isTaken {
                taken
            } else if let need = BluetoothNeed.of(model.phone.bluetooth, isOff: link.nearby.state == .off) {
                BluetoothNeedView(
                    need: need, why: "Phones find each other over it. Sukrara then also reads theirs while it is near.")
            } else {
                pages(link.nearby.found)
            }
        }
        .navigationTitle(Text(near: "Nearby"))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
        .ends(work)
        .onAppear { isTaken = model.asked != nil }
        .task {
            await model.search(nearby: true)
            // until the page goes
            try? await Task.sleep(for: .seconds(86_400))
            await model.search(nearby: false)
        }
    }

    private var taken: some View {
        ContentUnavailableView {
            Label {
                Text(near: "You Follow Someone Already")
            } icon: {
                Image(systemName: "person.crop.circle.badge.checkmark")
            }
        } description: {
            Text(
                near:
                    "This iPhone follows one person at a time. Stop following \(Words.person(model.followed)) first, in Settings › Source."
            )
        }
    }

    private func pages(_ found: PhoneNearby?) -> some View {
        List {
            if let found { theirs(found) } else { looking }
        }
        .animation(reduceMotion ? nil : .smooth, value: found)
        .sensoryFeedback(.selection, trigger: found?.of) { $1 != nil }
        .safeAreaBar(edge: .bottom) {
            if let found, found.updatesThere == nil {
                Button {
                    ask(found)
                } label: {
                    NearbyMainLabel(title: "Ask to Follow", isWorking: work.isRunning)
                }
                .mainButton()
                .padding(.horizontal, 28)
                .padding(.bottom, 8)
            }
        }
    }

    @ViewBuilder private var looking: some View {
        Section {
            VStack(spacing: 12) {
                Image(systemName: "antenna.radiowaves.left.and.right")
                    .font(.system(size: 56))
                    .foregroundStyle(.tint)
                    .symbolEffect(.variableColor.iterative, options: .repeating, isActive: !reduceMotion)
                    .accessibilityHidden(true)
                Text(near: "Looking for Their Phone…").font(.title2.bold()).accessibilityAddTraits(.isHeader)
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .listRowBackground(Color.clear)
        }
        Section {
            Text(near: "**iPhone:** Settings › Sharing › Invite Someone › Someone Beside You")
            Text(near: "**Android:** Settings › Sharing › Over Bluetooth nearby › Pair nearby")
        } header: {
            Text(near: "On Their Phone, in Sukrara")
        } footer: {
            Text(near: "It stays open there for 10 minutes.")
        }
    }

    @ViewBuilder private func theirs(_ found: PhoneNearby) -> some View {
        let name = Words.name(found.name ?? "")
        Section {
            VStack(spacing: 8) {
                PersonPicture(name: name, side: 96).padding(.bottom, 8)
                Text(near: whose == .theirs ? "Follow \(name)?" : "Follow Your Other Phone?")
                    .font(.title2.bold()).accessibilityAddTraits(.isHeader)
                switch found.updatesThere {
                case nil:
                    Text(near: "Nothing is shared until both phones show the same code.").foregroundStyle(.secondary)
                case true?: Text(near: "Their Sukrara is older. Update it on their phone, then look again.")
                case false?: Text(near: "Their Sukrara is newer. Update Sukrara on this iPhone, then look again.")
                }
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .listRowBackground(Color.clear)
        }
        if found.updatesThere == nil {
            Section {
                LabeledContent {
                    TextField(text: $name) { Text(near: "Optional") }
                        .multilineTextAlignment(.trailing)
                        .textContentType(whose == .theirs ? .givenName : nil)
                        .submitLabel(.done)
                } label: {
                    Text(near: whose == .theirs ? "Your Name" : "This iPhone's Name")
                }
            } footer: {
                Text(near: "So they know who is asking.")
            }
        }
    }

    private func ask(_ found: PhoneNearby) {
        work.run {
            await model.ask(found, whose: whose, as: name.trimmingCharacters(in: .whitespaces))
        } then: {
            problem = $0
        }
    }
}

/// The code of the two phones, over whatever page is there: the other person stands beside, and waits for an answer.
struct ComparesNearbyCode: ViewModifier {
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        let isAsked = model.link.nearby.code.map { !$0.isSame } ?? false
        content.sheet(isPresented: .constant(isAsked && isRequested)) {
            NearbyCodeSheet().interactiveDismissDisabled()
        }
    }

    private var isRequested: Bool { if case .requested = model.link.state { true } else { false } }
}

private struct NearbyCodeSheet: View {
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()
    @State private var problem: Problem?
    /// What was there last: the page keeps it while it goes.
    @State private var last: NearbyLinkFacts.Code?

    var body: some View {
        let code = model.link.nearby.code ?? last
        let who = Words.person(model.followed)
        ScrollView {
            VStack(spacing: 12) {
                PersonPicture(name: model.link.name, side: 84).padding(.vertical, 12)
                if let digits = code?.digits {
                    Text(near: "Same Code on Both Phones?").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    ComparedCode(digits: digits).padding(.vertical, 12)
                    Text(
                        near:
                            "Only if every digit is the same is it the phone of \(who). Another phone near you could say it is."
                    )
                    .foregroundStyle(.secondary)
                } else {
                    Text(near: "Asking the Phone of \(who)…").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    ProgressView().padding(.vertical, 12)
                    Text(near: "In a moment both phones show the same code. Keep them close.")
                        .foregroundStyle(.secondary)
                }
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 28)
            .padding(.top, 20)
        }
        .safeAreaBar(edge: .bottom) {
            VStack(spacing: 4) {
                if code?.digits != nil {
                    Button {
                        answer(true)
                    } label: {
                        NearbyMainLabel(title: "Same Code", isWorking: work.isRunning)
                    }
                    .mainButton()
                    Button {
                        answer(false)
                    } label: {
                        Text(near: "Different Code")
                    }
                    .quietButton()
                } else {
                    Button {
                        work.run {
                            await model.stopFollowing()
                        } then: {
                            problem = $0
                        }
                    } label: {
                        Text(near: "Cancel Request")
                    }
                    .quietButton()
                }
            }
            .padding(.horizontal, 28)
            .padding(.bottom, 8)
        }
        .sensoryFeedback(.success, trigger: code?.digits) { $1 != nil }
        .onChange(of: model.link.nearby.code, initial: true) { if let new = $1 { last = new } }
        .problemAlert($problem)
        .ends(work)
    }

    private func answer(_ isSame: Bool) {
        work.run {
            await model.compared(isSame: isSame)
        } then: {
            problem = $0
        }
    }
}

/// On the page of whoever is followed: how Bluetooth to their phone stands, and the way to it.
struct FollowedNearbySection: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        let state = model.link.nearby.state
        if state != .none {
            Section {
                LabeledContent {
                    Text(near: value(state))
                } label: {
                    Text(near: "Bluetooth")
                }
                if state == .notAllowed {
                    Button {
                        if model.phone.bluetooth == .notAsked {
                            Task { await model.allowBluetooth() }
                        } else if let url = URL(string: UIApplication.openSettingsURLString) {
                            openURL(url)
                        }
                    } label: {
                        Text(near: model.phone.bluetooth == .notAsked ? "Allow Bluetooth" : "Open Settings")
                    }
                }
            } footer: {
                Text(near: line(state))
            }
        }
    }

    private func value(_ state: NearbyLinkFacts.State) -> LocalizedStringKey {
        switch state {
        case .none, .searching: "Their phone isn't near"
        case .connected: "Connected to their phone"
        case .off: "Off"
        case .notAllowed: "Not allowed"
        }
    }

    private func line(_ state: NearbyLinkFacts.State) -> LocalizedStringKey {
        switch state {
        case .off: "Turn it on in Control Center to get their glucose without internet when you are near them."
        case .notAllowed: "With it you also get their glucose without internet, when you are near them."
        case .connected: "Their glucose comes straight from their phone, also without internet."
        case .none, .searching:
            "Near them, their glucose also comes without internet. An iPhone can take minutes to find their phone, or find it only with Sukrara open on both."
        }
    }
}
