// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import RoundWhiteDiscKit

/// The certificate and key a Libre 3 wants to see from an app. They aren't Sukrara's, so they aren't in its code: the
/// iPhone gets them once from where LibreLoop, FLwatch and xDrip4iOS get them (a public, unchangeable file), takes only
/// the bytes with the known SHA-256, and keeps them. The request says nothing of the person or the sensor.
public struct AppCredential {
    public enum Failure: Error { case offline }

    static let sha256 = "ab18ce8bcb978526e102cc5e16440f06d2aee19426c26a15dd0013d66e9995ed"
    static let addresses = ["https://arweave.net/", "https://turbo-gateway.com/"]
        .map { URL(string: $0 + "qWbA3dXIHU2sU51oYtdYlouSfkCx-GczN2swLQb0upk")! }

    let file: URL
    let fetch: (URL) async throws -> Data
    let log: (String) -> Void
    /// A made-up sensor's own (tests, the simulator); nil = the real one, from the file.
    let known: AppIdentity?

    public init(folder: URL, log: @escaping (String) -> Void) {
        self.init(folder: folder, fetch: Self.get, log: log, known: nil)
    }

    init(
        folder: URL, fetch: @escaping (URL) async throws -> Data = AppCredential.get, log: @escaping (String) -> Void,
        known: AppIdentity? = nil
    ) {
        file = folder.appending(path: "app-credential.xz")
        self.fetch = fetch
        self.log = log
        self.known = known
    }

    private static func get(_ url: URL) async throws -> Data {
        let session = URLSession(configuration: .ephemeral)
        defer { session.finishTasksAndInvalidate() }
        let request = URLRequest(url: url, timeoutInterval: 20)
        let (data, answer) = try await session.data(for: request)
        guard (answer as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return data
    }

    /// Without the network: nil until it was fetched once.
    func saved() -> AppIdentity? { known ?? (try? Data(contentsOf: file)).flatMap(Self.read) }

    func load() async throws -> AppIdentity {
        if let saved = saved() { return saved }
        for url in Self.addresses {
            do {
                let data = try await fetch(url)
                guard let credential = Self.read(data) else {
                    log("app credential: other bytes than expected from \(url.host() ?? "")")
                    continue
                }
                try? FileManager.default.createDirectory(
                    at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
                // read again in the background with the phone locked
                #if os(iOS)
                    try data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
                #else
                    try data.write(to: file, options: .atomic)
                #endif
                log("app credential: fetched from \(url.host() ?? "")")
                return credential
            } catch {
                log("app credential: \(url.host() ?? "") failed, \(error.short)")
            }
        }
        throw Failure.offline
    }

    static func read(_ data: Data) -> AppIdentity? {
        guard let json = try? (data as NSData).decompressed(using: .lzma) as Data,
            SHA256.hash(data: json).map({ String(format: "%02x", $0) }).joined() == sha256
        else { return nil }
        return parse(json)
    }

    static func parse(_ json: Data) -> AppIdentity? {
        struct File: Decodable {
            struct Entry: Decodable {
                let label: String
                let privateKeyHex: String
                let certificateHex: String
            }
            let identities: [Entry]
        }
        guard let entry = try? JSONDecoder().decode(File.self, from: json).identities.first,
            let key = Data(hex: entry.privateKeyHex), let certificate = Data(hex: entry.certificateHex)
        else { return nil }
        return try? AppIdentity(
            label: entry.label, privateKey: .init(rawRepresentation: key), certificate: PhoneCert(raw: certificate))
    }
}

extension Data {
    init?(hex: String) {
        guard hex.count.isMultiple(of: 2) else { return nil }
        var bytes: [UInt8] = []
        var rest = hex[...]
        while !rest.isEmpty {
            guard let byte = UInt8(rest.prefix(2), radix: 16) else { return nil }
            bytes.append(byte)
            rest = rest.dropFirst(2)
        }
        self.init(bytes)
    }
}
