// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// *Mute Alerts*: a menu out of the bell, which shows by itself whether everything is muted.
struct BellMenu: View {
    let now: Date
    @Environment(AppModel.self) private var model
    @State private var isPicking = false
    @State private var isAtNight = false
    @State private var problem: Problem?

    var body: some View {
        let now = max(now, model.now)
        let mute = model.alerts.muteAll.flatMap { $0.isOver(at: now) ? nil : $0 }
        Menu {
            if let mute {
                Section {
                    Button("Unmute", systemImage: "bell") { Task { problem = await model.unmuteAll() } }
                } header: {
                    Text(verbatim: Words.muted(mute, now: now))
                }
            }
            MuteLengths(title: mute == nil ? "Mute Alerts" : "Change Time", isPicking: $isPicking) { mute in
                Task { problem = await model.muteAll(mute) }
            }
            if let until = model.alerts.nightUntil, until > now {
                Section(MuteCopy.nightUntil(until: Clock.time(until))) {
                    Button("Change Night Alerts", systemImage: "moon") { isAtNight = true }
                }
            }
        } label: {
            Label(
                mute == nil ? "Mute Alerts" : "Alerts Muted", systemImage: mute == nil ? "bell" : "bell.slash.fill"
            )
            .contentTransition(.symbolEffect(.replace))
        }
        .menuOrder(.fixed)
        .tint(mute == nil ? Color.primary : Color.accentColor)
        .sheet(isPresented: $isPicking) { MuteUntilView(mute) }
        .sheet(isPresented: $isAtNight) { NightSheet(model: model) }
        .problemAlert($problem)
    }
}

/// The night's page out of the bell, for whoever sees at night by which levels it alerts.
private struct NightSheet: View {
    @State private var draft: AlertsDraft
    @Environment(\.dismiss) private var dismiss

    init(model: AppModel) { draft = AlertsDraft(model) }

    var body: some View {
        NavigationStack {
            NightAlertsView(draft: draft)
                .alertsPages(draft)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button(role: .close) { dismiss() } }
                }
        }
        .takesFiles()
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
                    let end = PhoneClock().now.addingTimeInterval(TimeInterval(minutes * 60))
                    mute(minutes == 0 ? .untilTurnedOff : .until(end))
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

/// *Custom*: until when, with iOS's own date and time. It starts at the end of the mute there is, or in 3 h.
struct MuteUntilView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var end: Date
    @State private var problem: Problem?

    init(_ mute: MuteAll?) {
        end =
            if case .until(let end) = mute { max(end, Self.soonest) } else {
                PhoneClock().now.addingTimeInterval(3 * 3600)
            }
    }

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
        // not the glass of a half sheet: what home has under it would show between these words
        .presentationBackground(Color(uiColor: .systemGroupedBackground))
        .problemAlert($problem)
        .takesFiles()
    }

    private static var soonest: Date { PhoneClock().now.addingTimeInterval(5 * 60) }

    private var range: ClosedRange<Date> {
        Self.soonest...PhoneClock().now.addingTimeInterval(AlertLimits.longestMuteAllMin * 60)
    }
}
