// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI
import UniformTypeIdentifiers

/// Settings › Import and Export: where else a person's history may be than in LibreView's file.
struct ImportPlaceRows: View {
    @Environment(AppModel.self) private var model

    private var careLink: LocalizedStringResource {
        guard let days = model.fileDesk?.careLinkDays, days.access == .open else {
            return .history("The last 90 days, from its file")
        }
        return CareLinkDaysWords.head(days.state)
    }

    var body: some View {
        NavigationLink {
            CareLinkFileView()
        } label: {
            TitleAndLine(.history("From CareLink"), careLink)
        }
        NavigationLink {
            TidepoolImportView()
        } label: {
            TitleAndLine(.history("From Tidepool"), .history("Everything your account has"))
        }
        NavigationLink {
            TandemImportView()
        } label: {
            TitleAndLine(.history("From Tandem Source"), .history("The history of a t:slim X2 or Mobi"))
        }
    }
}

extension Greyed {
    /// Why nothing can be imported now.
    static func imports(_ refusal: ImportRefusal?) -> Greyed? {
        switch refusal {
        case .theirs: .unless(false, "Their history comes from them")
        case .noSource: .unless(false, "Choose where the glucose comes from first")
        default: nil
        }
    }

    /// As `imports`, and a build without Android's Kotlin or one that asks nobody can't do it.
    fileprivate static func accounts(_ model: AppModel, _ can: Bool) -> Greyed? {
        imports(model.importRefusal) ?? .unless(can, .history("Not in this build of Sukrara"))
    }
}

/// How CareLink gives its file, and where it goes.
struct CareLinkFileView: View {
    @Environment(AppModel.self) private var model
    @State private var isPicking = false

    private var since: String {
        Date.now.addingTimeInterval(-90 * 86_400).formatted(date: .abbreviated, time: .omitted)
    }

    var body: some View {
        let why = Greyed.accounts(model, model.fileDesk?.engine != nil)
        let days = model.fileDesk?.careLinkDays
        List {
            if let days { CareLinkDaysSection(desk: days) }
            Section {
                if days == nil, model.source.kind == .careLink, model.source.person == .yours {
                    Text(
                        .history(
                            "While CareLink is your source, its last 24 hours come by themselves. Older days, or another pump's, come with this file."
                        ))
                }
                step(1, .history("Open CareLink and sign in."))
                step(2, .history("Reports › Custom: from \(since) to today."))
                step(3, .history("Data export (CSV), at the bottom."))
                step(4, .history("Save the file, then choose it here."))
            } header: {
                Text(.history("From Its File"))
            } footer: {
                Text(
                    .history(
                        "It has the sensor's glucose, your boluses and meals, automatic insulin, set changes and alarms. The boluses and meals are the pump's: they can't be changed here."
                    ))
            }
            Section {
                Link(destination: URL(string: "https://carelink.minimed.eu")!) { Text(.history("Open CareLink")) }
                Button(.history("Choose the File")) { isPicking = true }
                    .greyedInList(why)
            } footer: {
                GreyedFooter(why)
            }
        }
        .navigationTitle(Text(.history("From CareLink")))
        .navigationBarTitleDisplayMode(.inline)
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.commaSeparatedText, .plainText]) { result in
            if case .success(let url) = result { model.open(file: url) }
        }
    }

    private func step(_ number: Int, _ text: LocalizedStringResource) -> some View {
        Label {
            Text(text)
        } icon: {
            Text(verbatim: "\(number)").fontWeight(.semibold).foregroundStyle(.secondary)
        }
    }
}

/// All of a Tidepool account, back to its first day.
struct TidepoolImportView: View {
    @Environment(AppModel.self) private var model

    private var account: TidepoolFacts? { model.doors.sending.facts.tidepool }
    private var isSignedIn: Bool {
        account?.isSignedIn == true && account?.state != .signInAgain
    }

    var body: some View {
        List {
            Section {
                if isSignedIn {
                    LabeledContent {
                        Text(verbatim: account?.email ?? "")
                    } label: {
                        Text(.history("Account"))
                    }
                    Button(.history("Import from Tidepool")) {
                        if let fetching = model.fileDesk?.engine?.tidepool() { model.fileDesk?.fetch(fetching) }
                    }
                    .greyedInList(.accounts(model, model.fileDesk?.engine?.tidepool() != nil))
                } else {
                    NavigationLink {
                        UploadPage(place: .tidepool)
                    } label: {
                        Text(.history("Sign In to Tidepool First"))
                    }
                }
            } footer: {
                Text(
                    .history(
                        "Glucose, insulin, carbs, notes and a pump's history, as far back as the account goes. Years take some minutes: keep Sukrara open. You see what is new before anything is added."
                    ))
            }
        }
        .navigationTitle(Text(.history("From Tidepool")))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// A Tandem pump's history, once: Tandem gives no lasting sign-in.
struct TandemImportView: View {
    @Environment(AppModel.self) private var model
    @State private var isUnitedStates = ["US", "PR"].contains(Locale.current.region?.identifier ?? "")
    @State private var door: OpenDoor?

    struct OpenDoor: Identifiable {
        let id = UUID()
        let door: TandemDoor
    }

    var body: some View {
        let why = Greyed.accounts(model, model.fileDesk?.engine?.tandem(isUnitedStates: true) != nil)
        List {
            Section {
                Text(
                    .history(
                        "What your pump sent to Tandem Source: the sensor's readings, your boluses and carbs, basal, automatic boluses, Sleep and Exercise, cartridge and site changes, and alarms."
                    ))
                Text(.history("Only the past, never live: the pump sends a few times a day."))
                // it can cost somebody their account: not in the small print
                Label {
                    Text(
                        .history(
                            "Tandem could block your account: its terms don't allow other apps to read Tandem Source."))
                } icon: {
                    Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Color.caution)
                }
            }
            Section {
                Picker(selection: $isUnitedStates) {
                    Text(.history("United States")).tag(true)
                    Text(.history("Elsewhere")).tag(false)
                } label: {
                    Text(.history("Your Tandem Account"))
                }
                Button(.history("Sign In to Tandem")) {
                    door = model.fileDesk?.engine?.tandem(isUnitedStates: isUnitedStates).map { OpenDoor(door: $0) }
                }
                .greyedInList(why)
            } footer: {
                GreyedFooter(why) {
                    Text(
                        .history(
                            "You sign in on Tandem's own page: Sukrara never sees your password and keeps no sign-in."))
                }
            }
        }
        .navigationTitle(Text(.history("From Tandem Source")))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $door) { open in
            NavigationStack {
                TandemSignInView(door: open.door) { back in
                    door = nil
                    model.fileDesk?.fetch(open.door.fetching(back))
                }
            }
        }
    }
}
