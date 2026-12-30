// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraKotlin
    import Synchronization

    /// `LibreViewEngine` by Android's own uploader (`LibreViewSending`): its queue, its record numbers, and its rule for one sensor and two
    /// phones (docs/45). Nothing here waits: it does what it is told one thing after the other, on threads of its own.
    final class KotlinLibreView: LibreViewEngine {
        private let engine: LibreViewSending
        private let tell: (LibreViewFacts) -> Void
        /// The newest state that wasn't told yet.
        private let news = News()

        private nonisolated final class News: Sendable {
            let facts = Mutex<LibreViewFacts?>(nil)
        }

        /// `place`: never `.none`. `folder`: what is kept of it can be read while the iPhone is locked, and holds no secret. `log`: for
        /// the app's, what was done and what failed.
        init(
            place: LibreViewPlace, version: String, folder: URL, secrets: any SecretStoring,
            histories: any UploadHistories,
            log: @escaping @Sendable (String) -> Void, telling tell: @escaping (LibreViewFacts) -> Void,
            lacks: @escaping (Int) -> Void
        ) {
            self.tell = tell
            let news = news
            let (told, telling) = AsyncStream.makeStream(of: Void.self, bufferingPolicy: .bufferingNewest(1))
            let (minutes, lacking) = AsyncStream.makeStream(of: Int.self, bufferingPolicy: .bufferingNewest(1))
            engine = LibreViewSending(
                web: LibreViewWeb(UploadWeb(place, version: version)), files: LibreViewFiles(folder),
                secrets: SharingSecrets(secrets), histories: UploadFiles(histories), server: place.server,
                failed: { @Sendable what in log(what) },
                tell: { @Sendable now in
                    let facts = Self.facts(now)
                    news.facts.withLock { $0 = facts }
                    telling.yield()
                }, lacks: { @Sendable minute in lacking.yield(minute.intValue) })
            Task { [weak self] in
                for await _ in told { self?.tellNews() }
            }
            Task { for await minute in minutes { lacks(minute) } }
        }

        /// Also before an answer goes back, so that the state is there when it does.
        private func tellNews() {
            guard
                let facts = news.facts.withLock({ was in
                    defer { was = nil }; return was
                })
            else { return }
            tell(facts)
        }

        // MARK: What the hub hands over

        func reads(_ s: WornSensor, in history: String) {
            func minutes(_ to: Date) -> Int32 { Int32(clamping: Int((to.timeIntervalSince(s.start) / 60).rounded())) }
            engine.sensor(
                history: history, serial: s.serial, start: Self.seconds(s.start), end: Self.seconds(s.end),
                wearMinutes: minutes(s.end),
                warmupMinutes: minutes(s.warmupEnd), since: s.scanned.map(Self.seconds) ?? 0)
        }

        func goesBeside(_ app: LibreApp, in history: String, done: @escaping @Sendable () -> Void) {
            engine.libreApp(
                history: history, deviceType: Int32(clamping: app.type ?? 0), newest: app.newest.map(Self.seconds) ?? 0,
                answered: app.answered.map(Self.seconds) ?? 0, done: done)
        }

        func readsNone(another: Bool) { engine.noSensor(another: another) }

        func said(_ words: SensorSaid, by serial: String, done: @escaping @Sendable () -> Void) {
            engine.readings(
                serial: serial, live: words.live.map(Self.value), fives: words.fives.map(Self.value), done: done)
        }

        func resent(from minute: Int) { engine.resent(from: Int32(clamping: minute)) }

        func logged(done: @escaping @Sendable () -> Void) { engine.logged(done: done) }
        func look(done: @escaping @Sendable () -> Void) { engine.look(done: done) }

        private static func value(_ v: SensorSaid.Value) -> SukraraKotlin.SensorValue {
            SukraraKotlin.SensorValue(
                minute: Int32(clamping: v.minute), mgdl: Int32(clamping: v.mgdl), at: seconds(v.at),
                rate: v.rate.map(KotlinDouble.init(double:)))
        }

        private static func seconds(_ at: Date) -> Int64 { Int64(at.timeIntervalSince1970.rounded()) }

        // MARK: What the page asks

        func signIn(email: String, password: String) async -> Answer {
            await answer { engine.signIn(email: email, password: password, answer: $0) }
        }
        func signOut() async -> Answer { await answer { engine.signOut(answer: $0) } }
        func set(on: Bool) async -> Answer { await answer { engine.turn(on: on, answer: $0) } }
        func set(sends: LibreViewFacts.Choice) async -> Answer {
            await answer { engine.choose(glucose: sends.glucose, treatments: sends.treatments, answer: $0) }
        }
        func takeOver() async -> Answer { await answer { engine.takeOver(answer: $0) } }
        func sendEarlier() async -> Answer { await answer { engine.sendEarlier(answer: $0) } }
        func sendAgain() async -> Answer { await answer { engine.sendAgain(answer: $0) } }
        func set(minutes: Double) async -> Answer { await answer { engine.every(minutes: minutes, answer: $0) } }

        private func answer(_ ask: (@escaping (UploadAnswer) -> Void) -> Void) async -> Answer {
            defer { tellNews() }
            return await withCheckedContinuation { done in
                ask { @Sendable outcome in done.resume(returning: Self.answer(outcome)) }
            }
        }

        private nonisolated static func answer(_ outcome: UploadAnswer) -> Answer {
            switch outcome {
            // that another device uploads the state says
            case .done, .otherdevice: .success(())
            case .wrongpassword: .failure(.refused)
            case .offline: .failure(.offline)
            case .maintenance: .failure(.maintenance)
            default: .failure(.noAnswer)
            }
        }

        // MARK: Its state

        private nonisolated static func facts(_ now: LibreViewNow) -> LibreViewFacts {
            func date(_ s: Int64) -> Date? { s > 0 ? Date(timeIntervalSince1970: TimeInterval(s)) : nil }
            var facts = LibreViewFacts()
            facts.state = state(now.state)
            facts.isOn = now.isOn
            facts.sends = .init(glucose: now.glucose, treatments: now.treatments)
            facts.refusesTreatments = now.refusesTreatments
            facts.beside = now.beside.isEmpty ? nil : now.beside
            facts.email = now.email.isEmpty ? nil : now.email
            facts.at = date(now.at)
            facts.count = Int(now.count)
            facts.trouble = now.trouble.map(trouble)
            facts.from = date(now.from)
            facts.earlier = date(now.earlier)
            facts.minutes = now.everyMinutes
            facts.behind = date(now.behind)
            return facts
        }

        private nonisolated static func state(_ s: UploadState) -> LibreViewFacts.State {
            switch s {
            case .signin: .signIn
            case .signinagain: .signInAgain
            case .otherdevice: .otherDevice
            case .libreappunknown: .libreAppUnknown
            case .libreappstopped: .libreAppStopped
            case .waiting: .waiting
            case .sent: .sent
            case .behind: .behind
            case .failing: .failing
            default: .off
            }
        }

        nonisolated static func trouble(_ t: UploadTrouble) -> LibreViewFacts.Trouble {
            switch t {
            case .offline: .offline
            case .busy: .busy
            case .maintenance: .maintenance
            case .password: .password
            case .refused: .refused
            default: .noAnswer
            }
        }
    }

    extension LibreViewPlace {
        /// For the engines: a made-up service's address; nil = the real one.
        nonisolated var server: String? {
            switch self {
            case .real: nil
            case .only(let url): url.absoluteString
            // asked by nobody: an address that isn't one, never the real one
            case .none: "http://127.0.0.1:9"
            }
        }
    }

    /// `UploadWeb` as Android's uploader asks it.
    nonisolated final class LibreViewWeb: NSObject, SukraraKotlin.Web {
        private let web: UploadWeb

        init(_ web: UploadWeb) { self.web = web }

        func ask(
            method: String, url: String, headers: [String: String], body: String?,
            answer: @escaping (Answered) -> Void
        ) {
            nonisolated(unsafe) let answer = answer
            Task { [web] in
                switch await web.ask(method, url, headers: headers, body: body) {
                case .success(let said):
                    answer(Answered(code: Int32(said.code), body: said.body, headers: said.headers, failure: nil))
                case .failure(let why): answer(Answered(code: 0, body: "", headers: [:], failure: Self.failure(why)))
                }
            }
        }

        private static func failure(_ why: UploadWeb.Failure) -> WebFailure {
            switch why {
            case .noInternet: .nointernet
            case .notFound: .notfound
            case .cantConnect: .cantconnect
            case .timedOut: .timedout
            case .secure: .secure
            case .untrusted: .untrusted
            case .other: .other
            }
        }
    }

    /// What LibreView has and still lacks, a file each. Written whole or not at all; what the disk refuses is written with the next change.
    nonisolated final class LibreViewFiles: NSObject, SukraraKotlin.Files {
        private let folder: URL

        init(_ folder: URL) { self.folder = folder }

        private func file(_ name: String) -> URL {
            folder.appending(path: name + ".json", directoryHint: .notDirectory)
        }

        /// Those that were there and couldn't be read: the engine goes on as without them, so in this run nothing is written over them.
        /// The next start reads them; what was sent meanwhile goes up once more, and is one value there.
        private let unread = Mutex<Set<String>>([])

        func read(name: String) -> String? {
            switch StoreFiles.look(file(name)) {
            case .data(let data): return String(data: data, encoding: .utf8)
            case .none: return nil
            case .unread:
                unread.withLock { _ = $0.insert(name) }
                return nil
            }
        }

        func write(name: String, text: String) -> Bool {
            guard !unread.withLock({ $0.contains(name) }) else { return false }
            return (try? StoreFiles.write(Data(text.utf8), to: file(name))) != nil
        }
    }
#endif
