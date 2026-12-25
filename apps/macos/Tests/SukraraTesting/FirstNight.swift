// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts

/// The cases of contracts/alerts/first-night.json (SPEC §1 "The first night", #405), over the stored JSON.
public enum FirstNight {
    private typealias Object = [String: Any]

    /// Runs every case and says what differs. `inUse`: the rules of a follower's own settings under the wearer's, whose
    /// `alerts` payload is the JSON given.
    public static func run(
        inUse: (_ own: AlertSettings, _ theirs: String) throws -> AlertSettings
    ) throws -> (cases: Int, faults: [String]) {
        let cases = try file()["cases"] as? [Object] ?? []
        var faults: [String] = []
        for one in cases {
            let name = one["name"] as? String ?? "?"
            var own = try (one["stored"] as? Object).map { AlertSettings.decode(try json($0)) } ?? AlertSettings()
            var theirs = one["theirs"] as? Object
            for step in (one["steps"] as? [Object] ?? []).compactMap(\.first) {
                switch (step.key, step.value) {
                case ("start", _): own.settleNight(inTheirs: (theirs?["night"] as? Object)?["on"] as? Bool == true)
                case ("theirs", let settings as Object): theirs = settings
                default: try take(step, &own)
                }
                own = AlertSettings.decode(own.encoded())
            }
            if own.night.isSet != one["set"] as? Bool { faults.append("\(name): set is \(own.night.isSet)") }
            if let hours = one["hours"] as? [String: Int], hours != ["from": own.night.from, "to": own.night.to] {
                faults.append("\(name): from \(own.night.from) to \(own.night.to)")
            }
            func compare(_ what: String, _ rules: Any?, _ night: NightSettings) throws {
                for (kind, fields) in rules as? [String: Object] ?? [:] {
                    let rule = night[try alert(kind)]
                    if try with(fields, rule) != rule { faults.append("\(name): \(what) \(kind) is \(rule)") }
                }
            }
            try compare("night", one["night"], own.nightOrDay)
            let used = try theirs.map { try inUse(own, String(decoding: json($0), as: UTF8.self)) } ?? own
            try compare("in use", one["inUse"], used.nightOrDay)
            for (kind, line) in one["says"] as? [String: String] ?? [:] {
                let says = used.atNight(try alert(kind), setHere: own.night.isSet)?.rawValue ?? "none"
                if says != line { faults.append("\(name): of \(kind) it says \(says)") }
            }
        }
        return (cases.count, faults)
    }

    /// The steps of `sent`: what followers are told of a wearer's night. `tell` sets the settings on the wearer's phone and gives
    /// back the settings payload that reached a follower; `inUse` as in `run`. What differs comes back.
    @MainActor public static func sent(
        tell: @MainActor (_ step: String, _ own: AlertSettings) async throws -> String,
        inUse: @MainActor (_ own: AlertSettings, _ payload: String) throws -> AlertSettings
    ) async throws -> (steps: Int, faults: [String]) {
        let steps = (try file()["sent"] as? Object)?["steps"] as? [Object] ?? []
        var (own, night, faults) = (AlertSettings(), Object(), [String]())
        var follower = AlertSettings()
        follower[.low].alarm = true
        for step in steps {
            let name = step["name"] as? String ?? "?"
            if let change = (step["do"] as? Object)?.first { try take(change, &own) }
            night = over(night, step["night"] as? Object ?? [:])
            let payload = try await tell(name, own)
            let told = try JSONSerialization.jsonObject(with: Data(payload.utf8)) as? Object
            let said = (told?["alerts"] as? Object)?["night"] as? Object ?? [:]
            if !(said as NSDictionary).isEqual(to: night) { faults.append("\(name): the night is \(said)") }
            let used = try inUse(follower, payload).night
            if used.on != night["on"] as? Bool { faults.append("\(name): on at the follower's is \(used.on)") }
            for (kind, fields) in step["follower"] as? [String: Object] ?? [:] {
                let rule = used[try alert(kind)]
                if try with(fields, rule) != rule { faults.append("\(name): at the follower's \(kind) is \(rule)") }
            }
        }
        return (steps.count, faults)
    }

    private static func file() throws -> Object {
        try JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("alerts/first-night.json"))) as? Object
            ?? [:]
    }

    /// What the person changed on this device.
    private static func take(_ step: Object.Element, _ own: inout AlertSettings) throws {
        switch (step.key, step.value) {
        case ("turn", let to as String): own.turnNight(on: to == "on")
        case ("day", let rules as [String: Object]):
            for (kind, change) in rules { own[try alert(kind)] = try with(change, own[try alert(kind)]) }
        case ("night", let rules as [String: Object]):
            for (kind, change) in rules {
                let rule = try with(change, own.nightOrDay[try alert(kind)])
                own.changeNight(try alert(kind)) { $0 = rule }
            }
        case ("hours", let hours as [String: Int]):
            if let from = hours["from"], let to = hours["to"] { (own.night.from, own.night.to) = (from, to) }
        default: throw ScenarioError.bad("unknown step \(step)")
        }
    }

    /// `change` over `base`, field by field.
    private static func over(_ base: Object, _ change: Object) -> Object {
        base.merging(change) { old, new in
            if let old = old as? Object, let new = new as? Object { over(old, new) } else { new }
        }
    }

    private static func json(_ object: Object) throws -> Data { try JSONSerialization.data(withJSONObject: object) }

    private static func alert(_ kind: String) throws -> AlertKind {
        guard let alert = AlertKind(rawValue: kind) else { throw ScenarioError.bad("unknown alert \(kind)") }
        return alert
    }

    private static func with(_ change: Object, _ rule: AlertRule) throws -> AlertRule {
        var rule = rule
        for (field, value) in change {
            switch (field, value) {
            case ("on", let v as Bool): rule.on = v
            case ("alarm", let v as Bool): rule.alarm = v
            case ("repeatMin", let v as Int): rule.repeatMin = v
            case ("mgdl", let v as Double), ("rate", let v as Double), ("min", let v as Double): rule.threshold = v
            default: throw ScenarioError.bad("unknown field \(field)")
            }
        }
        return rule
    }
}
