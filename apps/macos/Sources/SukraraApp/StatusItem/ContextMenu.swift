// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit

/// The status item's right-click menu: Read Glucose Aloud (with its system-wide shortcut while that is on),
/// Log Set Change and Pump… (while a pump is linked), Treatments…, Glucose Report…, What the Symbols Mean…, About Sukrara, Settings…, Check for Updates… (not in the App Store version: the store updates it),
/// Quit. An item whose window or service this run doesn't have (an offline dev run has no updater) is disabled rather
/// than doing nothing; *Check for Updates…* is also dimmed while the updater is busy.
final class ContextMenu: NSObject {
    /// What the window layer opens (set by the window layer).
    var openTreatments: (() -> Void)?
    var openReport: (() -> Void)?
    /// The Pump page, shown while a pump is linked (`pumpLinked`), and *Log Set Change*.
    var openPump: (() -> Void)?
    var logSetChange: (() -> Void)?
    var pumpLinked: () -> Bool = { false }
    /// *Log Set Change* shows: the person shown uses a pump (`AppModel.logsSetChanges`).
    var logsSetChanges: () -> Bool = { false }
    /// The card guide (#303).
    var openGuide: (() -> Void)?
    var openSettings: (() -> Void)?
    var openAbout: (() -> Void)?
    /// The updater (Sparkle): *Check for Updates…* runs its check, whose windows say what it found.
    var updates: Updates?
    /// This version updates itself (false in the App Store version: no Check for Updates… item at all).
    var hasUpdater = true
    /// Says the glucose (`ReadAloud`).
    var readAloud: (() -> Void)?
    /// The system-wide shortcut is on: the item shows its keys.
    var shortcutOn: () -> Bool = { false }

    var menu: NSMenu {
        let menu = NSMenu()
        let aloud = item(L10n.t("Read Glucose Aloud"), #selector(readGlucose), enabled: readAloud != nil)
        if shortcutOn() {
            aloud.keyEquivalent = GlobalShortcut.keyEquivalent
            aloud.keyEquivalentModifierMask = GlobalShortcut.modifierFlags
        }
        menu.addItem(aloud)
        menu.addItem(.separator())
        if logsSetChanges() {
            menu.addItem(item(L10n.t("Log Set Change"), #selector(setChanged), enabled: logSetChange != nil))
        }
        menu.addItem(item(L10n.t("Treatments…"), #selector(treatments), enabled: openTreatments != nil))
        if pumpLinked() { menu.addItem(item(L10n.t("Pump…"), #selector(pump), enabled: openPump != nil)) }
        menu.addItem(item(L10n.t("Glucose Report…"), #selector(report), enabled: openReport != nil))
        menu.addItem(item(L10n.t("What the Symbols Mean…"), #selector(guide), enabled: openGuide != nil))
        menu.addItem(.separator())
        menu.addItem(item(L10n.t("About Sukrara"), #selector(about), enabled: openAbout != nil))
        menu.addItem(item(L10n.t("Settings…"), #selector(settings), key: ",", enabled: openSettings != nil))
        if hasUpdater {
            menu.addItem(
                item(
                    L10n.t("Check for Updates…"), #selector(checkForUpdates), enabled: updates?.canCheck == true,
                    why: L10n.t("Looking for an update now")))
        }
        menu.addItem(.separator())
        menu.addItem(
            NSMenuItem(
                title: L10n.t("Quit Sukrara"), action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q"))
        return menu
    }

    private func item(_ title: String, _ action: Selector, key: String = "", enabled: Bool, why: String? = nil)
        -> NSMenuItem
    {
        let item = NSMenuItem(title: title, action: enabled ? action : nil, keyEquivalent: key)
        item.target = self
        item.isEnabled = enabled
        // a menu says why in the item's help tag (a window nobody wired has no reason: never for a person)
        item.toolTip = enabled ? nil : why
        return item
    }

    @objc private func readGlucose() { readAloud?() }
    @objc private func treatments() { openTreatments?() }
    @objc private func report() { openReport?() }
    @objc private func pump() { openPump?() }
    @objc private func setChanged() { logSetChange?() }
    @objc private func guide() { openGuide?() }
    @objc private func settings() { openSettings?() }
    @objc private func about() { openAbout?() }
    @objc private func checkForUpdates() { updates?.checkNow() }
}
