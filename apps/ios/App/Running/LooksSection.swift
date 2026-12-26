// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

extension LooksKeeper {
    /// The real app's.
    static let shared = LooksKeeper(paths: SourcePlaces.atLaunch.paths, system: IPhoneRings())
}

/// In Alert Reliability, for an account, a site or another phone: how often iOS lets Sukrara look on this iPhone, and the notice when
/// it didn't.
struct LooksSection: View {
    @State private var keeper: LooksKeeper
    @State private var isRefused = false

    /// `keeper`: a page of the debug builds has its own.
    init(keeper: LooksKeeper = .shared) { self.keeper = keeper }

    var body: some View {
        let day = keeper.looks.day(until: .now)
        Section {
            LabeledContent {
                Text("\(day.times) times", tableName: "Running")
            } label: {
                Text("Looked by Itself", tableName: "Running")
            }
            if let longest = day.longest, longest >= 60 {
                LabeledContent {
                    Text(verbatim: Durations.text(seconds: longest))
                } label: {
                    Text("Longest Without", tableName: "Running")
                }
            }
            Picker(selection: Binding(get: { keeper.settings.sayUnlooked }, set: set)) {
                ForEach(SayUnlooked.allCases, id: \.self) { say in
                    if let hours = say.hours {
                        Text("After \(Durations.text(hours * 60))", tableName: "Running").tag(say)
                    } else {
                        Text("Off").tag(say)
                    }
                }
            } label: {
                Text("Say When It Hasn't Looked", tableName: "Running")
            }
        } header: {
            Text("While Sukrara Is Closed, Last 24 Hours", tableName: "Running")
        } footer: {
            Text(
                "iPhone alone decides when Sukrara may look. The message has no sound, and doesn't know how the glucose is.",
                tableName: "Running")
        }
        .alert(Text("Not Saved"), isPresented: $isRefused) { Button("OK") {} }
    }

    private func set(_ say: SayUnlooked) { Task { isRefused = await !keeper.set(say) } }
}

#if DEBUG
    extension LooksKeeper {
        /// A made-up day, for the page's picture.
        static let example: LooksKeeper = {
            let keeper = LooksKeeper(
                paths: SukraraPaths(home: .temporaryDirectory.appending(path: "looks", directoryHint: .isDirectory)),
                system: IPhoneRings())
            keeper.pretend()
            return keeper
        }()
    }
#endif
