// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// Dexcom Share's three calls as the source makes them (contracts/sources/dexcomshare/regions.json). Pure: requests to
/// build; `DexcomShareSource` does the I/O. https only, to the region's own host; Sukrara says its own name.
public enum DexcomShareApi {
    /// The account's id for its name and password.
    static func authenticate(_ region: DexcomShare.Region, name: String, password: String) -> URLRequest {
        post(
            .authenticate, region,
            ["accountName": name, "password": password, "applicationId": region.applicationId])
    }

    /// A session for the account's id and password.
    static func login(_ region: DexcomShare.Region, account: String, password: String) -> URLRequest {
        post(.login, region, ["accountId": account, "password": password, "applicationId": region.applicationId])
    }

    /// The last readings, newest first.
    static func read(_ region: DexcomShare.Region, session: String, ask: DexcomShare.Ask) -> URLRequest {
        post(
            .read, region, [:],
            query: [
                URLQueryItem(name: "sessionId", value: session),
                URLQueryItem(name: "minutes", value: "\(ask.minutes)"),
                URLQueryItem(name: "maxCount", value: "\(ask.maxCount)"),
            ])
    }

    static let userAgent =
        "Sukrara/\(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "dev")"

    private static func post(
        _ call: DexcomShare.Call, _ region: DexcomShare.Region, _ body: [String: String], query: [URLQueryItem] = []
    ) -> URLRequest {
        var c = URLComponents()
        c.scheme = "https"
        c.host = region.host
        c.path = call.path
        if !query.isEmpty { c.queryItems = query }
        var r = URLRequest(
            url: c.url!, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: DexcomShare.timeout)
        r.httpMethod = "POST"
        r.httpBody = try? JSONSerialization.data(withJSONObject: body)
        r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        r.setValue("application/json", forHTTPHeaderField: "Accept")
        r.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        return r
    }
}

/// HTTPS calls to Dexcom Share (`URLSessionDexcomShareHTTP`; tests use a fake that never touches the network).
public protocol DexcomShareHTTP: Sendable {
    /// The status code, body and headers. Redirects are never followed: the 3xx itself comes back.
    func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String])
}

/// `DexcomShareHTTP` over an ephemeral URLSession (no cookies, cache or stored credentials) that never follows a
/// redirect: one could carry the password or the session to another host.
public final class URLSessionDexcomShareHTTP: DexcomShareHTTP {
    private let session: URLSession

    public init() {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.waitsForConnectivity = false
        cfg.httpShouldSetCookies = false
        session = URLSession(configuration: cfg, delegate: NoRedirects(), delegateQueue: nil)
    }

    deinit { session.invalidateAndCancel() }

    public func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
        let (data, response) = try await session.data(for: request)
        let http = response as? HTTPURLResponse
        var headers: [String: String] = [:]
        for (k, v) in http?.allHeaderFields ?? [:] { headers[String(describing: k)] = String(describing: v) }
        return (http?.statusCode ?? 0, data, headers)
    }
}
