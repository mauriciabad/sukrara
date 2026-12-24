// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreImage
import PhotosUI
import SwiftUI
import UIKit

/// *Follow someone*: three ways to their invite.
struct FollowSomeonePage: View {
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @State private var picture: PhotosPickerItem?
    @State private var isPickingPicture = false
    @State private var isLooking = false
    @State private var problem: Problem?

    var body: some View {
        StartPage(
            title: Text("Follow someone"),
            line: Text(
                "Ask them to open Settings › Sharing in their Sukrara and send you an invite. Opening its link on this phone brings you here by itself."
            )
        ) {
            Section {
                ChoiceRow(title: "Scan Their QR Code") {
                    path.append(.scanCode)
                } icon: {
                    IconTile(mark: .symbol("qrcode.viewfinder"), colour: .tileTeal)
                }
                ChoiceRow(title: "Paste the Link") {
                    lookUp(UIPasteboard.general.string)
                } icon: {
                    IconTile(mark: .symbol("doc.on.clipboard"), colour: .tileNavy)
                }
                ChoiceRow(title: "Choose a Picture of the Code") {
                    isPickingPicture = true
                } icon: {
                    IconTile(mark: .symbol("photo"), colour: .tilePurple)
                }
            }
            if isLooking {
                Section { ProgressView("Looking up the invite…") }
            }
        } buttons: {
            EmptyView()
        }
        .photosPicker(isPresented: $isPickingPicture, selection: $picture, matching: .images)
        .onChange(of: picture) {
            guard let picked = picture else { return }
            picture = nil
            Task {
                let data = try? await picked.loadTransferable(type: Data.self)
                lookUp(data.flatMap(QRPicture.text))
            }
        }
        .problemAlert($problem)
    }

    /// Nothing is sent: the invite is only read.
    private func lookUp(_ text: String?) {
        guard !isLooking else { return }
        isLooking = true
        Task {
            switch await model.lookUp(invite: text ?? "") {
            case .success(let invite): path.append(.follow(invite))
            case .failure(let error): problem = error.problem
            }
            isLooking = false
        }
    }
}

/// The QR code in a picture.
enum QRPicture {
    static func text(in data: Data) -> String? {
        guard let image = CIImage(data: data) else { return nil }
        let detector = CIDetector(
            ofType: CIDetectorTypeQRCode, context: nil, options: [CIDetectorAccuracy: CIDetectorAccuracyHigh])
        return detector?.features(in: image).lazy.compactMap { ($0 as? CIQRCodeFeature)?.messageString }.first
    }
}

/// *Follow Ana?*: nothing is sent before *Follow*.
struct FollowPage: View {
    let invite: InviteFacts
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @State private var name = ""
    @State private var isWorking = false
    @State private var problem: Problem?

    var body: some View {
        List {
            Section {
                VStack(spacing: 8) {
                    PersonPicture(name: invite.by, side: 96).padding(.bottom, 8)
                    Text("Follow \(invite.by)?").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    Text(
                        "\(invite.by) invited you to see their glucose. Nothing is shared until they allow this phone."
                    )
                    .foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            Section {
                LabeledContent("Your Name") {
                    TextField("Optional", text: $name)
                        .multilineTextAlignment(.trailing)
                        .textContentType(.givenName)
                        .submitLabel(.done)
                }
            } footer: {
                Text("So \(invite.by) knows who is asking.")
            }
        }
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaBar(edge: .bottom) {
            VStack(spacing: 14) {
                Text("The name and picture come from the invite. Follow only if you know who sent you this link.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                Button {
                    follow()
                } label: {
                    MainLabel(title: "Follow", isWorking: isWorking)
                }
                .mainButton()
            }
            .padding(.horizontal, 28)
            .padding(.bottom, 8)
        }
        .problemAlert($problem)
    }

    private func follow() {
        guard !isWorking else { return }
        isWorking = true
        Task {
            problem = await model.join(invite, as: name.trimmingCharacters(in: .whitespaces))
            isWorking = false
            if problem == nil { path.append(.silentLow(.theirs)) }
        }
    }
}
