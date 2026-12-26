// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import Synchronization

/// Dexcom Share in memory (synthetic accounts, never the network): it answers the three calls in Share's shapes. Any
/// name signs in with `password` in `region`; each name is an account of its own, with a reading every 5 minutes.
public final class FakeDexcomShareHTTP: DexcomShareHTTP {
    public static let password = "synthetic-password"

    public struct State: Sendable {
        public var region = DexcomShare.Region.ous
        /// What a sign-in and a readings call say instead (nil = as they should).
        public var signIn: (status: Int, body: String)?
        public var read: (status: Int, body: String)?
        /// No answer: this is thrown.
        public var unanswered: URLError.Code?
        /// Share is off, or the account has no sensor.
        public var noGlucose = false
        /// The newest reading's age, and its value.
        public var age: TimeInterval = 60
        public var value = 120
        /// How many readings the longest answer has.
        public var count = 12
        /// Every session so far ended.
        public var sessions: Set<String> = []
        public var headers: [String: String] = [:]
        /// Run while a call waits for its answer.
        public var before: (@Sendable (DexcomShare.Call) async -> Void)?

        /// An answer Share gives as HTTP 500 with a code.
        public static func fault(_ code: String) -> (status: Int, body: String) { (500, #"{"Code":"\#(code)"}"#) }
    }

    private let clock: any TimeSource
    private let inner = Mutex(State())
    private let asked = Mutex<[DexcomShare.Call]>([])
    private let sent = Mutex<[URLRequest]>([])

    public init(clock: any TimeSource) { self.clock = clock }

    public func change(_ f: (inout State) -> Void) { inner.withLock { f(&$0) } }

    /// Every call so far, in order.
    public var calls: [DexcomShare.Call] { asked.withLock { $0 } }
    public var requests: [URLRequest] { sent.withLock { $0 } }
    public var signIns: Int { calls.filter { $0 == .authenticate }.count }

    /// The account id `name` has.
    public static func id(_ name: String) -> String {
        let hex = name.lowercased().utf8.map { String(format: "%02x", $0) }.joined().padding(
            toLength: 12, withPad: "0", startingAt: 0)
        return "0f1e2d3c-4b5a-4978-8796-\(hex)"
    }

    public static func identity(_ name: String, _ region: DexcomShare.Region = .ous) -> String {
        "\(region.rawValue):\(id(name))"
    }

    public func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
        let call = [DexcomShare.Call.authenticate, .login, .read].first { $0.path == request.url?.path() }!
        asked.withLock { $0.append(call) }
        sent.withLock { $0.append(request) }
        await inner.withLock { $0.before }?(call)
        let (state, now) = (inner.withLock { $0 }, clock.now)
        if let code = state.unanswered { throw URLError(code) }
        func answer(_ a: (status: Int, body: String)) -> (Int, Data, [String: String]) {
            (a.status, Data(a.body.utf8), state.headers)
        }
        if call == .read {
            if let read = state.read { return answer(read) }
            let query = URLComponents(url: request.url!, resolvingAgainstBaseURL: false)?.queryItems
            let session = query?.first { $0.name == "sessionId" }?.value ?? ""
            guard state.sessions.contains(session) else { return answer(State.fault("SessionIdNotFound")) }
            if state.noGlucose { return answer((200, "[]")) }
            let minutes = query?.first { $0.name == "minutes" }?.value.flatMap(Int.init) ?? 0
            let newest = now.timeIntervalSince1970 - state.age
            let list = stride(from: 0, to: Double(minutes) * 60 - state.age, by: 300).prefix(state.count).map { ago in
                #"{"WT":"Date(\#(Int(newest - ago))120)","Value":\#(state.value),"Trend":"Flat"}"#
            }
            return answer((200, "[\(list.joined(separator: ","))]"))
        }
        if let signIn = state.signIn { return answer(signIn) }
        let body = (try? JSONSerialization.jsonObject(with: request.httpBody ?? Data())) as? [String: String]
        guard request.url?.host() == state.region.host, body?["password"] == Self.password,
            body?["applicationId"] == state.region.applicationId
        else { return answer(State.fault("AccountPasswordInvalid")) }
        if call == .authenticate { return answer((200, "\"\(Self.id(body?["accountName"] ?? ""))\"")) }
        let session = UUID().uuidString.lowercased()
        change { $0.sessions.insert(session) }
        return answer((200, "\"\(session)\""))
    }
}
