// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// One answer of Dexcom Share (contracts/sources/dexcomshare signin.json, readings.json `answer`).
public enum DexcomShareAnswer: Equatable, Sendable, CustomStringConvertible {
    /// A sign-in call's: the account's id, or the session's.
    case id(String)
    /// The readings, oldest first (none: Share is off, no follower or no sensor).
    case readings([Reading])
    /// The session is no session any more: sign in again.
    case expired
    /// The name, the password or the region: Dexcom doesn't say which.
    case refused
    /// Too many refused sign-ins: the account is locked for a while, in Dexcom's own app too.
    case locked
    /// Asked to wait (nil = no time given).
    case rateLimited(retryAfter: TimeInterval?)
    /// The service is gone.
    case retired
    /// The server's own trouble, or a sign-in's answer Sukrara can't read.
    case server
    /// The readings call answered something nobody knows: trouble, or the end of a session as no client has told of it.
    case odd
    /// No answer at all.
    case network

    /// Never an id.
    public var description: String {
        switch self {
        case .id: "id(***)"
        case .readings(let r): "readings(\(r.count))"
        case .expired: "expired"
        case .refused: "refused"
        case .locked: "locked"
        case .rateLimited(let wait): "rateLimited(\(wait.map { "\($0)" } ?? "-"))"
        case .retired: "retired"
        case .server: "server"
        case .odd: "odd"
        case .network: "network"
        }
    }
}

/// THE rules of Dexcom Share, the server the Dexcom app uploads its glucose to (contracts/sources/dexcomshare; Android's
/// `DexcomShare` passes the same cases): where it is asked, what is sent and what each answer means. Pure.
public enum DexcomShare {
    /// The reading id (sources.json `readings`).
    public static let readingId = "dexcom-share"

    /// Where an account lives, by the country its owner said they live in (regions.json).
    public enum Region: String, CaseIterable, Codable, Sendable {
        case us, jp, ous

        public var host: String {
            switch self {
            case .us: "share2.dexcom.com"
            case .ous: "shareous1.dexcom.com"
            case .jp: "share.dexcom.jp"
            }
        }

        /// Share takes calls with its own application id only (docs/56 D9).
        public var applicationId: String {
            self == .jp ? "d8665ade-9673-4e27-9ff6-92db4ce13d13" : "d89443d2-327c-4a6f-89e5-496bbb0317db"
        }

        /// The one offered first, from this Mac's own country (an ISO code; nil = unknown).
        public static func of(country: String?) -> Region {
            switch country?.uppercased() {
            case "US", "PR", "GU", "VI", "AS", "MP": .us
            case "JP": .jp
            default: .ous
            }
        }
    }

    // MARK: - the calls

    public enum Call: String, Sendable, Equatable {
        case authenticate, login, read

        public var path: String {
            let what =
                switch self {
                case .authenticate: "General/AuthenticatePublisherAccount"
                case .login: "General/LoginPublisherAccountById"
                case .read: "Publisher/ReadPublisherLatestGlucoseValues"
                }
            return "/ShareWebServices/Services/" + what
        }
    }

    public static let timeout: TimeInterval = 30

    /// `typed` as it is sent: spaces around it go, and in a phone number (+ and the country code) the ones inside too.
    public static func accountName(_ typed: String) -> String {
        let t = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        guard t.wholeMatch(of: /\+[0-9 ().\-]+/) != nil else { return t }
        return t.filter { !" ().-".contains($0) }
    }

    /// `a` and `b` name one account, however they were typed.
    public static func sameAccount(_ a: String, _ b: String) -> Bool {
        accountName(a).caseInsensitiveCompare(accountName(b)) == .orderedSame
    }

    /// How much a readings call asks for: the whole day at first and every `fullEvery`, else since the newest known.
    public struct Ask: Equatable, Sendable {
        public var minutes: Int
        public var maxCount: Int
    }

    static let minutesMax = 1440
    static let countMax = 288
    static let fullEvery = 3600
    static let minutesMin = 60
    static let minutesSlack = 10

    /// Epoch seconds.
    public static func ask(now: Int, newest: Int?, lastFull: Int?) -> Ask {
        guard let newest, let lastFull, now - lastFull < fullEvery else {
            return Ask(minutes: minutesMax, maxCount: countMax)
        }
        let behind = max(0, now - newest + 59) / 60 + minutesSlack
        let minutes = min(minutesMax, max(minutesMin, behind))
        return Ask(minutes: minutes, maxCount: min(countMax, (minutes + 4) / 5 * 2))
    }

    // MARK: - the answers

    /// One answer of `call`.
    public static func answer(_ call: Call, code: Int, body: Data, retryAfter: TimeInterval? = nil) -> DexcomShareAnswer
    {
        call == .read
            ? read(code: code, body: body, retryAfter: retryAfter)
            : signed(code: code, body: body, retryAfter: retryAfter)
    }

    /// One answer of either sign-in call: the account's id, then the session's.
    static func signed(code: Int, body: Data, retryAfter: TimeInterval?) -> DexcomShareAnswer {
        if code == 200 {
            let json = parsed(body)
            // newer accounts: an object with the id
            let said = (json as? [String: Any])?["accountId"] ?? json
            // Foundation's own parser is the UUID's form; Share writes it with its dashes
            if let id = said as? String, id.count == 36, UUID(uuidString: id) != nil {
                return id.allSatisfy { $0 == "0" || $0 == "-" } ? .refused : .id(id.lowercased())
            }
        }
        return problem(code: code, body: body, signingIn: true, retryAfter: retryAfter)
    }

    /// What an answer that isn't the one asked for says. Share answers a refusal as HTTP 500 with a `Code`.
    static func problem(code: Int, body: Data, signingIn: Bool, retryAfter: TimeInterval?) -> DexcomShareAnswer {
        if code == 429 { return .rateLimited(retryAfter: retryAfter) }
        if code == 404 || code == 410 { return .retired }
        // a server that is down (5xx without a code) says nothing of the session
        let odd = signingIn ? DexcomShareAnswer.server : .odd
        guard code != 200, let said = parsed(body) as? [String: Any] else { return code < 500 ? odd : .server }
        let why = said["Code"] as? String ?? ""
        let message = said["Message"] as? String ?? ""
        if why.contains("MaxAttempts") || why.contains("Locked") { return .locked }
        switch why {
        case "SessionIdNotFound", "SessionNotValid": return .expired
        case "AccountPasswordInvalid", "SSO_AuthenticateAccountNotFound", "SSO_AuthenticatePasswordInvalid",
            "AccountNotFound":
            return .refused
        case "SSO_InternalError" where message.contains("Cannot Authenticate by Account"): return .refused
        case "InvalidArgument": return signingIn ? .refused : .expired
        default: return !why.isEmpty || code < 500 ? odd : .server
        }
    }

    /// Two uploads of one reading (a phone's and a watch's) are this close, seconds.
    static let double = 30
    /// Below this a value is the sensor's error code.
    static let lowest = 13.0

    /// One answer of the readings call: oldest first, a reading uploaded twice once.
    static func read(code: Int, body: Data, retryAfter: TimeInterval?) -> DexcomShareAnswer {
        if code == 200 {
            // a session that is no session answers nothing at all
            if String(decoding: body, as: UTF8.self).allSatisfy(\.isWhitespace) { return .expired }
            let rows = parsed(body) as? [Any]
            let read = rows?.compactMap(reading) ?? []
            // rows and none that can be read: an answer nobody knows, never "no readings"
            if rows?.isEmpty == true || !read.isEmpty {
                var out: [Reading] = []
                for r in read.filter({ $0.value >= lowest }).map(\.reading).sorted(by: { $0.t < $1.t }) {
                    if let last = out.last, r.t.timeIntervalSince(last.t) <= Double(double), r.mgdl == last.mgdl {
                        continue
                    }
                    out.append(r)
                }
                return .readings(out)
            }
        }
        return problem(code: code, body: body, signingIn: false, retryAfter: retryAfter)
    }

    /// One of Share's readings and the number it came with: `WT` (UTC) is its time, 39 is below the sensor's range and 401
    /// above it. nil = it can't be read.
    static func reading(_ any: Any) -> (value: Double, reading: Reading)? {
        guard let m = any as? [String: Any], let at = (m["WT"] as? String)?.wholeMatch(of: stamp),
            let ms = Int64(at.1), let value = number(m["Value"])
        else { return nil }
        let reading = Reading(
            t: Date(timeIntervalSince1970: TimeInterval(ms / 1000)), mgdl: Int(value + 0.5),
            sensorRate: arrow(m["Trend"]).flatMap { rates[$0] })
        return (value, reading)
    }

    nonisolated(unsafe) private static let stamp = /\/?Date\((\d+)(?:[+\-]\d{4})?\)\/?/

    /// The arrow's word: Share writes a number or a name.
    static func arrow(_ v: Any?) -> String? {
        if let s = v as? String { return s.filter { !$0.isWhitespace }.lowercased() }
        guard let n = number(v), n == n.rounded(), arrows.indices.contains(Int(n)) else { return nil }
        return arrows[Int(n)]
    }

    static let arrows = [
        "none", "doubleup", "singleup", "fortyfiveup", "flat", "fortyfivedown", "singledown", "doubledown",
        "notcomputable", "rateoutofrange",
    ]
    /// mg/dL per minute.
    public static let rates: [String: Double] = [
        "doubleup": 3.5, "singleup": 2.5, "fortyfiveup": 1.5, "flat": 0, "fortyfivedown": -1.5, "singledown": -2.5,
        "doubledown": -3.5,
    ]

    /// A JSON number, never a boolean.
    private static func number(_ v: Any?) -> Double? { AnswerNumber.of(v) }

    private static func parsed(_ body: Data) -> Any? {
        try? JSONSerialization.jsonObject(with: body, options: .fragmentsAllowed)
    }
}

/// One round of calls (rounds.json): from the ids kept, what to ask next and how it ended. Whatever happens, at most one
/// sign-in a round: a lock is counted in sign-ins, and it locks the person's own Dexcom app too. The session kept is used
/// until it is refused. The caller saves `session` as soon as it changes, before the readings are asked with it.
/// Without `maySignIn` (its time hasn't come, `DexcomShareTries.wait`) a session that ends then ends the round, with no try.
/// `renew`: the kept session brings odd answers, so a new one is asked for first; the old one stays unless Dexcom gives
/// another or refuses the account.
public struct DexcomShareRound: Sendable {
    /// The ids kept; nil = none.
    public private(set) var account: String?
    public private(set) var session: String?
    private let maySignIn: Bool
    /// A new session is asked for first, while the old one is kept.
    private let renew: Bool
    /// The round's one sign-in was asked for.
    private var tried = false
    /// Dexcom took it.
    private var signedIn = false
    private var asked: DexcomShare.Call?

    public init(account: String?, session: String?, maySignIn: Bool = true, renew: Bool = false) {
        self.account = account
        self.session = session
        self.maySignIn = maySignIn
        self.renew = renew && account != nil && session != nil
    }

    public enum Outcome: String, Sendable, Codable {
        case ok, network, server, refused, locked, rateLimited, retired

        /// How the source's health takes it (rounds.json `health`).
        public var health: SourceHealth.Outcome {
            switch self {
            case .ok: .ok
            case .network: .network
            case .server: .server
            case .refused: .refused
            case .locked, .rateLimited: .rateLimited
            case .retired: .retired
            }
        }
    }

    public struct End: Equatable, Sendable {
        public var outcome: Outcome
        public var readings: [Reading] = []
        public var retryAfter: TimeInterval?
        /// Dexcom took a sign-in and gave a session in it, whatever the readings call said then.
        public var signedIn = false
        /// It ended with an answer nobody knows (`DexcomSharePoll.renews`).
        public var odd = false
    }

    public enum Step: Equatable, Sendable {
        case ask(DexcomShare.Call)
        case end(End)
    }

    /// What to do after `answer` (nil = the round begins).
    public mutating func next(_ answer: DexcomShareAnswer? = nil) -> Step {
        switch (asked, answer) {
        case (.authenticate, .id(let id)): account = id
        case (.login, .id(let id)):
            session = id
            signedIn = true
        case (.read, .readings(let r)): return .end(End(outcome: .ok, readings: r, signedIn: signedIn))
        case (.read, .expired): session = nil
        case (_, let answer?):
            // refused or locked, the session kept meanwhile goes too: only a sign-in Dexcom takes goes on
            if asked == .login, answer == .refused || answer == .locked { session = nil }
            return .end(failed(answer))
        case (_, nil): break
        }
        if renew, asked == nil {
            tried = true
            return ask(.login)
        }
        guard session == nil else { return ask(.read) }
        if account != nil, asked == .authenticate { return ask(.login) }
        guard maySignIn else { return .end(failed(.rateLimited(retryAfter: nil))) }
        // refused again right after a sign-in: the server's trouble, not another try
        if tried { return .end(failed(.server)) }
        tried = true
        return ask(account == nil ? .authenticate : .login)
    }

    private mutating func ask(_ call: DexcomShare.Call) -> Step {
        asked = call
        return .ask(call)
    }

    private func failed(_ answer: DexcomShareAnswer) -> End {
        switch answer {
        case .rateLimited(let wait): End(outcome: .rateLimited, retryAfter: wait, signedIn: signedIn)
        case .locked: End(outcome: .locked, signedIn: signedIn)
        case .refused: End(outcome: .refused, signedIn: signedIn)
        case .retired: End(outcome: .retired, signedIn: signedIn)
        case .network: End(outcome: .network, signedIn: signedIn)
        case .odd: End(outcome: .server, signedIn: signedIn, odd: true)
        case .id, .readings, .expired, .server: End(outcome: .server, signedIn: signedIn)
        }
    }
}
