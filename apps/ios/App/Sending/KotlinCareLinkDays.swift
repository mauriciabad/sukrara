// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraKotlin
    import SukraraShare

    /// `CareLinkDays` by Android's own fill (`CareLinkFill`): which days, when, how often, one report at a time.
    final class KotlinCareLinkDays: CareLinkDays {
        private let fill: CareLinkFill

        init(
            _ place: FillPlace, version: String, clock: any TimeSource, pace: Double = 1,
            zone: @escaping @Sendable () -> String, log: @escaping @Sendable (String) -> Void,
            state: @escaping @Sendable (FillState) -> Void
        ) {
            fill = Self.make(place, version, clock, pace, zone, log, state)
        }

        /// Kotlin calls these from threads of its own: made in `init` they would be the main thread's, and end the app.
        private nonisolated static func make(
            _ place: FillPlace, _ version: String, _ clock: any TimeSource, _ pace: Double,
            _ zone: @escaping @Sendable () -> String, _ log: @escaping @Sendable (String) -> Void,
            _ state: @escaping @Sendable (FillState) -> Void
        ) -> CareLinkFill {
            CareLinkFill(
                place: ImportPort(place), door: Door(place), web: ReportWeb(place), version: version,
                saved: place.saved,
                nowMs: { KotlinLong(longLong: Int64((clock.now.timeIntervalSince1970 * 1000).rounded())) },
                zone: zone, pace: pace, log: { log($0) }, tell: { state(FillState($0)) })
        }

        func heard(_ account: String) { fill.heard(account: account) }
        func bringBack(_ account: String) { fill.bringBack(account: account) }
        func stop() { fill.stop() }
        func network(isOnline: Bool) { fill.network(isOnline: isOnline) }
        func removed() async {
            // from a thread of Kotlin's
            await withCheckedContinuation { done in fill.removed { @Sendable in done.resume() } }
        }
    }

    /// The source's session: Kotlin hears whether it is open, never a token.
    private nonisolated final class Door: NSObject, SukraraKotlin.CareLinkDoor {
        private let place: FillPlace

        init(_ place: FillPlace) { self.place = place }

        func session(isRefused: Bool, answer: @escaping (CareLinkSays) -> Void) {
            nonisolated(unsafe) let answer = answer
            Task { [place] in
                let says: (CareLinkGate, String, Bool, TimeInterval) =
                    switch await place.source.reportGate(of: place.account, refused: isRefused) {
                    case .open(let site, let isCarePartner): (.open, site, isCarePartner, 0)
                    case .signedOut: (.signedout, "", false, 0)
                    case .busy(let wait): (.busy, "", false, wait)
                    case .changed: (.changed, "", false, 0)
                    case .noAnswer: (.noanswer, "", false, 0)
                    }
                answer(
                    CareLinkSays(gate: says.0, site: says.1, isCarePartner: says.2, waitS: Int64(says.3.rounded(.up))))
            }
        }

        func clocks(answer: @escaping (PumpClocks) -> Void) {
            nonisolated(unsafe) let answer = answer
            Task { [place] in
                let clocks = await place.source.reportClocks(of: place.account) ?? CareLinkClocks()
                func long(_ n: Int) -> KotlinLong { KotlinLong(longLong: Int64(n)) }
                answer(
                    PumpClocks(
                        pins: clocks.pins.mapValues(long), adds: clocks.anchors.map { long($0.offset) },
                        until: clocks.anchors.map { long($0.last) }, doubtUntil: Int64(clocks.doubtUntil)))
            }
        }

        func isOnline() -> Bool { place.online.withLock { $0 } }

        func keep(state: String) { place.save(state) }
    }

    /// CareLink's reports go out as every other question to it: by the source, which puts its token on them.
    private nonisolated final class ReportWeb: NSObject, SukraraKotlin.Web {
        private let place: FillPlace

        init(_ place: FillPlace) { self.place = place }

        func ask(
            method: String, url: String, headers: [String: String], body: String?,
            answer: @escaping (Answered) -> Void
        ) {
            nonisolated(unsafe) let answer = answer
            Task { [place] in
                guard let to = URL(string: url) else {
                    return answer(Answered(code: 0, body: "", headers: [:], failure: .notfound))
                }
                var request = URLRequest(url: to)
                request.httpMethod = method
                request.httpBody = body.map { Data($0.utf8) }
                for (name, value) in headers where name.lowercased() != "authorization" {
                    request.setValue(value, forHTTPHeaderField: name)
                }
                do {
                    let got = try await place.source.report(request, of: place.account)
                    let said = Dictionary(got.headers.map { ($0.key.lowercased(), $0.value) }) { first, _ in first }
                    answer(
                        Answered(
                            code: Int32(got.status), body: String(decoding: got.body, as: UTF8.self), headers: said,
                            failure: nil))
                } catch {
                    let isOffline = NightscoutApi.isOffline(error)
                    answer(Answered(code: 0, body: "", headers: [:], failure: isOffline ? .nointernet : .other))
                }
            }
        }
    }

    extension FillState {
        nonisolated fileprivate init(_ now: FillNow) {
            stage =
                switch now.stage {
                case .running: .running
                case .stopped: .stopped
                case .retrying: .retrying
                case .refused: .refused
                default: .fills
                }
            (daysDone, days, hasNothing) = (Int(now.daysDone), Int(now.days), now.hasNothing)
            if let from = Self.day(now.from), let to = Self.day(now.to), from <= to { asked = from...to }
            wait =
                switch now.wait {
                case .preparing: .preparing
                case .network: .internet
                case .busy: .busy
                default: nil
                }
            since = Self.day(now.since)
            why = now.trouble.map {
                switch $0 {
                case .signedout: .signedOut(.careLink)
                case .refused: .refused(.careLink)
                case .offline: .offline
                case .noroom: .notStored
                default: .unavailable(.careLink)
                }
            }
            if now.nextTry > 0 { nextTry = Date(timeIntervalSince1970: TimeInterval(now.nextTry)) }
        }

        /// `2026-12-26` at noon, so that no time zone moves it.
        private nonisolated static func day(_ text: String) -> Date? {
            let parts = text.split(separator: "-").compactMap { Int($0) }
            guard parts.count == 3 else { return nil }
            return Calendar(identifier: .gregorian).date(
                from: DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 12))
        }
    }
#endif
