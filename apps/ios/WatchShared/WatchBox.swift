// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The last message, in the App Group's folder of this watch: the app puts it there, the complications read it.
nonisolated struct WatchBox: Sendable {
    let folder: URL?

    static let shared = WatchBox(
        folder: FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: SukraraIDs.appGroup))

    private var file: URL? { folder?.appending(path: "watch.message", directoryHint: .notDirectory) }

    func read() -> WatchMessage.Read? {
        file.flatMap { try? Data(contentsOf: $0) }.map(WatchMessage.read)
    }

    var message: WatchMessage? {
        if case .message(let m) = read() { m } else { nil }
    }

    /// Keeps `data` unless what is here is newer. True = it is news.
    func keep(_ data: Data) -> Bool {
        guard let file else { return false }
        switch WatchMessage.read(data) {
        case .message(let new): if let old = message, new.isOlder(than: old) { return false }
        case .other: break
        // damaged on the way: what is here is still right, and says its age
        case .unreadable: return false
        }
        do {
            // a watch face draws before the watch was unlocked, too
            try data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            return true
        } catch {
            return false
        }
    }

    func empty() { if let file { try? FileManager.default.removeItem(at: file) } }
}
