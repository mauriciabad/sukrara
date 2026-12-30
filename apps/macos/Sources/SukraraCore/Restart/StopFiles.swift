// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// One crash of Sukrara for Mac, kept on this Mac (`StopFiles.crashes`) so that a report can include it (#335 builds
/// the report). `text` is what a person reads before sending it: error signal, functions, versions, times. Never a
/// glucose value, an amount, a name or a serial number: an error's own words may quote one, so they stay out.
public struct CrashEntry: Codable, Equatable, Sendable {
    public var at: Date
    /// The same crash again adds to `times` and moves `at`, so a loop never pushes out what came before it.
    public var first: Date
    public var times: Int
    /// The error and where, the same for the same fault.
    public var kind: String
    public var text: String

    public init(at: Date, first: Date, times: Int = 1, kind: String, text: String) {
        self.at = at
        self.first = first
        self.times = times
        self.kind = kind
        self.text = text
    }

    /// `text` with when it happened, as it goes into a report.
    public var summary: String {
        var lines = ["crash", "at: \(at.formatted(.iso8601))"]
        if times > 1 { lines += ["first: \(first.formatted(.iso8601))", "times: \(times)"] }
        return (lines + [text]).joined(separator: "\n")
    }
}

/// What the crash handler (`SukraraCrash`, C) wrote while Sukrara was ending.
public struct CrashRaw: Equatable, Sendable {
    public struct Frame: Equatable, Sendable {
        public var library: String
        public var uuid: String
        public var offset: UInt64
    }

    public var at: Date
    public var signal: Int32
    /// The lines that say what this was: the app's, the Mac's, how long it was up, the thread, an exception's class.
    public var about: [String]
    public var frames: [Frame]

    /// nil = nothing was written, or only part of its first lines.
    public init?(_ raw: String) {
        var at: Date?
        var signal: Int32?
        about = []
        frames = []
        for line in raw.split(separator: "\n") {
            guard let colon = line.firstRange(of: ": ") else { continue }
            let value = line[colon.upperBound...]
            switch line[..<colon.lowerBound] {
            case "at": at = TimeInterval(value).map(Date.init(timeIntervalSince1970:))
            case "signal": signal = Int32(value)
            case "frame":
                let parts = value.split(separator: " ")
                guard parts.count >= 3, let offset = UInt64(parts[parts.count - 1], radix: 16) else { continue }
                frames.append(
                    Frame(
                        library: parts.dropLast(2).joined(separator: " "), uuid: String(parts[parts.count - 2]),
                        offset: offset))
            case "up": about.append("up: \(value) s")
            default: about.append(String(line))
            }
        }
        guard let at, let signal else { return nil }
        self.at = at
        self.signal = signal
    }

    /// - Parameter name: a frame's function, when the library with its UUID is loaded now.
    public func entry(name: (Frame) -> String?) -> CrashEntry {
        let error = Self.names[signal] ?? "signal \(signal)"
        let lines = frames.map { f in
            "  at \(f.library) " + (name(f) ?? "\(f.uuid) +0x\(String(f.offset, radix: 16))")
        }
        return CrashEntry(
            at: at, first: at, kind: ([error] + lines.prefix(8)).joined(separator: "\n"),
            text: (about + ["error: \(error)"] + lines).joined(separator: "\n"))
    }

    static let names: [Int32: String] = [
        SIGABRT: "SIGABRT", SIGBUS: "SIGBUS", SIGFPE: "SIGFPE", SIGILL: "SIGILL", SIGSEGV: "SIGSEGV",
        SIGSYS: "SIGSYS", SIGTRAP: "SIGTRAP",
    ]
}

/// What the panel says once Sukrara is back: when it stopped and since when it works again.
public struct StopNews: Codable, Equatable, Sendable {
    public var stopped: Date
    public var back: Date

    public init(stopped: Date, back: Date) {
        self.stopped = stopped
        self.back = back
    }

    /// From this long on a reading may have come and gone unseen. Below it the first reading after the start still
    /// rings, only later.
    static let gap: TimeInterval = 60
    /// How long it is news.
    static let kept: TimeInterval = 24 * 3600

    public var isGap: Bool { back.timeIntervalSince(stopped) >= Self.gap }

    public func isNews(at now: Date) -> Bool {
        now >= back.addingTimeInterval(-Self.gap) && now.timeIntervalSince(back) < Self.kept
    }

    /// What there is to say at a start; nil = nothing new.
    /// - Parameter booted: when the Mac started. Closed from outside before that was the Mac shutting down.
    public static func after(_ stop: AppStop?, now: Date, booted: Date?) -> StopNews? {
        guard let stop, stop.first <= now else { return nil }
        let news = StopNews(stopped: stop.first, back: now)
        if stop.isFault { return news }
        if let booted, stop.at < booted { return nil }
        // Force Quit and opened again at once: the person was there
        return news.isGap ? news : nil
    }
}

/// The files about how Sukrara ended, in `SukraraPaths.stops`. The app's start and the helper write them, never at the
/// same time. A file that can't be read or written counts as nothing: none of this may keep Sukrara from starting.
public struct StopFiles: Sendable {
    public let directory: URL

    public init(directory: URL) { self.directory = directory }

    /// How many different crashes are kept, as on Android.
    static let kept = 3

    /// Where the crash handler writes.
    public var raw: URL { file("crash.txt") }
    private var crashesFile: URL { file("crashes.json") }
    private var stopFile: URL { file("stop.json") }
    private var newsFile: URL { file("news.json") }
    private func file(_ name: String) -> URL { directory.appending(path: name, directoryHint: .notDirectory) }

    public func prepare() { try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true) }

    /// The kept crashes, newest first.
    public var crashes: [CrashEntry] { read(crashesFile) ?? [] }
    public var news: StopNews? { read(newsFile) }

    public func save(_ stop: AppStop) { write(stop, to: stopFile) }
    public func save(_ news: StopNews?) {
        if let news { write(news, to: newsFile) } else { try? FileManager.default.removeItem(at: newsFile) }
    }

    /// Whether `stop` is still waiting for the next start: gone = Sukrara was opened since.
    public func holds(_ stop: AppStop) -> Bool { read(stopFile) == stop }

    /// The last stop, read once.
    public func takeStop() -> AppStop? {
        // there was none: one that is written right now is for whoever comes next, and mustn't go unread
        guard FileManager.default.fileExists(atPath: stopFile.path) else { return nil }
        defer { try? FileManager.default.removeItem(at: stopFile) }
        return read(stopFile)
    }

    /// Keeps the crash the handler wrote, and a fault it couldn't write (macOS ended Sukrara, or its stack was full).
    public func collect(_ stop: AppStop?, about: String, name: (CrashRaw.Frame) -> String?) {
        let raw = (try? String(contentsOf: self.raw, encoding: .utf8)).flatMap(CrashRaw.init)
        try? FileManager.default.removeItem(at: self.raw)
        if let raw {
            keep(raw.entry(name: name))
        } else if let stop, stop.isFault {
            let error = "error: \(stop.reason)"
            keep(CrashEntry(at: stop.at, first: stop.at, kind: error, text: about + error))
        }
    }

    func keep(_ entry: CrashEntry) {
        var all = crashes
        if let i = all.firstIndex(where: { $0.kind == entry.kind }) {
            var again = entry
            again.first = all[i].first
            again.times = all[i].times + 1
            all.remove(at: i)
            all.insert(again, at: 0)
        } else {
            all.insert(entry, at: 0)
        }
        write(Array(all.prefix(Self.kept)), to: crashesFile)
    }

    private func read<T: Decodable>(_ url: URL) -> T? {
        (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(T.self, from: $0) }
    }

    private func write(_ value: some Encodable, to url: URL) {
        guard let data = try? JSONEncoder().encode(value) else { return }
        // a folder that takes no temporary file beside this one still takes the file itself
        if (try? data.write(to: url, options: .atomic)) == nil { try? data.write(to: url) }
    }
}
