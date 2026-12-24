// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraCore
    import SukraraShare
    import SwiftUI

    /// Settings › Source in every state (#315): what `AppModel.sourceNow` would say, made up here.
    extension WindowSnapshots {
        private static var at: Date { Date() }

        private static func pump(_ id: String, minutes: Double) -> PumpState {
            var hub = PumpHub()
            var info = EasyViewPumpMap.info
            info.id = id
            let t = Int64(at.timeIntervalSince1970 - minutes * 60)
            hub.attach(info)
            hub.apply(PumpUpdate(status: PumpStatus(t: t)), from: id, now: Int64(at.timeIntervalSince1970))
            return hub.state(Int64(at.timeIntervalSince1970), glucose: nil, madeUp: [id])
        }

        private static let easyViewID = "medtrum:0000000a"

        private static func account(said: Bool?, shown: String? = "ana") -> AccountPump {
            AccountPump(
                id: easyViewID, follows: "Lucía García", shown: shown, shownName: shown == nil ? nil : "Ana", said: said
            )
        }

        /// The states, by name: what arrives, and the pump chosen.
        private static func states() -> [(String, SourceNow)] {
            func now(
                _ kind: SourceKind?, _ name: String? = nil, minutes: Double? = 2, glucose: FlowNow = .works,
                pump: PumpSystem? = nil, state: PumpState = .none, account: AccountPump? = nil
            ) -> SourceNow {
                SourceNow(
                    kind: kind, name: name, latest: minutes.map { at.addingTimeInterval(-$0 * 60 - 5) },
                    glucose: glucose,
                    pump: pump, pumpState: state, account: account)
            }
            var loop = now(.nightscout, pump: .nightscout, state: self.pump("nightscout:0000000a", minutes: 3))
            loop.site = "ana.example.org"
            return [
                ("pump", now(.miniMed, "Ana", pump: .miniMed, state: self.pump("minimed", minutes: 2))),
                ("loop", loop),
                ("pen", now(.libreLinkUp, "Ana", minutes: 1)),
                ("dexcomshare", now(.dexcomShare, minutes: 3)),
                ("dexcomshare-tandem", now(.dexcomShare, minutes: 3, pump: .tandem)),
                ("dexcomshare-quiet", now(.dexcomShare, minutes: 40, glucose: .broken)),
                ("wearer", now(.sukrara, "Marta", minutes: 1, pump: .sukrara, state: self.pump("sukrara", minutes: 1))),
                ("medtrum", now(.libreLinkUp, "Ana", pump: .medtrum, account: account(said: nil))),
                (
                    "medtrum-yes",
                    now(
                        .libreLinkUp, "Ana", pump: .medtrum, state: self.pump(easyViewID, minutes: 2),
                        account: account(said: true))
                ),
                ("medtrum-no", now(.libreLinkUp, "Ana", pump: .medtrum, account: account(said: false))),
                (
                    "medtrum-juggluco",
                    now(.lanJuggluco, pump: .medtrum, account: account(said: nil, shown: nil))
                ),
                ("other", now(.libreLinkUp, "Ana", minutes: 1, pump: .other)),
                ("signedout", now(.miniMed, "Ana", minutes: 24, glucose: .broken, pump: .miniMed)),
                ("quiet", now(.sukrara, "Marta", minutes: 24, glucose: .broken)),
                ("none", now(nil, minutes: nil, glucose: .waiting)),
            ]
        }

        private static func model(_ now: SourceNow, follow: FollowModel) -> SettingsModel {
            let store = InMemorySettingsStore()
            store.set(now.kind?.rawValue ?? "", for: MacSettings.sourceKind)
            store.set(now.pump == .sukrara ? "" : now.pump?.rawValue ?? PumpSystem.none, for: MacSettings.sourcePump)
            let nobody = FollowModel(status: .notFollowing, actions: nil)
            let m = SettingsModel(store: store, follow: now.kind == .sukrara ? follow : nobody, version: "0.23.0")
            m.source.following = { now.kind == .sukrara }
            m.sourceNow = { now }
            m.pumpState = { now.pumpState }
            m.easyView.available = { true }
            if let a = now.account {
                let snapshot = EasyViewSnapshot(
                    email: "ana@example.com", people: [.init(uid: "1", name: a.follows ?? "", pump: true)], picked: "1",
                    name: a.follows ?? "", health: a.said == true ? .live : .off, lastData: at.addingTimeInterval(-125))
                m.easyView.snapshot = { snapshot }
            }
            m.careLink.available = { true }
            let reading = now.latest.map { Reading(t: $0, mgdl: 118) }
            let careLink = CareLinkSnapshot(
                username: "ana_g", role: .patient, signInAgain: now.glucose == .broken, running: true, outcome: .ok,
                readings: reading.map { [$0] } ?? [], monitoring: true)
            m.careLink.snapshot = { now.kind == .miniMed ? careLink : .off }
            m.libreLinkUp.available = { true }
            m.libreLinkUp.snapshot = {
                now.kind != .libreLinkUp
                    ? .off
                    : LibreLinkUpSnapshot(
                        email: "ana@example.com", patient: "ana", name: "Ana", running: true, outcome: .ok,
                        readings: reading.map { [$0] } ?? [], monitoring: true)
            }
            if now.kind == .dexcomShare {
                let account = "ous:11111111-2222-4333-8444-555555555555"
                store.set(account, for: MacSettings.dexcomShareAccount)
                m.dexcomShare.available = { true }
                m.dexcomShare.snapshot = {
                    DexcomShareSnapshot(
                        name: "ana.example", region: .ous, account: account, held: account, running: true, outcome: .ok,
                        readings: reading.map { [$0] } ?? [], monitoring: true)
                }
            }
            m.pane = .source
            return m
        }

        private static func window(_ m: SettingsModel, _ height: CGFloat) -> AnyView {
            AnyView(
                SettingsView(
                    model: m, loginItem: nil, updates: nil, openFollow: {}, reconnect: {}, answerSource: {},
                    openAbout: {}
                ).settingsWindow(m, width: 620, height: height))
        }

        static func sourceScenes(follow: FollowModel) -> [(String, AnyView)] {
            var out: [(String, AnyView)] = []
            for (name, now) in states() {
                // a question asked by itself would lie over the pane: closed here, drawn apart
                let m = model(now, follow: follow)
                m.pumpNotNow = now.account
                out.append(("settings-source-\(name)", window(m, 760)))
                if now.pump == .medtrum {
                    let page = model(now, follow: follow)
                    page.pages = [.medtrum]
                    page.pumpNotNow = now.account
                    out.append(("settings-source-\(name)-page", window(page, 640)))
                }
                for (what, height) in [(PumpOrSource.pump, 1250.0), (.source, 1250)]
                where ["pump", "pen", "dexcomshare", "wearer", "medtrum-yes"].contains(name) {
                    let sheet = model(now, follow: follow)
                    sheet.chooser = what
                    out.append(
                        ("choose-\(what)-\(name)", AnyView(ChooserSheet(model: sheet).frame(height: height))))
                }
            }
            // the wearer's phone reads the Dexcom app, whose number repeats (contracts/alerts SPEC §1): *Their source* says it
            for st in [WearerStatus.sameNumber, WearerStatus.oldNumber, WearerStatus.unsureNumber] {
                let marta = FollowModel(
                    status: .following(wearer: "Marta", lastReading: at.addingTimeInterval(-24 * 60), canWrite: true),
                    actions: nil)
                marta.wearerStatus = WearerStatus(src: "dexcomApp", st: st, at: Int(at.timeIntervalSince1970) - 60)
                let quiet = SourceNow(
                    kind: .sukrara, name: "Marta", latest: at.addingTimeInterval(-24 * 60), glucose: .works,
                    otherSource: .dexcomApp)
                let page = model(quiet, follow: marta)
                page.pages = [.service(.sukrara)]
                out += [
                    ("settings-source-\(st)", window(model(quiet, follow: marta), 760)),
                    ("settings-source-\(st)-page", window(page, 640)),
                ]
            }
            // the pump that brought the glucose is taken off: the source first
            let leaving = model(states()[0].1, follow: follow)
            leaving.pickPump(nil)
            out.append(("choose-source-leaving", AnyView(ChooserSheet(model: leaving).frame(height: 1250))))
            // a pump just taken off, with its way back
            let removed = model(states()[6].1, follow: follow)
            removed.sourceNow = { states()[2].1 }
            removed.removedPump = .medtrum
            out.append(("settings-source-removed", window(removed, 760)))
            // the question, over the pane
            let asks = model(states()[4].1, follow: follow)
            out.append(("settings-source-question", window(asks, 760)))
            // setup's two lists
            for step in [SetupFlow.Step.pump, .source] {
                let m = SetupModel(
                    settings: SettingsModel(store: InMemorySettingsStore(), follow: follow, version: "0.23.0"))
                m.pickedPhone = false
                m.flow.open(step)
                out.append(("setup-list-\(step.rawValue)", AnyView(SetupView(model: m, close: {}))))
            }
            return out
        }
    }
#endif
