// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit

@testable import SukraraApp

/// AppKit for a test that opens a window, sends it events or reads the app: silent, as `LaunchMode.test` says. Every such
/// test takes it from here (`AlertBeepTests`).
enum TestApp {
    static let shared: NSApplication = {
        AlertBeep.follow(.test)
        return NSApplication.shared
    }()
}
