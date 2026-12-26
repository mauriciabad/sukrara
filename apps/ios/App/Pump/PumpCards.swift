// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

struct PumpPageView: View {
    let page: PumpPage

    var body: some View {
        switch page {
        case .pump: PumpView()
        case .set: SetView()
        case .rings: RingsView()
        case .choose: ChoosePumpView()
        }
    }
}

/// What home asks about the pump: each once, and gone with its answer.
enum PumpCards {
    static func all(_ model: AppModel, now: Date) -> [HomeCard] {
        guard let care = model.pumpCare else { return [] }
        func open(_ page: PumpPage) -> () -> Void { { model.doors.pump.opens = page } }
        var cards: [HomeCard] = []
        if care.asksWhichPump(model.pumpUse, at: now) {
            cards.append(HomeCard("pump.which") { WhichPumpCard(choose: open(.choose)) })
        }
        if let at = care.refill { cards.append(HomeCard("pump.refill") { RefillQuestion(care: care, at: at) }) }
        if care.isWearers, let set = care.worn, let left = care.left(set), left <= 0 {
            cards.append(HomeCard("pump.set") { SetLateCard(care: care, set: set, left: left, open: open(.set)) })
        }
        if care.asksWhereAlertsRing(model.alerts.rules) {
            cards.append(HomeCard("pump.rings") { RingsCard(care: care, choose: open(.rings)) })
        }
        return cards
    }
}

/// Nobody said which pump is used while this iPhone shows signs of one: no close, for what Sukrara counts for a pump is missing
/// until then. *No pump* is an answer too.
private struct WhichPumpCard: View {
    let choose: () -> Void
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?
    @State private var work = PageWork()

    var body: some View {
        Block(
            title: Text(.pump("Choose your pump")),
            line: Text(.pump("Until then its active insulin and your set’s days may be missing."))
        ) {
            Image("dia-pump").foregroundStyle(Color.accentColor)
        } buttons: {
            ButtonPair {
                Button(action: choose) {
                    Text(.pump("Choose Pump")).fontWeight(.semibold).frame(maxWidth: .infinity)
                }
                .blockButton(.accentColor)
                Button {
                    work.run {
                        await model.pumps.choose(nil)
                    } then: { answer in
                        problem = model.settingProblem(answer)
                    }
                } label: {
                    Text(.pump("No Pump")).foregroundStyle(Color.primary).frame(maxWidth: .infinity)
                }
                .blockButton()
            }
        }
        .problemAlert($problem)
        .ends(work)
    }
}

/// The set is due today, or late.
private struct SetLateCard: View {
    let care: PumpCare
    let set: PumpPart
    let left: Int
    let open: () -> Void

    var body: some View {
        let isPod = set.look == .pod
        Block(
            title: Text(verbatim: PumpText.reminder(left: left, isPod: isPod)),
            line: Text(
                verbatim: PumpText.wornSince(
                    set.start, name: SetTypeLook.name(set.type, mine: care.sets), isPod: isPod))
        ) {
            Image("dia-set").foregroundStyle(left < 0 ? Color.caution : Color.accentColor)
        } buttons: {
            Button(action: open) {
                Text(.pump("Log Change…")).foregroundStyle(Color.primary).frame(maxWidth: .infinity)
            }
            .blockButton()
        }
    }
}

/// A pump shows beside one's own glucose, and nobody said where its wearer's alerts ring (SPEC §2 "Alert sources").
private struct RingsCard: View {
    let care: PumpCare
    let choose: () -> Void

    var body: some View {
        Block(
            title: Text(.pump("Where should your alerts ring?")),
            line: Text(.pump("Your pump rings too. Choose who does, so you don’t hear each low three times."))
        ) {
            Image(systemName: "bell.badge").foregroundStyle(Color.accentColor)
        } buttons: {
            ButtonPair {
                Button(action: choose) {
                    Text(.pump("Choose")).fontWeight(.semibold).frame(maxWidth: .infinity)
                }
                .blockButton(.accentColor)
                Button {
                    care.closeRingsTip()
                } label: {
                    Text(.pump("Not Now")).foregroundStyle(Color.primary).frame(maxWidth: .infinity)
                }
                .blockButton()
            }
        }
    }
}

/// *New reservoir at 20:14 · Did you change the set too?*, as its notification asks.
struct RefillQuestion: View {
    let care: PumpCare
    let at: Int64
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    var body: some View {
        Block(
            title: Text(.pump("New reservoir at \(PumpText.time(at))")),
            line: Text(.pump("Did you change the set too?"))
        ) {
            Image("dia-pump").foregroundStyle(Color.accentColor)
        } buttons: {
            ButtonPair {
                button(.pump("Yes, the Set Too"), isSetToo: true)
                button(.pump("No, Only Insulin"), isSetToo: false)
            }
        }
        .problemAlert($problem)
    }

    private func button(_ title: LocalizedStringResource, isSetToo: Bool) -> some View {
        Button {
            Task { problem = model.settingProblem(await care.answer(.refill(isSetToo: isSetToo))) }
        } label: {
            Text(title).foregroundStyle(Color.primary).frame(maxWidth: .infinity)
        }
        .blockButton()
    }
}
