// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG && targetEnvironment(simulator)
    import Foundation
    import SukraraSensor

    /// libre3sim (https://github.com/LoopKit/libre3sim) on this Mac: a made-up sensor with keys of its own, which only a
    /// debug build in the simulator trusts. `LIBRE3SIM_URL` in the environment turns it on.
    nonisolated enum SimulatedSensor {
        private static let address = ProcessInfo.processInfo.environment["LIBRE3SIM_URL"].flatMap { URL(string: $0) }

        static var isThere: Bool { address != nil }

        /// Its maker's keys, asked for at launch as the real ones are read from the disk.
        @MainActor static var maker: SimulatedMaker? {
            guard let address,
                let credential = try? Data(contentsOf: address.appending(path: "app-credentials")),
                let key = try? Data(contentsOf: address.appending(path: "patch-signing-key"))
            else { return nil }
            return SimulatedMaker(credential: credential, signingKey: key)
        }

        /// The scan: its answers come over HTTP.
        static func command(_ code: UInt8, _ parameters: Data) async throws -> Data {
            struct Reply: Decodable { let response: String? }
            guard let address else { throw URLError(.badURL) }
            var request = URLRequest(url: address.appending(path: "nfc"))
            request.httpMethod = "POST"
            request.httpBody = try JSONSerialization.data(withJSONObject: [
                "code": Int(code), "parameters": parameters.map { String(format: "%02x", $0) }.joined(),
            ])
            let (data, _) = try await URLSession.shared.data(for: request)
            var hex = (try JSONDecoder().decode(Reply.self, from: data).response ?? "")[...]
            var bytes = Data()
            while let byte = UInt8(hex.prefix(2), radix: 16) {
                bytes.append(byte)
                hex = hex.dropFirst(2)
            }
            return bytes
        }
    }
#endif
