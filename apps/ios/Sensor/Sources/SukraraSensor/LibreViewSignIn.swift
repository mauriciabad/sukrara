// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// The LibreView account's id, which tells whose sensor it is (Android `LibreViewAccount`). Through LibreLinkUp's
/// sign-in: it says the same id as the Libre app's and makes this phone nothing in the account. The email and the
/// password live only as long as the request.
public struct LibreViewSignIn {
    public enum Failure: Error, Equatable {
        case wrongPassword
        /// New terms wait in the LibreLinkUp or LibreView app.
        case terms
        case tooManyTries
        case maintenance
        case offline
        case other
    }

    private let http: any LibreLinkUpHTTP
    private let log: (String) -> Void

    public init(http: any LibreLinkUpHTTP = URLSessionLibreLinkUpHTTP(), log: @escaping (String) -> Void) {
        self.http = http
        self.log = log
    }

    public func signIn(email: String, password: String) async -> Result<String, Failure> {
        var region: String?
        var version = LibreLinkUp.version
        var raised = false
        for _ in 0..<4 {
            let answer: LluLogin
            do {
                let (status, body, _) = try await http.send(
                    LibreLinkUpApi.login(email: email, password: password, region: region, version: version))
                answer = LibreLinkUp.parseLogin(code: status, body: body)
            } catch {
                log("LibreView: no answer, \(error.short)")
                return .failure(error is URLError ? .offline : .other)
            }
            // its own words are left out: what the server says may name the account
            switch answer {
            case .account(let id, _, _):
                log("LibreView: signed in" + (region.map { ", region \($0)" } ?? ""))
                return .success(id)
            case .redirect(let to):
                log("LibreView: the account is in region \(to)")
                region = to
            case .version(let minimum):
                guard !raised else { return .failure(.other) }
                log("LibreView: wants version \(minimum)")
                raised = true
                version = minimum
            case .badCredentials:
                log("LibreView: wrong email or password")
                return .failure(.wrongPassword)
            case .terms:
                log("LibreView: terms to accept")
                return .failure(.terms)
            case .rateLimited:
                log("LibreView: too many tries")
                return .failure(.tooManyTries)
            case .maintenance:
                log("LibreView: down for maintenance")
                return .failure(.maintenance)
            case .retired:
                log("LibreView: this sign-in is gone")
                return .failure(.other)
            case .failed:
                log("LibreView: an answer that can't be used")
                return .failure(.other)
            }
        }
        log("LibreView: sent on from region to region")
        return .failure(.other)
    }
}
