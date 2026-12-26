// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

extension View {
    /// Once `isOn` is set: iOS's sheet to scan a pen, and then the page of what it read. `carbs`: typed already. `saved`: it is in the log.
    func readsPen(_ isOn: Binding<Bool>, carbs: String = "", saved: @escaping () -> Void = {}) -> some View {
        modifier(ReadsPen(isOn: isOn, carbs: carbs, saved: saved))
    }

    func penTroubleAlert(_ trouble: Binding<PenTrouble?>) -> some View {
        alert(
            Text(.pens("Not Logged")),
            isPresented: Binding {
                trouble.wrappedValue != nil
            } set: {
                if !$0 { trouble.wrappedValue = nil }
            },
            presenting: trouble.wrappedValue
        ) { _ in
            Button("OK") {}
        } message: {
            Text(PenWords.text($0))
        }
    }
}

private struct ReadsPen: ViewModifier {
    @Binding var isOn: Bool
    let carbs: String
    let saved: () -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase
    @State private var scanner = PenTagReader()
    @State private var brought: PenRead?
    @State private var end: PenScanEnd?

    func body(content: Content) -> some View {
        content
            // iOS gives no scan before the app is in front: a control may have started it
            .onChange(of: isOn && phase == .active, initial: true) {
                guard isOn, phase == .active else { return }
                isOn = false
                scan()
            }
            .sheet(
                isPresented: Binding {
                    brought != nil
                } set: {
                    if !$0 { brought = nil }
                }
            ) {
                if let brought {
                    PenReadView(read: brought, carbs: carbs, saved: saved)
                }
            }
            .alert(
                Text(end.map(PenWords.title) ?? ""),
                isPresented: Binding {
                    end != nil
                } set: {
                    if !$0 { end = nil }
                },
                presenting: end
            ) { _ in
                Button(.pens("Scan Again"), action: scan)
                Button("OK", role: .cancel) {}
            } message: {
                Text(PenWords.text($0))
            }
    }

    private func scan() {
        guard brought == nil, let hub = model.doors.pens.hub else { return }
        Task {
            switch await hub.scan(by: scanner) {
            case .success(let now): brought = now
            case .failure(.closed): break
            case .failure(let why): end = why
            }
        }
    }
}

/// *Read Insulin Pen*, greyed with its reason where none can be read.
struct ReadPenButton: View {
    @Binding var isOn: Bool
    @Environment(AppModel.self) private var model

    var body: some View {
        let why = Greyed.pens(model)
        Button {
            isOn = true
        } label: {
            Label {
                Text(.pens("Read Insulin Pen"))
            } icon: {
                Image("dia-pen").renderingMode(.template)
            }
        }
        .opacity(why == nil ? 1 : 0.45)
        .greyed(why)
    }
}

extension Greyed {
    /// nil = a pen can be read now.
    static func pens(_ model: AppModel) -> Greyed? {
        PenWords.why(model.doors.pens.block, hasNfc: PenTagReader.isAvailable).map { Greyed(reason: $0) }
    }
}
