// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// In Alert Reliability, for an account, a site or another phone: how often iOS lets Sukrara look on this iPhone, and the notice when
/// it didn't.
struct LooksSection: View {
    @Environment(AppModel.self) private var model
    @State private var isRefused = false

    private var door: RunningDoor { model.doors.running }

    var body: some View {
        let day = door.looks.day(until: .now)
        Section {
            LabeledContent {
                Text(.running("\(day.times) times"))
            } label: {
                Text(.running("Looked by Itself"))
            }
            if let longest = day.longest, longest >= 60 {
                LabeledContent {
                    Text(verbatim: Durations.text(seconds: longest))
                } label: {
                    Text(.running("Longest Without"))
                }
            }
            Picker(selection: Binding(get: { door.sayUnlooked }, set: { set($0) })) {
                ForEach(SayUnlooked.allCases, id: \.self) { say in
                    if let hours = say.hours {
                        Text(.running("After \(Durations.text(hours * 60))")).tag(say)
                    } else {
                        Text("Off").tag(say)
                    }
                }
            } label: {
                Text(.running("Say When It Hasn't Looked"))
            }
        } header: {
            Text(.running("While Sukrara Is Closed, Last 24 Hours"))
        } footer: {
            Text(
                .running(
                    "iPhone alone decides when Sukrara may look. The message has no sound, and doesn't know how the glucose is."
                ))
        }
        .alert(Text("Not Saved"), isPresented: $isRefused) { Button("OK") {} }
    }

    private func set(_ say: SayUnlooked) { Task { isRefused = await door.hub?.say(say) == false } }
}
