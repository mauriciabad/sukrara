// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraShare
import Synchronization

/// CareLink in memory: `answer` gives each request's status, body and headers (nil = no answer: `unanswered` is
/// thrown). Every request is logged. Never touches the network.
public final class FakeCareLinkHTTP: CareLinkHTTP {
    public struct Request: Sendable, Equatable {
        public var method: String
        public var url: URL
        public var headers: [String: String]
        public var body: Data?

        public var path: String { url.path() }

        /// A form body's fields.
        public var form: [String: String] {
            let text = String(data: body ?? Data(), encoding: .utf8) ?? ""
            var out: [String: String] = [:]
            for pair in text.split(separator: "&") {
                let kv = pair.split(separator: "=", maxSplits: 1).map { String($0).removingPercentEncoding ?? "" }
                if kv.count == 2 { out[kv[0]] = kv[1] }
            }
            return out
        }

        /// A JSON body's fields.
        public var json: [String: String] {
            (try? JSONSerialization.jsonObject(with: body ?? Data())) as? [String: String] ?? [:]
        }
    }

    public typealias Answer = (status: Int, body: Data, headers: [String: String])

    private let answer: @Sendable (Request) -> Answer?
    private let unanswered: any Error
    private let log = Mutex<[Request]>([])

    public init(unanswered: any Error = URLError(.timedOut), answer: @escaping @Sendable (Request) -> Answer?) {
        self.answer = answer
        self.unanswered = unanswered
    }

    public var requests: [Request] { log.withLock { $0 } }

    /// What it answers to `request`, for a fake that changes only some of the answers.
    public func reply(_ request: Request) -> Answer? { answer(request) }

    public func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
        let r = Request(
            method: request.httpMethod ?? "GET", url: request.url!, headers: request.allHTTPHeaderFields ?? [:],
            body: request.httpBody)
        log.withLock { $0.append(r) }
        guard let a = answer(r) else { throw unanswered }
        return a
    }

    public static func json(_ object: Any, status: Int = 200) -> Answer {
        (status, (try? JSONSerialization.data(withJSONObject: object, options: [.fragmentsAllowed])) ?? Data(), [:])
    }
}
