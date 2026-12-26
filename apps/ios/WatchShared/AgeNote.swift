// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How old the readings on this watch are, written down for the week that measures it. It stays on this watch: nothing sends or
/// shows it. A line is "what came or was drawn, when, the reading's time", whole seconds, no glucose:
///
///     message 1798293000 1798292940
nonisolated struct AgeNote: Sendable {
    enum What: String, CaseIterable, Sendable {
        /// Came from the iPhone: while the app was open, by the queue (a complication's transfer looks the same here), or as the
        /// answer to a question.
        case message, queue, answer
        /// The person opened the app: what stood there at that moment.
        case opened
        /// iOS had a complication drawn.
        case face
    }

    struct Line: Equatable, Sendable {
        let what: What
        let at, reading: TimeInterval
        var age: TimeInterval { at - reading }

        init(_ what: What, at: TimeInterval, reading: TimeInterval) {
            (self.what, self.at, self.reading) = (what, at.rounded(), reading.rounded())
        }

        init?(_ text: some StringProtocol) {
            let parts = text.split(separator: " ")
            guard parts.count == 3, let what = What(rawValue: String(parts[0])), let at = Double(parts[1]),
                let reading = Double(parts[2])
            else { return nil }
            self.init(what, at: at, reading: reading)
        }

        // `Int(_:)` of a Double ends the app on a watch that counts in 32 bits
        var text: String { "\(what.rawValue) \(Int64(at)) \(Int64(reading))" }
    }

    /// The app and the complications write at the same time, each into a file of its own.
    let file: URL?
    /// Two weeks of a line each minute or so.
    static let most = 600_000

    static func app(_ box: WatchBox = .shared) -> AgeNote { AgeNote(file: box.folder?.appending(path: "ages-app.txt")) }
    static func face(_ box: WatchBox = .shared) -> AgeNote {
        AgeNote(file: box.folder?.appending(path: "ages-face.txt"))
    }

    func add(_ what: What, reading: TimeInterval?, at now: Date = .now) {
        guard let file, let reading else { return }
        let line = Data((Line(what, at: now.timeIntervalSince1970, reading: reading).text + "\n").utf8)
        guard let handle = try? FileHandle(forWritingTo: file) else {
            try? line.write(to: file, options: .completeFileProtectionUntilFirstUserAuthentication)
            return
        }
        defer { try? handle.close() }
        guard let end = try? handle.seekToEnd() else { return }
        try? handle.write(contentsOf: line)
        if end > UInt64(Self.most) { shorten() }
    }

    /// The older half goes.
    private func shorten() {
        guard let file, let all = try? Data(contentsOf: file) else { return }
        let half = all.suffix(Self.most / 2)
        let whole = half.firstIndex(of: UInt8(ascii: "\n")).map { half[half.index(after: $0)...] } ?? half
        try? Data(whole).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    func lines() -> [Line] {
        guard let file, let text = try? String(contentsOf: file, encoding: .utf8) else { return [] }
        return text.split(separator: "\n").compactMap { Line($0) }
    }
}
