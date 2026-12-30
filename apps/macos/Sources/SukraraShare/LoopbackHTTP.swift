// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraCore

    // Debug builds only: the online sources against the made-up servers in tools/, on this computer's loopback (the Mac's
    // dev run and the iPhone's simulator). A release build has none of it.

    /// `text` as such a server's address: loopback http and nothing else.
    public func loopbackServer(_ text: String?) -> URL? {
        guard let url = text.flatMap(URL.init(string:)), url.scheme == "http",
            ["127.0.0.1", "localhost"].contains(url.host() ?? "")
        else { return nil }
        return url
    }

    /// LibreLinkUp's calls (https://api[-region].libreview.io) sent to the fake on this Mac's loopback instead.
    public struct LoopbackLibreLinkUpHTTP: LibreLinkUpHTTP {
        public let base: URL
        private let inner = URLSessionLibreLinkUpHTTP()

        public init(base: URL) { self.base = base }

        public func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
            var r = request
            if let url = r.url, var c = URLComponents(url: url, resolvingAgainstBaseURL: false) {
                c.scheme = base.scheme
                c.host = base.host()
                c.port = base.port
                r.url = c.url
            }
            return try await inner.send(r)
        }
    }

    /// Dexcom Share's calls (a host per region) sent to the fake on this Mac's loopback instead, each region under its own
    /// path there; a host that isn't one of the regions' is never asked.
    public struct LoopbackDexcomShareHTTP: DexcomShareHTTP {
        public let base: URL
        private let inner = URLSessionDexcomShareHTTP()

        public init(base: URL) { self.base = base }

        public func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
            guard let url = request.url, var c = URLComponents(url: url, resolvingAgainstBaseURL: false),
                let region = DexcomShare.Region.allCases.first(where: { $0.host == c.host })
            else { throw URLError(.badURL) }
            c.scheme = base.scheme
            c.host = base.host()
            c.port = base.port
            c.path = "/\(region.rawValue)" + c.path
            var r = request
            r.url = c.url
            return try await inner.send(r)
        }
    }

    /// CareLink's calls and its sign-in page (https://*.minimed.eu / .com) sent to the fake on this Mac's loopback
    /// instead: only the scheme, host and port change (the fake serves Medtronic's paths).
    public struct LoopbackCareLinkHTTP: CareLinkHTTP {
        public let base: URL
        private let inner = URLSessionCareLinkHTTP()

        public init(base: URL) { self.base = base }

        public func loopback(_ url: URL) -> URL {
            guard var c = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return url }
            c.scheme = base.scheme
            c.host = base.host()
            c.port = base.port
            return c.url ?? url
        }

        public func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
            var r = request
            if let url = r.url { r.url = loopback(url) }
            return try await inner.send(r)
        }

        public func page(_ url: URL) -> URL { loopback(url) }
    }

    /// EasyView's two calls sent to the fake on this Mac's loopback instead.
    public struct LoopbackEasyViewHTTP: EasyViewHTTP {
        public let base: URL
        private let session: URLSession

        public init(base: URL) {
            self.base = base
            let config = URLSessionConfiguration.ephemeral
            config.httpShouldSetCookies = false
            config.httpCookieStorage = nil
            session = URLSession(configuration: config)
        }

        public func send(_ request: URLRequest) async throws -> EasyViewAnswer {
            guard let url = request.url, var c = URLComponents(url: url, resolvingAgainstBaseURL: false),
                let host = c.host, EasyView.hosts.values.contains(host)
            else { throw URLError(.badURL) }
            c.scheme = base.scheme
            c.host = base.host()
            c.port = base.port
            var r = request
            r.url = c.url
            let (data, response) = try await session.data(for: r)
            let http = response as? HTTPURLResponse
            let cookie = http?.value(forHTTPHeaderField: "Set-Cookie")?.split(separator: ";").first.map(String.init)
            return EasyViewAnswer(
                status: http?.statusCode ?? 0, body: data, cookies: [cookie].compactMap { $0 },
                retryAfter: http?.value(forHTTPHeaderField: "Retry-After").flatMap(TimeInterval.init))
        }
    }
#endif
