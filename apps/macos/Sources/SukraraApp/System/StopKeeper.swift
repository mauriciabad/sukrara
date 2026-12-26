// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Darwin
import Foundation
import Observation
import SukraraCore
import SukraraCrash
import os

/// Brings Sukrara back when it stops by its own fault (#321, docs/FEATURES.md "When Sukrara for Mac stops"): keeps
/// what stopped it, starts the helper that outlives it (`SukraraRestart`, which decides by `RestartRule`), and knows
/// what the panel says afterwards. Made only by a launch whose plan allows `Service.restart`: never by a test, a
/// snapshot or a dev build.
@Observable
final class StopKeeper {
    @ObservationIgnored private let files: StopFiles
    @ObservationIgnored private let log = Logger(subsystem: SukraraIDs.appBundleID, category: "restart")
    private var news: StopNews?
    @ObservationIgnored private let app: URL
    @ObservationIgnored private let bundleID: String
    @ObservationIgnored private let words: RestartOrder.Words
    @ObservationIgnored private var inARow = 0
    @ObservationIgnored private var first: Date?
    /// The helper's standard input: the byte that says Sukrara is quitting.
    @ObservationIgnored private var toHelper: Int32 = -1
    @ObservationIgnored private var helperEnded: (any DispatchSourceProcess)?
    @ObservationIgnored private var quitting = false

    static let helper = "Contents/Helpers/SukraraRestart"
    /// A helper that ended while Sukrara runs is started again, never faster than this.
    static let helperAgain: TimeInterval = 60

    init(directory: URL, app: URL, bundleID: String, words: RestartOrder.Words) {
        files = StopFiles(directory: directory)
        self.app = app
        self.bundleID = bundleID
        self.words = words
    }

    /// First thing in a launch, so that whatever fails after it is recorded and mended.
    func start(about: String) {
        files.prepare()
        let stop = files.takeStop()
        if let stop, stop.restarts {
            inARow = stop.inARow
            first = stop.first
        }
        startHelper()
        // before `listen`, which empties the file the handler wrote
        files.collect(stop, about: about, name: Self.function)
        let now = Date()
        if let new = StopNews.after(stop, now: now, booted: Self.booted()) { files.save(new) }
        news = files.news
        listen(about: about)
    }

    /// What the panel says about the last stop at `now`; nil = nothing.
    func news(at now: Date) -> StopNews? { news.flatMap { $0.isNews(at: now) ? $0 : nil } }

    /// The person has read it.
    func closeNews() {
        news = nil
        files.save(nil as StopNews?)
    }

    /// Sukrara is quitting: whatever happens from now on, it stays closed.
    func quit() {
        quitting = true
        guard toHelper >= 0 else { return }
        var byte = RestartOrder.quitting
        _ = write(toHelper, &byte, 1)
    }

    /// The installed app's, started.
    static func installed(paths: SukraraPaths) -> StopKeeper {
        let keeper = StopKeeper(
            directory: paths.stops, app: Bundle.main.bundleURL,
            bundleID: Bundle.main.bundleIdentifier ?? SukraraIDs.appBundleID, words: StopText.gaveUp)
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
        keeper.start(about: about(version: AppBuild.current.report(version)))
        return keeper
    }

    #if DEBUG
        /// A panel with `news`, for snapshots and tests: starts nothing.
        static func showing(_ news: StopNews, directory: URL) -> StopKeeper {
            let keeper = StopKeeper(
                directory: directory, app: directory, bundleID: "", words: StopText.gaveUp)
            keeper.news = news
            return keeper
        }
    #endif

    // MARK: The crash record

    private func listen(about: String) {
        let fd = open(files.raw.path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0o600)
        guard fd >= 0 else {
            return log.error("no crash record: \(String(cString: strerror(errno)), privacy: .public)")
        }
        sukrara_crash_install(fd, about)
        NSSetUncaughtExceptionHandler { exception in
            var frames = exception.callStackReturnAddresses.map { UnsafeMutableRawPointer(bitPattern: $0.uintValue) }
            sukrara_crash_exception(exception.name.rawValue, &frames, Int32(frames.count))
        }
    }

    /// What a report may say about this Sukrara and this Mac.
    static func about(version: String) -> String {
        let model = text("hw.model") ?? "?"
        let system = "\(text("kern.osproductversion") ?? "?") (\(text("kern.osversion") ?? "?"))"
        return "app: \(version)\nmac: \(model), macOS \(system)\n"
    }

    /// A frame's function, from the libraries loaded now: the same version of Sukrara and macOS as when it crashed.
    private static func function(_ frame: CrashRaw.Frame) -> String? {
        for i in 0..<_dyld_image_count() {
            guard let path = _dyld_get_image_name(i), let header = _dyld_get_image_header(i),
                let slash = strrchr(path, 0x2f), strcmp(slash + 1, frame.library) == 0,
                uuid(header) == frame.uuid
            else { continue }
            var info = Dl_info()
            guard dladdr(UnsafeRawPointer(header) + Int(frame.offset), &info) != 0, let name = info.dli_sname,
                let start = info.dli_saddr
            else { return nil }
            let inside = Int(bitPattern: header) + Int(frame.offset) - Int(bitPattern: start)
            return "\(String(cString: name)) +\(inside)"
        }
        return nil
    }

    private static func uuid(_ header: UnsafePointer<mach_header>) -> String? {
        let h = UnsafeRawPointer(header).assumingMemoryBound(to: mach_header_64.self)
        var at = UnsafeRawPointer(h + 1)
        for _ in 0..<h.pointee.ncmds {
            let command = at.assumingMemoryBound(to: load_command.self).pointee
            if command.cmd == LC_UUID {
                let id = at.assumingMemoryBound(to: uuid_command.self).pointee.uuid
                return withUnsafeBytes(of: id) { $0.map { String(format: "%02x", $0) }.joined() }
            }
            at += Int(command.cmdsize)
        }
        return nil
    }

    // MARK: The helper

    private func startHelper() {
        let order = RestartOrder(
            pid: getpid(), app: app, bundleID: bundleID, directory: files.directory, inARow: inARow, first: first,
            words: words)
        guard let json = try? JSONEncoder().encode(order), let pid = spawn(String(decoding: json, as: UTF8.self)) else {
            return log.error("no restart helper: Sukrara won't start again by itself after a crash")
        }
        let ended = DispatchSource.makeProcessSource(identifier: pid, eventMask: .exit, queue: .main)
        ended.setEventHandler { [weak self] in
            MainActor.assumeIsolated { self?.helperEnded(pid) }
        }
        ended.resume()
        helperEnded = ended
    }

    private func helperEnded(_ pid: pid_t) {
        waitpid(pid, nil, 0)
        helperEnded?.cancel()
        helperEnded = nil
        close(toHelper)
        toHelper = -1
        guard !quitting else { return }
        log.error("the restart helper ended, starting it again in a minute")
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(Self.helperAgain))
            guard let self, !quitting else { return }
            startHelper()
        }
    }

    /// The helper in a session of its own, so that macOS ending Sukrara's processes doesn't end it, with only the
    /// pipe Sukrara says goodbye on.
    private func spawn(_ order: String) -> pid_t? {
        var ends: [Int32] = [-1, -1]
        guard pipe(&ends) == 0 else { return nil }
        // the helper gone: a goodbye that fails, never the signal that would end Sukrara
        _ = fcntl(ends[1], F_SETNOSIGPIPE, 1)
        _ = fcntl(ends[1], F_SETFD, FD_CLOEXEC)
        var actions: posix_spawn_file_actions_t?
        var attributes: posix_spawnattr_t?
        posix_spawn_file_actions_init(&actions)
        posix_spawnattr_init(&attributes)
        defer {
            posix_spawn_file_actions_destroy(&actions)
            posix_spawnattr_destroy(&attributes)
            close(ends[0])
        }
        posix_spawn_file_actions_adddup2(&actions, ends[0], STDIN_FILENO)
        posix_spawn_file_actions_addopen(&actions, STDOUT_FILENO, "/dev/null", O_WRONLY, 0)
        posix_spawn_file_actions_addopen(&actions, STDERR_FILENO, "/dev/null", O_WRONLY, 0)
        posix_spawnattr_setflags(&attributes, Int16(POSIX_SPAWN_SETSID | POSIX_SPAWN_CLOEXEC_DEFAULT))
        let path = app.appending(path: Self.helper).path
        var arguments: [UnsafeMutablePointer<CChar>?] = [strdup(path), strdup(order), nil]
        defer { arguments.forEach { free($0) } }
        var pid: pid_t = 0
        guard posix_spawn(&pid, path, &actions, &attributes, &arguments, environ) == 0 else {
            close(ends[1])
            return nil
        }
        toHelper = ends[1]
        return pid
    }

    // MARK: The Mac

    /// When this Mac started.
    private static func booted() -> Date? {
        var time = timeval()
        var size = MemoryLayout<timeval>.size
        guard sysctlbyname("kern.boottime", &time, &size, nil, 0) == 0 else { return nil }
        return Date(timeIntervalSince1970: TimeInterval(time.tv_sec))
    }

    private static func text(_ name: String) -> String? {
        var size = 0
        guard sysctlbyname(name, nil, &size, nil, 0) == 0, size > 1 else { return nil }
        var bytes = [UInt8](repeating: 0, count: size)
        guard sysctlbyname(name, &bytes, &size, nil, 0) == 0 else { return nil }
        return String(decoding: bytes.prefix { $0 != 0 }, as: UTF8.self)
    }
}
