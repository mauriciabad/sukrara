// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

/// The sound of one alert, or the pack of all without one of their own. *Play* lets it be heard before it is chosen; a tap on
/// the name chooses it and plays it too, as in iPhone's own list of sounds.
struct SoundView: View {
    let kind: AlertKind?
    @Bindable var draft: AlertsDraft
    @Environment(AppModel.self) private var model
    @State private var player = SoundPlayer()

    var body: some View {
        let rules = draft.rules
        let allOff = Greyed.unless(rules.on, "Needs Alerts on")
        Form {
            Section {
                if kind != nil { row(nil).greyed(allOff) }
                ForEach(SoundChoice.all, id: \.self) { row($0).greyed(allOff) }
            } footer: {
                if let allOff {
                    Text(allOff.reason)
                } else {
                    VStack(alignment: .leading, spacing: 6) {
                        // a very low's own page says it below, where it is tried
                        if rules.silencesVeryLow, kind == nil {
                            Text("A very low makes no sound now, by day or at night: you only see it.")
                                .foregroundStyle(.low)
                        } else if let kind, let how = Words.byPump(kind, rules, model.ringPreset) {
                            Text(verbatim: how)
                        } else if let kind,
                            let how = Words.howItRings(
                                day: reach(kind, atNight: false), night: reach(kind, atNight: true))
                        {
                            Text(verbatim: how)
                        }
                        if kind == nil {
                            Text("For every alert without a sound of its own. Here you hear the one of a low.")
                        }
                    }
                }
            }
            if let kind, allOff == nil {
                TryAlertSection(
                    kind: kind, isAlarm: [reach(kind, atNight: false), reach(kind, atNight: true)].contains(.alarm),
                    rules: rules.asItComes(kind, by: model.ringPreset))
            }
        }
        .navigationTitle(kind == nil ? "Sound Pack" : "Sound")
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.selection, trigger: chosen)
        .onDisappear { player.stop() }
        .changesAlerts(draft)
    }

    private func reach(_ kind: AlertKind, atNight: Bool) -> Reach {
        draft.rules.reach(kind, atNight: atNight, alarmsAllowed: model.phone.alarms == .allowed, by: model.ringPreset)
    }

    /// nil = the same as the pack.
    private var chosen: String? {
        if let kind { draft.rules.sounds.kinds[kind.rawValue] } else { draft.rules.sounds.pack }
    }

    private func choose(_ choice: String?) {
        var rules = draft.rules
        if let kind {
            rules.sounds.kinds[kind.rawValue] = choice
        } else if let choice {
            rules.sounds.pack = choice
        }
        draft.change(to: rules, by: .sound)
    }

    /// `choice` nil: the same as the pack.
    private func row(_ choice: String?) -> some View {
        let sound = choice ?? draft.rules.sounds.pack
        let name = choice.map(Words.sound) ?? String(localized: "Same as the Pack")
        let isChosen = chosen == choice
        let id = choice ?? "pack"
        return HStack(spacing: 14) {
            if SoundChoice.isOurs(sound) {
                let isPlaying = player.playing == id
                Button(
                    isPlaying ? "Stop" : "Play \(Words.sound(sound))",
                    systemImage: isPlaying ? "stop.circle" : "play.circle"
                ) {
                    if isPlaying { player.stop() } else { play(sound, as: id) }
                }
                .contentTransition(.symbolEffect(.replace))
                .labelStyle(.iconOnly)
                .buttonStyle(.borderless)
                .font(.title2)
            } else {
                // only iOS can play its own: it is heard by trying the alert
                Image(systemName: sound == "none" ? "speaker.slash" : "iphone")
                    .font(.title3).foregroundStyle(.secondary).accessibilityHidden(true)
            }
            Button {
                choose(choice)
                if SoundChoice.isOurs(sound) { play(sound, as: id) } else { player.stop() }
            } label: {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: name)
                        if let line = line(choice) {
                            Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                    Spacer()
                    if isChosen {
                        Image(systemName: "checkmark").fontWeight(.semibold).foregroundStyle(.tint)
                            .accessibilityHidden(true)
                    }
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(isChosen ? .isSelected : [])
            .asksFirst(draft, at: .sound, isHere: isChosen)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
    }

    private func line(_ choice: String?) -> String? {
        switch choice {
        case nil: Words.sound(draft.rules.sounds.pack)
        case "system": String(localized: "Your iPhone's own")
        case "none": String(localized: "The alert only shows")
        default: nil
        }
    }

    private func play(_ sound: String, as id: String) {
        player.play(sound, kind ?? .low, shuffles: draft.rules.sounds.shuffle, as: id)
    }
}
