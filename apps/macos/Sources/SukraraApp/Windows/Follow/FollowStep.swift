// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraShare
import SwiftUI
import UniformTypeIdentifiers

/// Follow someone: paste, drop or open an invite link (`https://sukrara.mauri.app/join#…` or `sukrara:join#…`), scan
/// the invite QR code with the Mac's camera (`QRScannerView`), import a QR image, or pair with a phone nearby. A link
/// is looked up first and shows who is inviting with *Follow* / *Cancel* (`InviteConfirmDialog`); nothing is sent
/// before *Follow*. Used by the setup walk and by Settings › General › Follow….
struct FollowStep: View {
    @Bindable var follow: FollowModel
    @State private var importing = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let invite = follow.invite {
                InviteConfirmDialog(follow: follow, invite: invite)
            } else if case .following(let wearer, _, _) = follow.status {
                // the wearer's Allow arrived by itself: the step moves on (setup's Continue goes on)
                FollowingNow(follow: follow, wearer: wearer ?? L10n.t("this person"))
                    .transition(reduceMotion ? .opacity : .scale(scale: 0.9).combined(with: .opacity))
            } else if let scanner = follow.scanner, follow.canFollow {
                QRScannerView(scanner: scanner) { follow.stopScanning() }
                    .transition(.opacity.combined(with: .scale(scale: 0.97, anchor: .top)))
            } else {
                form
            }
            if let failure = follow.failure {
                if let update = failure.update {
                    // another version: the app's update notice (the panel's), *Update…* only when this Mac updates
                    UpdateNotice(
                        title: update.title, text: update.text,
                        update: failure == .updateToJoin ? { follow.updateSukrara() } : nil
                    )
                    .transition(UpdateNotice.transition(reduceMotion: reduceMotion))
                } else {
                    // one request at a time: the one that waits shows above, with its Cancel
                    let waits = failure == .alreadyFollowing && follow.asked?.open == true
                    Notice(
                        waits
                            ? L10n.t("You already asked \(follow.askedName). Cancel that request first.")
                            : failure.message, tone: .error)
                }
            }
        }
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35), value: follow.invite)
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35), value: follow.scanner == nil)
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35), value: follow.status)
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(duration: 0.35), value: follow.failure)
        .onChange(of: follow.status) { before, now in
            // Allow arrived while the step shows: a trackpad tap with the card
            if case .waiting = before, now.answer == .allowed {
                NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
            }
        }
        .onChange(of: follow.canFollow, initial: true) { _, can in follow.searchNearby(can) }
        .onDisappear {
            follow.searchNearby(false)
            follow.stopScanning()
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.image]) { result in
            let text = (try? result.get()).flatMap { url -> String? in
                let ok = url.startAccessingSecurityScopedResource()
                defer { if ok { url.stopAccessingSecurityScopedResource() } }
                return QRImport.inviteText(atURL: url)
            }
            Task { await follow.lookUp(qrText: text) }
        }
        // a link dragged from a browser, Messages or Mail: the same as pasting it
        .dropDestination(for: URL.self) { urls, _ in
            guard let url = urls.first, follow.invite == nil, follow.canFollow else { return false }
            follow.linkText = url.absoluteString
            Task { await follow.lookUp() }
            return true
        }
    }

    @ViewBuilder private var form: some View {
        // declined, used by another device, removed: why, above the field the new link goes in
        FollowEnded(
            status: follow.status,
            wearer: Profile.shownName(follow.wearer?.name) ?? L10n.t("the person who invited you"))
        if case .waiting(let wearer, let pairing?) = follow.status {
            PairingCodeView(follow: follow, wearer: wearer ?? L10n.t("this person"), check: pairing)
        } else if case .waiting(let wearer, nil) = follow.status {
            WaitingForWearer(follow: follow, wearer: wearer ?? L10n.t("this person"))
            if let asked = follow.asked {
                Text(AskedFollow.note(asked, reads: follow.sourceReads()))
                    .font(.caption).foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        } else if case .allowed = follow.status {
            AllowedOffer(follow: follow)
            Text(AskedFollow.note(.allowed, reads: follow.sourceReads()))
                .font(.caption).foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        } else if let phone = follow.nearby {
            NearbyPairingDialog(follow: follow, phone: phone)
        }
        Text(
            L10n.t(
                "Paste or drop the invite link from their phone (Sukrara › Share › Invite). It starts with https://sukrara.mauri.app/join#"
            )
        )
        .fixedSize(horizontal: false, vertical: true)
        HStack {
            TextInput(label: L10n.t("Invite link"), text: $follow.linkText)
                .onSubmit { Task { await follow.lookUp() } }
            Button(L10n.t("Continue")) { Task { await follow.lookUp() } }
                .keyboardShortcut(follow.linkText.isEmpty ? nil : .defaultAction)
                .greyed(
                    .during(follow.status == .joining)
                        ?? .unless(!follow.linkText.isEmpty, L10n.t("Paste the invite link")))
        }
        HStack {
            Button {
                follow.startScanning()
            } label: {
                Label(L10n.t("Scan QR Code…"), systemImage: "qrcode.viewfinder")
            }
            .help(L10n.t("Read the invite QR code on their phone with this Mac's camera"))
            .greyed(.unless(follow.canFollow, L10n.t("You already follow someone")))
            Button(L10n.t("Import a QR code image…")) { importing = true }
        }
        if follow.canFollow, follow.nearby == nil { MacNameField(follow: follow) }
        if follow.status == .joining {
            HStack {
                ProgressView().controlSize(.small)
                Text(L10n.t("Looking up the invite…"))
                Button(L10n.t("Cancel")) { Task { await follow.cancel() } }
            }
        }
    }
}

/// The invite was found: who is inviting (the name and picture in it, drawn by the avatar renderer), this Mac's name,
/// *Follow* / *Cancel* (Escape). Nothing is sent before *Follow*; no Return shortcut, so a link opened by another app
/// never follows by a stray keypress. The name and picture are the inviter's own words, so the note says to follow only
/// someone you know sent the link. It arrives with a spring (a fade with Reduce Motion) and a trackpad tap.
struct InviteConfirmDialog: View {
    @Bindable var follow: FollowModel
    let invite: Invite

    var body: some View {
        let who = Profile.shownName(invite.profile?.name) ?? L10n.t("the person who invited you")
        GroupBox {
            HStack(alignment: .top, spacing: 12) {
                AvatarView(avatar: invite.profile?.avatar, name: who, size: 44)
                VStack(alignment: .leading, spacing: 8) {
                    Text(L10n.t("Follow \(who)?")).font(.headline)
                    Text(
                        L10n.t(
                            "\(who) invited you to see their glucose. Follow asks \(who) to allow this Mac; nothing is shared until they do."
                        )
                    )
                    .fixedSize(horizontal: false, vertical: true)
                    Text(
                        L10n.t(
                            "This name and picture come from the invite. Follow only if you know who sent you this link."
                        )
                    )
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                    MacNameField(follow: follow)
                    DialogButtons(L10n.t("Follow"), returnConfirms: false, cancel: { follow.cancelInvite() }) {
                        Task { await follow.confirmInvite() }
                    }
                }
            }
            .padding(4)
        }
        .accessibilityElement(children: .contain)
        .onAppear { NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now) }
    }
}

/// The name the wearer will see for this Mac (the computer's name until changed); a blank one keeps the name sent last.
struct MacNameField: View {
    @Bindable var follow: FollowModel

    var body: some View {
        LabeledContent(L10n.t("Name for this Mac")) {
            TextInput(label: L10n.t("Name for this Mac"), text: $follow.macName)
                .frame(maxWidth: 240)
                .onChange(of: follow.macName) {
                    if follow.macName.utf16.count > Profile.maxName {
                        follow.macName = Profile.normalisedName(typed: follow.macName, previous: "")
                    }
                }
        }
        .help(L10n.t("They see this name in their list of people who follow them"))
    }
}

/// A phone nearby offers pairing: its avatar, this Mac's name (editable), "Ask to follow" / "Not now". Asking
/// moves on to `PairingCodeView`. An offer of another version (docs/48) says who updates instead, as the wearer's
/// followers do: the update notice with "Not now" and "Update…", or "Needs to update Sukrara".
struct NearbyPairingDialog: View {
    @Bindable var follow: FollowModel
    let phone: NearbyPhone

    var body: some View {
        GroupBox {
            HStack(alignment: .top, spacing: 12) {
                AvatarView(avatar: phone.avatar, name: phone.wearer, size: 44)
                VStack(alignment: .leading, spacing: 8) {
                    Text(L10n.t("\(phone.wearer)'s phone is nearby")).font(.headline)
                    switch phone.update {
                    case nil:
                        MacNameField(follow: follow)
                        HStack {
                            Button(L10n.t("Ask to follow")) { Task { await follow.askNearby() } }
                            Button(L10n.t("Not now")) { follow.nearby = nil }
                        }
                    case .thisApp?:
                        // the app's update notice, as for an invite of a newer version: its words say who is newer
                        // (no "Has a newer Sukrara" over it), Not now beside Update…
                        UpdateNotice(
                            title: L10n.t("Update Sukrara"),
                            text: L10n.t("Until then, this Mac can't pair with \(phone.wearer)."),
                            update: { follow.updateSukrara() },
                            secondary: (L10n.t("Not now"), { follow.nearby = nil }))
                    case .wearer?:
                        Text(L10n.t("Needs to update Sukrara"))
                        Button(L10n.t("Not now")) { follow.nearby = nil }
                    }
                }
            }
            .padding(4)
        }
        .accessibilityElement(children: .contain)
    }
}

/// A nearby join waiting (PROTOCOL-v2 "Nearby pairing"): "Asking Marta's phone…" until the phone answers, then the
/// 6-digit code both devices show with *Same Code* / *Different Code*; after *Same Code*, waiting for the wearer's
/// Allow. Cancel ends the join at any point (the follower key goes). Nothing of the wearer's is used before *Same
/// Code*. The code counts in with a spring (not with Reduce Motion), a trackpad tap confirms it arrived, and
/// VoiceOver reads it digit by digit.
struct PairingCodeView: View {
    @Bindable var follow: FollowModel
    let wearer: String
    let check: LinkState.PairingCheck
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        GroupBox {
            VStack(alignment: .leading, spacing: 10) {
                if let code = check.code {
                    Text(
                        check.confirmed
                            ? L10n.t("Same code. Waiting for \(wearer) to allow you.")
                            : L10n.t("Does \(wearer)'s phone show this code?")
                    )
                    .font(.headline)
                    Text(NearbyPairing.spaced(code))
                        .font(.system(size: 34, weight: .semibold, design: .monospaced))
                        .contentTransition(.numericText())
                        .accessibilityLabel(code.map(String.init).joined(separator: " "))
                        .frame(maxWidth: .infinity)
                    if check.confirmed {
                        Button(L10n.t("Cancel")) { Task { await follow.unfollow() } }
                    } else {
                        Text(
                            L10n.t(
                                "Click Same Code only if every digit matches: another phone nearby could pretend to be \(wearer)."
                            )
                        )
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                        HStack {
                            Button(L10n.t("Different Code")) { Task { await follow.confirmNearby(same: false) } }
                            Spacer()
                            // no Return shortcut: comparing is the point, and Return belongs to the link field
                            Button(L10n.t("Same Code")) { Task { await follow.confirmNearby(same: true) } }
                        }
                    }
                } else {
                    HStack {
                        ProgressView().controlSize(.small)
                        Text(L10n.t("Asking \(wearer)'s phone…"))
                        Spacer()
                        Button(L10n.t("Cancel")) { Task { await follow.unfollow() } }
                    }
                }
            }
            .padding(4)
            .animation(reduceMotion ? nil : .spring, value: check)
        }
        .accessibilityElement(children: .contain)
        .onChange(of: check.code) { _, code in
            if code != nil { NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now) }
        }
    }
}
