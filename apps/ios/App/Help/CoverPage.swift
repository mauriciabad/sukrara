// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// *Cover Private Parts*: a drag draws a black box over the picture; boxes move, resize by their corners, delete and undo. What
/// is under them isn't in the picture that goes.
struct CoverPage: View {
    let picture: CGImage
    /// The picture as it goes.
    let done: (CGImage) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityVoiceOverEnabled) private var isSpoken
    @Environment(\.dynamicTypeSize) private var size
    @State private var boxes: CoverBoxes

    init(picture: CGImage, done: @escaping (CGImage) -> Void) {
        self.picture = picture
        self.done = done
        _boxes = State(initialValue: CoverBoxes(size: CGSize(width: picture.width, height: picture.height)))
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                Text(
                    isSpoken
                        ? .settings(
                            "Boxes can't be drawn with VoiceOver. Done adds the whole picture, Close leaves it out.")
                        : .settings(
                            "Drag over what you don't want to share. What's under a box is removed from the picture.")
                )
                .font(.subheadline)
                .foregroundStyle(.secondary)
                // the picture gives way, not the words: what a box does to it has to be read whole
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                canvas
                // the largest text: a bin and an arrow, for two words side by side end in "Del…"
                if size.isAccessibilitySize { buttons.labelStyle(.iconOnly) } else { buttons }
            }
            .padding()
            .navigationTitle(Text(.settings("Cover Private Parts")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(.settings("Close"), systemImage: "xmark", role: .close) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(.settings("Done"), systemImage: "checkmark", role: .confirm) {
                        // nothing goes in the report when it can't be drawn
                        if let covered = ReportPicture.covered(picture, by: boxes.all) { done(covered) }
                        dismiss()
                    }
                    .tint(.prominent)
                }
            }
        }
        .interactiveDismissDisabled(!boxes.all.isEmpty)
    }

    /// Not in a toolbar: there a greyed button couldn't say why.
    private var buttons: some View {
        HStack {
            Button(.settings("Undo"), systemImage: "arrow.uturn.backward") { boxes.undo() }
                .greyed(.unless(boxes.canUndo, .settings("Nothing to undo")))
            Spacer()
            Button(.settings("Delete Box"), systemImage: "trash") { boxes.deleteChosen() }
                .greyed(.unless(boxes.chosen != nil, .settings("Tap a box first")))
        }
        .buttonStyle(.bordered)
        .buttonBorderShape(.capsule)
        .controlSize(.large)
    }

    private var canvas: some View {
        Image(decorative: picture, scale: 1)
            .resizable()
            .scaledToFit()
            .overlay {
                GeometryReader { place in
                    // from the screen's points to the picture's pixels
                    let scale = CGFloat(picture.width) / max(place.size.width, 1)
                    ZStack(alignment: .topLeading) {
                        ForEach(Array(boxes.all.enumerated()), id: \.offset) { i, box in
                            Rectangle()
                                .fill(.black)
                                .overlay {
                                    // black on a dark picture: an edge shows where the box is
                                    Rectangle().strokeBorder(
                                        i == boxes.chosen ? Color.accentColor : .gray, lineWidth: 1.5)
                                }
                                .frame(width: box.width / scale, height: box.height / scale)
                                .offset(x: box.minX / scale, y: box.minY / scale)
                        }
                        if let chosen = boxes.chosen, !boxes.isHeld {
                            ForEach(Array(CoverBoxes.corners(boxes.all[chosen]).enumerated()), id: \.offset) {
                                _, corner in
                                Circle().fill(.white).stroke(Color.accentColor, lineWidth: 2)
                                    .frame(width: 16, height: 16)
                                    .position(x: corner.at.x / scale, y: corner.at.y / scale)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    .contentShape(.rect)
                    .gesture(
                        DragGesture(minimumDistance: 0)
                            .onChanged { drag in
                                if !boxes.isHeld { boxes.down(drag.startLocation.scaled(scale), reach: 28 * scale) }
                                if drag.translation != .zero { boxes.move(drag.location.scaled(scale)) }
                            }
                            .onEnded { _ in boxes.up(least: 8 * scale) })
                }
            }
            .frame(maxHeight: .infinity)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text(.settings("The picture, with \(boxes.all.count) boxes")))
            .accessibilityAddTraits(.isImage)
            .sensoryFeedback(.selection, trigger: boxes.all.count)
    }
}

extension CGPoint {
    fileprivate func scaled(_ by: CGFloat) -> CGPoint { CGPoint(x: x * by, y: y * by) }
}
