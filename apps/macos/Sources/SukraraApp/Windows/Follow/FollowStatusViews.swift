// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraShare
import SwiftUI

/// A link join waiting for the wearer's Allow (PROTOCOL-v2 "Invite link / QR"): "Waiting for Marta to allow you", the
/// match code as one quiet line (`MatchCodeLine`) and *Cancel*, which withdraws the request (the follower key goes,
/// nothing more is sent). The wearer's Allow, Deny or a second device on the link moves it on by itself.
struct WaitingForWearer: View {
    @Bindable var follow: FollowModel
    let wearer: String

    var body: some View {
        GroupBox {
            HStack(spacing: 12) {
                AvatarView(avatar: follow.wearer?.avatar, name: wearer, size: 44)
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        ProgressView().controlSize(.small)
                        Text(L10n.t("Waiting for \(wearer) to allow you")).font(.headline)
                    }
                    if let code = follow.matchCode { MatchCodeLine(wearer: wearer, code: code) }
                }
                Spacer(minLength: 0)
                Button(L10n.t("Cancel")) { Task { await follow.cancelRequest() } }
            }
            .padding(4)
        }
        .accessibilityElement(children: .contain)
    }
}

/// The words of a request beside the source in use (#392): Settings › Source and the panel say the same.
enum AskedFollow {
    /// A sentence of its own, so it starts as one also when it starts with *the person who invited you*.
    static func text(_ answer: LinkRules.Answer, name: String) -> String {
        let said = words(answer, name: name)
        return said.prefix(1).uppercased() + said.dropFirst()
    }

    private static func words(_ answer: LinkRules.Answer, name: String) -> String {
        switch answer {
        case .compare: L10n.t("Compare the code with \(name)")
        case .declined: L10n.t("\(name) didn't allow you.")
        case .inviteUsed: L10n.t("Another device used the invite from \(name) first.")
        case .expired: L10n.t("The invite from \(name) expired before they allowed you.")
        case .allowed: L10n.t("\(name) allows you now")
        case .removed: L10n.t("\(name) stopped sharing with you.")
        case .none, .cancelled: L10n.t("Waiting for \(name) to allow you")
        }
    }

    /// That the source in use goes on, whatever the answer; never where it has nothing left to read (`reads`).
    static func note(_ answer: LinkRules.Answer, reads: Bool) -> String {
        if answer == .allowed {
            return reads
                ? L10n.t("Your source goes on, with its alerts, until you follow.")
                : L10n.t("Nothing is read here until you follow: no glucose and no alerts.")
        }
        guard reads else {
            return answer.open
                ? L10n.t("Nothing is read here until they allow you: no glucose and no alerts.")
                : L10n.t("Nothing is read here now: no glucose and no alerts.")
        }
        return answer.open
            ? L10n.t("Nothing changes until they allow you: your source goes on, with its alerts.")
            : L10n.t("Nothing changed: your source goes on, with its alerts.")
    }
}

/// A follow asked for beside the source in use (#392), on Settings › Source: whose answer it waits for (the code to compare,
/// pairing nearby), *Follow* once they allow it, or why it ended, that the source goes on, and the ways out (*Cancel*; *New
/// Link…* asks again, *Close* closes one that ended).
struct AskedFollowRows: View {
    @Bindable var follow: FollowModel
    /// *Sukrara on a phone*, where a new link goes.
    let newLink: () -> Void

    var body: some View {
        if let answer = follow.asked {
            if case .waiting(_, let pairing?) = follow.status {
                PairingCodeView(follow: follow, wearer: follow.askedName, check: pairing)
            } else if answer.open {
                WaitingForWearer(follow: follow, wearer: follow.askedName)
            } else if answer == .allowed {
                AllowedOffer(follow: follow)
                if let failure = follow.failure { Notice(failure.message, tone: .error) }
            } else {
                Notice(AskedFollow.text(answer, name: follow.askedName))
                HStack {
                    Button(L10n.t("New Link…"), action: newLink)
                    Button(L10n.t("Close")) { Task { await follow.cancelRequest() } }
                }
            }
            Text(AskedFollow.note(answer, reads: follow.sourceReads()))
                .font(.caption).foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// They allow this Mac: *Follow* where *Cancel* was while it waited, with both people there the next click (#392).
struct AllowedOffer: View {
    @Bindable var follow: FollowModel

    var body: some View {
        GroupBox {
            HStack(spacing: 10) {
                AvatarView(avatar: follow.wearer?.avatar, name: follow.askedName, size: 32)
                Text(AskedFollow.text(.allowed, name: follow.askedName)).font(.headline)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                Button(L10n.t("Cancel Request")) { Task { await follow.cancelRequest() } }
                Button(L10n.t("Follow")) { Task { await follow.followAllowed() } }
                    .keyboardShortcut(.defaultAction)
            }
            .padding(4)
        }
        .accessibilityElement(children: .contain)
    }
}

/// The same request in the panel, below the glucose: until *Follow* the number is still the source's, so the panel says whose
/// answer is awaited, or that they allow it. *See Request…* opens Settings › Source; one that waits can be cancelled here too.
struct AskedFollowNote: View {
    @Bindable var follow: FollowModel
    let see: () -> Void

    var body: some View {
        if let answer = follow.asked, answer != .allowed || !follow.offerPutOff {
            VStack(alignment: .leading, spacing: 6) {
                Label(
                    AskedFollow.text(answer, name: follow.askedName),
                    systemImage: answer.open ? "clock" : answer == .allowed ? "checkmark.circle" : "info.circle"
                )
                .fixedSize(horizontal: false, vertical: true)
                Text(AskedFollow.note(answer, reads: follow.sourceReads()))
                    .font(.caption).foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                if answer == .allowed, let failure = follow.failure { Notice(failure.message, tone: .error) }
                HStack {
                    if answer == .allowed {
                        Button(L10n.t("Follow")) { Task { await follow.followAllowed() } }
                        Button(L10n.t("Not Now")) { follow.offerPutOff = true }
                    } else {
                        Button(L10n.t("See Request…"), action: see)
                        Button(answer.open ? L10n.t("Cancel Request") : L10n.t("Close")) {
                            Task { await follow.cancelRequest() }
                        }
                    }
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
            .accessibilityElement(children: .contain)
        }
    }
}

/// The match code a link follower shows while it waits, in Android's words: "If Marta asks for a code: 4821". The
/// wearer's phone asks for it only when another device also tried the same link (otherwise it shows no code), so it
/// is a secondary line, not a headline. VoiceOver reads the code digit by digit.
struct MatchCodeLine: View {
    let wearer: String
    let code: String

    var body: some View {
        let spaced = code.map(String.init).joined(separator: " ")
        Text(L10n.t("If \(wearer) asks for a code: \(code)"))
            .monospacedDigit()
            .foregroundStyle(.secondary)
            .textSelection(.enabled)
            .accessibilityLabel(L10n.t("If \(wearer) asks for a code: \(spaced)"))
    }
}

/// The wearer allowed this Mac: their picture with a check, "You follow Marta" and where the glucose shows now. It
/// replaces the waiting row by itself as soon as the key arrives (the follow step's spring, a fade with Reduce Motion,
/// and a trackpad tap); setup's Continue goes on.
struct FollowingNow: View {
    @Bindable var follow: FollowModel
    let wearer: String

    var body: some View {
        GroupBox {
            HStack(spacing: 12) {
                AvatarView(avatar: follow.wearer?.avatar, name: wearer, size: 44)
                    .overlay(alignment: .bottomTrailing) {
                        Image(systemName: "checkmark.circle.fill")
                            .font(.system(size: 16))
                            .foregroundStyle(.white, .green)
                            .offset(x: 3, y: 3)
                            .accessibilityHidden(true)
                    }
                VStack(alignment: .leading, spacing: 4) {
                    Text(L10n.t("You follow \(wearer)")).font(.headline)
                    Text(L10n.t("The glucose shows in the menu bar now."))
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
            }
            .padding(4)
        }
        .accessibilityElement(children: .combine)
    }
}

/// A follow that ended, said in the follow step with its way on (paste a new link here), in Android's join-step words.
/// Nothing for any other state.
struct FollowEnded: View {
    let status: FollowStatus
    let wearer: String

    var body: some View {
        if let text = Self.text(status, wearer: wearer) {
            Notice(text)
        }
    }

    static func text(_ status: FollowStatus, wearer: String) -> String? {
        switch status {
        case .declined: L10n.t("\(wearer) didn't allow you. Ask them for a new link and paste it here.")
        case .inviteUsed:
            L10n.t("Another device used this invite from \(wearer) first. Ask them for a new link and paste it here.")
        case .inviteExpired:
            L10n.t(
                "The invite from \(wearer) expired before they allowed you. Ask them for a new link and paste it here.")
        case .revoked: L10n.t("\(wearer) stopped sharing with you. Paste a new link to follow again.")
        default: nil
        }
    }
}
