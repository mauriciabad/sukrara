// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraShare
import SwiftUI
import UIKit

extension Text {
    /// A text of Texts/Nearby.xcstrings.
    init(near key: LocalizedStringKey) { self.init(key, tableName: "Nearby") }
}

extension LocalizedStringResource {
    static func near(_ key: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(key, table: "Nearby")
    }
}

/// The label of a page's main button, as `MainLabel`.
struct NearbyMainLabel: View {
    let title: LocalizedStringKey
    var isWorking = false

    var body: some View {
        ZStack {
            Text(near: title).fontWeight(.semibold).opacity(isWorking ? 0 : 1)
            if isWorking { ProgressView().controlSize(.regular).tint(.white) }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(near: title))
    }
}

/// Why Bluetooth can't be used now, and the way to it. nil = it can, or iOS hasn't said yet.
enum BluetoothNeed: Equatable {
    case ask, refused, off, missing

    static func of(_ phone: PhoneFacts.Permission, isOff: Bool, isMissing: Bool = false) -> BluetoothNeed? {
        switch phone {
        case .notAsked: .ask
        case .denied: .refused
        case .allowed: isMissing ? .missing : isOff ? .off : nil
        }
    }
}

/// What it needs, in the place of what can't be shown without it.
struct BluetoothNeedView: View {
    let need: BluetoothNeed
    let why: LocalizedStringKey
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        ContentUnavailableView {
            Label {
                Text(near: title)
            } icon: {
                Image(systemName: "antenna.radiowaves.left.and.right.slash")
            }
        } description: {
            Text(near: line)
        } actions: {
            switch need {
            case .ask:
                Button {
                    Task { await model.allowBluetooth() }
                } label: {
                    Text(near: "Allow Bluetooth").fontWeight(.semibold)
                }
                .mainButton()
            case .refused:
                Button {
                    if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                } label: {
                    Text(near: "Open Settings").fontWeight(.semibold)
                }
                .mainButton()
            case .off, .missing: EmptyView()
            }
        }
    }

    private var title: LocalizedStringKey {
        switch need {
        case .ask: "Needs Bluetooth"
        case .refused: "Bluetooth Is Off for Sukrara"
        case .off: "Bluetooth Is Off"
        case .missing: "This iPhone Can't Share over Bluetooth"
        }
    }

    private var line: LocalizedStringKey {
        switch need {
        case .ask: why
        case .refused: "Turn on Bluetooth for Sukrara in Settings."
        case .off: "Turn it on in Control Center. It goes on here by itself."
        case .missing: "Invite them with a code or a link: that works over the internet."
        }
    }
}

/// Six digits that two people compare, big enough to read over a shoulder.
struct ComparedCode: View {
    let digits: String

    var body: some View {
        Text(verbatim: NearbyPairing.spaced(digits))
            .font(.largeTitle.monospacedDigit().weight(.semibold))
            .foregroundStyle(.primary)
            .speechSpellsOutCharacters()
            .minimumScaleFactor(0.6)
            .lineLimit(1)
    }
}

/// Somebody asked beside this iPhone: the code on the page of the request.
struct NearbyCodeSection: View {
    let request: FollowRequest

    var body: some View {
        Section {
            ComparedCode(digits: request.code).frame(maxWidth: .infinity)
        } header: {
            Text(near: "Code on Both Phones")
        } footer: {
            Text(
                near:
                    "Allow only if their screen shows this same code. Any phone or computer near you could have asked."
            )
        }
    }
}
