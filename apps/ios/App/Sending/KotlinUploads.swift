// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraKotlin
    import SukraraShare
    import Synchronization

    /// The newest state that an engine told and wasn't handed on yet: it comes from threads of the engine's own.
    private final class Newest<Facts: Sendable> {
        private nonisolated final class Box: Sendable {
            let facts = Mutex<Facts?>(nil)
        }
        private let box = Box()
        private let tell: (Facts) -> Void
        /// Any thread.
        let put: @Sendable (Facts) -> Void

        init(_ tell: @escaping (Facts) -> Void) {
            self.tell = tell
            let (told, telling) = AsyncStream.makeStream(of: Void.self, bufferingPolicy: .bufferingNewest(1))
            put = { [box] now in
                box.facts.withLock { $0 = now }
                telling.yield()
            }
            Task { [weak self] in
                for await _ in told { self?.handOn() }
            }
        }

        /// Also before an answer goes back, so that the state is there when it does.
        func handOn() {
            let now = box.facts.withLock { was in
                defer { was = nil }
                return was
            }
            if let now { tell(now) }
        }

        func answer(_ ask: (@escaping (UploadAnswer) -> Void) -> Void) async -> Answer {
            defer { handOn() }
            return await withCheckedContinuation { done in
                ask { @Sendable outcome in
                    let answer: Answer =
                        switch outcome {
                        case .done: .success(())
                        case .wrongpassword: .failure(.refused)
                        case .offline: .failure(.offline)
                        case .maintenance: .failure(.maintenance)
                        case .notthere: .failure(.notFound)
                        default: .failure(.noAnswer)
                        }
                    done.resume(returning: answer)
                }
            }
        }
    }

    extension SendState {
        nonisolated fileprivate init(_ state: UploadState, beside other: String = "") {
            self =
                switch state {
                case .signin: .signIn
                case .signinagain: .signInAgain
                case .otherdevice: .beside(other)
                case .sameassource: .sameAsSource
                case .waiting: .waiting
                case .sent: .sent
                case .behind, .failing: .failing
                default: .off
                }
        }
    }

    private nonisolated func date(_ s: Int64) -> Date? { s > 0 ? Date(timeIntervalSince1970: TimeInterval(s)) : nil }
    private nonisolated func seconds(_ at: Date?) -> Int64 { at.map { Int64($0.timeIntervalSince1970) } ?? 0 }
    private nonisolated func text(_ s: String) -> String? { s.isEmpty ? nil : s }

    extension SourceKind {
        /// Whose readings they are, by contracts/sources.
        fileprivate func reader(of history: String) -> String {
            switch self {
            case .sensor: OwnSensors.reader(history)
            case .libreLinkUp: "librelinkup"
            case .dexcomShare: "dexcom-share"
            case .careLink: "carelink"
            case .nightscout: "nightscout"
            case .lanJuggluco: "juggluco"
            case .sukrara: "relay"
            }
        }
    }

    extension OpenGlucose {
        fileprivate var earlier: [Earlier] {
            before.compactMap { one in
                one.until.map {
                    Earlier(
                        history: one.id, kind: one.kind.contract, reader: one.kind.reader(of: one.id),
                        until: Int64($0.timeIntervalSince1970.rounded(.up)), site: one.site ?? "")
                }
            }
        }
    }

    /// `NightscoutEngine` by Android's own uploader: what the site has, what it lacks, and never the same twice.
    final class KotlinNightscout: NightscoutEngine {
        private let engine: NightscoutSending
        private let news: Newest<NightscoutUploadFacts>

        /// `place`: never `.none`. `folder`: what is kept of it can be read while the iPhone is locked, and holds no secret.
        init(
            place: LibreViewPlace, version: String, folder: URL, secrets: any SecretStoring,
            histories: any UploadHistories, log: @escaping @Sendable (String) -> Void,
            telling tell: @escaping (NightscoutUploadFacts) -> Void
        ) {
            let news = Newest(tell)
            self.news = news
            let put = news.put
            engine = NightscoutSending(
                web: LibreViewWeb(UploadWeb(place, version: version)), files: LibreViewFiles(folder),
                secrets: SharingSecrets(secrets), histories: UploadFiles(histories),
                failed: { @Sendable what in log(what) }, tell: { @Sendable now in put(Self.facts(now)) })
        }

        func reads(_ history: OpenGlucose?) {
            engine.history(
                id: history?.key, isYours: history?.whose == .yours, kind: history?.kind.contract ?? "",
                reader: history.map { $0.kind.reader(of: $0.id) } ?? "",
                site: history?.kind == .nightscout ? history?.site : nil,
                before: history?.earlier ?? [])
        }

        func wears(_ sensor: WornSensor?) {
            engine.sensor(serial: sensor?.serial ?? "", start: seconds(sensor?.start), end: seconds(sensor?.end))
        }

        func look(newest: Date?, battery: PhoneBattery?, done: @escaping @Sendable () -> Void) {
            engine.look(
                reading: seconds(newest), percent: Int32(battery?.percent ?? -1),
                isCharging: battery?.isCharging ?? false, done: done)
        }

        func connect(site: String, secret: String) async -> Answer {
            // a token looks like one: name-0123456789abcdef
            let isToken = if case .token = NightscoutAuth.of(secret) { true } else { false }
            return await news.answer { engine.connect(site: site, secret: secret, isToken: isToken, answer: $0) }
        }
        func test() async -> Answer { await news.answer { engine.test(answer: $0) } }
        func set(on: Bool) async -> Answer { await news.answer { engine.turn(on: on, answer: $0) } }
        func set(sends: NightscoutUploadFacts.Choice) async -> Answer {
            await news.answer {
                engine.choose(
                    glucose: sends.glucose, treatments: sends.treatments, sensor: sends.sensor, battery: sends.battery,
                    answer: $0)
            }
        }
        func set(usesV3: Bool) async -> Answer { await news.answer { engine.use(v3: usesV3, answer: $0) } }
        func goOnBeside() async -> Answer { await news.answer { engine.goOnBeside(answer: $0) } }
        func remove() async -> Answer { await news.answer { engine.remove(answer: $0) } }

        private nonisolated static func facts(_ now: NightscoutNow) -> NightscoutUploadFacts {
            NightscoutUploadFacts(
                state: SendState(now.state, beside: now.other), isOn: now.isOn, site: text(now.site),
                hasToken: now.hasToken, usesV3: now.usesV3,
                sends: .init(
                    glucose: now.glucose, treatments: now.treatments, sensor: now.sensor, battery: now.battery),
                at: date(now.at), count: Int(now.count), trouble: now.trouble.map(KotlinLibreView.trouble),
                behind: date(now.behind))
        }
    }

    /// `TidepoolEngine` by Android's own uploader.
    final class KotlinTidepool: TidepoolEngine {
        /// The import of a history asks with its session too (`KotlinHistory`).
        let engine: TidepoolSending
        private let news: Newest<TidepoolFacts>

        init(
            place: LibreViewPlace, version: String, folder: URL, secrets: any SecretStoring,
            histories: any UploadHistories, log: @escaping @Sendable (String) -> Void,
            telling tell: @escaping (TidepoolFacts) -> Void
        ) {
            let news = Newest(tell)
            self.news = news
            let put = news.put
            // it takes its time over a batch
            engine = TidepoolSending(
                web: LibreViewWeb(UploadWeb(place, version: version, seconds: 25)), files: LibreViewFiles(folder),
                secrets: SharingSecrets(secrets), histories: UploadFiles(histories), server: place.server,
                version: version,
                failed: { @Sendable what in log(what) }, tell: { @Sendable now in put(Self.facts(now)) })
        }

        func reads(_ history: OpenGlucose?) {
            engine.history(
                id: history?.key, isYours: history?.whose == .yours, kind: history?.kind.contract ?? "",
                reader: history.map { $0.kind.reader(of: $0.id) } ?? "", before: history?.earlier ?? [])
        }

        func look(newest: Date?, done: @escaping @Sendable () -> Void) {
            engine.look(reading: seconds(newest), done: done)
        }

        func signIn(email: String, password: String) async -> Answer {
            await news.answer { engine.signIn(email: email, password: password, answer: $0) }
        }
        func signOut() async -> Answer { await news.answer { engine.signOut(answer: $0) } }
        func set(on: Bool) async -> Answer { await news.answer { engine.turn(on: on, answer: $0) } }
        func set(sends: TidepoolFacts.Choice) async -> Answer {
            let what = TidepoolChoice(
                glucose: sends.glucose, treatments: sends.treatments, followed: sends.followed,
                fromSource: sends.fromSource, fromLibreLinkUp: sends.fromLibreLinkUp, fromDexcom: sends.fromDexcom)
            return await news.answer { engine.choose(what: what, answer: $0) }
        }

        private nonisolated static func facts(_ now: TidepoolNow) -> TidepoolFacts {
            TidepoolFacts(
                state: SendState(now.state), isOn: now.isOn, isSignedIn: now.isSignedIn, email: text(now.email),
                sends: .init(
                    glucose: now.glucose, treatments: now.treatments, followed: now.followed,
                    fromSource: now.fromSource,
                    fromLibreLinkUp: now.fromLibreLinkUp, fromDexcom: now.fromDexcom),
                at: date(now.at), count: Int(now.count), trouble: now.trouble.map(KotlinLibreView.trouble),
                behind: date(now.behind))
        }
    }

    /// `UploadHistories` as Android's uploaders ask it.
    nonisolated final class UploadFiles: NSObject, SukraraKotlin.Histories {
        private let files: any UploadHistories

        init(_ files: any UploadHistories) { self.files = files }

        private static func date(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }

        func readings(history: String, from: Int64, to: Int64, answer: @escaping ([KeptReading]) -> Void) {
            nonisolated(unsafe) let answer = answer
            Task { [files] in
                answer(
                    await files.readings(in: history, from: Self.date(from), to: Self.date(to)).map { r in
                        KeptReading(
                            at: Int64((r.t.timeIntervalSince1970 * 1000).rounded()), mgdl: Int32(r.mgdl),
                            rate: r.sensorRate.map(KotlinDouble.init(double:)),
                            trend: r.trend.map { KotlinDouble(double: $0.rate) }, band: Int32(r.trend?.band ?? 0))
                    })
            }
        }

        func entries(history: String, since: Int64, answer: @escaping ([KeptEntry]) -> Void) {
            nonisolated(unsafe) let answer = answer
            Task { [files] in
                answer(
                    await files.entries(in: history, since: Self.date(since)).map {
                        let via: String? =
                            switch $0.via {
                            case .nightscout: "nightscout"
                            case .pump: "carelink"
                            case .others, nil: nil
                            }
                        return KeptEntry(entry: SharingLog.entry($0.entry), via: via, isHeld: $0.isHeld)
                    })
            }
        }
    }
#endif
