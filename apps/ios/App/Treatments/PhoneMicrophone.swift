// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AVFAudio
import AlarmKit
import SukraraCore
import SukraraVoice
import SwiftUI

extension PhoneVoice {
    /// For the form that is opened; nil = no microphone is offered. The same switch as for every other sentence that this app reads.
    static func offered(_ model: AppModel) -> PhoneVoice? {
        guard QuickLog.readsSentences else { return nil }
        return PhoneVoice(model, listener: Self.listener)
    }

    convenience init(_ model: AppModel, listener: any SpeechListener) {
        let kept = UserDefaults.standard
        let chosen = kept.string(forKey: SettingsSpec.Keys.voiceLanguage) ?? ""
        self.init(
            listener: listener, language: chosen.isEmpty ? SpokenLanguage.preferred() : chosen,
            numbers: AppLanguage.current.locale, usual: { [weak model] in model?.usualAmounts ?? UsualAmounts() },
            picked: { kept.set($0, forKey: SettingsSpec.Keys.voiceLanguage) })
    }

    /// The iPhone's microphone. A simulator would hear the room its computer stands in: there the words are made up, or come from
    /// the sound file of `-voiceFile`.
    private static var listener: any SpeechListener {
        #if DEBUG && targetEnvironment(simulator)
            // settings-ok: said at the start, never kept
            if let file = UserDefaults.standard.string(forKey: "voiceFile") {
                return AppleListener(.file(URL(filePath: file)))
            }
            return SyntheticListener(sentence: "Registra 18 de insulina lenta y 4 de rápida")
        #else
            return AppleListener()
        #endif
    }
}

extension EnvironmentValues {
    /// A debug page's picture has made-up words.
    @Entry var makesVoice: @MainActor (AppModel) -> PhoneVoice? = { PhoneVoice.offered($0) }
}

extension View {
    /// What `voice` has to give way to: alerts and iOS's alarms, whatever covers the page or takes it off the screen, and another
    /// microphone or loudspeaker that comes or goes. A call and Siri interrupt it by themselves (`AppleListener`).
    func listens(_ voice: PhoneVoice?) -> some View { modifier(GivesWay(voice: voice)) }
}

private struct GivesWay: ViewModifier {
    let voice: PhoneVoice?
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase

    func body(content: Content) -> some View {
        content
            .onChange(of: model.alerts.active, initial: true) { voice?.alerts(model.alerts.active) }
            .task(id: voice == nil) {
                guard let voice else { return }
                voice.alerts(model.alerts.active)
                voice.alarms(((try? AlarmManager.shared.alarms) ?? []).map(\.asKnown))
                for await alarms in AlarmManager.shared.alarmUpdates { voice.alarms(alarms.map(\.asKnown)) }
            }
            .onChange(of: phase) {
                switch phase {
                case .inactive: voice?.covered()
                case .background: voice?.left()
                default: break
                }
            }
            .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.routeChangeNotification)) { note in
                let reason = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt)
                    .flatMap(AVAudioSession.RouteChangeReason.init)
                if reason == .newDeviceAvailable || reason == .oldDeviceUnavailable { voice?.covered() }
            }
            .onDisappear { voice?.left() }
            // begun and ended: felt, for the eyes may be elsewhere
            .sensoryFeedback(trigger: voice?.dictation.state) { old, new in
                if new == .listening { .start } else if old == .listening { .stop } else { nil }
            }
    }
}

extension Alarm {
    fileprivate var asKnown: PhoneVoice.Alarm {
        var at: Date?
        if case .fixed(let date) = schedule { at = date }
        return PhoneVoice.Alarm(rings: state == .alerting, at: at)
    }
}

/// The row of an amount that was said: tinted, to be looked at before ✓.
struct SaidBackground: View {
    let isOn: Bool

    var body: some View {
        Color(uiColor: .secondarySystemGroupedBackground).overlay(isOn ? Color.accentColor.opacity(0.16) : .clear)
    }
}
