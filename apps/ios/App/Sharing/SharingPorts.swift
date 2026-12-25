// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import class Network.NWPathMonitor
    import SukraraCore
    import SukraraKotlin
    import SukraraShare
    import Synchronization

    // What Android's engine asks of iOS (Ports.kt): NostrSDK, the sockets, the keychain, a file and the log. All of it is
    // called from the engine's own threads.

    /// The log of one history, as the hub keeps it. Sharing never writes it by itself: it hands over what a follower added.
    nonisolated protocol SharedLog: AnyObject, Sendable {
        /// Changed since then, deleted ones too. Of that history alone, and none of one that isn't this iPhone's own.
        func changed(in history: String, since: Date) async -> [SharedEntry]
        func find(_ id: String, in history: String) async -> SharedEntry?
        /// true once it is on the disk; false if what is there is newer, or the disk refused.
        func store(_ entry: SharedEntry, in history: String) async -> Bool
    }

    /// An entry and the followers who wrote it first and last (nil = you): the log keeps both.
    nonisolated struct SharedEntry: Equatable, Sendable {
        var treatment: Treatment
        var creator: String?
        var author: String?
    }

    nonisolated final class SharingCrypto: NSObject, SukraraKotlin.Crypto {
        private let sdk = NostrSDKCrypto()

        func generate() -> String { sdk.generateSecret().hex }

        func publicKey(secret: String) -> String? { with(secret) { try sdk.publicKey(of: $0) } }

        func sign(secret: String, kind: Int32, content: String, tags: [[String]], createdAt: Int64) -> String? {
            with(secret) {
                try sdk.sign(kind: UInt16(kind), content: content, tags: tags, createdAt: Int(createdAt), with: $0)
                    .json()
            }
        }

        func verify(event: String) -> Bool { Self.event(event).map(sdk.verify) ?? false }

        func encrypt(secret: String, to: String, text: String) -> String? {
            with(secret) { try sdk.nip44Encrypt(text, from: $0, to: to) }
        }

        func decrypt(secret: String, from: String, text: String) -> String? {
            with(secret) { try sdk.nip44Decrypt(text, with: $0, from: from) }
        }

        func giftWrap(secret: String, to: String, kind: Int32, content: String, createdAt: Int64, expiration: Int64)
            -> String?
        {
            with(secret) {
                try sdk.giftWrap(
                    kind: UInt16(kind), content: content, from: $0, to: to, createdAt: Int(createdAt),
                    expiration: Int(expiration)
                ).json()
            }
        }

        func unwrap(secret: String, wrap: String) -> Opened? {
            guard let wrap = Self.event(wrap) else { return nil }
            return with(secret) {
                let r = try sdk.unwrap(wrap, with: $0)
                return Opened(sender: r.sender, kind: Int32(r.kind), content: r.content, createdAt: Int64(r.createdAt))
            }
        }

        func nsec(secret: String) -> String? { with(secret) { try sdk.nsecEncode($0) } }

        func secret(nsec: String) -> String? { (try? sdk.nsecDecode(nsec))?.hex }

        private func with<T>(_ secret: String, _ work: (SecretKeyHex) throws -> T) -> T? {
            guard let key = SecretKeyHex(secret) else { return nil }
            return try? work(key)
        }

        private static func event(_ json: String) -> SignedEvent? {
            try? JSONDecoder().decode(SignedEvent.self, from: Data(json.utf8))
        }
    }

    nonisolated final class SharingSockets: NSObject, SukraraKotlin.Sockets {
        private let factory: any WebSocketFactory

        init(_ factory: any WebSocketFactory = RelayWebSocketFactory()) { self.factory = factory }

        func open(url: String, events: SocketEvents) -> any OpenSocket {
            SharingSocket(factory.connect(to: URL(string: url)!), events)
        }
    }

    /// One socket: what is sent goes out in order, and its end is told once. A pong that doesn't come within a minute is an end.
    nonisolated final class SharingSocket: NSObject, OpenSocket, @unchecked Sendable {
        private let socket: any WebSocket
        private let events: SocketEvents
        private let outbox: AsyncStream<String>.Continuation
        private let isOpen = Mutex(true)
        private let answered = Mutex(true)

        init(_ socket: any WebSocket, _ events: SocketEvents) {
            self.socket = socket
            self.events = events
            nonisolated(unsafe) let events = events
            let (texts, outbox) = AsyncStream.makeStream(of: String.self)
            self.outbox = outbox
            super.init()
            Task { [weak self] in
                for await text in texts {
                    do { try await socket.send(text) } catch { self?.end(error) }
                }
            }
            Task { [weak self] in
                do { while true { events.message(text: try await socket.receive()) } } catch { self?.end(error) }
            }
            Task { [weak self] in
                while true {
                    try? await Task.sleep(for: .seconds(60))
                    guard let self, self.isOpen.withLock({ $0 }) else { return }
                    guard
                        self.answered.withLock({ was in
                            defer { was = false }; return was
                        })
                    else { return self.end(NoPong()) }
                    Task { [weak self] in
                        if (try? await socket.ping()) != nil { self?.answered.withLock { $0 = true } }
                    }
                }
            }
        }

        private struct NoPong: Error {}
        private struct Cancelled: Error {}

        func send(text: String) -> Bool {
            guard isOpen.withLock({ $0 }) else { return false }
            if case .enqueued = outbox.yield(text) { return true }
            return false
        }

        func cancel() { end(Cancelled()) }

        private func end(_ error: any Error) {
            guard
                isOpen.withLock({ was in
                    defer { was = false }; return was
                })
            else { return }
            outbox.finish()
            socket.cancel()
            events.closed(reason: "\(type(of: error))")
        }
    }

    /// The identity and the followers in the keychain, for this iPhone alone and readable while it is locked.
    nonisolated final class SharingSecrets: NSObject, SukraraKotlin.Secrets {
        private let store: any SecretStoring

        init(_ store: any SecretStoring) { self.store = store }

        func read(name: String) -> Secret {
            do {
                guard let data = try store.read(account: name) else {
                    return Secret(text: nil, locked: false, damaged: false)
                }
                guard let text = String(data: data, encoding: .utf8) else {
                    return Secret(text: nil, locked: false, damaged: true)
                }
                return Secret(text: text, locked: false, damaged: false)
            } catch {
                // iOS answers so until the first unlock after a start; it is never taken for "none"
                return Secret(text: nil, locked: true, damaged: false)
            }
        }

        func write(name: String, text: String) -> Bool {
            (try? store.write(Data(text.utf8), account: name)) != nil
        }
    }

    /// The messages handled already, in a file. Older ones than any relay keeps are forgotten.
    nonisolated final class SharingHandled: NSObject, SukraraKotlin.Handled {
        private let file: URL
        private let ids: Mutex<[String: Int64]>

        init(file: URL) {
            self.file = file
            let kept = try? JSONDecoder().decode([String: Int64].self, from: Data(contentsOf: file))
            ids = Mutex(kept ?? [:])
        }

        func has(id: String) -> Bool { ids.withLock { $0[id] != nil } }

        func add(id: String, at: Int64) {
            ids.withLock { all in
                all = all.filter { $0.value > at - 120 * 86400 }
                all[id] = at
                // a file that can't be written costs a second look at these messages, no more
                try? JSONEncoder().encode(all).write(to: file, options: .atomic)
            }
        }
    }

    nonisolated final class SharingNetwork: NSObject, SukraraKotlin.Network {
        func watch(back: @escaping () -> Void) -> () -> Void {
            let monitor = NWPathMonitor()
            nonisolated(unsafe) let back = back
            let isFirst = Mutex(true)
            monitor.pathUpdateHandler = { path in
                let first = isFirst.withLock { was in
                    defer { was = false }; return was
                }
                if !first, path.status == .satisfied { back() }
            }
            monitor.start(queue: .global(qos: .utility))
            return { monitor.cancel() }
        }
    }

    nonisolated final class SharingLog: NSObject, SukraraKotlin.EntryLog {
        private let log: any SharedLog

        init(_ log: any SharedLog) { self.log = log }

        func changed(history: String, since: Int64, answer: @escaping ([Entry]) -> Void) {
            nonisolated(unsafe) let answer = answer
            Task { [log] in
                answer(
                    await log.changed(in: history, since: Date(timeIntervalSince1970: Double(since) / 1000)).map(
                        Self.entry))
            }
        }

        func find(history: String, id: String, answer: @escaping (Entry?) -> Void) {
            nonisolated(unsafe) let answer = answer
            Task { [log] in answer(await log.find(id, in: history).map(Self.entry)) }
        }

        func store(history: String, entry: Entry, answer: @escaping (KotlinBoolean) -> Void) {
            nonisolated(unsafe) let answer = answer
            let entry = Self.shared(entry)
            Task { [log] in
                var kept = false
                if let entry { kept = await log.store(entry, in: history) }
                answer(KotlinBoolean(bool: kept))
            }
        }

        static func entry(_ e: SharedEntry) -> Entry {
            let body = FollowerRuntime.payload(e.treatment).wireObject()
            let json =
                (try? JSONSerialization.data(withJSONObject: body, options: [.sortedKeys, .withoutEscapingSlashes]))
                ?? Data()
            return Entry(json: String(decoding: json, as: UTF8.self), creator: e.creator, author: e.author)
        }

        private static func shared(_ e: Entry) -> SharedEntry? {
            guard let p = try? TreatmentPayload.decode(e.json), let t = FollowerRuntime.treatment(p) else { return nil }
            return SharedEntry(treatment: t, creator: e.creator, author: e.author)
        }
    }
#endif
