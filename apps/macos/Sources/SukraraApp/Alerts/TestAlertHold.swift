// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AudioToolbox
import SukraraAlerts
import SwiftUI

/// Why a test alert just sent can't be seen or heard (#364: three were sent, silent, and Sukrara only said *Sent*). Only
/// what is known for sure: a Focus is not in it (macOS doesn't tell which app it holds back; the section's footer
/// explains it), nor System Settings' own alert volume.
enum TestAlertHold: Equatable {
    /// Notifications off for Sukrara, or its banners or sounds, in System Settings.
    case notifications(NotificationPermission)
    /// *No sound* chosen in Sukrara for this alert.
    case noSound
    /// The Mac muted, or its volume at zero.
    case macSound

    /// The first that applies, the most complete silence first; nil: nothing known holds it.
    static func of(permission: NotificationPermission, pack: String, macSoundOff: Bool) -> TestAlertHold? {
        if permission != .allowed { return .notifications(permission) }
        if pack == "none" { return .noSound }
        return macSoundOff ? .macSound : nil
    }

    /// The panel's words for the same thing.
    var title: String {
        switch self {
        case .notifications(let permission): PanelView.notificationsTitle(permission)
        case .noSound: L10n.t("No sound is chosen")
        case .macSound: L10n.t("This Mac's sound is off: alerts make no sound.")
        }
    }
}

/// *Send Test Alert* and, once pressed, how it went: *Sent*, or what keeps it silent with the step that changes it. Never
/// before: a silent Mac may be the person's choice (FEATURES.md "Quiet alerts on purpose").
struct TestAlertRow: View {
    let model: SettingsModel
    let kind: AlertKind
    let send: () -> Void
    @State var sent = false

    var body: some View {
        let hold = sent ? model.testAlertHold(kind) : nil
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                if sent && hold == nil {
                    Label(L10n.t("Sent"), systemImage: "checkmark.circle").foregroundStyle(.secondary)
                }
                Spacer()
                Button(L10n.t("Send Test Alert")) {
                    model.checkNotifications()
                    send()
                    sent = true
                }
            }
            if let hold {
                Notice(hold.title, tone: hold == .noSound ? .note : .warning) {
                    switch hold {
                    case .notifications:
                        Button(L10n.t("Open Notification Settings")) { AlertsRangesPane.openNotificationSettings() }
                    case .macSound:
                        Button(L10n.t("Open Sound Settings")) { MacSound.openSettings() }
                    // the choice is the row above
                    case .noSound: EmptyView()
                    }
                }
            }
        }
    }
}

/// The Mac's own sound, on the output it plays alerts through.
enum MacSound {
    /// Muted or at zero. An output that doesn't say (a display, some USB devices) counts as on: never a guess.
    static var isOff: Bool {
        let system = AudioObjectID(kAudioObjectSystemObject)
        guard
            let output: AudioDeviceID = read(
                system, kAudioHardwarePropertyDefaultSystemOutputDevice, kAudioObjectPropertyScopeGlobal, 0)
        else { return false }
        let muted: UInt32? = read(output, kAudioDevicePropertyMute, kAudioDevicePropertyScopeOutput, 0)
        let volume: Float32? = read(
            output, kAudioHardwareServiceDeviceProperty_VirtualMainVolume, kAudioDevicePropertyScopeOutput, 0)
        return isOff(muted: muted.map { $0 != 0 }, volume: volume)
    }

    static func isOff(muted: Bool?, volume: Float?) -> Bool { muted == true || volume == 0 }

    static func openSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.Sound-Settings.extension") {
            NSWorkspace.shared.open(url)
        }
    }

    private static func read<T: BitwiseCopyable>(
        _ object: AudioObjectID, _ selector: AudioObjectPropertySelector, _ scope: AudioObjectPropertyScope,
        _ zero: T
    ) -> T? {
        var address = AudioObjectPropertyAddress(
            mSelector: selector, mScope: scope, mElement: kAudioObjectPropertyElementMain)
        guard AudioObjectHasProperty(object, &address) else { return nil }
        var value = zero
        var size = UInt32(MemoryLayout<T>.size)
        return AudioObjectGetPropertyData(object, &address, 0, nil, &size, &value) == noErr ? value : nil
    }
}
