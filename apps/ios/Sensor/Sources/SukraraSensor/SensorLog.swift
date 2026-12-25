// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What happened between this iPhone and the sensor, for the person to send when something fails: scans by the name of
/// the answer, each step of the link, errors with their codes, times. Never a key, a PIN, an account, the address, the
/// full serial or a glucose value: whoever writes a line leaves them out, and a test reads a whole pairing's log.
public final class SensorLog {
    /// The file to share: this one and, in front of it, the older half.
    public let file: URL
    private let older: URL
    private let limit: Int
    private let now: () -> Date
    private var size: Int
    private var handle: FileHandle?
    private var last = ""
    private var repeats = 0

    private static let stamp = Date.ISO8601FormatStyle(includingFractionalSeconds: true, timeZone: .current)

    /// `folder` is made if it isn't there. Nil keeps nothing on the disk.
    public init(folder: URL, limit: Int = 1_000_000, now: @escaping () -> Date = { .now }) {
        file = folder.appending(path: "sensor-log.txt")
        older = folder.appending(path: "sensor-log-older.txt")
        self.limit = limit
        self.now = now
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        size = (try? FileManager.default.attributesOfItem(atPath: file.path)[.size] as? Int) ?? 0
    }

    public func add(_ line: String) {
        // the same line again and again (a sensor out of range all night) is one line with its count
        if line == last {
            repeats += 1
            return
        }
        if repeats > 0 { write("(the last line \(repeats) more times)") }
        repeats = 0
        last = line
        write(line)
    }

    private func write(_ line: String) {
        let data = Data("\(now().formatted(Self.stamp)) \(line)\n".utf8)
        if size + data.count > limit { turn() }
        if handle == nil {
            // the phone is locked when most of it happens
            let open: [FileAttributeKey: Any] = [
                .protectionKey: FileProtectionType.completeUntilFirstUserAuthentication
            ]
            if !FileManager.default.fileExists(atPath: file.path) {
                FileManager.default.createFile(atPath: file.path, contents: nil, attributes: open)
            }
            handle = try? FileHandle(forWritingTo: file)
            _ = try? handle?.seekToEnd()
        }
        try? handle?.write(contentsOf: data)
        size += data.count
    }

    private func turn() {
        try? handle?.close()
        handle = nil
        try? FileManager.default.removeItem(at: older)
        try? FileManager.default.moveItem(at: file, to: older)
        size = 0
    }

    /// All of it, oldest first.
    public var text: String {
        [older, file].compactMap { try? String(contentsOf: $0, encoding: .utf8) }.joined()
            + (repeats > 0 ? "(the last line \(repeats) more times)\n" : "")
    }

    /// The newest lines, for the page.
    public func tail(_ lines: Int) -> [String] {
        text.split(separator: "\n").suffix(lines).map(String.init)
    }

    /// Everything as one file, to share.
    public func export() throws -> URL {
        let out = FileManager.default.temporaryDirectory.appending(path: "Sukrara sensor log.txt")
        try Data(text.utf8).write(to: out, options: .atomic)
        return out
    }
}

extension Error {
    /// For the log: the kind and the code, not the text, which may carry data.
    var short: String {
        let e = self as NSError
        return "\(e.domain) \(e.code)"
    }
}
