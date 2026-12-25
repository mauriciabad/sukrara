// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The iPhone's time. How long it slept says nothing here: asleep, it still hears its sensor and wakes the app, so
/// `asleep` is not known (the Mac's rules then ask no source first).
nonisolated struct PhoneClock: TimeSource {
    private let system = SystemClock()
    var now: Date { system.now }
    var monotonic: TimeInterval? { system.monotonic }
}
