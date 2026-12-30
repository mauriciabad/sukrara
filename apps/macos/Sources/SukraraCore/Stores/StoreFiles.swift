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

    /// `url` was damaged once (`quarantine`): without the file, that there never was one isn't true.
    public static func hasDamagedCopy(_ url: URL) -> Bool {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: url.deletingLastPathComponent().path)) ?? []
        return names.contains { $0.hasPrefix(url.lastPathComponent + ".corrupt-") }
    }

    /// No question about what was logged reaches further back (`AssistantQuestion`).
    static let asked: TimeInterval = 72 * 3600

    /// Beside `url` stands a damaged copy of it, or what was kept while it couldn't be read, written in the time asked about.
    static func lostLately(_ url: URL, now: Date) -> Bool {
        let folder = url.deletingLastPathComponent(), name = url.lastPathComponent + "."
        let names = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
        return names.contains { one in
            (one.hasPrefix(name + "corrupt-") || one.hasPrefix(name + "meanwhile-"))
                && isRecent(folder.appending(path: one), now: now)
        }
    }

    /// `url` was written in the time asked about, or it can't be told when.
    static func isRecent(_ url: URL, now: Date) -> Bool {
        let made = (try? FileManager.default.attributesOfItem(atPath: url.path))?[.modificationDate] as? Date
        return made.map { now.timeIntervalSince($0) < asked } ?? true
    }

    /// Copies the damaged `url` to `<name>.corrupt-<unix s>` next to it (`-2`… when that name is taken) and returns the issue
    /// to show. Without `quarantined` there is no copy: the file is the only one of what it holds, and stays.
    public static func quarantine(_ url: URL, now: Date) -> StoreIssue {
        let target = free("\(url.lastPathComponent).corrupt-\(Int(now.timeIntervalSince1970))", beside: url)
        let copied = (try? copy(url, target)) != nil
        return StoreIssue(file: url.lastPathComponent, quarantined: copied ? target : nil)
    }

    /// Another one only for tests: a disk that refuses the copy.
    @TaskLocal static var copy: @Sendable (_ from: URL, _ to: URL) throws -> Void = {
        try FileManager.default.copyItem(at: $0, to: $1)
    }

    /// `name` in `url`'s folder, with a number when it is taken.
    static func free(_ name: String, beside url: URL) -> URL {
        let folder = url.deletingLastPathComponent()
        var n = 1
        while true {
            let one = folder.appending(path: n == 1 ? name : "\(name)-\(n)", directoryHint: .notDirectory)
            if (try? FileManager.default.attributesOfItem(atPath: one.path)) == nil { return one }
            n += 1
        }
    }

    // MARK: what a look at a file finds

    /// THE read of every store: a file that isn't there is told from one that is and can't be read now (no free file handle, no
    /// permission, a disk error). The second is never written over, moved or deleted (#426).
    public enum Look {
        case none
        case data(Data)
        case unread(any Error)
    }

    public static func look(_ url: URL) -> Look {
        do { return .data(try Data(contentsOf: url)) } catch { return isNoFile(error) ? .none : .unread(error) }
    }

    /// The file is there and can't be read now.
    public static func isUnread(_ url: URL) -> Bool {
        if case .unread = look(url) { true } else { false }
    }

    static func isNoFile(_ error: any Error) -> Bool {
        let error = error as NSError
        if let posix = posix(error) { return posix == ENOENT }
        return error.domain == NSCocoaErrorDomain
            && [NSFileReadNoSuchFileError, NSFileNoSuchFileError].contains(error.code)
    }

    /// iOS keeps the file locked until the iPhone's first unlock since it was started: its answer to that is EPERM, and a
    /// missing permission's is EACCES.
    public static func isLocked(_ error: any Error) -> Bool { posix(error as NSError) == EPERM }

    private static func posix(_ error: NSError) -> Int32? {
        if error.domain == NSPOSIXErrorDomain { return Int32(error.code) }
        return (error.userInfo[NSUnderlyingErrorKey] as? NSError).flatMap(posix)
    }

    // MARK: what comes while a file can't be read

    /// Between a file's name and the second its stand-in was begun: what comes while the file can't be read, in its own format.
    public static let meanwhile = ".meanwhile-"

    /// The stand-ins of `url`, oldest first.
    static func standIns(of url: URL) -> [URL] {
        let folder = url.deletingLastPathComponent()
        let names = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
        return standIns(of: url.lastPathComponent, among: names)
            .map { folder.appending(path: $0, directoryHint: .notDirectory) }
    }

    static func standIns(of name: String, among names: [String]) -> [String] {
        names.filter { $0.hasPrefix(name + meanwhile) && !$0.contains(".corrupt-") }
            .sorted { $0.compare($1, options: .numeric) == .orderedAscending }
    }

    static func newStandIn(of url: URL, now: Date) -> URL {
        free("\(url.lastPathComponent)\(meanwhile)\(Int(now.timeIntervalSince1970))", beside: url)
    }

    /// Whether the newest of `standIns` was written after `url`. If not, the app ended between putting it into the file and
    /// taking it away, and what the file has counts.
    static func isLater(_ standIns: [URL], than url: URL) -> Bool {
        func written(_ url: URL) -> Date {
            (try? FileManager.default.attributesOfItem(atPath: url.path))?[.modificationDate] as? Date ?? .distantPast
        }
        return (standIns.map(written).max() ?? .distantPast) > written(url)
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

/// What a file of its own keeps. The file may be there and not to be read for a while: what it had and what was kept meanwhile
/// become one then (`KeptFile`).
public protocol Joinable {
    /// Where they differ, `newer` counts: it is from the living app. Joined twice it is the same.
    static func joined(_ kept: Self, _ newer: Self) -> Self
}

/// A small Codable value in one JSON file (`sensor.json`, `wearer-settings.json`): nil when absent. A damaged
/// file is quarantined and reported (`issue`), then treated as absent; one that can't be read now stays as it is, and what is
/// saved goes beside it until it can (`KeptFile`). The file is read once; after that the value
/// is kept in memory (this store is its only writer), so a snapshot on every relay event reads no file.
public actor JSONFileStore<Value: Codable & Sendable & Joinable> {
    public let url: URL
    private let clock: any TimeSource
    public var issue: StoreIssue? { file.issue }
    private var file: KeptFile<Value>
    /// The value as last read or saved (`.some(nil)` = known absent); nil = the file wasn't read yet.
    private var cache: Value??

    public init(url: URL, clock: any TimeSource = SystemClock()) {
        self.url = url
        self.clock = clock
        file = .json(url)
    }

    /// For whoever had to read the file before anything can wait: `value` is what `file` gave.
    public init(_ file: KeptFile<Value>, read value: Value?, clock: any TimeSource) {
        (self.file, self.clock, url) = (file, clock, file.url)
        cache = .some(value)
    }

    public func load() -> Value? {
        if file.look(now: clock.now), let kept = file.owed {
            cache = .some((cache ?? nil).map { .joined(kept, $0) } ?? kept)
        }
        if let cache { return cache }
        let value = file.read(now: clock.now)
        cache = .some(value)
        return value
    }

    /// Stores `value`; nil removes the file (one that can't be read now stays: nobody knows what goes with it, `remove`).
    public func save(_ value: Value?) throws {
        guard let value else {
            _ = load()
            file.clear()
            cache = .some(nil)
            return
        }
        // a failed write leaves the file as it was: read it again next time rather than trust the memory
        cache = nil
        cache = .some(try file.save(value, now: clock.now))
    }

    /// The person deleted it: the file goes, whether it can be read or not.
    public func remove() {
        file.remove()
        cache = .some(nil)
    }

    /// What the file had, once it can be read after all: for whoever goes on from a value of their own. They put it into theirs
    /// (`Joinable`) and say so (`taken`); until then every save here does. nil = nothing of the kind.
    public func back() -> Value? {
        _ = load()
        return file.owed
    }

    public func taken() { file.taken() }

    /// The file is there and couldn't be read yet.
    public var isUnread: Bool {
        _ = load()
        return file.isUnread
    }
}
