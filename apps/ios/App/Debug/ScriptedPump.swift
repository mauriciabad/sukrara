// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraCore
    import SukraraGraph

    /// The made-up pump of the scenes `pump` and `pumpLate`, and what a person looks after on it: nothing is told outside.
    enum ScriptedPump {
        static func care() -> PumpCare {
            let home = URL.temporaryDirectory.appending(
                path: "scripted-pump-" + UUID().uuidString, directoryHint: .isDirectory)
            let files = LiveFiles(paths: SukraraPaths(home: home))
            files.prepare()
            let care = PumpCare(
                kept: files.pumpCare(PhoneClock()), memory: files.pumpCareMemory(PhoneClock()), rules: Rules(),
                clock: PhoneClock(), zone: { .current })
            care.changed = { [weak care] in _ = care?.telling() }
            Task {
                await care.load()
                _ = await care.set(sets: [
                    MySet(id: "minimed-mio-advance", days: 3), MySet(id: "minimed-extended", days: 7),
                ])
            }
            return care
        }

        /// 2.4u active and SmartGuard on; `late`: suspended by the person, an old set and little insulin, another time zone.
        static func state(late: Bool, now: Date) -> PumpState {
            let t = Int64(now.timeIntervalSince1970) - 120
            var pump = PumpState()
            pump.source = CareLinkPumpMap.info
            pump.status = PumpStatus(
                t: t, model: "minimed_780g", algorithm: .pump,
                automation: PumpAutomation(state: late ? .off : .automatic, t: t),
                delivery: late
                    ? PumpDeliveryNow(kind: .suspended, rate: 0, until: t + 1800, t: t)
                    : PumpDeliveryNow(kind: .automated, rate: 0.9, until: nil, t: t),
                iob: PumpIob(units: 2.4, counts: .bolus, t: t), insulin: PumpInsulin(units: late ? 14 : 112, t: t),
                battery: PumpBattery(pct: late ? 12 : 80, t: t))
            pump.parts = [
                SukraraCore.PumpPart(
                    kind: .site, look: .set, type: "minimed-extended", lifeDays: 7, start: t - (late ? 9 : 2) * 86_400,
                    by: .pump)
            ]
            // the last day's automatic doses, and a bolus that stopped short
            pump.doses = (0..<40).map {
                AutoDose(t: t - $0 * 1500, units: $0 % 3 == 0 ? 0.3 : 0.05, bolus: $0 % 3 == 0)
            }
            return pump
        }

        static func use(late: Bool, now: Date) -> PumpFacts {
            let offset = Int64(TimeZone.current.secondsFromGMT(for: now))
            let at = now.addingTimeInterval(-120)
            return PumpFacts(
                pump: .miniMed, isAnswered: true, person: .yours, at: at,
                clock: .init(offsetS: offset - (late ? 21_600 : 0), t: Int64(at.timeIntervalSince1970)))
        }

        /// Enough for a picture: the due evening and the next ones.
        private final class Rules: PumpCareRules {
            func slots(
                start: Int64, lifeDays: Int, _ reminders: SetReminders, dayStartMin: Int, zone: TimeZone, now: Int64,
                reminded: Int64
            ) -> [Int64] {
                let midnight = Int64(
                    Calendar.current.startOfDay(for: Date(timeIntervalSince1970: TimeInterval(now)))
                        .timeIntervalSince1970)
                let left = PumpDays.left(
                    start: start, lifeDays: lifeDays, now: now, dayStartMin: dayStartMin, zone: zone)
                return reminders.on ? [midnight + Int64(max(left, 0)) * 86_400 + 72_000] : []
            }
            func snoozed(at now: Int64, night: Night, zone: TimeZone) -> Int64 { now + 3600 }
            func clock(
                _ pump: PumpClock?, _ asked: ClockAsked, phoneOffsetS: Int64, now: Int64, on: Bool, apartS: Int64
            ) -> ClockAsked {
                guard on, let pump, abs(phoneOffsetS - pump.offsetS) >= apartS else { return ClockAsked() }
                return ClockAsked(asked: "apart", seen: "", apartS: phoneOffsetS - pump.offsetS)
            }
        }
    }
#endif
