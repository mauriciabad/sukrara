// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// EasyView's two calls as the Medtrum pump source makes them (contracts/sources/medtrum/calls.json; Android's
/// `EasyView`): the follower login and the status. Pure: requests to build; `EasyViewPumpSource` does the I/O. https
/// only, to the server the person picked (`EasyView.hosts`).
public enum EasyViewApi {
    /// POST `/mobile/ajax/login` with the form.
    public static func login(server: String, user: String, password: String) -> URLRequest {
        var r = request(server: server, path: EasyView.loginPath, query: nil)
        r.httpMethod = "POST"
        r.httpBody = Data(
            EasyView.form(user: user.trimmingCharacters(in: .whitespacesAndNewlines), password: password).utf8)
        r.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        return r
    }

    /// GET `/mobile/ajax/monitor?flag=monitor_list` with the session's cookie.
    public static func status(server: String, cookie: String) -> URLRequest {
        var r = request(server: server, path: EasyView.statusPath, query: EasyView.statusQuery)
        r.setValue(cookie, forHTTPHeaderField: "Cookie")
        return r
    }

    static func request(server: String, path: String, query: String?) -> URLRequest {
        var c = URLComponents()
        c.scheme = "https"
        c.host = EasyView.host(server)
        c.path = path
        c.percentEncodedQuery = query
        var r = URLRequest(url: c.url!, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30)
        r.httpShouldHandleCookies = false
        r.setValue(EasyView.appTag, forHTTPHeaderField: "AppTag")
        r.setValue("application/json", forHTTPHeaderField: "Accept")
        return r
    }
}

/// One answer: its status, body, the `name=value` of each cookie it set, and a 429's Retry-After (seconds; none when it is
/// absurd: a sleep of more than fits ends the app).
public struct EasyViewAnswer: Sendable, Equatable {
    public var status: Int
    public var body: Data
    public var cookies: [String]
    public var retryAfter: TimeInterval?

    public init(status: Int, body: Data, cookies: [String] = [], retryAfter: TimeInterval? = nil) {
        self.status = status
        self.body = body
        self.cookies = cookies
        self.retryAfter = retryAfter.flatMap(AnswerNumber.sane)
    }
}

/// HTTPS calls to EasyView (`URLSessionEasyViewHTTP`; tests use a fake that never touches the network).
public protocol EasyViewHTTP: Sendable {
    /// Redirects are never followed: the 3xx itself comes back.
    func send(_ request: URLRequest) async throws -> EasyViewAnswer
}

/// `EasyViewHTTP` over an ephemeral URLSession (no shared cookies, cache or stored credentials: the source sends its
/// own Cookie) that never follows a redirect: one could carry the password or the cookie to another host. Only the two
/// EasyView hosts over https are asked.
public final class URLSessionEasyViewHTTP: EasyViewHTTP {
    private let session: URLSession

    public init() {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.waitsForConnectivity = false
        cfg.httpShouldSetCookies = false
        cfg.httpCookieAcceptPolicy = .never
        cfg.httpCookieStorage = nil
        session = URLSession(configuration: cfg, delegate: NoRedirects(), delegateQueue: nil)
    }

    deinit { session.invalidateAndCancel() }

    public func send(_ request: URLRequest) async throws -> EasyViewAnswer {
        guard let url = request.url, url.scheme == "https", let host = url.host(),
            EasyView.hosts.values.contains(host)
        else { throw URLError(.unsupportedURL) }
        let (data, response) = try await session.data(for: request)
        let http = response as? HTTPURLResponse
        var fields: [String: String] = [:]
        for (k, v) in http?.allHeaderFields ?? [:] { fields[String(describing: k)] = String(describing: v) }
        let cookies = HTTPCookie.cookies(withResponseHeaderFields: fields, for: url).map { "\($0.name)=\($0.value)" }
        let retry = http?.value(forHTTPHeaderField: "Retry-After").flatMap(TimeInterval.init)
        return EasyViewAnswer(status: http?.statusCode ?? 0, body: data, cookies: cookies, retryAfter: retry)
    }
}
