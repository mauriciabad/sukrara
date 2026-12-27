// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AlarmKit
import CoreBluetooth
import SukraraAlerts
import UIKit
@preconcurrency import UserNotifications

/// What this iPhone allows, and iOS's questions.
final class ThisPhone: NSObject, Phone {
    private static let setUpKey = "phone.setUp"
    private var last: UNNotificationSettings?
    private var lastAlarms: AlarmManager.AuthorizationState?
    private var lastRadio: CBManagerAuthorization?
    private static let line = IOSLine("permissions")
    private static let alarms = IOSLine("alarms-permission")
    private var radio: CBCentralManager?
    private var asked: CheckedContinuation<Void, Never>?

    var isSetUp: Bool { UserDefaults.standard.bool(forKey: Self.setUpKey) }

    func facts() async -> PhoneFacts {
        let settings = await atMost(3) { await UNUserNotificationCenter.current().notificationSettings() } ?? last
        last = settings
        var facts = PhoneFacts()
        facts.notifications =
            switch settings?.authorizationStatus {
            // no answer from iOS: whoever finished the first start was asked, and the next look says more
            case nil: isSetUp ? .allowed : .notAsked
            case .notDetermined: .notAsked
            case .denied: .denied
            default: .allowed
            }
        // no answer: as it was
        lastAlarms =
            await atMost(3) { await Self.alarms.ask { AlarmManager.shared.authorizationState } } ?? lastAlarms
        facts.alarms =
            switch lastAlarms {
            case .denied: .denied
            case .authorized: .allowed
            default: .notAsked
            }
        lastRadio = await atMost(3) { await Self.line.ask { CBManager.authorization } } ?? lastRadio
        facts.bluetooth =
            switch lastRadio {
            case .denied, .restricted: .denied
            case .allowedAlways: .allowed
            default: .notAsked
            }
        facts.setUp = isSetUp
        if let settings, facts.notifications == .allowed {
            facts.sounds = settings.soundSetting != .disabled
            facts.banners = settings.alertSetting != .disabled
            facts.throughFocus = settings.timeSensitiveSetting != .disabled
        }
        facts.lowPower = ProcessInfo.processInfo.isLowPowerModeEnabled
        facts.refreshes = UIApplication.shared.backgroundRefreshStatus == .available
        // what is planned already rings by what is allowed now
        Task { await PhoneAlerts.shared.permissionsMayHaveChanged() }
        return facts
    }

    func askToAlert(bluetooth: Bool) async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        _ = try? await AlarmManager.shared.requestAuthorization()
        if bluetooth { await askForBluetooth() }
    }

    func tryAlert(_ kind: AlertKind, isAlarm: Bool, by rules: AlertSettings) async {
        await PhoneAlerts.shared.tryAlert(kind, isAlarm: isAlarm, by: rules, in: 10)
    }
    func stopTryingAlert() { PhoneAlerts.shared.stopTryingAlert() }

    func finishSetUp() { UserDefaults.standard.set(true, forKey: Self.setUpKey) }

    /// iOS asks when the first manager is made; its state comes once the person has answered.
    func askForBluetooth() async {
        guard CBManager.authorization == .notDetermined else { return }
        await withCheckedContinuation { continuation in
            asked = continuation
            radio = CBCentralManager(
                delegate: self, queue: .main, options: [CBCentralManagerOptionShowPowerAlertKey: false])
        }
        radio = nil
    }
}

extension ThisPhone: CBCentralManagerDelegate {
    nonisolated func centralManagerDidUpdateState(_ central: CBCentralManager) {
        MainActor.assumeIsolated {
            guard CBManager.authorization != .notDetermined else { return }
            asked?.resume()
            asked = nil
        }
    }
}
