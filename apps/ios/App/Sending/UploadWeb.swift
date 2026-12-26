// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The uploads' way out, over iOS's network: no redirect is followed, so no token is carried to another host; no cookie is kept and
/// nothing is cached. An ordinary session: an app that its sensor woke may use it, and what iOS cuts short is tried again.
nonisolated final class UploadWeb: NSObject, URLSessionTaskDelegate, Sendable {
    /// Why no answer came.
    enum Failure: Error, Equatable { case noInternet, notFound, cantConnect, timedOut, secure, untrusted, other }

    private let place: LibreViewPlace
    private let session: URLSession

    /// `version`: Sukrara's. `seconds` without a byte, or twice as long in all, are too long: iOS gives a woken app some 30.
    init(_ place: LibreViewPlace, version: String, seconds: TimeInterval = 10) {
        self.place = place
        let how = URLSessionConfiguration.ephemeral
        how.timeoutIntervalForRequest = seconds
        how.timeoutIntervalForResource = 2 * seconds
        how.waitsForConnectivity = false
        how.httpCookieStorage = nil
        how.httpShouldSetCookies = false
        how.urlCache = nil
        how.urlCredentialStorage = nil
        how.requestCachePolicy = .reloadIgnoringLocalCacheData
        how.httpAdditionalHeaders = ["User-Agent": "Sukrara/\(version)"]
        session = URLSession(configuration: how)
    }

    /// `headers`: their names in lower case.
    typealias Said = (code: Int, body: String, headers: [String: String])

    func ask(_ method: String, _ url: String, headers: [String: String], body: String?) async -> Result<Said, Failure> {
        guard let url = Self.url(url), place.allows(url) else { return .failure(.other) }
        var request = URLRequest(url: url)
        request.httpMethod = method
        headers.forEach { request.setValue($0.value, forHTTPHeaderField: $0.key) }
        if let body {
            request.httpBody = Data(body.utf8)
            if !body.isEmpty, headers.keys.allSatisfy({ $0.lowercased() != "content-type" }) {
                request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
            }
        }
        do {
            let (data, answer) = try await session.data(for: request, delegate: self)
            guard let answer = answer as? HTTPURLResponse else { return .failure(.other) }
            var said: [String: String] = [:]
            for case (let name as String, let value as String) in answer.allHeaderFields {
                said[name.lowercased()] = value
            }
            return .success((answer.statusCode, String(decoding: data, as: UTF8.self), said))
        } catch {
            return .failure(Self.failure(error))
        }
    }

    /// Android's clients write what is asked half encoded: `find[created_at][$gte]=…T00%3A00…`. `URL(string:)` would encode all of such a
    /// one, its `%3A` once more too, and a site would look for a date that isn't one.
    static func url(_ text: String) -> URL? {
        let parts = text.split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false)
        guard parts.count == 2 else { return URL(string: text) }
        let allowed = CharacterSet.urlQueryAllowed.union(["%"])
        return parts[1].addingPercentEncoding(withAllowedCharacters: allowed).flatMap {
            URL(string: parts[0] + "?" + $0)
        }
    }

    func urlSession(
        _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
    ) { completionHandler(nil) }

    static func failure(_ error: any Error) -> Failure {
        guard let error = error as? URLError else { return .other }
        return switch error.code {
        case .notConnectedToInternet, .networkConnectionLost, .dataNotAllowed, .internationalRoamingOff, .callIsActive:
            .noInternet
        case .cannotFindHost, .dnsLookupFailed: .notFound
        case .cannotConnectToHost: .cantConnect
        case .timedOut: .timedOut
        case .serverCertificateUntrusted, .serverCertificateHasBadDate, .serverCertificateHasUnknownRoot,
            .serverCertificateNotYetValid:
            .untrusted
        case .secureConnectionFailed, .clientCertificateRejected, .clientCertificateRequired,
            .appTransportSecurityRequiresSecureConnection:
            .secure
        default: .other
        }
    }
}
