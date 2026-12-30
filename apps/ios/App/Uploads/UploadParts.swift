// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// What the pages of Nightscout and Tidepool have in common.

/// What only the person can put right, first on the page, with the button that does it.
struct UploadNeedSection<Ask: View>: View {
    let need: SendNeed
    let place: UploadPlace
    @ViewBuilder let button: Ask

    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(verbatim: Words.title(need, place)).font(.headline)
                Text(verbatim: Words.text(need, place))
            }
            .accessibilityElement(children: .combine)
            button
        }
    }
}

/// A switch of what is sent, with a line about it.
struct UploadChoice: View {
    let title: LocalizedStringResource
    let line: LocalizedStringResource
    let isOn: Bool
    let why: Greyed?
    @Binding var problem: Problem?
    let set: (Bool) async -> Problem?

    var body: some View {
        AskedToggle(isOn: isOn, problem: $problem, ask: set) {
            Text(title)
            Text(line)
        }
        .greyed(why)
    }
}

/// A button that turns while its question is on its way.
struct UploadButton: View {
    let title: LocalizedStringResource
    var role: ButtonRole?
    var isAsked = false
    let tap: () -> Void

    var body: some View {
        Button(role: role, action: tap) {
            HStack {
                Text(title)
                Spacer()
                if isAsked { ProgressView() }
            }
        }
    }
}

extension Greyed {
    /// Nothing of what this iPhone reads could go up; nil = it can. `choose`: the way to a source.
    static func upload(_ lock: SendLock?, choose: @escaping () -> Void) -> Greyed? {
        guard let lock else { return nil }
        return Greyed(
            reason: Words.lock(lock), fix: lock == .noSource ? .init(label: "Choose Source", open: choose) : nil)
    }
}
