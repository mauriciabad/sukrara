// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The real app's one hub and its model. Made when iOS starts the app, with or without a screen.
final class Live {
    static let shared = Live()

    let logic: LiveLogic
    let model: AppModel

    private init() {
        let places = SourcePlaces.atLaunch
        let files = LiveFiles(paths: places.paths)
        // started before the iPhone was unlocked for the first time: nothing kept can be read, and nothing may be written
        // over it. iOS or the person starts the app again
        if files.isLocked { exit(0) }
        logic = LiveLogic(desk: SourceDesk(places: places, sensor: nil), files: files, notifier: SilentNotifier(), outside: nil)
        model = AppModel(logic: logic, phone: UnconnectedPhone())
    }

    #if DEBUG
        /// `-example live`: made-up glucose through the real hub, in files of its own.
        static func example(every seconds: Double) -> AppModel {
            let home = URL.temporaryDirectory.appending(path: "example", directoryHint: .isDirectory)
            let logic = LiveLogic(
                desk: ExampleDesk(every: seconds), files: LiveFiles(paths: SukraraPaths(home: home)),
                notifier: SilentNotifier(), outside: nil)
            return AppModel(logic: logic, phone: UnconnectedPhone())
        }
    #endif
}
