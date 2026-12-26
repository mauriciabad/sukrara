// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings › Sharing › *Over Bluetooth*: how it stands, in one line.
struct SharingNearbySection: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if let nearby = model.sharing?.nearby {
            Section {
                NavigationLink {
                    SharingNearbyPage()
                } label: {
                    LabeledContent {
                        Text(near: value(nearby))
                    } label: {
                        Text(near: "Over Bluetooth")
                    }
                }
            }
        }
    }

    private func value(_ nearby: SharingNearby) -> LocalizedStringKey {
        guard nearby.isOn else { return "Off" }
        return switch nearby.state {
        case .off, .starting: "On"
        case .on: nearby.devices.isEmpty ? "On" : "\(nearby.devices.count) connected"
        case .bluetoothOff: "Bluetooth is off"
        case .notAsked, .refused: "Not allowed"
        case .unsupported: "Not on this iPhone"
        }
    }
}

struct SharingNearbyPage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var problem: Problem?

    var body: some View {
        let facts = model.sharing ?? SharingFacts()
        let nearby = facts.nearby ?? SharingNearby()
        let rows = nearby.rows(facts.followers)
        List {
            Section {
                AskedToggle(isOn: nearby.isOn, problem: $problem) {
                    await model.set(sharingNearby: $0)
                } label: {
                    Text(near: "Share over Bluetooth")
                    Text(near: line(facts, nearby))
                }
                .greyed(.unless(facts.isOn, .near("Needs sharing on")))
                fix(nearby)
            } footer: {
                Text(near: "Followers near you get your glucose straight from this iPhone, also without internet.")
            }
            if !rows.isEmpty {
                Section {
                    ForEach(rows) { row in
                        LabeledContent {
                            Text(near: row.isConnected ? "Connected" : "Not near")
                        } label: {
                            Text(verbatim: Words.name(row.name))
                            if let isMac = row.isMac { Text(near: isMac ? "Mac" : "Phone") }
                        }
                    }
                } header: {
                    Text(near: "Nearby Devices")
                }
            }
            Section {
                Text(near: "With Sukrara open on this iPhone, all of their devices find it.")
                Text(
                    near:
                        "With Sukrara in the background, only another iPhone finds it, and maybe only while its screen is on. Android phones and computers may not find it."
                )
                Text(near: "A device that is connected stays connected while it is near.")
            } header: {
                Text(near: "What an iPhone Allows")
            } footer: {
                Text(near: "What doesn't arrive over Bluetooth arrives over the internet.")
            }
        }
        .navigationTitle(Text(near: "Over Bluetooth"))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
    }

    @ViewBuilder private func fix(_ nearby: SharingNearby) -> some View {
        switch nearby.state {
        case .notAsked where nearby.isOn:
            Button {
                Task { await model.allowBluetooth() }
            } label: {
                Text(near: "Allow Bluetooth")
            }
        case .refused where nearby.isOn:
            Button {
                if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
            } label: {
                Text(near: "Open Settings")
            }
        default: EmptyView()
        }
    }

    private func line(_ facts: SharingFacts, _ nearby: SharingNearby) -> LocalizedStringKey {
        guard nearby.isOn, facts.isOn else { return "Followers get your glucose over the internet only" }
        return switch nearby.state {
        case .off: "Begins once someone follows you"
        case .starting: "Starting…"
        case .on: nearby.devices.isEmpty ? "None of your followers is near" : "\(nearby.devices.count) connected"
        case .bluetoothOff: "Bluetooth is off: turn it on in Control Center"
        case .notAsked: "Needs Bluetooth"
        case .refused: "Bluetooth is off for Sukrara"
        case .unsupported: "This iPhone can't share over Bluetooth"
        }
    }
}

/// In the form of an invite: they are here, and nobody has to send or scan anything.
struct BesideYouSection: View {
    let asks: (FollowRequest) -> Void
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.sharing?.nearby != nil {
            Section {
                NavigationLink {
                    BesideYouPage(asks: asks)
                } label: {
                    Label {
                        Text(near: "Someone Beside You")
                    } icon: {
                        Image(systemName: "antenna.radiowaves.left.and.right")
                    }
                }
            } footer: {
                Text(near: "Their phone finds this one over Bluetooth, without a link.")
            }
        }
    }
}

/// While this page is open, a phone beside this one can ask. The first that does closes it, and its request takes the page's place.
struct BesideYouPage: View {
    let asks: (FollowRequest) -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var name = ""
    @State private var inCloud: Bool?
    @State private var work = PageWork()
    @State private var problem: Problem?
    /// Those who had asked before: they aren't who this page waits for.
    @State private var before: Set<FollowRequest.ID>?
    @State private var wasOpen = false

    var body: some View {
        let facts = model.sharing ?? SharingFacts()
        let nearby = facts.nearby ?? SharingNearby()
        Group {
            if facts.name == nil || facts.state == .never && facts.backup.asksForCloud {
                first(facts)
            } else if !facts.isOn || !nearby.isOn {
                off(facts, nearby)
            } else if let need = BluetoothNeed.of(
                model.phone.bluetooth, isOff: nearby.state == .bluetoothOff, isMissing: nearby.state == .unsupported)
            {
                BluetoothNeedView(need: need, why: "Their phone finds this one over it.")
            } else if nearby.pairingEnds == nil, wasOpen {
                nobody
            } else {
                waiting.task { if nearby.pairingEnds == nil { open() } }
            }
        }
        .navigationTitle(Text(near: "Someone Beside You"))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
        .ends(work)
        .onChange(of: nearby.pairingEnds) { if $1 != nil { wasOpen = true } }
        .onChange(of: facts.requests, initial: true) {
            guard let known = before else { return before = Set($1.map(\.id)) }
            guard let new = $1.first(where: { $0.isNearby && !known.contains($0.id) }) else { return }
            asks(new)
            dismiss()
        }
        // left, nobody else can ask
        .onDisappear { Task { await model.endPairing() } }
    }

    private func open(name: String? = nil) {
        work.run {
            await model.pairNearby(name: name)
        } then: {
            problem = $0
        }
    }

    /// What the first invite asks, whichever way it goes.
    private func first(_ facts: SharingFacts) -> some View {
        List {
            if facts.name == nil { naming }
            if facts.state == .never { ComesAlongSection(isOn: $inCloud) }
        }
        .safeAreaBar(edge: .bottom) {
            Button {
                let me = facts.name == nil ? Me(name: SharedName.clean(name)) : nil
                let answer = facts.state == .never ? inCloud ?? facts.backup.startsInCloud : nil
                work.run { () async -> Problem? in
                    // before the page opens for others: then there is a key
                    if let answer, let no = await model.set(inCloud: answer) { return no }
                    return if let me { await model.set(me: me) } else { nil }
                } then: {
                    problem = $0
                }
            } label: {
                NearbyMainLabel(title: "Continue", isWorking: work.isRunning)
            }
            .mainButton()
            .greyed(.unless(facts.name != nil || !SharedName.clean(name).isEmpty, .near("Needs your name")))
            .padding(.horizontal, 28)
            .padding(.bottom, 8)
        }
    }

    private var naming: some View {
        Section {
            LabeledContent {
                TextField(text: $name) { Text(near: "Needed") }
                    .multilineTextAlignment(.trailing)
                    .textContentType(.givenName)
                    .submitLabel(.done)
            } label: {
                Text(near: "Your Name")
            }
        } footer: {
            Text(near: "Your followers see it, to know whose glucose it is.")
        }
    }

    private func off(_ facts: SharingFacts, _ nearby: SharingNearby) -> some View {
        ContentUnavailableView {
            Label {
                Text(near: "Sharing over Bluetooth Is Off")
            } icon: {
                Image(systemName: "antenna.radiowaves.left.and.right.slash")
            }
        } description: {
            Text(near: facts.isOn ? "Their phone can't find this one." : "All sharing is off, so nobody can be let in.")
        } actions: {
            Button {
                work.run { () async -> Problem? in
                    if !facts.isOn, let no = await model.set(sharing: true) { return no }
                    return nearby.isOn ? nil : await model.set(sharingNearby: true)
                } then: {
                    problem = $0
                }
            } label: {
                Text(near: "Turn On").fontWeight(.semibold)
            }
            .mainButton()
        }
    }

    private var nobody: some View {
        ContentUnavailableView {
            Label {
                Text(near: "Nobody Asked")
            } icon: {
                Image(systemName: "person.crop.circle.badge.questionmark")
            }
        } description: {
            Text(near: "After 10 minutes this iPhone can't be found any more.")
        } actions: {
            Button {
                wasOpen = false
                open()
            } label: {
                Text(near: "Try Again").fontWeight(.semibold)
            }
            .mainButton()
        }
    }

    private var waiting: some View {
        List {
            Section {
                VStack(spacing: 12) {
                    Image(systemName: "antenna.radiowaves.left.and.right")
                        .font(.system(size: 56))
                        .foregroundStyle(.tint)
                        .symbolEffect(.variableColor.iterative, options: .repeating, isActive: !reduceMotion)
                        .accessibilityHidden(true)
                    Text(near: "Their Phone Can Find This One").font(.title2.bold())
                        .accessibilityAddTraits(.isHeader)
                    Text(near: "Keep this page open. Their request appears here, with a code to compare.")
                        .foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            Section {
                Text(near: "**iPhone:** Follow someone › Find Their Phone Nearby")
                Text(near: "**Android:** Follow someone › Find phones nearby")
                Text(near: "**Mac:** Follow, with Bluetooth on")
            } header: {
                Text(near: "On Their Device, in Sukrara")
            }
        }
    }
}
