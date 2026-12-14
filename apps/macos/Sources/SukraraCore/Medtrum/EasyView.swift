// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Medtrum EasyView's follower API as the Medtrum pump source reads it (contracts/sources/medtrum `calls.json`,
/// `monitor.json`, `poll.json`; Android's `EasyView`): the login form, the cookie, what each answer means, whose pump.
/// Pure: `EasyViewApi` builds the requests, `EasyViewPumpSource` does the I/O.
public enum EasyView {
    /// The servers the person picks (poll.json `hosts`): Medtrum's global one and France's. https only.
    public static let hosts: [String: String] = ["eu": "easyview.medtrum.eu", "fr": "easyview.medtrum.fr"]
    /// The server by default (Europe and others).
    public static let defaultServer = "eu"
    public static let loginPath = "/mobile/ajax/login"
    public static let statusPath = "/mobile/ajax/monitor"
    public static let statusQuery = "flag=monitor_list"
    /// What EasyFollow says it is (calls.json `request.headers`).
    public static let appTag = "v=1.2.70(112);n=eyfo;p=android"

    /// What a call's answer means (calls.json).
    public enum Outcome: String, Sendable, Codable {
        case ok, refused, expired, rateLimited, server, network
    }

    /// One person the account follows: the uid as text, the name trimmed, whether a pump_status came with them.
    public struct Person: Equatable, Hashable, Sendable, Codable {
        public var uid: String
        public var name: String
        public var pump: Bool

        public init(uid: String, name: String, pump: Bool) {
            self.uid = uid
            self.name = name
            self.pump = pump
        }
    }

    /// The host of `server` ("eu" / "fr"); another value is the default's.
    public static func host(_ server: String) -> String { hosts[server] ?? hosts[defaultServer]! }

    /// The login's form body (calls.json `request.login.form`, in that order, URL-encoded as a form).
    public static func form(user: String, password: String) -> String {
        [
            ("apptype", "Follow"), ("user_type", "M"), ("platform", "google"), ("user_name", user),
            ("password", password),
        ].map { "\($0.0)=\(encode($0.1))" }.joined(separator: "&")
    }

    /// Form encoding: letters, digits and `_.-~` stay, a space is `+`, every other byte `%XX`.
    static func encode(_ s: String) -> String {
        var out = ""
        for b in s.utf8 {
            switch b {
            case 0x41...0x5A, 0x61...0x7A, 0x30...0x39, 0x5F, 0x2E, 0x2D, 0x7E: out.append(Character(UnicodeScalar(b)))
            case 0x20: out.append("+")
            default: out.append(String(format: "%%%02X", b))
            }
        }
        return out
    }

    /// The Cookie to send: each Set-Cookie's `name=value` (attributes dropped), joined with "; "; nil = none.
    public static func cookie(_ setCookies: [String]) -> String? {
        let pairs = setCookies.compactMap { c -> String? in
            let pair = c.split(separator: ";", maxSplits: 1, omittingEmptySubsequences: false).first.map {
                $0.trimmingCharacters(in: .whitespaces)
            }
            return pair?.isEmpty == false ? pair : nil
        }
        return pairs.isEmpty ? nil : pairs.joined(separator: "; ")
    }

    /// The answer's JSON object, nil when it isn't one.
    public static func object(_ body: Data?) -> [String: Any]? {
        guard let body, !body.isEmpty else { return nil }
        return (try? JSONSerialization.jsonObject(with: body)) as? [String: Any]
    }

    /// The login's answer: its outcome and, signed in, the cookie to send.
    public static func login(http: Int, body: Data?, setCookies: [String]) -> (Outcome, String?) {
        if http == 401 || http == 403 { return (.refused, nil) }
        if http == 429 { return (.rateLimited, nil) }
        guard http == 200, let o = object(body), let res = o["res"] as? String else { return (.server, nil) }
        guard res == "OK" else { return (.refused, nil) }
        guard let c = cookie(setCookies) else { return (.server, nil) }
        return (.ok, c)
    }

    /// The status call's answer: refused cookies are `expired` (sign in once more).
    public static func status(http: Int, body: Data?) -> Outcome {
        if http == 401 || http == 403 { return .expired }
        if http == 429 { return .rateLimited }
        guard http == 200, let o = object(body), let res = o["res"] as? String else { return .server }
        return res == "OK" ? .ok : .expired
    }

    /// A number in a JSON object (a boolean isn't one).
    public static func num(_ o: [String: Any]?, _ k: String) -> Double? {
        guard let n = o?[k] as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() else { return nil }
        return n.doubleValue
    }

    /// The people of the status answer (monitor.json `people`): those with a numeric uid, in order.
    public static func people(_ body: [String: Any]) -> [Person] {
        (body["monitorlist"] as? [[String: Any]] ?? []).compactMap { p in
            guard let uid = num(p, "uid") else { return nil }
            return Person(
                uid: String(Int64(uid)),
                name: (p["real_name"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
                pump: p["pump_status"] is [String: Any])
        }
    }

    /// Whose pump: the saved uid while the list has it, else the only person with a pump, else nil (several: she
    /// picks; none: nobody shares a pump).
    public static func pick(_ people: [Person], saved: String?) -> String? {
        if let saved, people.contains(where: { $0.uid == saved }) { return saved }
        let pumps = people.filter(\.pump)
        return pumps.count == 1 ? pumps[0].uid : nil
    }

    /// The `pump_status` of `uid` in the status answer (nil = not there, or no pump in their data).
    public static func pumpStatus(_ body: [String: Any], uid: String) -> [String: Any]? {
        for p in body["monitorlist"] as? [[String: Any]] ?? [] {
            if let n = num(p, "uid"), String(Int64(n)) == uid { return p["pump_status"] as? [String: Any] }
        }
        return nil
    }
}

/// When the Medtrum source asks EasyView again (contracts/sources/medtrum/poll.json; Android's `EasyViewPoll`).
public enum EasyViewPoll {
    public static let every: TimeInterval = 120
    public static let backoff: [TimeInterval] = [120, 300, 600, 900]
    public static let rateLimitedMin: TimeInterval = 600
    public static let notShared: TimeInterval = 900

    /// The wait after a round that ended in `outcome` (`failures` in a row; `retryAfter` from a 429); nil = nothing
    /// until the person acts (refused). `notShared`: nobody with a pump shares with the account.
    public static func wait(outcome: String, failures: Int, retryAfter: TimeInterval?) -> TimeInterval? {
        switch outcome {
        case "ok": every
        case "refused": nil
        case "rateLimited": max(rateLimitedMin, retryAfter ?? 0)
        case "notShared": notShared
        default: backoff[min(max(failures, 1), backoff.count) - 1]
        }
    }
}
