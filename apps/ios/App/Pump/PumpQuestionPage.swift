// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// The first start's *Do you use an insulin pump?*, last before home. A MiniMed that brings the glucose has answered it, and
/// somebody else's pump comes with their glucose: neither is asked.
struct PumpQuestionPage: View {
    let goOn: () -> Void
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?
    @State private var work = PageWork()

    var body: some View {
        let pump = model.pumpUse.pump
        StartPage(
            title: Text(.pump("Do you use an insulin pump?")),
            line: Text(
                .pump("Sukrara shows its active insulin beside your glucose and counts your infusion set’s days."))
        ) {
            Section {
                Button {
                    work.run {
                        await model.pumps.choose(nil)
                    } then: { answer in
                        problem = model.settingProblem(answer)
                        if problem == nil { goOn() }
                    }
                } label: {
                    HStack {
                        Text(.pump("No")).foregroundStyle(Color.primary)
                        Spacer()
                        if work.isRunning {
                            ProgressView()
                        } else if model.pumpUse.isAnswered, pump == nil {
                            Image(systemName: "checkmark").foregroundStyle(Color.accentColor).fontWeight(.semibold)
                        }
                    }
                }
                NavigationLink {
                    ChoosePumpView()
                } label: {
                    if let pump {
                        PumpLabel(
                            pump: pump, model: model.pump.status?.model,
                            title: Words.name(pump, model: model.pump.status?.model))
                    } else {
                        Text(.pump("Yes, choose it"))
                    }
                }
            } footer: {
                Text(.pump("You can change it later in Settings › Source."))
            }
        } buttons: {
            if model.pumpUse.isAnswered || pump != nil {
                Button(action: goOn) { MainLabel(title: "Continue") }.mainButton()
            } else {
                Button(action: goOn) { Text(.pump("Not Now")) }.quietButton()
            }
        }
        .onAppear { model.doors.pump.isAskedInStart = true }
        .problemAlert($problem)
        .ends(work)
    }
}
