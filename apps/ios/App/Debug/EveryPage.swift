// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SwiftUI

    /// `-page everyPage`: each page that `-page` can name is opened, one after the other, in the scene asked for, and must come to
    /// rest. One that hangs leaves no crash report: here the app ends with its name. `-after <page>` goes on behind it.
    struct EveryPage: View {
        @State private var name = ""
        @State private var model: AppModel?

        var body: some View {
            ZStack {
                Color.clear
                if let model { page.environment(model).id(name) }
            }
            .task { await all() }
        }

        @ViewBuilder private var page: some View {
            if let page = DebugPage(rawValue: name) { DebugPageView(page: page) } else { PlacePicture(name: name) }
        }

        private func all() async {
            let arguments = UserDefaults.standard
            let one = DebugScene.atLaunch.model()
            await one.readPhone()
            var names = DebugPage.allCases.map(\.rawValue)
            for more in AllPlaces.settings(one).map(\.id) + AllPlaces.pictures(one) where !names.contains(more) {
                names.append(more)
            }
            names.removeAll { ["everyPlace", "everyPage"].contains($0) }
            if let last = arguments.string(forKey: "after"), let at = names.firstIndex(of: last) {
                names.removeSubrange(...at)
            }
            var restless = 0
            for next in names {
                let made = DebugScene.atLaunch.model()
                await made.readPhone()
                (name, model) = (next, made)
                if let how = await Self.unrest(of: next) {
                    restless += 1
                    print("every page:", next, "HAS NO REST:", how)
                }
            }
            print("every page: \(names.count) opened, \(restless) without rest")
        }

        /// From beside the main thread, a second at a time: nil once it used under a fifth of a processor and answers within 0.1 s,
        /// after three seconds at the earliest.
        @concurrent private nonisolated static func unrest(of page: String) async -> String? {
            var how = ""
            for second in 1...10 {
                let before = used()
                try? await Task.sleep(for: .seconds(1))
                let share = used() - before
                let hangs = Task.detached {
                    guard (try? await Task.sleep(for: .seconds(5))) != nil else { return }
                    print("every page:", page, "HANGS")
                    exit(1)
                }
                let asked = ContinuousClock.now
                await MainActor.run {}
                let wait = ContinuousClock.now - asked
                hangs.cancel()
                if share < 0.2, wait < .milliseconds(100) {
                    if second > 2 { return nil }
                } else {
                    how = "\(Int(share * 100)) % of a processor, answers in \(wait)"
                }
            }
            return how
        }

        /// Processor seconds of the app so far.
        private nonisolated static func used() -> Double {
            var now = rusage()
            getrusage(RUSAGE_SELF, &now)
            return Double(now.ru_utime.tv_sec + now.ru_stime.tv_sec)
                + Double(now.ru_utime.tv_usec + now.ru_stime.tv_usec) / 1e6
        }
    }
#endif
