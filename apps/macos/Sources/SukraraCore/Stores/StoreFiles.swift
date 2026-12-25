// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// File helpers shared by the stores (and the alert state): atomic replace, and moving an unreadable file aside.
public enum StoreFiles {
    /// Writes `data` to `url` atomically (temp file + rename), creating the directory.
    public static func write(_ data: Data, to url: URL) throws {
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try data.write(to: url, options: [.atomic])
    }

    /// Copies the unreadable `url` to `<name>.corrupt-<unix s>` next to it and returns the issue to show.
    public static func quarantine(_ url: URL, now: Date) -> StoreIssue {
        let target = url.deletingLastPathComponent()
            .appending(path: "\(url.lastPathComponent).corrupt-\(Int(now.timeIntervalSince1970))")
        let copied = (try? FileManager.default.copyItem(at: url, to: target)) != nil
        return StoreIssue(file: url.lastPathComponent, quarantined: copied ? target : nil)
    }

    /// Whether the JSON `data` holds only numbers that can be true (`AnswerNumber`): in a damaged file one can be so far off
    /// that a sum with it ends the app, and it would again at every start.
    public static func makesSense(_ data: Data) -> Bool {
        func check(_ v: Any) -> Bool {
            switch v {
            case let o as [String: Any]: o.values.allSatisfy(check)
            case let a as [Any]: a.allSatisfy(check)
            case let n as NSNumber: AnswerNumber.sane(n.doubleValue) != nil
            default: true
            }
        }
        return (try? JSONSerialization.jsonObject(with: data, options: .fragmentsAllowed)).map(check) ?? false
    }
}

/// A small Codable value in one JSON file (`sensor.json`, `wearer-settings.json`): nil when absent. An unreadable
/// file is quarantined and reported (`issue`), then treated as absent. The file is read once; after that the value
/// is kept in memory (this store is its only writer), so a snapshot on every relay event reads no file.
public actor JSONFileStore<Value: Codable & Sendable> {
    public let url: URL
    private let clock: any TimeSource
    public private(set) var issue: StoreIssue?
    /// The value as last read or saved (`.some(nil)` = known absent); nil = the file wasn't read yet.
    private var cache: Value??

    public init(url: URL, clock: any TimeSource = SystemClock()) {
        self.url = url
        self.clock = clock
    }

    public func load() -> Value? {
        if let cache { return cache }
        let value = read()
        cache = .some(value)
        return value
    }

    private func read() -> Value? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        do {
            return try JSONDecoder().decode(Value.self, from: data)
        } catch {
            issue = StoreFiles.quarantine(url, now: clock.now)
            try? FileManager.default.removeItem(at: url)
            return nil
        }
    }

    /// Stores `value`; nil removes the file.
    public func save(_ value: Value?) throws {
        guard let value else {
            try? FileManager.default.removeItem(at: url)
            cache = .some(nil)
            return
        }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        // a failed write leaves the file as it was: read it again next time rather than trust the memory
        cache = nil
        try StoreFiles.write(try encoder.encode(value), to: url)
        cache = .some(value)
    }
}
