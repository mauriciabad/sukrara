// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraCore

    /// Made-up pens for pictures and for a simulator, which has no NFC: every state of a read's page by its name (`-page penRead`).
    enum PenScript {
        static func show(_ scene: DebugScene, _ door: PensDoor) {
            let script = Script(door)
            (door.script, door.hub, door.block) = (script, script, nil)
            door.pens = [pen(.now), pen(.now, "example2", "Night", .long, "novopen-6-blue", untested: true)]
            if UserDefaults.standard.bool(forKey: "penQuestion") { door.questions = [small(.now), same(.now)] }
        }

        private static func at(_ now: Date, minutes: Int) -> Int64 {
            Int64(now.timeIntervalSince1970) - Int64(minutes * 60)
        }

        static func pen(
            _ now: Date, _ serial: String = "example1", _ name: String = "NovoPen Echo Plus",
            _ kind: Treatment.Kind = .rapid,
            _ look: String? = "novopen-echo-plus-red", untested: Bool = false
        ) -> Pen {
            Pen(
                serial: serial, name: name, model: untested ? "NovoPen 6" : "NovoPen Echo Plus", kind: kind,
                since: at(now, minutes: 40_000), lastScan: at(now, minutes: 190), older: 12, untested: untested,
                check: untested ? .ok : .none, look: look)
        }

        private static func dose(
            _ now: Date, _ minutes: Int, _ units: Double, primed: Bool = false, isNew: Bool = false
        ) -> PenDose {
            PenDose(key: "\(minutes)", t: at(now, minutes: minutes), units: units, primed: primed, isNew: isNew)
        }

        private static func meal(_ now: Date) -> PenInjection {
            PenInjection(
                id: "meal", kind: .rapid, units: 8.5, t: at(now, minutes: 2), primed: 1.5,
                doses: [dose(now, 3, 1.5, primed: true), dose(now, 2, 8.5)])
        }

        static func small(_ now: Date) -> PenQuestion {
            PenQuestion(
                id: "small", serial: "example1", pen: "NovoPen Echo Plus", kind: .rapid, same: false,
                keys: ["52", "50"],
                doses: [dose(now, 52, 1, primed: true), dose(now, 50, 1.5)], units: 1.5, t: at(now, minutes: 50))
        }

        static func same(_ now: Date) -> PenQuestion {
            PenQuestion(
                id: "same", serial: "example1", pen: "NovoPen Echo Plus", kind: .rapid, same: true, keys: ["70"],
                doses: [dose(now, 70, 8.5)], units: 8.5, t: at(now, minutes: 70),
                candidates: [
                    PenTyped(id: "a", units: 5, t: at(now, minutes: 75)),
                    PenTyped(id: "b", units: 4, t: at(now, minutes: 58), by: .follower),
                ])
        }

        static func entry(_ now: Date) -> PenEntry {
            PenEntry(
                id: "meal", pen: "NovoPen Echo Plus", kind: .rapid, units: 8.5, primed: 1.5, t: at(now, minutes: 2),
                note: "Paella",
                doses: [dose(now, 3, 1.5, primed: true), dose(now, 2, 8.5)], version: 1, replacedUnits: 8,
                replacedAt: at(now, minutes: 5))
        }

        static func sessions(_ now: Date) -> [PenSession] {
            func one(_ minutes: Int, _ units: Double, _ status: PenSession.Status, primed: Double = 0) -> PenSession {
                PenSession(
                    serial: "example1", t: at(now, minutes: minutes), units: units, primed: primed, status: status,
                    entry: [.logged, .merged, .corrected].contains(status) ? "meal" : nil,
                    mergedFrom: status == .merged ? 6 : nil,
                    doses: (primed > 0 ? [dose(now, minutes + 1, primed, primed: true)] : [])
                        + (units > 0 ? [dose(now, minutes, units)] : []))
            }
            return [
                one(2, 8.5, .logged, primed: 1.5), one(190, 0, .priming, primed: 1), one(420, 6.5, .merged),
                one(1500, 4, .notLogged, primed: 1), one(1800, 7, .corrected), one(3000, 9, .before),
            ]
        }

        /// The read's page in each of its states.
        static func reads(_ now: Date) -> [String: PenRead] {
            var again = meal(now)
            (again.units, again.before) = (9.5, 8.5)
            again.doses = [dose(now, 9, 1.5, primed: true), dose(now, 8, 8.5), dose(now, 1, 1, isNew: true)]
            var typed = meal(now)
            typed.replaced = PenTyped(id: "a", units: 8, t: at(now, minutes: 6))
            let earlier = PenInjection(id: "early", kind: .rapid, units: 6, t: at(now, minutes: 1700))
            var check = pen(now, "example3", "NovoPen 6", untested: true)
            (check.check, check.look, check.shows, check.readAt) = (.none, nil, dose(now, 125, 6), at(now, minutes: 0))
            var new = pen(now)
            new.look = nil
            return [
                "penRead": PenRead(end: .read, pen: pen(now), injections: [typed]),
                "penReadTwo": PenRead(end: .read, pen: pen(now), injections: [meal(now), earlier]),
                "penReadMore": PenRead(end: .read, pen: pen(now), injections: [again]),
                "penReadNew": PenRead(end: .read, pen: new, isFirst: true, older: 143, offer: typed),
                "penReadCheck": PenRead(end: .read, pen: check, needsCheck: true),
                "penReadNotUsable": PenRead(end: .read, pen: check, notUsable: true),
                "penReadAsks": PenRead(end: .read, pen: pen(now), questions: [small(now), same(now)]),
                "penReadSmall": PenRead(end: .read, pen: pen(now), waiting: [dose(now, 2, 1), dose(now, 1, 1.5)]),
                "penReadNothing": PenRead(end: .read, pen: pen(now), last: meal(now)),
                "penReadClock": PenRead(end: .read, pen: pen(now), clockChanged: true, held: [dose(now, 90, 8.5)]),
            ]
        }

        /// Answers everything with yes, in memory. `-penScan penReadNew` = what a scan brings.
        private final class Script: PensAsks {
            private unowned let door: PensDoor
            init(_ door: PensDoor) { self.door = door }

            func scan(by scanner: any PenScanning) async -> Result<PenRead, PenScanEnd> {
                try? await Task.sleep(for: .seconds(0.7))
                let name = UserDefaults.standard.string(forKey: "penScan") ?? "penRead"
                return PenScript.reads(.now)[name].map(Result.success) ?? .failure(.brokeOff)
            }
            func matches(_ pen: Pen) async -> PenRead { PenScript.reads(.now)["penReadNew"] ?? PenRead(end: .lost) }
            func doesNotMatch(_ pen: Pen) async -> PenTrouble? { nil }
            func choose(_ kind: Treatment.Kind, for pen: Pen) async -> PenRead? {
                guard var read = PenScript.reads(.now)["penReadNew"] else { return nil }
                read.pen?.kind = kind
                read.offer?.kind = kind
                if kind == .long { read.offer?.replaced = nil }
                return read
            }
            func save(_ choices: PenChoices) async -> PenTrouble? { nil }
            func drop() {}
            func answer(_ question: PenQuestion, _ answer: PenAnswer) async -> PenTrouble? {
                door.questions.removeAll { $0.id == question.id }
                return nil
            }
            func sessions(_ serial: String) async -> [PenSession] { PenScript.sessions(.now) }
            func entry(_ id: String) async -> PenEntry? { PenScript.entry(.now) }
            func replaces(_ session: PenSession) async -> PenTyped? { nil }
            func log(_ session: PenSession, primed: Set<String>) async -> PenTrouble? { nil }
            func correct(_ entry: PenEntry, primed: Set<String>) async -> PenTrouble? { nil }
            func rename(_ serial: String, _ name: String) async -> PenTrouble? { change(serial) { $0.name = name } }
            func set(_ serial: String, kind: Treatment.Kind) async -> PenTrouble? { change(serial) { $0.kind = kind } }
            func set(_ serial: String, look: PenLook) async -> PenTrouble? {
                change(serial) { $0.look = look.rawValue }
            }
            func forget(_ serial: String) async -> PenTrouble? {
                door.pens.removeAll { $0.serial == serial }
                return nil
            }
            func checkAgain(_ serial: String) async -> PenTrouble? { change(serial) { $0.check = .none } }
            func undoBig(_ serial: String) async -> PenTrouble? { nil }
            func set(_ settings: PenSettings) async -> PenTrouble? {
                door.settings = settings
                return nil
            }
            private func change(_ serial: String, _ to: (inout Pen) -> Void) -> PenTrouble? {
                guard let i = door.pens.firstIndex(where: { $0.serial == serial }) else { return .changed }
                to(&door.pens[i])
                return nil
            }
        }
    }
#endif
