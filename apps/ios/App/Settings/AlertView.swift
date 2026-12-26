// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// One alert's page: a switch, its level, how it rings. At night: the same of its night rule.
struct AlertView: View {
    let kind: AlertKind
    var isNight = false
    @Bindable var draft: AlertsDraft
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        // the switch and the level are the wearer's while their settings apply; how it sounds is this iPhone's, and so is
        // all of *No Readings*
        let theirs = Greyed.unless(
            !model.alerts.settingsFromThem || !AlertSettings.mirroredKinds.contains(kind),
            model.followed.whose == .yours ? "Comes from your other phone" : "Comes from their phone")
        let allOff = Greyed.unless(draft.rules.on, "Needs Alerts on")
        let nightOff = allOff ?? Greyed.unless(!isNight || draft.rules.night.on, "Needs Night Alerts on")
        // the one alert that is never off at night
        let always = Greyed.unless(!isNight || kind != .veryLow, "Always on at night")
        let rule = $draft.rules[kind, atNight: isNight]
        let (switched, alarm) = (AlertControl.alert(kind, atNight: isNight), AlertControl.alarm(kind, atNight: isNight))
        let off = nightOff ?? Greyed.bySwitch(rule.wrappedValue.on)
        let sound = Greyed.unless(draft.rules.soundPack(for: kind) != "none", "Needs a sound")
        let alarms = Greyed.unless(
            model.phone.alarms != .denied, "Needs alarms allowed for Sukrara",
            fix: .init(label: "Open Settings") {
                if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
            })
        Form {
            Section {
                Toggle(isOn: draft.rules(by: switched)[kind, atNight: isNight].on) { Text(verbatim: Words.alert(kind)) }
                    .asksFirst(draft, at: switched)
                    .greyed(nightOff ?? always ?? theirs)
            } footer: {
                if let why = nightOff ?? always ?? theirs {
                    Text(why.reason)
                } else if isNight, draft.rules.night.applies {
                    Text(
                        verbatim: String(
                            localized:
                                "Only from \(Words.time(ofDay: draft.rules.night.from)) to \(Words.time(ofDay: draft.rules.night.to))."
                        ).oneStop)
                }
            }
            // in the evening somebody looks here for what rings tonight
            if !isNight, draft.rules.night.applies { atNight }
            LevelSection(
                kind: kind, unit: model.look.unit, room: draft.rules.room(kind, atNight: isNight),
                level: rule.threshold, greyed: nightOff ?? theirs ?? off)
            Section {
                Toggle(isOn: draft.rules(by: alarm)[kind, atNight: isNight].alarm) {
                    Text("Ring Like an Alarm")
                    Text("In silent mode and Focus too")
                }
                .asksFirst(draft, at: alarm)
                .greyed(off ?? sound ?? alarms)
                Picker("Repeat", selection: rule.repeatMin) {
                    ForEach(repeats(rule.wrappedValue.repeatMin), id: \.self) { minutes in
                        if minutes == 0 {
                            Text("Never").tag(0)
                        } else {
                            Text("Every \(Durations.text(minutes))").tag(minutes)
                        }
                    }
                }
                .greyed(nightOff ?? theirs ?? off)
                // also from the first start, whose pages know no `AlertsPage`
                NavigationLink {
                    SoundView(kind: kind, draft: draft)
                } label: {
                    LabeledContent("Sound") {
                        Text(verbatim: Words.sound(draft.rules.soundPack(for: kind)))
                    }
                }
                // off by day it may still ring at night
                .greyed(isNight ? off : allOff ?? (draft.rules.night.on && draft.rules.night[kind].on ? nil : off))
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if rule.wrappedValue.on, let how = Words.byPump(kind, draft.rules, model.ringPreset) {
                        Text(verbatim: how)
                    }
                    if rule.wrappedValue.repeatMin > 0 { Text(end) }
                }
            }
        }
        .navigationTitle(Text(verbatim: isNight ? Words.alertAtNight(kind) : Words.alert(kind)))
        .navigationBarTitleDisplayMode(.inline)
        .changesAlerts(draft)
    }

    /// The night has a rule of its own for this alert: which, how it comes then, and the way there. And whether what is chosen
    /// on this page goes for the night too: whoever takes an alarm off by day must know that the night loses it.
    private var atNight: some View {
        let night = draft.rules.night
        let hours = (from: Words.time(ofDay: night.from), to: Words.time(ofDay: night.to))
        return Section {
            NavigationLink {
                AlertView(kind: kind, isNight: true, draft: draft)
            } label: {
                NightLines(
                    name: Words.alertAtNight(kind), kind: kind, rules: draft.rules, unit: model.look.unit,
                    alarmsAllowed: model.phone.alarms == .allowed)
            }
        } footer: {
            if model.alerts.nightGoesByDay {
                Text(
                    "From \(hours.from) to \(hours.to) this one applies. What you choose on this page goes for the night too."
                )
            } else {
                Text("From \(hours.from) to \(hours.to) this one applies. The rest of this page is for the day.")
            }
        }
    }

    /// The presets, and the value in force when it is another.
    private func repeats(_ own: Int) -> [Int] {
        let presets = SettingsSpec.alertRepeat.presets.map { Int($0) }
        return presets.contains(own) ? presets : (presets + [own]).sorted()
    }

    private var end: LocalizedStringKey {
        switch kind {
        case .noData:
            model.source.mustBeAsked
                ? "Only while Sukrara is open. Repeats until readings come back." : "Repeats until readings come back."
        case .fallingFast, .risingFast: "Repeats until glucose is steadier."
        case .veryLow, .low, .high, .veryHigh, .extremelyHigh: "Repeats until glucose is back in range."
        }
    }
}

/// The level at which it alerts.
private struct LevelSection: View {
    let kind: AlertKind
    let unit: GlucoseUnit
    let room: LevelRoom
    @Binding var level: Double
    let greyed: Greyed?

    var body: some View {
        NumberSection(
            title: title, spec: AlertLimits.threshold(kind), unit: unit, room: room, unitName: unitName,
            shown: { Words.levelValue(kind, $0, unit) }, level: $level, greyed: greyed)
    }

    private var unitName: String {
        switch kind {
        case .noData: String(localized: "minutes")
        case .fallingFast, .risingFast: unit.rateSymbol
        case .veryLow, .low, .high, .veryHigh, .extremelyHigh: unit.symbol
        }
    }

    private var title: LocalizedStringKey {
        switch kind {
        case .low: "Alert Below"
        case .veryLow: "Alert At or Below"
        case .high, .veryHigh, .extremelyHigh, .fallingFast, .risingFast: "Alert From"
        case .noData: "Alert After"
        }
    }
}
