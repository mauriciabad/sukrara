// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraGraph
    import SukraraKotlin

    /// A sensor of another brand that this iPhone reads itself: Android's drivers (`BrandSensor.kt`) over `SensorCentral`, in the
    /// words of the seam. What isn't certain never gets here: a warm-up, a failed check sum and half a packet have no value.
    final class OtherSensorSource: OtherSensorReading {
        let kind = SourceKind.sensor
        private let link: CoreBrandSensor
        private let central: SensorCentral?
        private let news: News
        private let log: @Sendable (String) -> Void
        private var tell: ((SourceNews) -> Void)?
        private var newest: Date?
        private var facts: CoreBrandFacts?
        /// What it said last, without the readings.
        private var said: CoreBrandStatus?
        private var quiet: Task<Void, Never>?
        private let clock: any TimeSource
        /// When the one asked about started (`isItYours`).
        private var asked: Int64?

        /// `radio`: a made-up one in tests; nil = Core Bluetooth. `isThere`: one is kept, so Bluetooth is opened at once.
        init(
            secrets: any SecretStoring, isThere: Bool, radio: (any CoreBrandRadio)? = nil,
            clock: any TimeSource = SystemClock(), log: @escaping @Sendable (String) -> Void,
            hold: @escaping @Sendable (String) -> @Sendable () -> Void
        ) {
            (self.log, self.clock) = (log, clock)
            news = News(log: log, hold: hold)
            central = radio == nil ? SensorCentral(log: log) { hold("other sensor") } : nil
            let radio: any CoreBrandRadio = radio ?? central!
            link =
                OtherSensorLink(
                    secrets: SharingSecrets(secrets), radio: radio, clock: Clocks(clock: clock), news: news
                ).link
            news.to = { [weak self] in self?.take($0) }
            if isThere { central?.open(for: link) }
        }

        /// What the made-up radio of a test says goes here.
        var heard: CoreBrandSensor { link }

        // MARK: LiveSource

        func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) {
            newest = since
            self.tell = tell
            central?.open(for: link)
            link.start()
        }

        func stop() async {
            tell = nil
            quiet?.cancel()
            link.stop()
        }

        func look() { link.look() }

        // MARK: OtherSensorReading

        func pair(_ family: OtherSensorFamily) async -> Answer {
            (facts, said, asked) = (nil, nil, nil)
            let isKept = await withCheckedContinuation { done in
                // the engine answers on its own thread: a closure of the main one would end the app there
                link.pair(profile: family.rawValue, id: "") { @Sendable in done.resume(returning: $0.boolValue) }
            }
            log("other sensor: \(family.rawValue) \(isKept ? "chosen" : "couldn't be kept")")
            return isKept ? .success(()) : .failure(.notStored)
        }

        func isYours(_ yes: Bool) {
            // *Look for Another* may be asked of one that never was a question
            guard asked != nil || !yes else { return }
            link.isYours(start: asked ?? 0, yes: yes)
            asked = nil
        }

        func forget() async {
            quiet?.cancel()
            await withCheckedContinuation { done in link.forget { @Sendable in done.resume() } }
            (facts, said, asked, newest) = (nil, nil, nil, nil)
        }

        // MARK: What it says

        private enum Said: @unchecked Sendable {
            case status(CoreBrandStatus)
            case readings([SukraraCore.Reading], release: @Sendable () -> Void)
            case sensor(CoreBrandFacts?)
        }

        private func take(_ said: Said) {
            switch said {
            case .readings(let readings, let release):
                guard let tell else { return release() }
                newest = max(untilNow() ?? .distantPast, readings.map(\.t).max() ?? .distantPast)
                tell(.readings(readings))
                // the wake doesn't end before they are on the disk and judged
                tell(.stored { release() })
                tell(.answered(clock.now))
                sayQuiet()
            case .sensor(let facts):
                self.facts = facts
                tell?(.sensor(facts.flatMap(info)))
            case .status(let status):
                self.said = status
                if case .isityours = status.state { asked = status.start }
                say(status)
            }
        }

        /// When its newest reading was. None is of a time to come: that one is from before the clock was set back, and counts as now.
        private func untilNow() -> Date? {
            if let newest, newest > clock.now { self.newest = clock.now }
            return newest
        }

        /// After a restart only that it ended is known, not when: one that ended before its time did so after its last reading.
        private func ended(_ f: CoreBrandFacts) -> Date? {
            guard f.ended > 0 else { return nil }
            let said = Date(timeIntervalSince1970: TimeInterval(f.ended))
            return said > clock.now ? untilNow() ?? clock.now : said
        }

        private func info(_ f: CoreBrandFacts) -> SensorInfo? {
            guard f.start > 0 else { return nil }
            return SensorInfo(
                start: TimeInterval(f.start), end: TimeInterval(f.end), warmupEnd: TimeInterval(f.warmupEnd),
                renew: .here, endedAt: ended(f)?.timeIntervalSince1970)
        }

        private var family: OtherSensorFamily { facts.flatMap { OtherSensorFamily(rawValue: $0.profile) } ?? .dexcomG7 }

        /// Its first reading since it was chosen here is still to come.
        private var isFirst: Bool {
            guard let newest else { return true }
            return newest.timeIntervalSince1970 < TimeInterval(facts?.pairedAt ?? 0)
        }

        private var hasNews: Bool {
            !isFirst && untilNow().map { clock.now.timeIntervalSince($0) < family.quietAfter } ?? false
        }

        private func say(_ status: CoreBrandStatus) {
            guard let tell else { return }
            func say(_ state: WhyFacts.State, since: Date? = nil, until: Date? = nil) {
                tell(.why(WhyFacts(state: state, since: since ?? newest, until: until, isFirst: isFirst)))
            }
            func other(_ state: OtherSensor.State) { say(.otherSensor(OtherSensor(state: state, family: family))) }
            switch status.state {
            case .live:
                tell(.why(WhyFacts()))
                return sayQuiet()
            // between two calls that is how it is: worth a word only once readings are missing
            case .searching where !hasNews: other(.searching)
            case .notfound where !hasNews: other(.notFound)
            case .waiting where !hasNews: isFirst ? other(.found) : say(.sensorQuiet)
            case .waitingforapp where !hasNews: other(.waitsForApp)
            case .unknown: return
            // also when that is all it says from here on: after a restart far from the sensor
            case .searching, .notfound, .waiting, .waitingforapp: return sayQuiet()
            // locked: read at the next look, and nothing has to be set up again
            case .none, .locked: say(.sensorQuiet)
            case .unreadable, .wrongid: other(.unreadable)
            case .bluetoothoff: say(.bluetoothOff)
            case .bluetoothrefused: say(.bluetoothRefused)
            case .enterpin: other(.enterPin)
            case .nosession: other(.noSession)
            case .isityours: other(.isItYours(Date(timeIntervalSince1970: TimeInterval(status.start))))
            case .warmingup:
                tell(.answered(clock.now))
                say(.warmUp, until: facts.map { Date(timeIntervalSince1970: TimeInterval($0.warmupEnd)) })
            case .calibration: other(.calibration)
            case .temporary: other(.temporary)
            case .sensorerror: other(.sensorError)
            case .nonumber: other(.noNumber)
            case .refused: other(.refused)
            case .wrongpin: other(.wrongPin)
            case .ended: say(.sensorEnded, since: facts.flatMap(ended))
            // a word of a newer engine
            default: return
            }
            quiet?.cancel()
        }

        /// Once the next readings are overdue: that they are, and why if it said so.
        private func sayQuiet() {
            quiet?.cancel()
            guard let newest = untilNow() else { return }
            let left = family.quietAfter - clock.now.timeIntervalSince(newest)
            quiet = Task { [weak self] in
                try? await Task.sleep(for: .seconds(max(1, left)))
                guard !Task.isCancelled, let self, let said else { return }
                if said.state == .live {
                    tell?(.why(WhyFacts(state: .sensorQuiet, since: self.newest, listensSince: self.newest)))
                } else {
                    say(said)
                }
            }
        }

        /// The engine's words, from its queue to the main one, in order.
        private nonisolated final class News: NSObject, CoreBrandNews, @unchecked Sendable {
            private let line: @Sendable (String) -> Void
            private let hold: @Sendable (String) -> @Sendable () -> Void
            /// Set once, before anything is asked.
            var to: @MainActor (Said) -> Void = { _ in }

            init(log: @escaping @Sendable (String) -> Void, hold: @escaping @Sendable (String) -> @Sendable () -> Void)
            {
                (line, self.hold) = (log, hold)
            }

            private func pass(_ said: Said) { DispatchQueue.main.async { MainActor.assumeIsolated { self.to(said) } } }

            func status(status: CoreBrandStatus) { pass(.status(status)) }

            func readings(readings: [CoreBrandReading]) {
                pass(
                    .readings(
                        readings.map {
                            SukraraCore.Reading(
                                t: Date(timeIntervalSince1970: TimeInterval($0.at)), mgdl: Int($0.mgdl),
                                sensorRate: $0.rate?.doubleValue)
                        }, release: hold("reading")))
            }

            func sensor(facts: CoreBrandFacts?) { pass(.sensor(facts)) }

            func log(line: String) { self.line(line) }
        }

        private nonisolated final class Clocks: NSObject, CoreBrandClock, @unchecked Sendable {
            private let clock: any TimeSource
            init(clock: any TimeSource) { self.clock = clock }

            func ms() -> Int64 { Int64(clock.now.timeIntervalSince1970 * 1000) }
            func elapsed() -> Int64 { clock.monotonic.map { Int64($0 * 1000) } ?? ms() }
        }
    }
#endif
