// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The way from `SukraraMCP` (started by ChatGPT, Claude…) to the Sukrara that is open: one question and one answer over a
/// Unix socket in the App Group container. No port on any network: only this person's programs on this Mac reach the file,
/// only Sukrara's own get into the container without macOS asking, and Sukrara answers only whoever has a secret it gave.
public enum AssistantLink {
    /// The environment variable with the program's secret (not an argument: every user of the Mac sees those).
    public static let secretVariable = "SUKRARA_SECRET"
    /// Goes up when a question or an answer is written another way: an old `SukraraMCP` still running after an update.
    static let version = 1
    static let limit = 64 * 1024

    /// Where Sukrara listens; nil = macOS gives no container.
    public static func socket(group: String = SukraraIDs.appGroup) -> URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)?.appending(path: "ask")
    }

    public struct Call {
        public var secret: String
        public var action: String
        public var arguments: [String: Any]

        public init(secret: String, action: String, arguments: [String: Any]) {
            self.secret = secret
            self.action = action
            self.arguments = arguments
        }

        /// nil = not a question of this version.
        public init?(_ data: Data) {
            guard let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                o["v"] as? Int == version, let secret = o["secret"] as? String, let action = o["action"] as? String
            else { return nil }
            self.init(secret: secret, action: action, arguments: o["arguments"] as? [String: Any] ?? [:])
        }

        var data: Data? {
            try? JSONSerialization.data(withJSONObject: [
                "v": version, "secret": secret, "action": action, "arguments": arguments,
            ])
        }
    }

    /// Asks the Sukrara listening at `socket`; nil = nobody listens there.
    public static func ask(_ call: Call, at socket: URL, timeout: Int = 20) -> AssistantReply? {
        guard let question = call.data, let fd = open(socket, bind: false) else { return nil }
        defer { close(fd) }
        limit(fd, seconds: timeout)
        guard write(question, to: fd), shutdown(fd, SHUT_WR) == 0,
            let answer = read(from: fd, longest: .seconds(timeout)),
            let reply = try? JSONDecoder().decode(AssistantReply.self, from: answer)
        else { return .silent() }
        return reply
    }

    /// A socket bound to `url` (for this user only, nothing listens yet) or connected to it.
    static func open(_ url: URL, bind: Bool) -> Int32? {
        var address = sockaddr_un()
        address.sun_family = sa_family_t(AF_UNIX)
        let path = Array(url.path.utf8)
        guard path.count < MemoryLayout.size(ofValue: address.sun_path) else { return nil }
        withUnsafeMutableBytes(of: &address.sun_path) { $0.copyBytes(from: path) }
        let fd = Darwin.socket(AF_UNIX, SOCK_STREAM, 0)
        guard fd >= 0 else { return nil }
        var on: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &on, socklen_t(MemoryLayout<Int32>.size))
        _ = fcntl(fd, F_SETFD, FD_CLOEXEC)
        if bind { unlink(url.path) }  // left by a Sukrara that crashed
        let done = withUnsafePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                let size = socklen_t(MemoryLayout<sockaddr_un>.size)
                return bind ? Darwin.bind(fd, $0, size) : connect(fd, $0, size)
            }
        }
        guard done == 0, !bind || chmod(url.path, 0o600) == 0 else {
            close(fd)
            return nil
        }
        return fd
    }

    /// Whoever stops half way is left after `seconds`.
    static func limit(_ fd: Int32, seconds: Int) {
        var time = timeval(tv_sec: seconds, tv_usec: 0)
        for option in [SO_RCVTIMEO, SO_SNDTIMEO] {
            setsockopt(fd, SOL_SOCKET, option, &time, socklen_t(MemoryLayout<timeval>.size))
        }
    }

    /// Everything until the other side has said all: at most `limit` bytes, and not longer than `longest` drop by drop.
    static func read(from fd: Int32, longest: Duration = .seconds(1)) -> Data? {
        var all = Data()
        var buffer = [UInt8](repeating: 0, count: 4096)
        let start = ContinuousClock.now
        while start.duration(to: .now) < longest {
            let n = Darwin.read(fd, &buffer, buffer.count)
            if n == 0 { return all }
            if n < 0 && errno == EINTR { continue }
            guard n > 0, all.count + n <= limit else { return nil }
            all.append(contentsOf: buffer[..<n])
        }
        return nil
    }

    static func write(_ data: Data, to fd: Int32) -> Bool {
        var rest = data[...]
        while !rest.isEmpty {
            let n = rest.withUnsafeBytes { Darwin.write(fd, $0.baseAddress, $0.count) }
            if n < 0 && errno == EINTR { continue }
            guard n > 0 else { return false }
            rest = rest.dropFirst(n)
        }
        return true
    }
}

/// Sukrara's end: answers what arrives at the socket until it is stopped, one question at a time on a thread of its own: a
/// program that keeps it waiting keeps other programs waiting for a second, never the app, which is somebody's alarm.
public final class AssistantListener: @unchecked Sendable {
    private let socket: URL
    private let source: any DispatchSourceRead
    /// The file bound here: another copy of Sukrara may have put its own in its place since.
    private let file: ino_t

    /// nil = this Mac won't have it (no container, a home folder with too long a path).
    public init?(at socket: URL, answer: @escaping @Sendable (Data) async -> AssistantReply) {
        guard let fd = AssistantLink.open(socket, bind: true) else { return nil }
        guard listen(fd, 8) == 0 else {
            close(fd)
            return nil
        }
        self.socket = socket
        file = Self.file(at: socket)
        source = DispatchSource.makeReadSource(
            fileDescriptor: fd, queue: DispatchQueue(label: "assistants", qos: .userInitiated))
        source.setEventHandler {
            let client = accept(fd, nil, nil)
            guard client >= 0 else { return }
            Self.serve(client, answer)
            close(client)
        }
        source.setCancelHandler { close(fd) }
        source.resume()
    }

    public func stop() {
        guard !source.isCancelled else { return }
        source.cancel()
        if Self.file(at: socket) == file { unlink(socket.path) }
    }

    private static func file(at url: URL) -> ino_t {
        var info = stat()
        return lstat(url.path, &info) == 0 ? info.st_ino : 0
    }

    private static func serve(_ fd: Int32, _ answer: @escaping @Sendable (Data) async -> AssistantReply) {
        var user = uid_t.max, group = gid_t.max
        AssistantLink.limit(fd, seconds: 1)
        guard getpeereid(fd, &user, &group) == 0, user == getuid(), let question = AssistantLink.read(from: fd) else {
            return
        }
        let done = DispatchSemaphore(value: 0)
        let reply = Reply()
        Task {
            reply.data = try? JSONEncoder().encode(await answer(question))
            done.signal()
        }
        done.wait()
        if let data = reply.data { _ = AssistantLink.write(data, to: fd) }
    }

    /// Written before the signal, read after it.
    private final class Reply: @unchecked Sendable { var data: Data? }
}
