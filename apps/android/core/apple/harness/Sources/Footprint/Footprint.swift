// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What iOS counts against an extension's limit: the process's physical footprint, now and at its highest (MB).
public func footprint() -> (now: Double, peak: Double) {
    var info = task_vm_info_data_t()
    var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
    let result = withUnsafeMutablePointer(to: &info) {
        $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
            task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
        }
    }
    precondition(result == KERN_SUCCESS)
    return (Double(info.phys_footprint) / 1_048_576, Double(info.ledger_phys_footprint_peak) / 1_048_576)
}

/// Written at once: nothing waits in a buffer if the process dies.
public func note(_ text: String) { FileHandle.standardOutput.write(Data((text + "\n").utf8)) }

public func say(_ label: String) {
    let f = footprint()
    let name = label.padding(toLength: 36, withPad: " ", startingAt: 0)
    note(name + String(format: "%7.2f MB   peak %7.2f MB", f.now, f.peak))
}

/// The wrong answer ends the run with an error: a number of a program that did nothing is worth nothing.
public func expect(_ ok: Bool, _ what: @autoclosure () -> String) {
    if !ok {
        note("WRONG: " + what())
        exit(1)
    }
}

/// One push measured, then 50 in a row; each from the saved keys, as an extension that iOS keeps between pushes.
public func measured(_ push: (_ tell: Bool) -> Void) {
    autoreleasepool { push(true) }
    say("after one push")
    Thread.sleep(forTimeInterval: 2)
    say("2 s later")
    Thread.sleep(forTimeInterval: 10)
    say("12 s later")
    for _ in 1...50 { autoreleasepool { push(false) } }
    say("after 50 more")
    Thread.sleep(forTimeInterval: 2)
    say("2 s later")
}

/// contracts/protocol/sync/join-readings.json: the key and the roster a follower already has, and the pushed reading (80).
public struct Pushed {
    public let secret, pub, identity, readKey, author: String
    public let now: Int
    public let before: [String]
    public let live: String

    public init() throws {
        let path = ProcessInfo.processInfo.environment["PROBE_FIXTURE"] ?? "PROBE_FIXTURE is not set"
        let j = try JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: path))) as! [String: Any]
        let keys = j["keys"] as! [String: [String: String]]
        let me = keys[j["follower"] as! String]!
        let events = j["events"] as! [String: Any]
        func json(_ name: String) throws -> String {
            String(decoding: try JSONSerialization.data(withJSONObject: events[name]!), as: UTF8.self)
        }
        secret = me["sec"]!
        pub = me["pub"]!
        identity = j["identity"] as! String
        readKey = keys["G1"]!["sec"]!
        author = (events["live-80"] as! [String: Any])["pubkey"] as! String
        now = j["now"] as! Int
        before = try ["key-1", "roster-1"].map(json)
        live = try json("live-80")
    }
}
