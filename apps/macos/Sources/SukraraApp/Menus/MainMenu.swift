// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit

/// The main menu an accessory app still needs while one of its windows is key: Settings… ⌘,, ⌘Q, ⌘W, ⌘H, the Edit
/// menu, so text fields (Mute…, settings) get copy, paste, undo and select all, and Help with *What the Symbols Mean* (#303).
enum MainMenu {
    static func make() -> NSMenu {
        let main = NSMenu()
        main.addItem(
            submenu(
                "Sukrara",
                [
                    // the standard places (About first, then Settings… ⌘,); target nil reaches the delegate
                    NSMenuItem(
                        title: L10n.t("About Sukrara"), action: #selector(AppDelegate.showAbout(_:)), keyEquivalent: ""),
                    .separator(),
                    NSMenuItem(
                        title: L10n.t("Settings…"), action: #selector(AppDelegate.showSettings(_:)), keyEquivalent: ","),
                    .separator(),
                    NSMenuItem(title: "Hide Sukrara", action: #selector(NSApplication.hide(_:)), keyEquivalent: "h"),
                    .separator(),
                    NSMenuItem(
                        title: "Quit Sukrara", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q"),
                ]))
        main.addItem(
            submenu(
                "Edit",
                [
                    NSMenuItem(title: "Undo", action: Selector(("undo:")), keyEquivalent: "z"),
                    NSMenuItem(title: "Redo", action: Selector(("redo:")), keyEquivalent: "Z"),
                    .separator(),
                    NSMenuItem(title: "Cut", action: #selector(NSText.cut(_:)), keyEquivalent: "x"),
                    NSMenuItem(title: "Copy", action: #selector(NSText.copy(_:)), keyEquivalent: "c"),
                    NSMenuItem(title: "Paste", action: #selector(NSText.paste(_:)), keyEquivalent: "v"),
                    NSMenuItem(title: "Select All", action: #selector(NSText.selectAll(_:)), keyEquivalent: "a"),
                ]))
        main.addItem(
            submenu(
                "Window",
                [
                    NSMenuItem(title: "Close", action: #selector(NSWindow.performClose(_:)), keyEquivalent: "w"),
                    NSMenuItem(
                        title: "Minimize", action: #selector(NSWindow.performMiniaturize(_:)), keyEquivalent: "m"),
                ]))
        let help = submenu(
            "Help",
            [NSMenuItem(title: GuideText.title, action: #selector(AppDelegate.showGuide(_:)), keyEquivalent: "")])
        main.addItem(help)
        // the system's Help menu: its search field finds the guide and every menu item
        NSApp.helpMenu = help.submenu
        return main
    }

    private static func submenu(_ title: String, _ items: [NSMenuItem]) -> NSMenuItem {
        let item = NSMenuItem(title: title, action: nil, keyEquivalent: "")
        let menu = NSMenu(title: title)
        items.forEach(menu.addItem)
        item.submenu = menu
        return item
    }
}
