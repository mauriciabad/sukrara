// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import UIKit

/// Settings › Apple Health: whether your glucose, insulin and carbs go in, what of them, and the way to Health, where they are allowed,
/// seen and deleted.
struct HealthView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var problem: Problem?

    var body: some View {
        EveryMinute { now in
            List {
                let lock = model.source.healthLock
                let need = model.doors.health.facts.flatMap { Words.healthNeed($0, lock) }
                if let facts = model.doors.health.facts {
                    if let need { allow(need) }
                    theSwitch(facts, lock, now)
                    if facts.isOn, lock == nil, !facts.allowed.isEmpty { kinds(facts, now) }
                }
                Section {
                    // what is needed has the button already, on top
                    if need == nil {
                        Button {
                            openHealth()
                        } label: {
                            Text(.health("Open Health"))
                        }
                    }
                } footer: {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(
                            .health(
                                "When you turn it on, your last 30 days go in first. What you change or delete in Sukrara changes in Health too. LO and HI have no number and stay out."
                            ))
                        Text(
                            .health(
                                "Turn it off and nothing more goes in. What is there stays until you delete it in Health."
                            ))
                    }
                }
            }
        }
        .navigationTitle(Text(.health("Apple Health")))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
    }

    /// Only Health can change it: iOS asks each thing once.
    private func allow(_ need: LocalizedStringResource) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(need).font(.headline)
                Text(.health("In Health, tap your picture, then Apps, then Sukrara, and turn on what may go in."))
            }
            .accessibilityElement(children: .combine)
            Button {
                openHealth()
            } label: {
                Text(.health("Open Health"))
            }
        }
    }

    private func theSwitch(_ facts: HealthFacts, _ lock: HealthLock?, _ now: Date) -> some View {
        // off it can always be turned
        let why = facts.isOn ? nil : self.why(facts, lock)
        return Section {
            AskedToggle(isOn: facts.isOn, problem: $problem) { isOn in
                switch await model.doors.health.set(on: isOn) {
                case .success, .failure(.notAllowed): nil  // the page says it
                case .failure(let why): Problem(doing: .settings, why: why)
                }
            } label: {
                Text(.health("Write to Apple Health"))
                if let line = Words.underHealthSwitch(facts, lock, now: now) { Text(verbatim: line) }
            }
            .greyed(why)
        } footer: {
            GreyedFooter(why) {
                Text(
                    .health("Your glucose, insulin and carbs, for the Health app and the apps you let read them there.")
                )
            }
        }
    }

    private func why(_ facts: HealthFacts, _ lock: HealthLock?) -> Greyed? {
        if let lock { return Greyed(reason: Words.why(lock)) }
        return .unless(!facts.isBlocked, .health("This iPhone is managed, and lets no app use Health"))
    }

    private func kinds(_ facts: HealthFacts, _ now: Date) -> some View {
        Section {
            ForEach(HealthKind.allCases, id: \.self) { kind in
                LabeledContent {
                    Text(verbatim: Words.health(facts, kind, now: now))
                } label: {
                    Text(Words.name(kind))
                }
            }
        } header: {
            Text(.health("Last Written"))
        }
    }

    private func openHealth() {
        // Health has no documented address; where this one leads nowhere, Sukrara's page in Settings
        guard let health = URL(string: "x-apple-health://") else { return }
        openURL(health) { isOpen in
            if !isOpen, let settings = URL(string: UIApplication.openSettingsURLString) { openURL(settings) }
        }
    }
}
