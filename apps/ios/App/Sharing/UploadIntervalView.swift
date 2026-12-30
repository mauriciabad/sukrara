// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// Settings › Sharing › *Upload Interval*: every reading as it comes, or several together.
struct UploadIntervalView: View {
    @Environment(AppModel.self) private var model
    /// Shown until it is kept.
    @State private var chosen: Int?
    @State private var problem: Problem?
    @State private var work = PageWork()

    var body: some View {
        let facts = model.sharing ?? SharingFacts()
        Form {
            NumberSection(
                title: "Upload Interval", table: "Sharing", spec: SettingsSpec.nostrInterval,
                unitName: String(localized: "minutes"), shown: { Words.uploads(every: Int($0)) },
                level: Binding(
                    get: { Double(chosen ?? facts.every) },
                    set: { new in
                        chosen = Int(new)
                        work.run {
                            await model.set(uploadsEvery: Int(new))
                        } then: {
                            (chosen, problem) = (nil, $0)
                        }
                    }),
                greyed: .unless(facts.isOn, "Needs sharing on"))
            Section {
                Text(
                    .sharing(
                        "Your alerts go out at once, whatever you choose. Followers near you over Bluetooth get every reading."
                    ))
                Text(
                    .sharing(
                        "What their own phone alerts of by itself waits for your readings: the longer the interval, the later it tells them."
                    ))
                if Words.outlastsNoReadings(facts.every) {
                    Text(.sharing("With an interval this long their phone may warn in between that no readings come."))
                }
            } header: {
                Text(.sharing("With an Interval"))
            }
        }
        .navigationTitle(Text(.sharing("Upload Interval")))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
        .ends(work)
    }
}
