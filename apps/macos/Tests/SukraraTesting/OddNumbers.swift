// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Every number of a message from outside, each once far out of all sense (Windows' `NoNumberItSaysHarmsAnything`). A
/// number that doesn't fit ends a Swift app, and with it the test program: `running` says which one it was.
public enum OddNumbers {
    /// All of them, at every moment (`ODD_ALL`, minutes): without it, the ones that found something, each at one moment.
    public static let all = ProcessInfo.processInfo.environment["ODD_ALL"] != nil

    /// Out of all bounds, and the largest a reader lets through (`AnswerNumber`'s 1e15, a relay payload's 9e15).
    public static let numbers: [NSNumber] =
        [1e300, -1e300, 999_999_999_999_999, -999_999_999_999_999, 8_999_999_999_999_999, NSNumber(value: Int64.max)]
        + (all ? [-1, 0, NSNumber(value: Int32.max), NSNumber(value: Int64.min)] : [])

    /// In a text the same: the digits of a date, a stamp or an amount.
    static let digits =
        ["999999999999999", String(repeating: "9", count: 301)] + (all ? ["0", "9999", "9223372036854775807"] : [])

    /// When an app reads it, hours after its data: what of a pump's day or week counts depends on it, and on the real clock
    /// a fault showed on some days only.
    public static let hours: [Double] = [-1, 0.1, 26, 24 * 8]

    /// `message` with one of its numbers odd, and which (`[0].sgv = 1e+300`); `place` is the same for every item of a list
    /// and whatever a text said (`[].sgv = 1e+300`). `texts`: the digits in its texts too, but in those of a key that names
    /// something.
    public static func variants(_ message: Any, texts: Bool = true) -> [(what: String, place: String, message: Any)] {
        switch message {
        case let object as [String: Any]:
            return object.keys.sorted().flatMap { key in
                variants(object[key]!, texts: texts && !names(key)).map { v in
                    var changed = object
                    changed[key] = v.message
                    return (".\(key)\(v.what)", ".\(key)\(v.place)", changed)
                }
            }
        case let list as [Any]:
            return list.indices.flatMap { i in
                variants(list[i], texts: texts).map { v in
                    var changed = list
                    changed[i] = v.message
                    return ("[\(i)]\(v.what)", "[]\(v.place)", changed)
                }
            }
        case let text as String:
            guard texts, text.count <= 60 else { return [] }
            return text.ranges(of: /[0-9]+/).enumerated().flatMap { i, run in
                digits.map { d in
                    let short = d.count > 40 ? "9…9" : d
                    return (
                        " = \(text.replacingCharacters(in: run, with: short))", "~\(i) = \(short)",
                        text.replacingCharacters(in: run, with: d)
                    )
                }
            }
        case let number as NSNumber where CFGetTypeID(number) != CFBooleanGetTypeID():
            return numbers.map { (" = \($0)", " = \($0)", $0) }
        default: return []
        }
    }

    private static func names(_ key: String) -> Bool {
        let k = key.lowercased()
        return ["id", "identifier", "device", "name", "model", "app", "sn", "serial", "version", "enteredby", "guid"]
            .contains { k.hasSuffix($0) }
    }

    /// `text` is what runs now: said on stderr when it ends the program.
    public static func running(_ text: String) {
        _ = installed
        text.withCString { _ = strlcpy(now, $0, size) }
    }

    private static let size = 4096
    nonisolated(unsafe) private static let now: UnsafeMutablePointer<CChar> = {
        let p = UnsafeMutablePointer<CChar>.allocate(capacity: size)
        p.initialize(repeating: 0, count: size)
        return p
    }()

    private static let frameCount: Int32 = 40
    nonisolated(unsafe) private static let frames: UnsafeMutablePointer<UnsafeMutableRawPointer?> = {
        let p = UnsafeMutablePointer<UnsafeMutableRawPointer?>.allocate(capacity: Int(frameCount))
        p.initialize(repeating: nil, count: Int(frameCount))
        return p
    }()

    private static let installed: Void = {
        _ = (now, frames)
        for fault in [SIGTRAP, SIGILL, SIGABRT] {
            signal(fault) { fault in
                // a handler may not allocate: only writes of what is there
                write(2, "\nended by: ", 11)
                write(2, now, strlen(now))
                write(2, "\n", 1)
                // where: `swift demangle` reads the names
                backtrace_symbols_fd(frames, backtrace(frames, frameCount), 2)
                signal(fault, SIG_DFL)
                raise(fault)
            }
        }
    }()
}
