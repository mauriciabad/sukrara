// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation

    /// The upload to LibreView in a made-up state: `-libreview other` beside `-scene`, or Settings › Debug.
    enum LibreViewScene: String, CaseIterable, Identifiable {
        case off, signedIn, noAccount, refused, other, waiting, sent, yesterday, earlier, behind, offline, maintenance,
            busy, odd, notTaken, beside, besideOther, stopped, unknownApp, later

        var id: Self { self }

        var name: String {
            switch self {
            case .off: "Off"
            case .signedIn: "Off, signed in"
            case .noAccount: "On, no account"
            case .refused: "Password refused"
            case .other: "Another device uploads"
            case .waiting: "Nothing sent yet"
            case .sent: "Sent"
            case .yesterday: "Sent yesterday"
            case .earlier: "Earlier glucose waits"
            case .behind: "Nothing sent for hours"
            case .offline: "No internet"
            case .maintenance: "Maintenance"
            case .busy: "Too busy"
            case .odd: "Refused by LibreView"
            case .notTaken: "Treatments refused"
            case .beside: "Beside the Libre app"
            case .besideOther: "Beside it, another device sends"
            case .stopped: "The Libre app stopped"
            case .unknownApp: "A Libre app nobody knows"
            case .later: "As a build that can't"
            }
        }

        static var atLaunch: LibreViewScene {
            UserDefaults.standard.string(forKey: "libreview").flatMap(LibreViewScene.init) ?? .off
        }

        /// The Libre app has the sensor, whatever the scene says.
        private var isBeside: Bool { [.beside, .besideOther, .stopped, .unknownApp].contains(self) }

        /// `reads`: this iPhone reads a sensor of its own person.
        func facts(reads: Bool, now: Date) -> LibreViewFacts {
            var facts = LibreViewFacts()
            facts.readsSensor = reads && !isBeside
            facts.beside = isBeside && self != .unknownApp ? "FreeStyle LibreLink" : nil
            guard self != .off, self != .later else { return facts }
            facts.email = "alex@example.org"
            guard self != .signedIn else { return facts }
            facts.isOn = true
            (facts.at, facts.count) = (now.addingTimeInterval(-180), 2)
            facts.from = now.addingTimeInterval(-3 * 86_400)
            switch self {
            case .off, .signedIn, .later: break
            case .noAccount: (facts.state, facts.email) = (.signIn, nil)
            case .refused: (facts.state, facts.trouble) = (.signInAgain, .password)
            case .other: facts.state = .otherDevice
            case .waiting: (facts.state, facts.at, facts.from) = (.waiting, nil, now.addingTimeInterval(-60))
            case .sent: facts.state = .sent
            case .yesterday: (facts.state, facts.at) = (.sent, now.addingTimeInterval(-86_400))
            case .earlier:
                (facts.state, facts.from) = (.sent, now.addingTimeInterval(-600))
                facts.earlier = now.addingTimeInterval(-26 * 3600)
            case .behind:
                (facts.state, facts.at) = (.behind, now.addingTimeInterval(-5 * 3600))
                facts.behind = facts.at
            case .offline: (facts.state, facts.trouble) = (.failing, .offline)
            case .maintenance: (facts.state, facts.trouble) = (.failing, .maintenance)
            case .busy: (facts.state, facts.trouble) = (.failing, .busy)
            case .odd: (facts.state, facts.trouble) = (.failing, .refused)
            case .notTaken: (facts.state, facts.refusesTreatments) = (.sent, true)
            case .beside: facts.state = .sent
            case .besideOther: facts.state = .otherDevice
            case .stopped: (facts.state, facts.at) = (.libreAppStopped, now.addingTimeInterval(-900))
            case .unknownApp: facts.state = .libreAppUnknown
            }
            if isBeside { return facts }
            // as Android's uploader says it of an iPhone without a sensor
            if !reads { (facts.state, facts.trouble, facts.earlier, facts.behind) = (.off, nil, nil, nil) }
            return facts
        }
    }

    /// The upload as a script: nothing leaves the iPhone. Whoever signs in finds that another device uploads, as at first with the
    /// Libre app; taken over, the glucose since the scan waits for a word.
    final class ScriptedLibreView: LibreViewUpload {
        private(set) var facts: LibreViewFacts
        private let tell: (Fact) -> Void
        private let wait: Double
        private var isTaken: Bool

        init(_ facts: LibreViewFacts, wait: Double = 0.7, tell: @escaping (Fact) -> Void) {
            self.facts = facts
            self.wait = wait
            self.tell = tell
            isTaken = facts.isOn && facts.state != .otherDevice
        }

        private func work() async { try? await Task.sleep(for: .seconds(wait)) }

        private func done() -> Answer {
            tell(.libreView(facts))
            return .success(())
        }

        /// Any address with an @: nothing is sent, so a real password has no place here.
        func signIn(email: String, password: String) async -> Answer {
            await work()
            guard email.contains("@") else { return .failure(.refused) }
            facts.email = email
            if facts.isOn { go() }
            return done()
        }

        func signOut() async -> Answer {
            await work()
            facts.email = nil
            if facts.isOn { facts.state = .signIn }
            return done()
        }

        func set(on: Bool) async -> Answer {
            await work()
            facts.isOn = on
            if on {
                go()
            } else {
                (facts.state, facts.from, facts.earlier) = (.off, nil, nil)
                (facts.trouble, facts.behind) = (nil, nil)
            }
            return done()
        }

        private func go() {
            facts.trouble = nil
            facts.from = facts.from ?? .now
            facts.state = facts.email == nil ? .signIn : isTaken ? .waiting : .otherDevice
            guard facts.state == .waiting else { return }
            Task {
                try? await Task.sleep(for: .seconds(6 * wait))
                guard facts.state == .waiting else { return }
                (facts.state, facts.at, facts.count) = (.sent, .now, 2)
                _ = done()
            }
        }

        func set(sends: LibreViewFacts.Choice) async -> Answer {
            await work()
            facts.sends = sends
            return done()
        }

        func sendAgain() async -> Answer {
            await work()
            facts.state = .waiting
            return done()
        }

        func takeOver() async -> Answer {
            await work()
            isTaken = true
            if facts.beside == nil { facts.earlier = Date.now.addingTimeInterval(-3 * 3600) }
            go()
            return done()
        }

        func sendEarlier() async -> Answer {
            await work()
            (facts.from, facts.earlier) = (facts.earlier ?? facts.from, nil)
            return done()
        }

        func set(minutes: Double) async -> Answer {
            facts.minutes = minutes
            return done()
        }
    }
#endif
