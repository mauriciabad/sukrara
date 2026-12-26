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
    var careLink: any CareLinkHTTP
    var easyView: any EasyViewHTTP
    var relays: FollowerRuntime.RelayFactory
    /// The way to the phone of whoever is followed when it is near; nil = none, for what is made up.
    var nearby: FollowerRuntime.NearbyFactory?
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
            nightscout: URLSessionNightscoutHTTP(), careLink: URLSessionCareLinkHTTP(),
            easyView: URLSessionEasyViewHTTP(),
            relays: { relays, key in RelayPool(relays: relays, authKey: key, crypto: crypto) },
            nearby: ThisBluetooth.isThere
                ? { NearbyCentral(identity: $0, crypto: crypto, manner: .iPhone) } : nil)
    }

    /// `real`, or in a debug build the made-up servers in tools/ on this computer, asked for at the start:
    /// `-fakeServers 127.0.0.1` (LibreLinkUp 8766, CareLink 8767, EasyView 8768, Dexcom Share 8772, relay 7447; a Nightscout site is typed). It has files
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
            secrets: (any SecretStoring)? = nil, libreLinkUp: Int = 8766, dexcomShare: Int = 8772, careLink: Int = 8767,
            easyView: Int = 8768, relay: Int = 7447
        ) -> SourcePlaces? {
            guard let llu = loopbackServer("http://\(host):\(libreLinkUp)"),
                let dexcom = loopbackServer("http://\(host):\(dexcomShare)"),
                let care = loopbackServer("http://\(host):\(careLink)"),
                let easy = loopbackServer("http://\(host):\(easyView)")
            else { return nil }
            let crypto = NostrSDKCrypto()
            let socket = LoopbackRelay(url: URL(string: "ws://\(host):\(relay)")!)
            return SourcePlaces(
                paths: SukraraPaths(home: home),
                secrets: secrets ?? KeychainStore(service: "\(SukraraIDs.keychainService).fake-servers"),
                libreLinkUp: LoopbackLibreLinkUpHTTP(base: llu), libreViewStatus: nil,
                dexcomShare: LoopbackDexcomShareHTTP(base: dexcom), nightscout: URLSessionNightscoutHTTP(),
                careLink: LoopbackCareLinkHTTP(base: care), easyView: LoopbackEasyViewHTTP(base: easy),
                relays: { relays, key in
                    // one socket is enough: every relay is the same made-up one
                    RelayPool(relays: Array(relays.prefix(2)), authKey: key, crypto: crypto, factory: socket)
                }, isMadeUp: true, madeUpRelay: socket.url, allowsLoopback: true)
        }

        /// Every relay is the one on this computer.
        private struct LoopbackRelay: WebSocketFactory {
            let url: URL
            func connect(to _: URL) -> any WebSocket { RelayWebSocketFactory().connect(to: url) }
        }
    #endif
}
