// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraKotlin
    import SukraraShare

    /// `HistoryEngine` by Android's own import: its readers, its walk back through an account, its rules of what is new.
    final class KotlinHistory: HistoryEngine {
        private let place: LibreViewPlace
        private let version: String
        private let clock: any TimeSource
        private let pauseMs: Int64
        /// Whose session Tidepool's import asks with.
        private let account: () -> TidepoolSending?
        private let log: @Sendable (String) -> Void
        private let zone: @Sendable () -> String
        /// Tests answer in the services' place.
        private let web: (any SukraraKotlin.Web)?

        init(
            _ place: LibreViewPlace, version: String, clock: any TimeSource, pauseMs: Int64 = 1000,
            zone: @escaping @Sendable () -> String = { TimeZone.current.identifier },
            account: @escaping () -> TidepoolSending?, web: (any SukraraKotlin.Web)? = nil,
            log: @escaping @Sendable (String) -> Void
        ) {
            (self.place, self.version, self.clock, self.pauseMs) = (place, version, clock, pauseMs)
            (self.account, self.web, self.log, self.zone) = (account, web, log, zone)
        }

        func isCareLink(_ head: String) -> Bool { HistoryFiles().isCareLink(head: head) }

        func careLink(_ text: String) -> Fetching { fetching(.careLink) { $0.careLink(text: text) } }

        func tidepool() -> Fetching? {
            guard place != .none, let account = account() else { return nil }
            nonisolated(unsafe) let of = account
            return fetching(.tidepool) { $0.tidepool(account: of) }
        }

        func tandem(isUnitedStates: Bool) -> TandemDoor? {
            guard place != .none else { return nil }
            // the address of the page is made without asking anybody
            nonisolated(unsafe) let asks = maker(ImportPort(nil)) { _ in }
            nonisolated(unsafe) let visit = asks.tandemVisit(isUnitedStates: isUnitedStates)
            guard let page = URL(string: visit.page) else { return nil }
            let fetching: @Sendable (URL) -> Fetching = { [make = maker] back in
                Self.fetching(.tandem, make) { $0.tandem(visit: visit, back: back.absoluteString) }
            }
            return TandemDoor(
                page: page, isBack: { asks.isBack(visit: visit, url: $0.absoluteString) }, fetching: fetching)
        }

        func careLinkDays(_ place: FillPlace, state: @escaping @Sendable (FillState) -> Void) -> any CareLinkDays {
            KotlinCareLinkDays(
                place, version: version, clock: clock, pace: Double(pauseMs) / 1000, zone: zone, log: log, state: state)
        }

        private typealias Make = @Sendable (ImportPort, @escaping @Sendable (ImportNow) -> Void) -> HistoryImports

        /// A new import, with nothing of this object's that lives on the main thread.
        private var maker: Make {
            nonisolated(unsafe) let web: any SukraraKotlin.Web =
                web ?? PatientWeb(LibreViewWeb(UploadWeb(place, version: version, seconds: 60)))
            return { [version, clock, pauseMs, log, zone] port, tell in
                HistoryImports(
                    place: port, web: web, version: version,
                    nowMs: { KotlinLong(longLong: Int64((clock.now.timeIntervalSince1970 * 1000).rounded())) },
                    zone: zone, pauseMs: pauseMs, log: { log($0) }, tell: { tell($0) })
            }
        }

        private func fetching(
            _ source: ImportSource, _ begin: @escaping @Sendable (HistoryImports) -> Void
        ) -> Fetching { Self.fetching(source, maker, begin) }

        private nonisolated static func fetching(
            _ source: ImportSource, _ make: @escaping Make, _ begin: @escaping @Sendable (HistoryImports) -> Void
        ) -> Fetching {
            Fetching(source: source) { folder, step in
                enum Said: Sendable { case step(FetchStep), end(FetchEnd) }
                let (told, telling) = AsyncStream.makeStream(of: Said.self)
                nonisolated(unsafe) let engine = make(ImportPort(folder)) { now in
                    if now.stage == .reading {
                        telling.yield(.step(FetchStep(now)))
                    } else {
                        telling.yield(.end(FetchEnd(now, of: source)))
                        telling.finish()
                    }
                }
                return await withTaskCancellationHandler {
                    // stopped before it began: nothing would end it
                    if Task.isCancelled { return FetchEnd(isStopped: true) }
                    begin(engine)
                    // its end always comes, after `stop` too: not a loop that a cancelled task leaves at once
                    return await Task.detached {
                        for await said in told {
                            switch said {
                            case .step(let now): step(now)
                            case .end(let how): return how
                            }
                        }
                        return FetchEnd(refusal: .unreadable)
                    }.value
                } onCancel: {
                    engine.stop()
                }
            }
        }
    }

    extension FetchStep {
        nonisolated fileprivate init(_ now: ImportNow) {
            self.init(
                done: now.done < 0 ? nil : now.done,
                reached: now.reached > 0 ? Date(timeIntervalSince1970: TimeInterval(now.reached)) : nil)
        }
    }

    extension FetchEnd {
        nonisolated fileprivate init(_ now: ImportNow, of source: ImportSource) {
            self.init(
                alreadyHere: Int(now.alreadyHere), tooNew: Int(now.tooNew), skipped: Int(now.skipped),
                noClock: Int(now.noClock), isStopped: now.stage == .stopped,
                refusal: now.trouble.map {
                    switch $0 {
                    case .unknowndates: .unknownDates(now.dates)
                    case .signedout: .signedOut(source)
                    case .refused: .refused(source)
                    case .unavailable: .unavailable(source)
                    case .offline: .offline
                    case .noanswer: .unavailable(source)
                    case .noroom: .notStored
                    default: .notGlucoseData
                    }
                })
        }
    }

    /// Asks again when an answer got lost: iOS stops a Sukrara that is left, and a question that is on its way with it. Only what
    /// changes nothing there.
    private nonisolated final class PatientWeb: NSObject, SukraraKotlin.Web {
        private let web: any SukraraKotlin.Web

        init(_ web: any SukraraKotlin.Web) { self.web = web }

        func ask(
            method: String, url: String, headers: [String: String], body: String?,
            answer: @escaping (Answered) -> Void
        ) { ask(method, url, headers, body, waits: method == "GET" ? [1, 4] : [], answer) }

        private func ask(
            _ method: String, _ url: String, _ headers: [String: String], _ body: String?, waits: [Double],
            _ answer: @escaping (Answered) -> Void
        ) {
            nonisolated(unsafe) let me = self
            nonisolated(unsafe) let answer = answer
            web.ask(method: method, url: url, headers: headers, body: body) { said in
                guard let why = said.failure, why != .secure, why != .untrusted, let wait = waits.first else {
                    return answer(said)
                }
                Task {
                    try? await Task.sleep(for: .seconds(wait))
                    me.ask(method, url, headers, body, waits: Array(waits.dropFirst()), answer)
                }
            }
        }
    }

    /// Where an import goes, as Kotlin asks for it. Without one (`nil`) it says that nothing is here and keeps nothing.
    nonisolated final class ImportPort: NSObject, SukraraKotlin.ImportPlace {
        private let folder: (any ImportKeeping)?

        init(_ folder: (any ImportKeeping)?) { self.folder = folder }

        private static func date(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }

        func readings(from: Int64, to: Int64, answer: @escaping ([HereReading]) -> Void) {
            nonisolated(unsafe) let answer = answer
            Task { [folder] in
                answer(
                    (await folder?.readings(from: Self.date(from), to: Self.date(to)) ?? []).map {
                        HereReading(
                            at: Int64(($0.reading.t.timeIntervalSince1970 * 1000).rounded()),
                            mgdl: Int32($0.reading.mgdl), source: $0.source)
                    })
            }
        }

        func entries(answer: @escaping ([HereEntry]) -> Void) {
            nonisolated(unsafe) let answer = answer
            Task { [folder] in
                answer(
                    (await folder?.all() ?? []).map {
                        HereEntry(
                            entry: SharingLog.entry(SharedEntry(treatment: $0.entry, creator: nil, author: nil)),
                            isPumps: $0.isPumps, from: $0.from?.rawValue)
                    })
            }
        }

        func keep(readings: [NewReading], answer: @escaping (KotlinBoolean) -> Void) {
            let new = readings.map { Reading(t: Self.date($0.at), mgdl: Int($0.mgdl)) }
            kept(answer) { await $0.keep(new) }
        }

        func keep(entries: [NewEntry], answer: @escaping (KotlinBoolean) -> Void) {
            let new = entries.compactMap { one -> Treatment? in
                guard let said = try? TreatmentPayload.decode(one.entry.json) else { return nil }
                return FollowerRuntime.treatment(said)
            }
            kept(answer) { await $0.keep(new) }
        }

        func keep(pump: String, update: String, answer: @escaping (KotlinBoolean) -> Void) {
            let read = JSONDecoder()
            guard let info = try? read.decode(PumpSourceInfo.self, from: Data(pump.utf8)),
                let rows = try? read.decode(PumpUpdate.self, from: Data(update.utf8))
                // the two sides are of one build: `ImportSourcesTests` reads all of it
            else { return answer(KotlinBoolean(bool: true)) }
            kept(answer) { await $0.keep(info, rows) }
        }

        private func kept(
            _ answer: @escaping (KotlinBoolean) -> Void, _ keep: @escaping @Sendable (any ImportKeeping) async -> Bool
        ) {
            nonisolated(unsafe) let answer = answer
            Task { [folder] in
                if let folder {
                    answer(KotlinBoolean(bool: await keep(folder)))
                } else {
                    answer(KotlinBoolean(bool: false))
                }
            }
        }
    }
#endif
