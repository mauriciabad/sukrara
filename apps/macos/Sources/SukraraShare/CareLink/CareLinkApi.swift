// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// CareLink's requests as the MiniMed source makes them (contracts/sources/carelink; Android `CareLink`). Pure:
/// requests to build; `CareLinkSource` does the I/O. Every URL comes from discovery and is checked against
/// `CareLink.hosts` before it is called.
public enum CareLinkApi {
    /// What the CareLink Connect app's own calls look like (the spike's, which CareLink answered: docs/49).
    static let userAgent =
        "Mozilla/5.0 (Linux; Android 17) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0 Mobile Safari/537.36"

    static func request(_ url: URL) -> URLRequest {
        var r = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30)
        r.setValue("application/json", forHTTPHeaderField: "Accept")
        r.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        return r
    }

    /// A public GET (discovery, the SSO config).
    public static func get(_ url: URL) -> URLRequest { request(url) }

    /// An authenticated GET (users/me, links/patients).
    public static func get(_ url: URL, access: String) -> URLRequest {
        var r = request(url)
        r.setValue("Bearer \(access)", forHTTPHeaderField: "Authorization")
        return r
    }

    /// The token endpoint's form POST (the code, a refresh, a revocation).
    public static func form(_ url: URL, _ fields: [String: String]) -> URLRequest {
        var r = request(url)
        r.httpMethod = "POST"
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        r.httpBody = Data(
            fields.sorted { $0.key < $1.key }.map { k, v in
                "\(k)=\(v.addingPercentEncoding(withAllowedCharacters: allowed) ?? "")"
            }
            .joined(separator: "&").utf8)
        r.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        return r
    }

    /// display/message: a JSON POST.
    public static func post(_ url: URL, json: [String: String], access: String) -> URLRequest {
        var r = get(url, access: access)
        r.httpMethod = "POST"
        r.httpBody = try? JSONSerialization.data(withJSONObject: json, options: [.sortedKeys])
        r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        return r
    }
}

/// HTTPS calls to CareLink (`URLSessionCareLinkHTTP`; tests use a fake that never touches the network, a dev run
/// one that sends them to `tools/carelink-probe/fake.py`).
public protocol CareLinkHTTP: Sendable {
    /// The status code, body and headers. Redirects are never followed: the 3xx itself comes back.
    func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String])
    /// The address the sign-in page is opened at (a dev run's fake serves Medtronic's page on this Mac).
    func page(_ url: URL) -> URL
}

extension CareLinkHTTP {
    public func page(_ url: URL) -> URL { url }
}

/// `CareLinkHTTP` over an ephemeral URLSession (no cookies, cache or stored credentials) that never follows a
/// redirect: one could carry a token to another host.
public final class URLSessionCareLinkHTTP: CareLinkHTTP {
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
