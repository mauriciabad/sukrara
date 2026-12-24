// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What iOS counts against an extension's limit: the process's physical footprint, now and at its highest.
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

public func say(_ label: String) {
    let f = footprint()
    print(String(format: "%-34@ %6.2f MB  peak %6.2f MB", label as NSString, f.now, f.peak))
}

/// contracts/protocol/sync/join-readings.json: the key and the roster a follower already has, and the pushed reading.
public struct Pushed {
    public let secret, pub, identity: String
    public let now: Int
    public let before: [String]
    public let live: String

    public init() throws {
        let path = ProcessInfo.processInfo.environment["PROBE_FIXTURE"]!
        let j = try JSONSerialization.jsonObject(with: Data(contentsOf: URL(filePath: path))) as! [String: Any]
        let me = (j["keys"] as! [String: [String: String]])[j["follower"] as! String]!
        let events = j["events"] as! [String: Any]
        func json(_ name: String) throws -> String {
            String(decoding: try JSONSerialization.data(withJSONObject: events[name]!), as: UTF8.self)
        }
        secret = me["sec"]!
        pub = me["pub"]!
        identity = j["identity"] as! String
        now = j["now"] as! Int
        before = try ["key-1", "roster-1"].map(json)
        live = try json("live-80")
    }
}
