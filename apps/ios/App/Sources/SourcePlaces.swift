// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// Where the sources keep things and whom they call. `real` is the only one of a release build.
struct SourcePlaces {
    var paths: SukraraPaths
    var secrets: any SecretStoring
    var libreLinkUp: any LibreLinkUpHTTP
    /// Abbott's status page; nil = not asked.
    var libreViewStatus: (any LibreLinkUpHTTP)?
    var dexcomShare: any DexcomShareHTTP
    var nightscout: any NightscoutHTTP
    /// Juggluco on the network this iPhone is on.
    var lan: any LanHTTP = URLSessionLanHTTP()
    var lanInterfaces: @Sendable () -> [LanInterface] = LanInterface.current
    var relays: FollowerRuntime.RelayFactory
    /// Whether the glucose is made up: the screens then say so.
    var isMadeUp = false
    /// Where one's own glucose goes out when it is made up: a relay on this computer; nil = nowhere.
    var madeUpRelay: URL?
    /// Plain http to this device itself: only for a made-up site.
    var allowsLoopback = false

    static var real: SourcePlaces {
        let crypto = NostrSDKCrypto()
        return SourcePlaces(
            paths: .user, secrets: KeychainStore(), libreLinkUp: URLSessionLibreLinkUpHTTP(),
            libreViewStatus: URLSessionLibreLinkUpHTTP(), dexcomShare: URLSessionDexcomShareHTTP(),
            nightscout: URLSessionNightscoutHTTP(),
            relays: { relays, key in RelayPool(relays: relays, authKey: key, crypto: crypto) })
    }

    /// `real`, or in a debug build the made-up servers in tools/ on this computer, asked for at the start:
    /// `-fakeServers 127.0.0.1` (LibreLinkUp 8766, Dexcom Share 8772, Juggluco 8768, relay 7447; a Nightscout site is typed). It has files
    /// and secrets of its own, so nothing made up ever meets a real person's.
    static var atLaunch: SourcePlaces {
        #if DEBUG
            if let host = UserDefaults.standard.string(forKey: "fakeServers"), let fake = fake(host: host) {
                return fake
            }
        #endif
        return real
    }

    #if DEBUG
        static func fake(
            host: String, home: URL = .homeDirectory.appending(path: "tmp/fake-servers", directoryHint: .isDirectory),
            secrets: (any SecretStoring)? = nil, libreLinkUp: Int = 8766, dexcomShare: Int = 8772, relay: Int = 7447,
            juggluco: Int = 8768
        ) -> SourcePlaces? {
            guard let llu = loopbackServer("http://\(host):\(libreLinkUp)"),
                let dexcom = loopbackServer("http://\(host):\(dexcomShare)")
            else { return nil }
            let crypto = NostrSDKCrypto()
            let socket = LoopbackRelay(url: URL(string: "ws://\(host):\(relay)")!)
            return SourcePlaces(
                paths: SukraraPaths(home: home),
                secrets: secrets ?? KeychainStore(service: "\(SukraraIDs.keychainService).fake-servers"),
                libreLinkUp: LoopbackLibreLinkUpHTTP(base: llu), libreViewStatus: nil,
                dexcomShare: LoopbackDexcomShareHTTP(base: dexcom), nightscout: URLSessionNightscoutHTTP(),
                lan: LoopbackLanHTTP(port: juggluco), lanInterfaces: LoopbackLanHTTP.interfaces,
                relays: { relays, key in
                    // one socket is enough: every relay is the same made-up one
                    RelayPool(relays: Array(relays.prefix(2)), authKey: key, crypto: crypto, factory: socket)
                }, isMadeUp: true, madeUpRelay: socket.url, allowsLoopback: true)
        }

        /// The made-up phones of tools/juggluco-fake at addresses of a made-up home network, its first at 192.168.1.23.
        nonisolated struct LoopbackLanHTTP: LanHTTP {
            static let addresses = ["192.168.1.23", "192.168.1.77", "192.168.1.50"]
            let port: Int
            private let http = URLSessionLanHTTP()

            init(port: Int) { self.port = port }

            @Sendable static func interfaces() -> [LanInterface] {
                [LanInterface(address: LanAddress("192.168.1.10")!, netmask: LanAddress("255.255.255.0")!)]
            }

            private func here(_ url: URL) throws -> URL {
                guard let phone = Self.addresses.firstIndex(of: url.host() ?? ""),
                    var parts = URLComponents(url: url, resolvingAgainstBaseURL: false)
                else { throw URLError(.cannotConnectToHost) }
                (parts.host, parts.port) = ("127.0.0.1", port + phone)
                guard let here = parts.url else { throw URLError(.badURL) }
                return here
            }

            func get(_ url: URL, headers: [String: String], timeout: TimeInterval) async throws -> (
                status: Int, body: Data
            ) { try await http.get(here(url), headers: headers, timeout: timeout) }

            func lines(_ url: URL, headers: [String: String]) async throws -> (
                status: Int, lines: AsyncThrowingStream<String, any Error>
            ) { try await http.lines(here(url), headers: headers) }
        }

        /// Every relay is the one on this computer.
        private struct LoopbackRelay: WebSocketFactory {
            let url: URL
            func connect(to _: URL) -> any WebSocket { RelayWebSocketFactory().connect(to: url) }
        }
    #endif
}
