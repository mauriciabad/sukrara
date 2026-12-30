// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation

/// The endpoints of the person's CareLink region (contracts/sources/carelink/discovery.json): users/me and
/// links/patients under `careLink`, display/message under `cumulus`, the sign-in's SSO config at `sso`.
public struct CareLinkRegion: Codable, Equatable, Sendable {
    public var region: String
    public var careLink: String
    public var cumulus: String
    public var sso: String

    public init(region: String, careLink: String, cumulus: String, sso: String) {
        self.region = region
        self.careLink = careLink
        self.cumulus = cumulus
        self.sso = sso
    }
}

/// The sign-in endpoints and the public client an SSO config gives (discovery.json `sso`).
public struct CareLinkSignIn: Codable, Equatable, Sendable {
    public var authorize: String
    public var token: String
    public var revoke: String?
    public var clientId: String
    public var scope: String
    public var audience: String
    public var redirect: String

    public init(
        authorize: String, token: String, revoke: String?, clientId: String, scope: String, audience: String,
        redirect: String
    ) {
        self.authorize = authorize
        self.token = token
        self.revoke = revoke
        self.clientId = clientId
        self.scope = scope
        self.audience = audience
        self.redirect = redirect
    }
}

/// What discovery or the SSO config answered: the endpoints, or why not.
public enum CareLinkFound<T: Equatable & Sendable>: Equatable, Sendable {
    case ok(T)
    /// CareLink doesn't serve the country: the person picks another.
    case unsupportedCountry
    /// A field is gone: Medtronic changed it (said like `stopped`).
    case changed
    /// An endpoint that isn't https on Medtronic's hosts: never followed.
    case badHost
}

/// What the sign-in page's redirect brought back (auth.json `redirect`).
public enum CareLinkRedirect: Equatable, Sendable {
    /// Another scheme or path: the page goes on loading it.
    case notOurs
    /// The person cancelled, or Medtronic refused: nothing saved.
    case refused(error: String, description: String?)
    case stateMismatch
    case noCode
    case ok(code: String)
}

/// The tokens a token answer gives (auth.json `token` / `refresh`): what is stored.
public struct CareLinkTokens: Equatable, Sendable, CustomStringConvertible {
    public var access: String
    public var refresh: String
    /// A new refresh token replaced the old one: written to the Keychain before the access token is used.
    public var rotated: Bool
    /// Epoch s.
    public var expiresAt: Int

    public init(access: String, refresh: String, rotated: Bool, expiresAt: Int) {
        self.access = access
        self.refresh = refresh
        self.rotated = rotated
        self.expiresAt = expiresAt
    }

    public var description: String { "CareLinkTokens(***, rotated: \(rotated), expiresAt: \(expiresAt))" }
}

/// A token answer: the tokens, or the outcome.
public enum CareLinkTokenAnswer: Equatable, Sendable, CustomStringConvertible {
    case ok(CareLinkTokens)
    /// 400 / 401 / 403: sign in again (a reused or revoked refresh token, a code used twice).
    case signedOut
    case rateLimited(retryAfter: TimeInterval?)
    /// 5xx: keep the token, try later.
    case server
    /// An answer without what is needed (no refresh token: Sukrara can't stay signed in).
    case changed

    public var description: String {
        switch self {
        case .ok(let t): "ok(\(t))"
        case .signedOut: "signedOut"
        case .rateLimited(let w): "rateLimited(\(w.map { "\($0)" } ?? "-"))"
        case .server: "server"
        case .changed: "changed"
        }
    }
}

/// Whose account signed in (calls.json `me`): the wearer's own login, or a care partner's.
public enum CareLinkRole: String, Codable, Equatable, Sendable {
    case patient, carepartner
}

/// A call's outcome (calls.json `display`).
public enum CareLinkCall: String, Equatable, Sendable {
    case ok
    /// 401: refresh the access token once and ask again.
    case refresh
    case signedOut, retired, rateLimited, server, changed
    /// No answer (this Mac's network, DNS, TLS, a timeout).
    case network
}

/// Someone a care partner account follows (links/patients).
public struct CareLinkPatient: Codable, Equatable, Hashable, Sendable {
    public var username: String
    public var name: String
    /// The first name alone, for what is said aloud: never a surname. nil = CareLink says none.
    public var firstName: String?

    public init(username: String, name: String, firstName: String? = nil) {
        self.username = username
        self.name = name
        self.firstName = firstName
    }
}

/// Whose glucose a care partner reads (calls.json `patients`).
public struct CareLinkPick: Equatable, Sendable {
    public enum Why: String, Sendable {
        case gone, choose
        /// Nobody shares with the care partner yet (or any more).
        case nobody = "none"
    }
    public var pick: String?
    public var why: Why?
    public var choices: [String]
}

/// One manual bolus or meal from the pump (D4: never an automatic dose): read-only.
public struct CareLinkTreatment: Codable, Equatable, Hashable, Sendable {
    public var id: String
    /// Epoch s, anchored.
    public var t: Int
    /// `rapid` (units) or `carbs` (grams).
    public var kind: Treatment.Kind
    public var amount: Double
    /// A stopped bolus: what was programmed (nil = delivered as programmed).
    public var programmed: Double?

    public init(id: String, t: Int, kind: Treatment.Kind, amount: Double, programmed: Double? = nil) {
        self.id = id
        self.t = t
        self.kind = kind
        self.amount = amount
        self.programmed = programmed
    }

    /// As the treatment log, the card and the alert rules take it (a logged rapid dose mutes highs as any does), in its first
    /// version. What others follow is `CareLinkState.pumpLog`.
    public var treatment: Treatment {
        Treatment(id: id, k: kind, a: amount, t: Int64(t), u: Int64(t) * 1000, o: .phone)
    }
}

/// The pump's sensor as CareLink says it: its end (the time left from the last upload) and id (a new id = a new sensor).
public struct CareLinkSensor: Codable, Equatable, Sendable {
    public var id: String
    /// Epoch s.
    public var end: Int
    public var state: CareLinkSensorState?

    public init(id: String, end: Int, state: CareLinkSensorState? = nil) {
        self.id = id
        self.end = end
        self.state = state
    }
}

/// CareLink's `sensorState` (display.json `sensorStates`; another value = `message`).
public enum CareLinkSensorState: String, Codable, Equatable, Sendable {
    case warming, ended, active, message
}

/// One of the pump's banners now (`pumpBannerState`): its type and the minutes it says are left (nil = none).
public struct CareLinkBanner: Codable, Equatable, Sendable {
    public var type: String
    public var minutes: Int?

    public init(type: String, minutes: Int? = nil) {
        self.type = type
        self.minutes = minutes
    }
}

/// The pump's state now as one answer says it (display.json `pump`; `CareLinkPumpMap` maps it into the pump hub): `t`
/// the pump's last status on the server's clock, active insulin and its own anchored time, SmartGuard's shield, the
/// banners, whether delivery is suspended, the reservoir and both batteries (a negative or out-of-range level = none).
public struct CareLinkPump: Codable, Equatable, Sendable {
    public var t: Int
    public var iob: Double?
    public var iobT: Int?
    public var shield: String?
    public var banners: [CareLinkBanner] = []
    public var suspended: Bool?
    public var reservoir: Double?
    public var pumpBattery: Double?
    public var phoneBattery: Double?
}

/// The pump's clock as earlier answers placed it (display.json `clocks`; kept in the source's state).
public struct CareLinkClocks: Codable, Equatable, Sendable {
    /// Each stamp's key (`SG|<naive s>|<mg/dL>`, `<type>|<naive s>|<amount × 1000>`) -> the time it was first given.
    public var pins: [String: Int]
    /// The offsets of recent answers, oldest first, each with the last upload it held for (epoch s).
    public var anchors: [CareLinkAnchor]
    /// Up to here (epoch s) an answer's readings were on two clocks it couldn't tell apart: those not pinned stay out.
    public var doubtUntil: Int
    /// The last answer said the pump is further behind than its anchor: its clock was set back, or that status was late.
    public var late: CareLinkLate?
    /// The pump's own clock at the last answer's status (its naive s).
    public var status: Int?

    public init(
        pins: [String: Int] = [:], anchors: [CareLinkAnchor] = [], doubtUntil: Int = 0, late: CareLinkLate? = nil,
        status: Int? = nil
    ) {
        self.pins = pins
        self.anchors = anchors
        self.doubtUntil = doubtUntil
        self.late = late
        self.status = status
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        pins = try c.decodeIfPresent([String: Int].self, forKey: .pins) ?? [:]
        anchors = try c.decodeIfPresent([CareLinkAnchor].self, forKey: .anchors) ?? []
        doubtUntil = try c.decodeIfPresent(Int.self, forKey: .doubtUntil) ?? 0
        late = try c.decodeIfPresent(CareLinkLate.self, forKey: .late)
        status = try c.decodeIfPresent(Int.self, forKey: .status)
    }
}

public struct CareLinkLate: Codable, Equatable, Sendable {
    /// The pump's clock is at most this (s added to its stamps).
    public var offset: Int
    /// The upload that said it (epoch s).
    public var upload: Int

    public init(offset: Int, upload: Int) {
        self.offset = offset
        self.upload = upload
    }
}

public struct CareLinkAnchor: Codable, Equatable, Sendable {
    public var offset: Int
    public var last: Int

    public init(offset: Int, last: Int) {
        self.offset = offset
        self.last = last
    }
}

/// One display/message answer, anchored (display.json).
public struct CareLinkDisplay: Equatable, Sendable {
    /// Seconds added to the pump's zone-less times: the phone's offset and `zone`.
    public var offset: Int
    /// MiniMed Mobile can't upload (the phone offline, the pump or sensor out of range): nothing new.
    public var blank: Bool
    /// The server time of the conduit's last upload (epoch s).
    public var lastUpload: Int
    /// Oldest first; the pump's arrow as the newest reading's sensor rate (D3).
    public var readings: [Reading]
    public var treatments: [CareLinkTreatment]
    public var sensor: CareLinkSensor?
    public var sensorState: CareLinkSensorState?
    public var pump: CareLinkPump?
    /// How far the pump's clock is from the phone's (a time zone's quarter hours, or the minutes it was set off by).
    public var zone: Int = 0
    /// The span this answer speaks for (its pump entries there mirror it), nil = none (`CareLink.reconcile`).
    public var covers: ClosedRange<Int>?
    public var clocks = CareLinkClocks()
    /// The pump's automatic doses: auto basal pulses and SmartGuard's auto corrections (never treatments).
    public var doses: [AutoDose] = []
    /// Every pump bolus's details: hers beside their treatments, an unknown type unconfirmed (never a treatment).
    public var boluses: [PumpBolusDetail] = []
    /// The pump's suspends before / at a low (`LOW_GLUCOSE_SUSPENDED`): time, suspended.
    public var suspends: [CareLinkSuspend] = []
    /// The newest auto basal's maximum (u/h).
    public var maxBasal: Double?
    /// `covers` unless a pump row's clock is doubtful: the span whose doses, suspends and boluses the answer lists in full.
    public var pumpCovers: ClosedRange<Int>?
}

/// A `LOW_GLUCOSE_SUSPENDED` marker: when, and whether delivery stopped or came back.
public struct CareLinkSuspend: Equatable, Sendable {
    public var t: Int
    public var on: Bool
}

/// THE CareLink client's pure rules (docs/51 "Mac (CareLink only)", contracts/sources/carelink; Android `:core:data`
/// `CareLinkParse` / `CareLinkAuth`): discovery, the sign-in (Auth0, PKCE, the CareLink Connect app's public client),
/// the tokens, the calls' answers, whose glucose, and display/message's readings, markers and sensor. Both apps pass
/// the same fixtures; `CareLinkSource` does the I/O.
public enum CareLink {
    /// The span an answer speaks for ends this far past the upload that brought it.
    public static let ahead = 300
    /// An answer says nothing of the first minutes of its 24 hours: an entry placed late left the list already.
    static let edge = 1800
    /// CareLink's 24 hours, and some.
    public static let pinKeep = 26 * 3600
    /// A rewritten stamp (a clock set to the second: 3601 s) lands within this of its first place.
    public static let sameEntry = 2
    /// A stamp first seen now was written after the last answer's upload, give or take this.
    public static let sinceSlack = 600
    public static let anchorsMax = 4
    /// The reading id (contracts/sources/dedup.json: rank `online`).
    public static let readingId = "carelink"
    /// What Sukrara says it is (poll.json `headers`): the server refuses an `appVersion` < 3.7.
    public static let appVersion = "3.8.0"
    public static let os = "android"
    public static let discoverVersion = "3.6"
    /// Every host an answer names is one of these, or a subdomain.
    public static let hosts = ["minimed.eu", "minimed.com"]
    /// The CareLink Connect app's redirect scheme: caught by the sign-in, never declared in the bundle (D5).
    public static let scheme = "com.medtronic.carepartner"
    /// A sensor's end that moves less than this is the same sensor.
    public static let newSensor = 3600
    static let namespace = Data("SukraraCareLink!".utf8)

    /// The pump's arrow as mg/dL/min (D3: Medtronic's 1–2 / 2–3 / >3 bands are Sukrara's ±1 / 2 / 3).
    public static let trends: [String: Double] = [
        "NONE": 0, "UP": 1.5, "DOWN": -1.5, "UP_DOUBLE": 2.5, "DOWN_DOUBLE": -2.5, "UP_TRIPLE": 3.5,
        "DOWN_TRIPLE": -3.5,
    ]
    public static let sensorStates: [String: CareLinkSensorState?] = [
        "WARM_UP": .warming, "CHANGE_SENSOR": .ended, "SENSOR_END_OF_LIFE": .ended, "NO_ERROR_MESSAGE": .active,
        "UNKNOWN": CareLinkSensorState?.none,
    ]

    /// Discovery's address: the region's own host (`us` = medtronic's US cloud, else the EU one).
    public static func discoverURL(us: Bool) -> URL {
        URL(string: "https://clcloud.minimed.\(us ? "com" : "eu")/connect/carepartner/v13/discover/android/3.6")!
    }

    /// Whether `country` is served from the US cloud (the US and its territories by discovery's own list; until it is
    /// read, the two CareLink knows there).
    public static func isUS(_ country: String) -> Bool { ["US", "PR"].contains(country.uppercased()) }

    /// https on one of `hosts` (the host itself or a subdomain; a look-alike is not).
    public static func hostOK(_ url: String?) -> Bool {
        guard let u = url.flatMap(URLComponents.init(string:)), u.scheme == "https",
            let h = u.host?.lowercased()
        else { return false }
        return hosts.contains { h == $0 || h.hasSuffix("." + $0) }
    }

    /// The region for `country` (an ISO code, any case) in a discovery answer, and its endpoints.
    public static func discover(_ answer: [String: Any], country: String) -> CareLinkFound<CareLinkRegion> {
        let c = country.uppercased()
        var region: String?
        for entry in answer["supportedCountries"] as? [Any] ?? [] {
            if let e = entry as? [String: Any], let v = e[c] {
                region = (v as? [String: Any])?["region"] as? String
            }
        }
        guard let region, !c.isEmpty else { return .unsupportedCountry }
        let found = (answer["CP"] as? [Any] ?? []).compactMap { $0 as? [String: Any] }
            .filter { ($0["region"] as? String)?.uppercased() == region.uppercased() }
        guard let x = found.first else { return .changed }
        let ssoKey = (x["UseSSOConfiguration"] as? String) ?? "Auth0SSOConfiguration"
        let urls = [x["baseUrlCareLink"] as? String, x["baseUrlCumulus"] as? String, x[ssoKey] as? String]
        guard let a = urls[0], let b = urls[1], let s = urls[2] else { return .changed }
        guard urls.allSatisfy(hostOK) else { return .badHost }
        return .ok(CareLinkRegion(region: region, careLink: a, cumulus: b, sso: s))
    }

    /// The sign-in endpoints from an SSO config: https on Medtronic's hosts.
    public static func sso(_ config: [String: Any]) -> CareLinkFound<CareLinkSignIn> {
        let s = config["server"] as? [String: Any] ?? [:]
        let c = config["client"] as? [String: Any] ?? [:]
        let e = config["system_endpoints"] as? [String: Any] ?? [:]
        func text(_ v: Any?) -> String? { (v as? String).flatMap { $0.isEmpty ? nil : $0 } }
        guard let host = text(s["hostname"]), let client = text(c["client_id"]), let redirect = text(c["redirect_uri"]),
            let authorize = text(e["authorization_endpoint_path"]), let token = text(e["token_endpoint_path"])
        else { return .changed }
        let base = "https://" + host + ((s["prefix"] as? String) ?? "")
        guard hostOK(base) else { return .badHost }
        return .ok(
            CareLinkSignIn(
                authorize: base + authorize, token: base + token,
                revoke: text(e["token_revocation_endpoint_path"]).map { base + $0 }, clientId: client,
                scope: (c["scope"] as? String) ?? "", audience: (c["audience"] as? String) ?? "", redirect: redirect))
    }

    // MARK: - the sign-in

    static func b64url(_ d: Data) -> String {
        d.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    /// A new PKCE verifier or state: `bytes` random bytes, base64url.
    public static func random(_ bytes: Int) -> String {
        var b = [UInt8](repeating: 0, count: bytes)
        for i in b.indices { b[i] = UInt8.random(in: 0...255) }
        return b64url(Data(b))
    }

    /// code_challenge = base64url(SHA-256(verifier)), no padding.
    public static func challenge(_ verifier: String) -> String { b64url(Data(SHA256.hash(data: Data(verifier.utf8)))) }

    /// The sign-in page's query parameters (auth.json `authorize`): response_mode query (form_post stops on a desktop).
    public static func authorizeParams(_ s: CareLinkSignIn, verifier: String, state: String) -> [String: String] {
        [
            "client_id": s.clientId, "response_type": "code", "scope": s.scope, "audience": s.audience,
            "redirect_uri": s.redirect, "code_challenge": challenge(verifier), "code_challenge_method": "S256",
            "state": state, "response_mode": "query",
        ]
    }

    /// The sign-in page's URL.
    public static func authorizeURL(_ s: CareLinkSignIn, verifier: String, state: String) -> URL? {
        var c = URLComponents(string: s.authorize)
        c?.queryItems = authorizeParams(s, verifier: verifier, state: state).sorted { $0.key < $1.key }
            .map { URLQueryItem(name: $0.key, value: $0.value) }
        // a '+' in a value is a space to Auth0: encode it
        let query = c?.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        c?.percentEncodedQuery = query
        return c?.url
    }

    /// The URL the browser came back with (auth.json `redirect`): only the redirect URI's own scheme and path are ours.
    public static func redirect(_ url: String, redirectURI: String, state: String) -> CareLinkRedirect {
        guard let u = URLComponents(string: url), let want = URLComponents(string: redirectURI),
            u.scheme?.lowercased() == want.scheme?.lowercased(), u.path == want.path
        else { return .notOurs }
        var q: [String: String] = [:]
        for item in u.queryItems ?? [] where q[item.name] == nil { q[item.name] = item.value ?? "" }
        if let error = q["error"] { return .refused(error: error, description: q["error_description"]) }
        guard q["state"] == state else { return .stateMismatch }
        guard let code = q["code"], !code.isEmpty else { return .noCode }
        return .ok(code: code)
    }

    /// The token request's form body: the code with its verifier, or a refresh.
    public static func tokenForm(_ s: CareLinkSignIn, code: String, verifier: String) -> [String: String] {
        [
            "grant_type": "authorization_code", "client_id": s.clientId, "code": code, "redirect_uri": s.redirect,
            "code_verifier": verifier,
        ]
    }

    public static func refreshForm(clientId: String, refresh: String) -> [String: String] {
        ["grant_type": "refresh_token", "client_id": clientId, "refresh_token": refresh]
    }

    /// A token answer -> what is stored (auth.json `token` / `refresh`): a refresh answer without a refresh token keeps
    /// the old one; a new one is `rotated`.
    public static func token(
        code: Int, body: Data, now: Int, oldRefresh: String? = nil, retryAfter: TimeInterval? = nil
    ) -> CareLinkTokenAnswer {
        switch code {
        case 200:
            let o = object(body)
            guard let access = text(o?["access_token"]), !access.isEmpty else { return .changed }
            guard let refresh = text(o?["refresh_token"]).flatMap({ $0.isEmpty ? nil : $0 }) ?? oldRefresh else {
                return .changed
            }
            return .ok(
                CareLinkTokens(
                    access: access, refresh: refresh, rotated: oldRefresh != nil && refresh != oldRefresh,
                    expiresAt: now + (int(o?["expires_in"]) ?? 0)))
        case 400, 401, 403: return .signedOut
        case 429: return .rateLimited(retryAfter: retryAfter)
        case 500...: return .server
        default: return .changed
        }
    }

    // MARK: - the calls

    /// users/me (calls.json `me`): the role, username and country; or the call's outcome.
    public static func me(code: Int, body: Data) -> (
        CareLinkCall, role: CareLinkRole?, username: String, country: String?
    ) {
        guard code == 200 else { return (call(code: code, body: body), nil, "", nil) }
        let o = object(body)
        let r = (text(o?["role"]) ?? "").uppercased()
        let role: CareLinkRole? = r.contains("PARTNER") ? .carepartner : r.contains("PATIENT") ? .patient : nil
        guard let role, let username = text(o?["username"]), !username.isEmpty else { return (.changed, nil, "", nil) }
        return (.ok, role, username, text(o?["country"]))
    }

    /// The people a care partner follows (links/patients), the active ones, in their order. nil = it can't be read (no list,
    /// or nobody in it can be): never that nobody is linked.
    public static func patients(_ body: Data) -> [CareLinkPatient]? {
        guard let list = (try? JSONSerialization.jsonObject(with: body)) as? [Any] else { return nil }
        let people = list.compactMap { $0 as? [String: Any] }.filter { text($0["username"])?.isEmpty == false }
        guard list.isEmpty || !people.isEmpty else { return nil }
        return people.compactMap { p in
            guard let u = text(p["username"]), (text(p["status"]) ?? "ACTIVE").uppercased() == "ACTIVE" else {
                return nil
            }
            let name = [text(p["firstName"]), text(p["lastName"])].compactMap { $0 }
                .filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }.joined(separator: " ")
            return CareLinkPatient(
                username: u, name: name, firstName: text(p["firstName"]).flatMap(LibreLinkUp.said))
        }
    }

    /// Whose glucose: the saved one while still linked (else gone), the only one, several = choose, none.
    public static func pick(_ patients: [CareLinkPatient], saved: String?) -> CareLinkPick {
        let names = patients.map(\.username)
        if let saved, !saved.isEmpty {
            return names.contains(saved)
                ? CareLinkPick(pick: saved, why: nil, choices: names)
                : CareLinkPick(pick: nil, why: .gone, choices: names)
        }
        if names.count == 1 { return CareLinkPick(pick: names[0], why: nil, choices: names) }
        if names.isEmpty { return CareLinkPick(pick: nil, why: .nobody, choices: []) }
        return CareLinkPick(pick: nil, why: .choose, choices: names)
    }

    /// display/message's JSON body (calls.json `body`).
    public static func displayBody(role: CareLinkRole, username: String, patient: String?) -> [String: String] {
        var b = ["username": username, "role": role.rawValue, "appVersion": appVersion, "os": os]
        if role == .carepartner { b["patientId"] = patient ?? "" }
        return b
    }

    /// Any call's answer -> its outcome (calls.json `display`): 401 -> refresh once, then signedOut.
    public static func call(code: Int, body: Data, refreshed: Bool = false) -> CareLinkCall {
        switch code {
        case 200: return .ok
        case 401: return refreshed ? .signedOut : .refresh
        case 403:
            let t = String(data: body, encoding: .utf8)?.lowercased() ?? ""
            return t.contains("upgrade application") ? .retired : .signedOut
        case 429: return .rateLimited
        case 404: return .retired
        case 500...: return .server
        default: return .changed
        }
    }

    // MARK: - display/message

    /// A pump-local time with no zone (`2026-12-12T20:14:00`, an optional `.000` and a trailing `Z` ignored) read as if
    /// UTC: epoch s.
    public static func naive(_ s: String?) -> Int? {
        // by hand: an answer has some 500 of these, and a regex and a calendar for each take a second in all
        var b = Array((s ?? "").utf8)
        while b.last == UInt8(ascii: "Z") { b.removeLast() }
        if let dot = b.firstIndex(of: UInt8(ascii: ".")) { b.removeSubrange(dot...) }
        guard b.count == 19, b[4] == 0x2D, b[7] == 0x2D, b[10] == UInt8(ascii: "T"), b[13] == 0x3A, b[16] == 0x3A else {
            return nil
        }
        func part(_ r: Range<Int>) -> Int? {
            var n = 0
            for x in b[r] {
                guard (0x30...0x39).contains(x) else { return nil }
                n = n * 10 + Int(x - 0x30)
            }
            return n
        }
        guard let y = part(0..<4), let mo = part(5..<7), let d = part(8..<10), let h = part(11..<13),
            let mi = part(14..<16), let se = part(17..<19), (1...12).contains(mo), h < 24, mi < 60, se < 60
        else { return nil }
        let leap = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
        let length = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
        guard (1...length[mo - 1]).contains(d) else { return nil }
        let before = y - 1
        let days = before * 365 + before / 4 - before / 100 + before / 400 + length[..<(mo - 1)].reduce(0, +) + d - 1
        return (days - 719_162) * 86_400 + h * 3600 + mi * 60 + se
    }

    /// A pump entry's id: UUID v5 of `carelink:<type>:<its anchored epoch s>` (never its stamp text: CareLink rewrites
    /// stamps after the pump's clock is set by hand, docs/51 "Clocks").
    public static func treatmentId(_ type: String, _ t: Int) -> String {
        NightscoutTreatments.uuidV5(namespace: namespace, name: "carelink:\(type):\(t)")
    }

    static func r1000(_ x: Double) -> Int { Int((x * 1000 + 0.5).rounded(.down)) }

    /// The sensor's LO or HI when that is what a `sensorState` says (`SG_BELOW_40_MGDL`, `SG_ABOVE_400_MGDL`; an older
    /// pump's `SG_BELOW_50_MGDL`), else nil.
    static func limitOf(_ state: String?) -> Int? {
        guard let m = state?.wholeMatch(of: /SG_(BELOW|ABOVE)_[0-9]+_MGDL/) else { return nil }
        return m.1 == "BELOW" ? GlucoseRange.lo : GlucoseRange.hi
    }

    /// An `sgs` entry's mg/dL (`GlucoseRange.lo`, `.hi`), nil = no reading: its number, else what its `sensorState`
    /// says. Below 40 and above 400 come without a number: `sg` 0 and the state.
    static func glucose(_ s: [String: Any]) -> Int? {
        guard let sg = number(s["sg"]), sg > 0 else { return limitOf(text(s["sensorState"])) }
        return GlucoseRange.isLo(sg) ? GlucoseRange.lo : GlucoseRange.isHi(sg) ? GlucoseRange.hi : Int(sg)
    }

    static func stamped(_ s: [String: Any]) -> Int? { naive(text(s["timestamp"]) ?? text(s["datetime"])) }

    /// The stamp and mg/dL of the pump's newest reading, nil = none: `lastSG`; where the answer's own `sensorState` says
    /// LO or HI, that at `lastSG`'s time, or the last `sgs` entry that says so when it is newer.
    static func newest(_ p: [String: Any]) -> (t: Int, mgdl: Int)? {
        let last = p["lastSG"] as? [String: Any] ?? [:]
        var t = stamped(last)
        let now = limitOf(text(p["sensorState"]))
        var v = glucose(last) ?? now
        if let now {
            let said = (p["sgs"] as? [Any] ?? []).compactMap { $0 as? [String: Any] }
                .last { glucose($0) == now && stamped($0) != nil }.flatMap(stamped)
            if let said, t.map({ said > $0 }) ?? true {
                t = said
                v = now
            }
        }
        guard let t, let v else { return nil }
        return (t, v)
    }

    /// One display/message answer (`body` = its whole object) -> readings, treatments, sensor, pump; nil = no anchor
    /// (nothing is placed). `previous` = the sensor known before (its id stays while the end moves less than an hour);
    /// `clocks` = what earlier answers placed (docs/51 "Clocks"): a stamp seen before keeps its time; a new one follows
    /// them by what its stamp says (`CareLinkStamps`). Nothing CareLink lists is left out but readings on two clocks
    /// nothing tells apart.
    public static func display(
        _ body: [String: Any], previous: CareLinkSensor? = nil, clocks: CareLinkClocks = CareLinkClocks()
    ) -> CareLinkDisplay? {
        let p = body["patientData"] as? [String: Any] ?? [:]
        guard let server = number(p["lastConduitUpdateServerDateTime"]), server > 0,
            let conduit = naive(text(p["lastConduitDateTime"]))
        else { return nil }
        let lastUpload = Int((server / 1000).rounded(.down))
        let limit = lastUpload + ahead
        let said = newest(p)
        let lastT = said?.t
        let blank = lastT == nil
        let pins = clocks.pins
        let sgPins = pins.filter { $0.key.hasPrefix("SG|") }
        let lastKey = said.map { "SG|\($0.t)|\($0.mgdl)" }  // card-ok: a pin's key, never shown
        let pumpTime =
            number(p["medicalDeviceTime"]).flatMap { $0 > 0 ? $0 / 1000 : nil }
            ?? naive(text((p["activeInsulin"] as? [String: Any])?["datetime"])).map(Double.init)
        let status = pumpTime.map { Int($0.rounded(.down)) }
        let stands = status != nil && status == clocks.status
        let upload = CareLinkStamps.Upload(
            server: server / 1000, conduit: conduit, lastT: lastT, pump: pumpTime,
            heard: number(p["lastMedicalDeviceDataUpdateServerTime"]).flatMap { $0 > 0 ? $0 / 1000 : nil },
            stands: stands)
        let clock = CareLinkStamps.clockNow(
            upload, clocks, newestPin: sgPins.values.max(), lastPin: lastKey.flatMap { sgPins[$0] })
        let offset = clock.offset
        let zone = offset - CareLinkStamps.snap(server / 1000 - Double(conduit))
        // a stamp not seen before: on the clock now, else on an earlier one (written before a clock change, first seen
        // after it), tried newest first
        var offsets: [Int] = []
        for o in [offset, clock.other].compactMap({ $0 }) + clocks.anchors.reversed().map(\.offset)
        where !offsets.contains(o) { offsets.append(o) }
        let near = clock.other != nil && clock.other != offset ? 2 : 1
        let since = clocks.anchors.last.map { $0.last - sinceSlack }
        let rows: [CareLinkStamps.Row] = (p["sgs"] as? [Any] ?? []).compactMap { e in
            guard let s = e as? [String: Any], let t0 = naive(text(s["timestamp"]) ?? text(s["datetime"])) else {
                return nil
            }
            return CareLinkStamps.Row(t0: t0, mgdl: glucose(s))
        }
        let newest = blank ? nil : rows.last { $0.key == lastKey }
        let steady = clock.other == nil && clocks.anchors.last?.offset == offset
        let cut = CareLinkStamps.placeReadings(
            rows, newest: newest, sg: sgPins, offsets: offsets, near: near, steady: steady, upload: lastUpload,
            doubt: clocks.doubtUntil)

        let rate = text(p["lastSGTrend"]).flatMap { trends[$0] }
        var newPins: [String: Int] = [:]
        var readings: [Int: Reading] = [:]
        for x in rows {
            guard let t = x.t, let key = x.key, let mgdl = x.mgdl else { continue }
            newPins[key] = t
            let r = x === newest && (GlucoseRange.floor...GlucoseRange.ceiling).contains(mgdl) ? rate : nil
            if readings[t] == nil || x === newest {
                readings[t] = Reading(t: Date(timeIntervalSince1970: TimeInterval(t)), mgdl: mgdl, sensorRate: r)
            }
        }
        var times = rows.compactMap(\.t)
        var treatments: [String: CareLinkTreatment] = [:]
        var doses: [DoseKey: AutoDose] = [:]
        var boluses: [String: PumpBolusDetail] = [:]
        var suspends: [CareLinkSuspend] = []
        var maxBasal: (t: Int, uh: Double)?
        var late = false
        var pumpLate = false
        var listed = 0
        var entries: [(mark: CareLinkStamps.Mark, row: ((Int) -> Void)?, made: ((Int) -> CareLinkTreatment)?)] = []
        for case let m as [String: Any] in p["markers"] as? [Any] ?? [] {
            guard let type = text(m["type"]), !type.isEmpty,
                let t0 = naive(text(m["timestamp"]) ?? text(m["dateTime"]))
            else { continue }
            listed += 1
            // v13 nests each marker's values, most of them numeric strings
            let v = (m["data"] as? [String: Any])?["dataValues"] as? [String: Any] ?? [:]
            let value: Int
            var made: ((Int) -> CareLinkTreatment)?
            var row: ((Int) -> Void)?
            switch type {
            case "INSULIN":
                let fast = amount(v["deliveredFastAmount"])
                let ext = amount(v["deliveredExtendedAmount"])
                let units = fast == nil && ext == nil ? nil : r6((fast ?? 0) + (ext ?? 0))
                let pf = amount(v["programmedFastAmount"])
                let pe = amount(v["programmedExtendedAmount"])
                let programmed = pf == nil && pe == nil ? nil : r6((pf ?? 0) + (pe ?? 0))
                let minutes = amount(v["programmedDuration"])
                let extUnits: Double? =
                    (minutes ?? 0) > 0 && ((pe ?? 0) != 0 || (ext ?? 0) != 0) ? (pe ?? ext) : nil
                let extMin = extUnits.map { _ in Int(minutes!) }
                let done = boolean(v["completed"])
                let how = text(v["activationType"])
                if !AutomaticDose.careLink(activationType: how) {
                    // D4: only boluses she gave (contracts/pump/cases/automatic.json) are treatments
                    guard let u = units, u > 0 else { continue }
                    value = r1000(programmed ?? u)
                    made = { t in
                        CareLinkTreatment(
                            id: treatmentId(type, t), t: t, kind: .rapid, amount: u,
                            programmed: programmed == u ? nil : programmed)
                    }
                    let ended: BolusEnd? =
                        done != true ? nil : (programmed == nil || u >= programmed! ? .completed : .cancelled)
                    row = { t in
                        bolus(
                            &boluses,
                            PumpBolusDetail(
                                record: recordId(type, t), t: Int64(t), treatment: treatmentId(type, t), delivered: u,
                                programmed: programmed, extUnits: extUnits, extMinutes: extMin, ended: ended))
                    }
                } else if how == autoCorrection {
                    // SmartGuard's auto correction: an automatic dose for the hub, never a treatment
                    guard let u = units, u > 0 else { continue }
                    value = r1000(u)
                    row = { t in dose(&doses, AutoDose(t: Int64(t), units: u, bolus: true)) }
                } else {
                    // a type the pump doesn't say she gave (UNDETERMINED, missing, unknown): an unconfirmed bolus for
                    // the hub (the ball pile), never a treatment, never an automatic dose
                    if (units ?? 0) <= 0 && (programmed ?? 0) <= 0 { continue }
                    value = r1000(programmed ?? units!)
                    row = { t in
                        bolus(
                            &boluses,
                            PumpBolusDetail(
                                record: recordId(type, t), t: Int64(t), delivered: units, programmed: programmed,
                                extUnits: extUnits, extMinutes: extMin, unconfirmed: true))
                    }
                }
            case "MEAL":
                guard let grams = amount(v["amount"]), grams > 0 else { continue }
                value = r1000(grams)
                made = { t in CareLinkTreatment(id: treatmentId(type, t), t: t, kind: .carbs, amount: grams) }
            case "AUTO_BASAL_DELIVERY":
                guard let u = amount(v["bolusAmount"]), u >= 0 else { continue }
                let mb = amount(v["maxAutoBasalRate"])
                value = r1000(u)
                row = { t in
                    dose(&doses, AutoDose(t: Int64(t), units: u, bolus: false))
                    if let mb, maxBasal == nil || t >= maxBasal!.t { maxBasal = (t, mb) }
                }
            case "LOW_GLUCOSE_SUSPENDED":
                guard let on = boolean(v["deliverySuspended"]) else { continue }
                value = on ? 1 : 0
                row = { t in suspends.append(CareLinkSuspend(t: t, on: on)) }
            default:
                continue
            }
            entries.append(
                (CareLinkStamps.Mark(key: "\(type)|\(t0)|\(value)", t0: t0, type: type, value: value), row, made))
        }
        let placed = CareLinkStamps.placeMarks(
            entries.map(\.mark), rows, pins: pins, offsets: offsets, near: near, since: since, upload: lastUpload)
        for (e, at) in zip(entries, placed) {
            // a doubtful clock: the answer speaks for no span, so nothing it lacks is removed
            if !at.sure { if e.made != nil { late = true } else { pumpLate = true } }
            newPins[e.mark.key] = at.t
            times.append(at.t)
            e.row?(at.t)
            guard let x = e.made?(at.t) else { continue }
            // the same entry twice (an old stamp and a rewritten one): one, the larger
            if let had = treatments[x.id], x.amount <= had.amount { continue }
            treatments[x.id] = x
        }
        let sorted = treatments.values.sorted { ($0.t, $0.kind.rawValue) < ($1.t, $1.kind.rawValue) }
        var keptPins = pins.filter { $0.value >= lastUpload - pinKeep }
        keptPins.merge(newPins) { _, new in new }
        var anchors = clocks.anchors.filter { $0.last >= lastUpload - pinKeep }
        // else nothing said what the clock is now
        if let told = upload.told, !(blank && stands) {
            if let a = anchors.last, a.offset == offset {
                anchors[anchors.count - 1] = CareLinkAnchor(offset: offset, last: max(a.last, told))
            } else {
                anchors.append(CareLinkAnchor(offset: offset, last: told))
            }
        }
        let state: CareLinkSensorState? = text(p["sensorState"]).flatMap { s in
            // beyond what it can measure, the sensor reads
            s.isEmpty ? nil : sensorStates[s] ?? (limitOf(s) != nil ? .active : .message)
        }
        var sensor: CareLinkSensor?
        let leftMin = int(p["sensorDurationMinutes"]).flatMap { $0 >= 0 ? $0 : nil }
        let leftH = int(p["sensorDurationHours"]).flatMap { $0 >= 0 ? $0 : nil }
        if !blank, let left = leftMin.map({ $0 * 60 }) ?? leftH.map({ $0 * 3600 }) {
            let end = lastUpload + left
            let id = previous.flatMap { abs(end - $0.end) <= newSensor ? $0.id : nil } ?? "carelink-\(end)"
            sensor = CareLinkSensor(id: id, end: end, state: state)
        }
        var pump: CareLinkPump?
        if !blank {
            let ai = p["activeInsulin"] as? [String: Any]
            let iob = number(ai?["amount"]).flatMap { $0 >= 0 ? $0 : nil }
            let it = naive(text(ai?["datetime"]))
            let lmd = number(p["lastMedicalDeviceDataUpdateServerTime"]).flatMap { $0 > 0 ? $0 : nil }
            let banners: [CareLinkBanner] = (p["pumpBannerState"] as? [Any] ?? []).compactMap { b in
                guard let o = b as? [String: Any], let type = o["type"] as? String else { return nil }
                return CareLinkBanner(type: type, minutes: int(o["timeRemaining"]).flatMap { $0 > 0 ? $0 : nil })
            }
            pump = CareLinkPump(
                t: lmd.map { Int(($0 / 1000).rounded(.down)) } ?? lastUpload, iob: iob,
                iobT: iob != nil ? it.map { min($0 + offset, limit) } : nil,
                shield: (p["therapyAlgorithmState"] as? [String: Any])?["autoModeShieldState"] as? String,
                banners: banners, suspended: boolean(p["pumpSuspended"]),
                reservoir: level(number(p["reservoirRemainingUnits"]), nil),
                pumpBattery: level(number(p["pumpBatteryLevelPercent"]), 100),
                phoneBattery: level(number(p["conduitBatteryLevel"]), 100))
        }
        // the span this answer speaks for: its pump entries there mirror it, never before CareLink's 24 hours, nor in
        // their first half hour: what just left the list is still there when its clock was off, and isn't gone
        let from = max(times.min() ?? limit + 1, lastUpload - 86_400 + edge)
        let covers: ClosedRange<Int>? = !blank && listed > 0 && !late && from <= limit ? from...limit : nil
        return CareLinkDisplay(
            offset: offset, blank: blank, lastUpload: lastUpload,
            readings: readings.keys.sorted().compactMap { readings[$0] }, treatments: sorted,
            sensor: sensor, sensorState: state, pump: pump, zone: zone, covers: covers,
            clocks: CareLinkClocks(
                pins: keptPins, anchors: Array(anchors.suffix(anchorsMax)), doubtUntil: cut, late: clock.late,
                status: status),
            doses: doses.values.sorted { ($0.t, $0.bolus ? 1 : 0) < ($1.t, $1.bolus ? 1 : 0) },
            boluses: boluses.values.sorted { ($0.t, $0.record) < ($1.t, $1.record) },
            suspends: suspends.sorted { ($0.t, $0.on ? 1 : 0) < ($1.t, $1.on ? 1 : 0) }, maxBasal: maxBasal?.uh,
            pumpCovers: pumpLate ? nil : covers)
    }

    /// SmartGuard's auto correction (`activationType`): an automatic dose for the hub.
    public static let autoCorrection = "AUTOCORRECTION"

    /// The hub's record id of a pump entry: `PumpRecord.id` of `minimed` and `<type>:<its anchored epoch s>`.
    public static func recordId(_ type: String, _ t: Int) -> String {
        PumpRecord.id(source: "minimed", record: "\(type):\(t)")
    }

    struct DoseKey: Hashable {
        var t: Int64
        var bolus: Bool
    }

    private static func dose(_ into: inout [DoseKey: AutoDose], _ d: AutoDose) {
        let k = DoseKey(t: d.t, bolus: d.bolus)
        if let had = into[k] {
            into[k] = AutoDose(t: d.t, units: r6(had.units + d.units), bolus: d.bolus)
        } else {
            into[k] = d
        }
    }

    private static func bolus(_ into: inout [String: PumpBolusDetail], _ b: PumpBolusDetail) {
        if let had = into[b.record], (b.delivered ?? 0) <= (had.delivered ?? 0) { return }
        into[b.record] = b
    }

    /// A pump level (units, %): a number from 0 (up to `top`); CareLink's -1 and anything else = none.
    static func level(_ v: Double?, _ top: Double?) -> Double? {
        guard let v, v >= 0, top.map({ v <= $0 }) ?? true else { return nil }
        return v
    }

    static func r6(_ x: Double) -> Double { (x * 1e6).rounded() / 1e6 }

    static func boolean(_ v: Any?) -> Bool? {
        guard let n = v as? NSNumber, CFGetTypeID(n) == CFBooleanGetTypeID() else { return nil }
        return n.boolValue
    }

    /// The pump entries kept after an answer `d` (clock.json): each of its entries by its id, or by a kept one of the
    /// same kind within `sameEntry` (that one's id and time stay); a kept entry inside the answer's `covers` that it no
    /// longer lists is gone (CareLink rewrote its stamp, or a copy an older build kept). Entries before `keepFrom` are
    /// dropped. -> (kept, fresh = new or changed, gone = ids).
    public static func reconcile(
        _ kept: [String: CareLinkTreatment], _ d: CareLinkDisplay, keepFrom: Int
    ) -> (kept: [String: CareLinkTreatment], fresh: [CareLinkTreatment], gone: [String]) {
        var used = Set<String>()
        var out: [CareLinkTreatment] = []
        for c0 in d.treatments {
            var c = c0
            if kept[c.id] == nil {
                let near = kept.values.sorted { (abs($0.t - c0.t), $0.id) < (abs($1.t - c0.t), $1.id) }
                if let k = near.first(where: {
                    !used.contains($0.id) && $0.kind == c0.kind && abs($0.t - c0.t) <= sameEntry
                }) {
                    c.id = k.id
                    c.t = k.t
                }
            }
            used.insert(c.id)
            out.append(c)
        }
        let gone =
            d.covers.map { span in
                kept.values.filter { !used.contains($0.id) && span.contains($0.t) }.map(\.id).sorted()
            } ?? []
        let fresh = out.filter { $0.t >= keepFrom && kept[$0.id] != $0 }
        var next = kept.filter { !gone.contains($0.key) && $0.value.t >= keepFrom }
        for c in out where c.t >= keepFrom { next[c.id] = c }
        return (next, fresh, gone)
    }

    // MARK: - JSON values

    static func object(_ body: Data) -> [String: Any]? {
        (try? JSONSerialization.jsonObject(with: body)) as? [String: Any]
    }

    static func text(_ v: Any?) -> String? {
        switch v {
        case let s as String: s
        case let n as NSNumber where CFGetTypeID(n) != CFBooleanGetTypeID(): n.stringValue
        default: nil
        }
    }

    static func number(_ v: Any?) -> Double? { AnswerNumber.of(v) }

    /// A marker's amount: a number or a decimal string ("0.2", "20.0"; never a boolean, an exponent or spaces).
    static func amount(_ v: Any?) -> Double? {
        if let s = v as? String {
            return s.wholeMatch(of: /-?[0-9]+(\.[0-9]+)?/) != nil ? Double(s).flatMap(AnswerNumber.sane) : nil
        }
        return number(v)
    }

    static func int(_ v: Any?) -> Int? {
        guard let d = number(v), d == d.rounded() else { return nil }
        return Int(d)
    }
}

/// When the CareLink source asks again (contracts/sources/carelink/poll.json).
public enum CareLinkPoll {
    /// MiniMed Mobile uploads each reading about 80 s after the sensor's, every 5 minutes.
    public static let cadence: TimeInterval = 300
    public static let margin: TimeInterval = 90
    public static let marginUp: TimeInterval = 10
    public static let marginMax: TimeInterval = 150
    public static let minimum: TimeInterval = 120
    public static let renewBefore: TimeInterval = 300
    public static let backoff: [TimeInterval] = [60, 120, 300, 600]
    public static let rateLimitedMin: TimeInterval = 600
    public static let retired: TimeInterval = 3600

    /// When to ask next after a round that ended in `outcome` at `now` (nil = only when the person signs in again),
    /// and the margin to use from then on. `fresh` = the answer brought a reading newer than the last one; `newest` =
    /// the newest reading's anchored time. (poll.json `cases`)
    public static func after(
        _ outcome: SourceHealth.Outcome, now: Date, newest: Date?, fresh: Bool, margin m: TimeInterval,
        failures: Int, retryAfter: TimeInterval? = nil
    ) -> (next: Date?, margin: TimeInterval) {
        switch outcome {
        case .ok:
            let m2 = fresh ? m : min(marginMax, m + marginUp)
            if let newest, newest.addingTimeInterval(cadence + m2) > now {
                return (max(now.addingTimeInterval(minimum), newest.addingTimeInterval(cadence + m2)), m2)
            }
            return (now.addingTimeInterval(cadence), m2)
        case .refused: return (nil, m)
        case .retired: return (now.addingTimeInterval(retired), m)
        case .rateLimited: return (now.addingTimeInterval(max(rateLimitedMin, retryAfter ?? 0)), m)
        default: return (now.addingTimeInterval(backoff[min(max(failures, 1), backoff.count) - 1]), m)
        }
    }

    /// The access token is refreshed before a call when it expires within `renewBefore`.
    public static func renew(expiresAt: Int, now: Date) -> Bool {
        TimeInterval(expiresAt) - renewBefore <= now.timeIntervalSince1970
    }
}

/// MiniMed's health on the Mac (contracts/sources/minimed/health.json `combine`, the CareLink half): CareLink is the
/// only channel, so it speaks while it flows, else nobody does and its state is the source's.
public enum CareLinkHealth {
    public enum Path: String, Sendable { case careLink, none }

    /// The source's state and which channel speaks, for CareLink's state (nil = not signed in yet: connecting).
    public static func combine(_ careLink: SourceHealth.State?) -> (path: Path, state: SourceHealth.State) {
        guard let careLink else { return (.none, .connecting) }
        let flowing: Set<SourceHealth.State> = [.live, .late, .warmingUp]
        return (flowing.contains(careLink) ? .careLink : .none, careLink)
    }
}
