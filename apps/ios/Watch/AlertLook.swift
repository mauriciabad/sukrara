// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
@preconcurrency import UserNotifications
import WatchKit

/// An alert of the iPhone's as watchOS shows it here: Apple's frame, and Sukrara's look inside it, from what the notification carries.
/// Nothing is asked or waited for; should this not come up, Apple's own look has the notification's words and buttons.
final class AlertController: WKUserNotificationHostingController<AlertLook> {
    private var note = WristNote(title: "", body: "", info: [:], at: .now)

    /// 15g and 20g can be pressed inside.
    override class var isInteractive: Bool { true }

    override var body: AlertLook {
        AlertLook(note: note, model: .atLaunch) { [weak self] in self?.performNotificationDefaultAction() }
    }

    override func didReceive(_ notification: UNNotification) {
        note = WristNote(notification)
        notificationActions = WristNote.answers(notificationActions.map(\.identifier)).map(\.action)
    }
}

nonisolated extension WristNote {
    init(_ notification: UNNotification) {
        let content = notification.request.content
        self.init(title: content.title, body: content.body, info: content.userInfo, at: notification.date)
    }
}

extension WristNote.Answer {
    /// Each opens Sukrara on the watch, which says what became of it. By the iPhone's own names: should watchOS bring one to the iPhone
    /// after all, it does there what it always did.
    var action: UNNotificationAction {
        let (id, title, symbol) =
            switch self {
            case .treatment: (WristNote.Name.treatment, String(localized: "Treatment"), "plus")
            case .less: (WristNote.Name.less, String(localized: "Repeat Less"), "repeat")
            case .usual: (WristNote.Name.usual, String(localized: "Repeat as Usual"), "repeat")
            case .mute: (WristNote.Name.mute, String(localized: "Mute"), "bell.slash")
            }
        return UNNotificationAction(
            identifier: id, title: title, options: [.foreground],
            icon: UNNotificationActionIcon(systemImageName: symbol))
    }
}

/// The scenes of all the categories an alert comes with: watchOS finds the look by them.
struct AlertScenes: Scene {
    var body: some Scene {
        plain
        relaxed
        muteOnly
    }

    @SceneBuilder private var plain: some Scene {
        scene(0)
        scene(1)
        scene(2)
        scene(3)
        scene(4)
        scene(5)
    }
    @SceneBuilder private var relaxed: some Scene {
        scene(6)
        scene(7)
        scene(8)
        scene(9)
        scene(10)
        scene(11)
    }
    @SceneBuilder private var muteOnly: some Scene {
        scene(12)
        scene(13)
        scene(14)
        scene(15)
        scene(16)
        scene(17)
    }

    private func scene(_ i: Int) -> some Scene {
        WKNotificationScene(controller: AlertController.self, category: WristNote.categories[i])
    }
}

/// What is up, how much and where it goes; under it, at one's own low, 15g and 20g.
struct AlertLook: View {
    let note: WristNote
    let model: WatchModel
    let open: () -> Void
    @ScaledMetric(relativeTo: .title) private var number: CGFloat = 40

    var body: some View {
        TimelineView(.periodic(from: PageClock.began, by: 15)) { time in
            VStack(spacing: 8) {
                Button(action: open) { card(time.date) }
                    .buttonStyle(.plain)
                    .accessibilityHint("Opens Sukrara")
                // only in the log that the watch knows
                if note.offersCarbs, let whose = note.alert?.whose, whose == model.whose {
                    LowCarbs(model: model, isLow: { _ in true }, isWide: true) { grams in
                        // a question, or that it couldn't be kept: Sukrara opens for it
                        if let sheet = model.oneTap(grams) {
                            model.asked = sheet
                            open()
                        }
                    }
                }
            }
        }
    }

    private func card(_ now: Date) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(verbatim: title).font(.headline)
            if let card = note.card {
                let data = card.data(at: now)
                let text = FaceText(card, data)
                if text.isGone {
                    Text("No reading since \(text.time)").foregroundStyle(.secondary)
                } else {
                    ViewThatFits(in: .horizontal) {
                        HStack(alignment: .firstTextBaseline) {
                            value(text)
                            Spacer(minLength: 6)
                            Text(verbatim: text.time).font(.footnote).foregroundStyle(faint)
                        }
                        VStack(alignment: .leading, spacing: 0) {
                            value(text)
                            Text(verbatim: text.time).font(.footnote).foregroundStyle(faint)
                        }
                    }
                }
                FacePicture(card: card, data: data, part: .graph, surface: .watchAlert, isTinted: note.isVeryLow)
                    .foregroundStyle(.white)
                    .frame(height: 80)
                    .padding(.top, 2)
            } else {
                Text(verbatim: note.body).font(.body).foregroundStyle(faint).fixedSize(
                    horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(ground, in: .rect(cornerRadius: 18))
        .contentShape(.rect(cornerRadius: 18))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken(now))
        .accessibilityAddTraits(.isButton)
    }

    private func value(_ text: FaceText) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 4) {
            Text(verbatim: text.value).strikethrough(text.isOld)
            if let arrow = text.arrow { Text(verbatim: arrow).font(.system(size: number * 0.7, weight: .bold)) }
        }
        .font(.system(size: number, weight: .semibold, design: .rounded))
        .foregroundStyle(note.isVeryLow ? .white : text.colour(false))
        .lineLimit(1)
        .fixedSize()
    }

    /// "Low", "Ana · Low".
    private var title: String {
        [note.alert?.card.name, note.title].compactMap(\.self).joined(separator: " · ")
    }
    private var ground: Color { note.isVeryLow ? Color(red: 0.62, green: 0.13, blue: 0.13) : Color(white: 0.17) }
    private var faint: Color { note.isVeryLow ? .white.opacity(0.85) : .secondary }

    private func spoken(_ now: Date) -> String {
        guard let card = note.card else { return [title, note.body].joined(separator: ". ") }
        return [
            title,
            GlucoseCard.accessibilityLabel(
                card.said(at: now), unit: card.unit, surface: .watchFace, config: card.config),
        ].joined(separator: ". ")
    }
}
