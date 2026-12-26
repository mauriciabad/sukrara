// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraShare
import SwiftUI

extension Text {
    /// Words of the pages about sharing: `Texts/Sharing.xcstrings`.
    init(sharing key: LocalizedStringKey) { self.init(key, tableName: "Sharing") }
}

/// Settings › How You Appear: the name and the picture that your followers see, and whoever you follow. Kept with ✓.
struct HowYouAppearView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var isStill
    @State private var name = ""
    @State private var picture: Avatar?
    /// What the shapes and colours are shown with while no picture is chosen.
    @State private var proposed = Avatar.random()
    @State private var isBegun = false
    @State private var work = PageWork()
    @State private var problem: Problem?

    var body: some View {
        let why = lock
        let new = SharedName.clean(name)
        Form {
            Section {
                VStack(spacing: 16) {
                    PersonPicture(name: Words.given(name), picture: shown, look: .you, side: 120)
                        .id(shown)
                        .transition(isStill ? .opacity : .scale(scale: 0.85).combined(with: .opacity))
                    Button {
                        change(to: .random())
                    } label: {
                        Label {
                            Text(sharing: "Shuffle")
                        } icon: {
                            Image(systemName: "shuffle")
                        }
                    }
                    .buttonStyle(.bordered)
                    .buttonBorderShape(.capsule)
                    .greyed(why)
                }
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            Section("Your Name") {
                TextField("Your Name", text: $name)
                    .textContentType(.givenName)
                    .submitLabel(.done)
                    .greyed(why)
            }
            Section {
                PictureChoices(
                    all: Avatar.v1Shapes, name: name, chosen: shown?.object["s"] as? String,
                    draw: { base.with(shape: $0) }, title: Self.shape
                ) { change(to: base.with(shape: $0)) }
                .greyed(why)
            } header: {
                Text(sharing: "Shape")
            }
            Section {
                PictureChoices(
                    all: Array(0..<Avatar.v1Palettes), name: name, chosen: shown?.object["c"] as? Int,
                    draw: { base.with(colors: $0) }, title: { Text(sharing: "Colour \($0 + 1)") }
                ) { change(to: base.with(colors: $0)) }
                .greyed(why)
                Button {
                    change(to: base.turned())
                } label: {
                    Text(sharing: "Turn the Colours")
                }
                .greyed(why)
            } header: {
                Text(sharing: "Colours")
            } footer: {
                Text(
                    sharing:
                        "Only your followers, and whoever you follow, see your name and picture. They travel encrypted and are never public."
                )
            }
        }
        .navigationTitle("How You Appear")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if why == nil, !new.isEmpty, new != now.name || picture != now.picture {
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm, action: keep).tint(.prominent)
                }
            }
        }
        .sensoryFeedback(.selection, trigger: picture)
        .onAppear {
            guard !isBegun else { return }
            isBegun = true
            (name, picture) = (now.name, now.picture)
        }
        .problemAlert($problem)
        .ends(work)
    }

    /// As the others see you now.
    private var now: Me {
        Me(name: model.sharing?.name ?? model.link.me ?? "", picture: model.sharing?.picture ?? model.link.myPicture)
    }

    /// Without glucose of one's own it is still for whoever is followed.
    private var lock: Greyed? {
        guard let lock = model.sharing?.lock, lock != .notYours else { return nil }
        return Greyed(lock) {}
    }

    /// nil = none is chosen, or one that a newer Sukrara drew.
    private var shown: Avatar? { picture.flatMap { $0.isKnown ? $0 : nil } }
    private var base: Avatar { shown ?? proposed }

    private func change(to new: Avatar) {
        withAnimation(isStill ? nil : .spring(duration: 0.3, bounce: 0.3)) { picture = new }
    }

    private static func shape(_ shape: String) -> Text {
        switch shape {
        case "cube": Text(sharing: "Cube")
        case "drop": Text(sharing: "Drop")
        case "dots": Text(sharing: "Dots")
        case "rings": Text(sharing: "Rings")
        default: Text(sharing: "Letter")
        }
    }

    private func keep() {
        let me = Me(name: SharedName.clean(name), picture: picture)
        guard !me.name.isEmpty else { return }
        work.run {
            await model.set(me: me)
        } then: {
            problem = $0
            if $0 == nil { dismiss() }
        }
    }
}

/// Each choice as the picture would look with it.
private struct PictureChoices<Choice: Hashable>: View {
    let all: [Choice]
    let name: String
    let chosen: Choice?
    let draw: (Choice) -> Avatar
    let title: (Choice) -> Text
    let choose: (Choice) -> Void
    @ScaledMetric private var side = 48

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: side + 10), spacing: 8)], spacing: 14) {
            ForEach(all, id: \.self) { one in
                Button {
                    choose(one)
                } label: {
                    PersonPicture(name: Words.given(name), picture: draw(one), look: .you, side: side)
                        .padding(4)
                        .overlay { if one == chosen { Circle().strokeBorder(.tint, lineWidth: 3) } }
                }
                .buttonStyle(.plain)
                .accessibilityLabel(title(one))
                .accessibilityAddTraits(one == chosen ? .isSelected : [])
            }
        }
        .padding(.vertical, 6)
    }
}
