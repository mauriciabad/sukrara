// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization

/// One value in one file, for the store that owns it (#426).
///
/// - No file: nothing was kept yet.
/// - One that can't be read now, or a damaged one that can't be copied aside, stays untouched. What is saved goes into a
///   stand-in beside it (`<name>.meanwhile-<unix s>`), so nothing waits and the app may end. It is looked at again with every
///   save and load, at most every `StoreFiles.lookEvery`, and at the next start. Once it can be read the two are joined, the file
///   is written, and only then the stand-in goes.
/// - A damaged one is copied aside (`issue`), then goes.
public struct KeptFile<Value: Sendable>: Sendable {
    public let url: URL
    private let decode: @Sendable (Data) throws -> Value
    private let encode: @Sendable (Value) throws -> Data
    private let join: @Sendable (_ kept: Value, _ newer: Value) -> Value

    public private(set) var issue: StoreIssue?
    /// The file is there and isn't to be touched yet.
    public var isUnread: Bool { standIn != nil }
    /// What the file had when it could be read again, until whoever goes on without it has taken it: every save has it too.
    public private(set) var owed: Value?

    private var isRead = false
    /// Where this run's values go while the file can't be read.
    private var standIn: URL?
    private var meanwhile: Value?
    /// Stand-ins whose content is in the value that was read: they go once that is written.
    private var spent: [URL] = []
    private var lookedAt = Date.distantPast

    /// `decode` throws for a damaged file.
    public init(
        _ url: URL, decode: @escaping @Sendable (Data) throws -> Value,
        encode: @escaping @Sendable (Value) throws -> Data,
        join: @escaping @Sendable (_ kept: Value, _ newer: Value) -> Value
    ) {
        (self.url, self.decode, self.encode, self.join) = (url, decode, encode, join)
    }

    /// The value of the file, with what stands in for it.
    public mutating func read(now: Date) -> Value? {
        isRead = true
        (standIn, meanwhile, spent) = (nil, nil, [])
        let kept = open(now)
        var newer: Value?
        for one in StoreFiles.standIns(of: url) {
            guard case .data(let data) = StoreFiles.look(one) else { continue }
            guard let value = try? decode(data) else {
                if StoreFiles.quarantine(one, now: now).quarantined != nil {
                    try? FileManager.default.removeItem(at: one)
                }
                continue
            }
            newer = newer.map { join($0, value) } ?? value
            spent.append(one)
        }
        if isUnread {
            UnreadFiles.shared.add(url, now: now, before: !spent.isEmpty)
            meanwhile = newer
            return newer
        }
        guard let newer else { return kept }
        let isLater = StoreFiles.isLater(spent, than: url)
        let all = kept.map { isLater ? join($0, newer) : join(newer, $0) } ?? newer
        try? write(all)
        return all
    }

    /// Saves `value`, and returns what is kept now: with what the file had, when that wasn't known until now.
    @discardableResult public mutating func save(_ value: Value, now: Date) throws -> Value {
        if !isRead { _ = read(now: now) }
        look(now: now)
        if let standIn {
            try StoreFiles.write(try encode(value), to: standIn)
            meanwhile = value
            drop(spent.filter { $0 != standIn })
            return value
        }
        let all = owed.map { join($0, value) } ?? value
        try write(all)
        return all
    }

    /// Looks at a file that couldn't be read once more, when it is time; true = it can be now, and what it had is `owed`.
    @discardableResult public mutating func look(now: Date) -> Bool {
        guard isUnread, abs(now.timeIntervalSince(lookedAt)) >= StoreFiles.lookEvery else { return false }
        let kept = open(now)
        guard !isUnread else { return false }
        owed = kept
        // a disk that refuses this: the next save has it all, and until then the stand-ins stay
        if let newer = meanwhile { try? write(kept.map { join($0, newer) } ?? newer) }
        meanwhile = nil
        return true
    }

    public mutating func taken() { owed = nil }

    /// There is no value any more. Of a file that can't be read only what stands in for it goes.
    public mutating func clear() {
        guard let standIn else { return remove() }
        drop(spent + [standIn])
        (meanwhile, owed) = (nil, nil)
    }

    /// The person's own word: nothing of it stays.
    public mutating func remove() {
        isRead = true
        for one in [url] + StoreFiles.standIns(of: url) { try? FileManager.default.removeItem(at: one) }
        (standIn, meanwhile, spent, owed) = (nil, nil, [], nil)
        UnreadFiles.shared.remove(url)
    }

    private mutating func open(_ now: Date) -> Value? {
        lookedAt = now
        switch StoreFiles.look(url) {
        case .none: break
        case .data(let data):
            if let value = try? decode(data) {
                hold(false, now)
                return value
            }
            let damage = StoreFiles.quarantine(url, now: now)
            issue = damage
            guard damage.quarantined != nil else {
                hold(true, now)
                return nil
            }
            try? FileManager.default.removeItem(at: url)
        case .unread:
            hold(true, now)
            return nil
        }
        hold(false, now)
        return nil
    }

    private mutating func hold(_ on: Bool, _ now: Date) {
        if on {
            standIn = standIn ?? StoreFiles.newStandIn(of: url, now: now)
            UnreadFiles.shared.add(url, now: now)
        } else {
            if let standIn { spent.append(standIn) }
            standIn = nil
            UnreadFiles.shared.remove(url)
        }
    }

    private mutating func write(_ value: Value) throws {
        try StoreFiles.write(try encode(value), to: url)
        drop(spent)
    }

    private mutating func drop(_ files: [URL]) {
        for one in files { try? FileManager.default.removeItem(at: one) }
        spent.removeAll(where: files.contains)
    }
}

extension KeptFile where Value: Codable {
    /// JSON, its keys sorted.
    public static func json(
        _ url: URL, join: @escaping @Sendable (_ kept: Value, _ newer: Value) -> Value
    ) -> KeptFile {
        KeptFile(url, decode: { try JSONDecoder().decode(Value.self, from: $0) }, encode: encoded, join: join)
    }

    static func encoded(_ value: Value) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try encoder.encode(value)
    }
}

extension KeptFile where Value: Codable & Joinable {
    public static func json(_ url: URL) -> KeptFile { json(url) { .joined($0, $1) } }
}

extension StoreFiles {
    /// How long a file that couldn't be read is left alone.
    public static let lookEvery: TimeInterval = 10
}

/// The files that are there and can't be read now, of every store of this process: the person hears of one only if it lasts.
public final class UnreadFiles: Sendable {
    public static let shared = UnreadFiles()
    /// Shorter than this it was nothing.
    public static let lasts: TimeInterval = 5 * 60

    private let since = Mutex<[String: Date]>([:])
    /// Every one that was unread since `hasNews` was last asked.
    private let recent = Mutex<Set<String>>([])

    /// `before`: the run before couldn't read it either.
    public func add(_ url: URL, now: Date, before: Bool = false) {
        since.withLock { $0[url.path] = before ? .distantPast : min($0[url.path] ?? now, now) }
        recent.withLock { _ = $0.insert(url.path) }
    }

    public func remove(_ url: URL) { since.withLock { _ = $0.removeValue(forKey: url.path) } }

    /// Every one in `folder`.
    func remove(in folder: URL) { since.withLock { all in all = all.filter { !$0.key.hasPrefix(folder.path) } } }

    /// Whether a file in `folder` can't be read, or couldn't since this was last asked: only then there is anything to look at.
    public func hasNews(in folder: URL) -> Bool {
        let inside = folder.path.hasSuffix("/") ? folder.path : folder.path + "/"
        let some = recent.withLock { all in
            let mine = all.filter { $0.hasPrefix(inside) }
            all.subtract(mine)
            return !mine.isEmpty
        }
        return some || since.withLock { $0.keys.contains { $0.hasPrefix(inside) } }
    }

    /// What the histories in `folders` keep.
    public enum Part { case log, readings }

    /// Whether some of `part` in `folders` (each a history's own) isn't in what the app shows: a file that can't be read now, or a
    /// log of the last three days that was damaged, or waits beside one that couldn't be read.
    public func lacks(_ part: Part, in folders: [URL], now: Date) -> Bool {
        let names =
            switch part {
            case .log: [TreatmentFileStore.fileName, KeptHistory.stateFile]
            case .readings: ReadingsFileStore.files + ReadingsFileStore.files.map { "\(KeptHistory.graphFolder)/\($0)" }
            }
        let files = folders.flatMap { folder in names.map { folder.appending(path: $0, directoryHint: .notDirectory) } }
        let unread = since.withLock { Array($0.keys) }.contains { path in
            files.contains { path == $0.path || path.hasPrefix($0.path + "/") }
                && FileManager.default.fileExists(atPath: path)
        }
        return unread || (part == .log && files.contains { StoreFiles.lostLately($0, now: now) })
    }

    /// Those in `folder` that weren't read for long, by their path.
    public func lasting(in folder: URL, now: Date) -> [StoreIssue] {
        let inside = folder.path.hasSuffix("/") ? folder.path : folder.path + "/"
        return since.withLock { $0 }
            .filter { $0.key.hasPrefix(inside) && now.timeIntervalSince($0.value) >= Self.lasts }
            .keys.sorted()
            // its history may have been deleted since
            .filter { FileManager.default.fileExists(atPath: $0) }
            .map { StoreIssue(file: URL(filePath: $0).lastPathComponent, quarantined: nil, isUnread: true) }
    }
}
