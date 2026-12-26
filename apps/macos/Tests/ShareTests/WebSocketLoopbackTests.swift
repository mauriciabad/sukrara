// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Network
import Synchronization
import Testing

@testable import SukraraShare

/// The production WebSocket factory against a relay on this Mac's loopback (127.0.0.1, plain ws://): never a real
/// relay. #263: a relay that answers and then closes, met every 2 s for a day and a half, left 62,134 sockets in
/// memory (4.7 GB): every `URLSessionWebSocketTask` stayed alive after it ended, with its connection and TLS chain.
@Suite(.serialized, .endsInTime)
struct WebSocketLoopbackTests {
    let factory = RelayWebSocketFactory()

    @Test func noSocketOutlivesItsConnection() async throws {
        let relay = try await LoopbackRelay.start(.answerThenClose)
        defer { relay.stop() }
        var connections: [Weak] = []
        for _ in 0..<20 {
            let socket = factory.connect(to: relay.url)
            connections.append(Weak(try #require(Self.connection(of: socket))))
            // URLSession may report the relay's close before the NOTICE it sent just before (about 1 run in 3 locally,
            // once on CI): this test is about memory, so the NOTICE may or may not arrive; the end always does.
            if let first = try? await socket.receive() { #expect(first == "[\"NOTICE\",\"bye\"]") }
            await #expect(throws: (any Error).self) { try await socket.receive() }
            socket.cancel()
        }
        let ended = connections
        #expect(await eventually { ended.allSatisfy { $0.object == nil } }, "sockets still in memory after they ended")
    }

    @Test func aSendBeforeTheSocketOpensGoesOutOnceItDoes() async throws {
        let relay = try await LoopbackRelay.start(.echo)
        defer { relay.stop() }
        let socket = factory.connect(to: relay.url)
        defer { socket.cancel() }
        try await socket.send("[\"REQ\",\"live\",{}]")
        #expect(try await socket.receive() == "[\"REQ\",\"live\",{}]")
    }

    /// The relay's own time comes with its answer as the socket opens (a web server's `Date`): by it a follower's clock that is right is
    /// known to be, whatever the wearer's phone says (#396).
    @Test func aRelaySaysWhatTimeItIs() async throws {
        for date in ["Sat, 26 Dec 2026 11:53:47 GMT", nil] {
            let relay = try await LoopbackRelay.start(.echo, date: date)
            defer { relay.stop() }
            let socket = factory.connect(to: relay.url)
            defer { socket.cancel() }
            try await socket.send("hi")
            _ = try await socket.receive()
            let served = socket.served?.timeIntervalSince1970
            // the time goes on since then
            if date != nil {
                #expect((1_798_286_027...1_798_286_057).contains(served ?? 0))
            } else {
                #expect(served == nil)
            }
        }
    }

    @Test func aPingIsAnswered() async throws {
        let relay = try await LoopbackRelay.start(.echo)
        defer { relay.stop() }
        let socket = factory.connect(to: relay.url)
        defer { socket.cancel() }
        try await socket.send("hi")
        _ = try await socket.receive()
        // Someone goes on receiving, as `RelayPool` always does: Network.framework may read a pong only for a receive,
        // so without one this waited forever now and then, every thread idle, and with it the whole run (#306).
        let receiving = Task { while true { _ = try await socket.receive() } }
        defer { receiving.cancel() }
        try await socket.ping()
    }

    @Test func cancelEndsAWaitingReceive() async throws {
        let relay = try await LoopbackRelay.start(.echo)
        defer { relay.stop() }
        let socket = factory.connect(to: relay.url)
        let receive = Task { try await socket.receive() }
        try await Task.sleep(for: .milliseconds(200))
        socket.cancel()
        await #expect(throws: (any Error).self) { try await receive.value }
    }

    @Test func aRelayThatRefusesTheConnectionFailsAtOnce() async throws {
        let relay = try await LoopbackRelay.start(.echo)
        let url = relay.url
        relay.stop()
        try await Task.sleep(for: .milliseconds(100))
        let socket = factory.connect(to: url)
        defer { socket.cancel() }
        let failed = Mutex(false)
        let receive = Task {
            _ = try? await socket.receive()
            failed.withLock { $0 = true }
        }
        #expect(await eventually { failed.withLock { $0 } }, "a refused connection must end, not wait")
        receive.cancel()
    }

    /// The object that holds the socket's connection.
    static func connection(of socket: any SukraraShare.WebSocket) -> AnyObject? {
        (socket as? RelayWebSocket)?.connection
    }
}

private final class Weak: @unchecked Sendable {
    weak var object: AnyObject?
    init(_ object: AnyObject) { self.object = object }
}

/// A WebSocket relay on 127.0.0.1 (Network.framework's server side).
final class LoopbackRelay: Sendable {
    enum Behaviour: Sendable {
        /// Sends one NOTICE and closes the connection (what nostr.mom did to the Mac every 2 s).
        case answerThenClose
        /// Sends back every text message.
        case echo
    }

    let url: URL
    private let listener: NWListener
    private let queue: DispatchQueue

    private init(url: URL, listener: NWListener, queue: DispatchQueue) {
        self.url = url
        self.listener = listener
        self.queue = queue
    }

    /// `date`: the `Date` of its answer.
    static func start(_ behaviour: Behaviour, date: String? = nil) async throws -> LoopbackRelay {
        let parameters = NWParameters.tcp
        parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
        let options = NWProtocolWebSocket.Options()
        options.autoReplyPing = true
        let queue = DispatchQueue(label: "loopback-relay")
        if let date {
            options.setClientRequestHandler(queue) { _, _ in
                .init(status: .accept, subprotocol: nil, additionalHeaders: [(name: "Date", value: date)])
            }
        }
        parameters.defaultProtocolStack.applicationProtocols.insert(options, at: 0)
        let listener = try NWListener(using: parameters)
        listener.newConnectionHandler = { connection in
            connection.start(queue: queue)
            switch behaviour {
            case .answerThenClose:
                send("[\"NOTICE\",\"bye\"]", on: connection) { connection.cancel() }
            case .echo:
                echo(connection)
            }
        }
        let port = try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<UInt16, any Error>) in
            let once = ResumeOnce<UInt16, any Error>()
            once.start(continuation)
            listener.stateUpdateHandler = { state in
                switch state {
                case .ready: once.resume(with: .success(listener.port?.rawValue ?? 0))
                case .failed(let error): once.resume(with: .failure(error))
                default: break
                }
            }
            listener.start(queue: queue)
        }
        return LoopbackRelay(url: URL(string: "ws://127.0.0.1:\(port)")!, listener: listener, queue: queue)
    }

    func stop() { listener.cancel() }

    private static func send(_ text: String, on connection: NWConnection, then: @escaping @Sendable () -> Void) {
        let context = NWConnection.ContentContext(
            identifier: "text", metadata: [NWProtocolWebSocket.Metadata(opcode: .text)])
        connection.send(
            content: Data(text.utf8), contentContext: context, isComplete: true,
            completion: .contentProcessed { _ in then() })
    }

    /// Sends back each text message. A ping is answered by `autoReplyPing`, which also hands it to this receive: the
    /// relay goes on listening. (It used to close on anything but text: when that close beat the automatic pong, the
    /// ping went unanswered and failed after 60 s with ECONNABORTED, "Software caused connection abort": #300.)
    private static func echo(_ connection: NWConnection) {
        connection.receiveMessage { content, context, _, error in
            guard error == nil,
                let metadata = context?.protocolMetadata(definition: NWProtocolWebSocket.definition)
                    as? NWProtocolWebSocket.Metadata
            else { return connection.cancel() }
            switch metadata.opcode {
            case .text:
                send(String(decoding: content ?? Data(), as: UTF8.self), on: connection) { echo(connection) }
            case .ping, .pong:
                echo(connection)
            default:
                connection.cancel()
            }
        }
    }
}
