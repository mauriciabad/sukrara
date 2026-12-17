// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import AppKit
    import SukraraCore
    import SukraraGraph
    import SukraraShare
    import SwiftUI

    /// The Insulin Pump, Infusion Set and Readings panes in every state, with the synthetic pump: a MiniMed 780G user, a pen
    /// user, a follower; their pages and sheets.
    extension WindowSnapshots {
        /// A settings model over an app with the synthetic pump in `states` (nil = none), her `sets` and no real source.
        private static func pumpSettings(
            _ states: Set<String>?, user: Bool = true, sets: [String] = ["minimed-extended", "minimed-mio-advance"],
            theirs: Bool = false, from: SettingsFrom = .custom
        ) -> SettingsModel {
            let now = Int64(Date().timeIntervalSince1970)
            let app = AppModel(
                plan: LaunchPlan(
                    mode: .normal, services: .none, data: .isolated(root: URL(fileURLWithPath: "/tmp"))))
            if let states {
                app.showPump(SyntheticPump.info(.pump), SyntheticPump.day(now, kind: .pump, states: states))
            }
            let store = InMemorySettingsStore()
            let mine = SetConfig(sets.compactMap { PumpSets.set($0) }.map { MySet(id: $0.id, days: $0.days) })
            store.set(mine.json, for: MacSettings.pumpSets)
            store.set(from.rawValue, for: MacSettings.settingsFrom)
            app.setConfig = mine
            app.pumpUser = user
            if theirs {
                var following = FollowerSnapshot.empty
                following.link = .following(wearer: "Ana", canWrite: true)
                app.apply(following)
            }
            let wearer = theirs ? WearerSettings(json: "{}", wearer: "Ana") : nil
            let m = SettingsModel(
                store: store, follow: FollowModel(status: .notFollowing, actions: nil, macName: "Mac"), wearer: wearer,
                version: "0.12.0")
            if user { m.pumpUser = true }
            app.takePump(from: store)
            m.pumpState = { app.pump }
            m.sourceNow = { app.sourceNow }
            m.cardData = { app.cardData }
            m.pumpParams = { app.pumpParams }
            m.followsSomeoneElse = { theirs }
            m.sets = InfusionSetModel(
                app: app, treatments: TreatmentsModel(rows: [], canWrite: true, actions: nil), store: store)
            return m
        }

        private static func pane(
            _ name: String, _ pane: SettingsModel.Pane, _ m: SettingsModel, _ height: CGFloat,
            page: SettingsPage? = nil
        ) -> (String, AnyView) {
            m.pane = pane
            if let page { m.pages = [page] }
            return (
                name,
                AnyView(
                    SettingsView(model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {})
                        .settingsWindow(m, width: 600, height: height))
            )
        }

        static func pumpPaneScenes() -> [(String, AnyView)] {
            func named() -> SettingsModel {
                let m = pumpSettings([])
                m.updatePump { $0.modeNames[.less] = "Gym" }
                return m
            }
            let pen = { pumpSettings(nil, user: false, sets: []) }
            func trend(_ m: SettingsModel, pump: Bool) -> SettingsModel {
                m.pumpArrows = { pump }
                m.newestReading = { Reading(t: Date().addingTimeInterval(-60), mgdl: 118) }
                return m
            }
            let missing = trend(pumpSettings([]), pump: true)
            missing.arrowArrives = { false }
            let off = trend(pumpSettings([]), pump: true)
            off.trendSame = false
            return [
                pane("settings-pump", .pump, named(), 640),
                pane("settings-pump-suspended", .pump, pumpSettings(["pause"]), 640),
                pane("settings-pump-stopped", .pump, pumpSettings(["stopped"]), 640),
                pane("settings-pump-mode", .pump, pumpSettings(["less"]), 640),
                pane("settings-pump-lost", .pump, pumpSettings(["lost"]), 640),
                pane("settings-pump-theirs", .pump, pumpSettings([], theirs: true, from: .wearer), 760),
                pane("settings-pump-no-data", .pump, pumpSettings(nil), 900),
                pane("settings-pump-pen", .pump, pen(), 900),
                pane("settings-mode-names", .pump, named(), 640, page: .modeNames),
                pane("settings-mode-names-pen", .pump, pen(), 640, page: .modeNames),
                pane("settings-set", .infusionSet, pumpSettings([]), 620),
                pane("settings-set-late", .infusionSet, pumpSettings(["set-late"]), 620),
                pane("settings-set-none", .infusionSet, pumpSettings(nil, sets: []), 560),
                pane("settings-set-theirs", .infusionSet, pumpSettings([], theirs: true, from: .wearer), 560),
                pane("settings-set-pen", .infusionSet, pen(), 560),
                pane("settings-trend", .readings, trend(pen(), pump: false), 1330),
                pane("settings-trend-pump", .readings, trend(pumpSettings([]), pump: true), 1330),
                pane("settings-trend-pump-missing", .readings, missing, 1330),
                pane("settings-trend-pump-off", .readings, off, 1330),
            ] + setSheets()
        }

        private static func setSheets() -> [(String, AnyView)] {
            let m = pumpSettings([])
            guard let sets = m.sets else { return [] }
            return [
                ("sets-add", AnyView(AddSetSheet(sets: sets))),
                ("sets-search", AnyView(AddSetSheet(sets: sets, query: "mio"))),
                ("sets-details", AnyView(SetSheet(sets: sets, id: "minimed-extended"))),
                ("sets-custom", AnyView(CustomSetSheet(sets: sets, set: nil))),
            ]
        }
    }
#endif
