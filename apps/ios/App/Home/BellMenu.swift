// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

/// *Mute Alerts*: a menu out of the bell, which shows by itself whether everything is muted.
struct BellMenu: View {
    @Environment(AppModel.self) private var model
    @State private var isPicking = false
    @State private var problem: Problem?

    var body: some View {
        let mute = model.alerts.muteAll.flatMap { $0.isOver(at: model.now) ? nil : $0 }
        Menu {
            if let mute {
                Section {
                    Button("Unmute", systemImage: "bell") { Task { problem = await model.unmuteAll() } }
                } header: {
                    Text(verbatim: Words.muted(mute, now: model.now))
                }
            }
            MuteLengths(title: mute == nil ? "Mute Alerts" : "Change Time", isPicking: $isPicking) { mute in
                Task { problem = await model.muteAll(mute) }
            }
        } label: {
            Label(
                mute == nil ? "Mute Alerts" : "Alerts Muted", systemImage: mute == nil ? "bell" : "bell.slash.fill"
            )
            .contentTransition(.symbolEffect(.replace))
        }
        .menuOrder(.fixed)
        .tint(mute == nil ? Color.primary : Color.accentColor)
        .sheet(isPresented: $isPicking) { MuteUntilView() }
        .problemAlert($problem)
    }
}

/// The lengths of *Mute Alerts*, for the bell and for the muted block's *Change Time*.
struct MuteLengths: View {
    let title: LocalizedStringKey
    @Binding var isPicking: Bool
    let mute: (MuteAll) -> Void

    var body: some View {
        Section(title) {
            ForEach(AlertLimits.muteAllPresets, id: \.self) { minutes in
                Button {
                    mute(minutes == 0 ? .untilTurnedOff : .until(.now.addingTimeInterval(TimeInterval(minutes * 60))))
                } label: {
                    Text(verbatim: minutes == 0 ? MuteCopy.menuForever() : MuteCopy.choice(minutes))
                }
            }
        }
        Section {
            Button("Custom") { isPicking = true }
        }
    }
}

/// *Custom*: until when, with iOS's own date and time.
struct MuteUntilView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var end = Date.now.addingTimeInterval(3 * 3600)
    @State private var problem: Problem?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    DatePicker("Until", selection: $end, in: range)
                } footer: {
                    Text("Mutes every alert on this phone, very low and no readings too.")
                }
            }
            .navigationTitle("Mute Alerts")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) {
                        Task {
                            problem = await model.muteAll(.until(end))
                            if problem == nil { dismiss() }
                        }
                    }
                    .tint(.prominent)
                }
            }
        }
        .presentationDetents([.medium])
        .problemAlert($problem)
    }

    private var range: ClosedRange<Date> {
        Date.now.addingTimeInterval(5 * 60)...Date.now.addingTimeInterval(AlertLimits.longestMuteAllMin * 60)
    }
}
