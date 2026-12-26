// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

/// What happens after Sukrara for Mac ends (#321): `RestartRule` and the files it leaves for the next start.
@Suite struct RestartTests {
    static func killed(by signal: Int32) -> Int32 { signal }
    static func exited(_ code: Int32) -> Int32 { code << 8 }

    // MARK: How it ended

    @Test func aQuitIsAQuitWhateverHappensAfterIt() {
        #expect(AppEnd(status: 0, saidQuit: true) == .quit)
        #expect(AppEnd(status: 0, saidQuit: false) == .quit)
        // a crash or a forced end while it was already quitting (a log out that couldn't wait)
        #expect(AppEnd(status: Self.killed(by: SIGSEGV), saidQuit: true) == .quit)
        #expect(AppEnd(status: Self.killed(by: SIGKILL), saidQuit: true) == .quit)
    }

    @Test(arguments: [SIGTERM, SIGKILL, SIGINT, SIGHUP, SIGQUIT])
    func endedFromOutsideStaysClosed(_ signal: Int32) {
        let end = AppEnd(status: Self.killed(by: signal), saidQuit: false)
        #expect(end == .closed)
        #expect(RestartRule.next(after: end, before: 0, ran: 5) == (.stay, 0))
        #expect(RestartRule.next(after: end, before: 3, ran: 5) == (.stay, 0))
    }

    @Test(arguments: [SIGILL, SIGTRAP, SIGABRT, SIGBUS, SIGSEGV, SIGFPE, SIGSYS, SIGPIPE])
    func aCrashIsAFault(_ signal: Int32) {
        #expect(AppEnd(status: Self.killed(by: signal), saidQuit: false) == .fault)
        // with a core dump's bit
        #expect(AppEnd(status: signal | 0x80, saidQuit: false) == .fault)
    }

    @Test func anEndNobodyAskedForIsAFault() {
        #expect(AppEnd(status: Self.exited(1), saidQuit: false) == .fault)
        #expect(AppEnd(status: Self.killed(by: SIGKILL), saidQuit: false, byMacOS: true) == .fault)
    }

    // MARK: What to do

    @Test func aLoopIsTriedAFewTimesThenGivenUp() {
        var before = 0
        var steps: [RestartRule.Step] = []
        for _ in 0..<5 {
            let next = RestartRule.next(after: .fault, before: before, ran: 3)
            steps.append(next.step)
            before = next.inARow
        }
        #expect(
            steps == [.restart(after: 1), .restart(after: 10), .restart(after: 60), .restart(after: 300), .giveUp])
        #expect(before == 5)
    }

    @Test func aRunThatWorkedStartsTheCountAgain() {
        #expect(RestartRule.next(after: .fault, before: 4, ran: 600) == (.restart(after: 1), 1))
        #expect(RestartRule.next(after: .fault, before: 4, ran: 599) == (.giveUp, 5))
        #expect(RestartRule.next(after: .fault, before: -1, ran: 1) == (.restart(after: 1), 1))
    }

    @Test func aQuitIsNeverRestarted() {
        #expect(RestartRule.next(after: .quit, before: 2, ran: 9999) == (.stay, 0))
    }

    @Test func whatTheKernelSaid() {
        #expect(AppStop.reason(status: 5) == "signal 5")
        #expect(AppStop.reason(status: 256) == "exit 1")
        #expect(AppStop.macOS(9) == nil)
        #expect(AppStop.macOS(9 | NOTE_EXIT_MEMORY) == "memory")
        #expect(AppStop.macOS(9 | NOTE_EXIT_CSERROR) == "signature")
    }

    // MARK: What the panel says

    let now = Date(timeIntervalSince1970: 1_797_000_000)
    func stop(_ ago: TimeInterval, first: TimeInterval? = nil, inARow: Int = 1) -> AppStop {
        AppStop(
            at: now.addingTimeInterval(-ago), first: now.addingTimeInterval(-(first ?? ago)), inARow: inARow,
            reason: "signal 5", restarts: true)
    }

    @Test func aCrashIsAlwaysSaid() throws {
        let news = try #require(StopNews.after(stop(3), now: now, booted: nil))
        #expect(news == StopNews(stopped: now.addingTimeInterval(-3), back: now))
        #expect(!news.isGap)
        // a loop counts from its first stop
        let loop = try #require(StopNews.after(stop(3, first: 400, inARow: 4), now: now, booted: nil))
        #expect(loop.stopped == now.addingTimeInterval(-400) && loop.isGap)
        #expect(StopNews.after(nil, now: now, booted: nil) == nil)
        // the clock set back since
        #expect(StopNews.after(stop(-50), now: now, booted: nil) == nil)
    }

    @Test func closedFromOutsideIsSaidOnlyAfterAGapOnARunningMac() {
        #expect(StopNews.after(stop(5, inARow: 0), now: now, booted: nil) == nil)
        #expect(StopNews.after(stop(3600, inARow: 0), now: now, booted: now.addingTimeInterval(-7200)) != nil)
        // ended by the Mac shutting down
        #expect(StopNews.after(stop(3600, inARow: 0), now: now, booted: now.addingTimeInterval(-600)) == nil)
    }

    @Test func itIsNewsForADay() {
        let news = StopNews(stopped: now.addingTimeInterval(-90), back: now)
        #expect(news.isNews(at: now) && news.isNews(at: now.addingTimeInterval(86_399)))
        #expect(!news.isNews(at: now.addingTimeInterval(86_400)))
        #expect(!news.isNews(at: now.addingTimeInterval(-3600)))
    }

    // MARK: The files

    func files() throws -> StopFiles {
        let files = StopFiles(
            directory: FileManager.default.temporaryDirectory.appending(path: "stops-\(UUID().uuidString)"))
        files.prepare()
        return files
    }
    static let about = "app: 0.23.0\nmac: Mac15,3, macOS 27.0\n"
    func raw(at: Int = 1_797_000_000, offset: String = "1f0") -> String {
        """
        at: \(at)
        up: 42
        \(Self.about)signal: 5
        thread: main
        frame: Sukrara 00ff \(offset)
        frame: My Library.dylib 0a0b 10

        """
    }

    @Test func aStopIsReadOnce() throws {
        let files = try files()
        defer { try? FileManager.default.removeItem(at: files.directory) }
        // to the last digit of a date: the helper opens Sukrara only while its own stop still waits
        let mine = AppStop(at: Date(), first: Date(), inARow: 1, reason: "signal 5", restarts: true)
        files.save(mine)
        #expect(files.holds(mine) && !files.holds(stop(3)))
        #expect(files.takeStop() == mine)
        #expect(files.takeStop() == nil && !files.holds(mine))
        try Data("{".utf8).write(to: files.directory.appending(path: "stop.json"))
        #expect(files.takeStop() == nil)
    }

    @Test func theHandlersRecordBecomesText() throws {
        let files = try files()
        defer { try? FileManager.default.removeItem(at: files.directory) }
        try Data(raw().utf8).write(to: files.raw)
        files.collect(stop(3), about: "") { $0.library == "Sukrara" ? "main +\($0.offset)" : nil }
        let crash = try #require(files.crashes.first)
        #expect(files.crashes.count == 1)
        #expect(
            crash.summary == """
                crash
                at: \(now.formatted(.iso8601))
                up: 42 s
                app: 0.23.0
                mac: Mac15,3, macOS 27.0
                thread: main
                error: SIGTRAP
                  at Sukrara main +496
                  at My Library.dylib 0a0b +0x10
                """)
        #expect(!FileManager.default.fileExists(atPath: files.raw.path))
        files.collect(nil, about: "") { _ in nil }
        #expect(files.crashes.count == 1)
    }

    @Test func theSameCrashAgainOnlyCounts() throws {
        let files = try files()
        defer { try? FileManager.default.removeItem(at: files.directory) }
        for (i, offset) in ["1", "2", "2", "3", "4", "2"].enumerated() {
            try Data(raw(at: 1_797_000_000 + i, offset: offset).utf8).write(to: files.raw)
            files.collect(nil, about: "") { _ in nil }
        }
        #expect(files.crashes.map(\.times) == [3, 1, 1])
        #expect(files.crashes[0].first == now.addingTimeInterval(1) && files.crashes[0].at == now.addingTimeInterval(5))
    }

    @Test func aFaultTheHandlerCouldntWriteIsKeptToo() throws {
        let files = try files()
        defer { try? FileManager.default.removeItem(at: files.directory) }
        try Data("at: 17970".utf8).write(to: files.raw)
        files.collect(stop(3), about: Self.about) { _ in nil }
        #expect(files.crashes.map(\.text) == [Self.about + "error: signal 5"])
        // Force Quit isn't a crash
        files.collect(stop(3, inARow: 0), about: Self.about) { _ in nil }
        #expect(files.crashes.count == 1)
    }
}
