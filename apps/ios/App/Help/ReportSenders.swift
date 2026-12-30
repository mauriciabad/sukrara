// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import MessageUI
import SwiftUI

/// Mail's own sheet with the report in it, to read and change before it goes.
struct MailSheet: UIViewControllerRepresentable {
    let message: ReportMessage
    let ended: (MFMailComposeResult) -> Void
    @Environment(\.dismiss) private var dismiss

    func makeUIViewController(context: Context) -> MFMailComposeViewController {
        let mail = MFMailComposeViewController()
        mail.mailComposeDelegate = context.coordinator
        mail.setToRecipients([SupportContact.email])
        mail.setSubject(message.subject)
        mail.setMessageBody(message.body, isHTML: false)
        for file in message.files { mail.addAttachmentData(file.data, mimeType: file.type, fileName: file.name) }
        return mail
    }

    func updateUIViewController(_ mail: MFMailComposeViewController, context: Context) {}

    func makeCoordinator() -> Coordinator {
        Coordinator {
            dismiss()
            ended($0)
        }
    }

    final class Coordinator: NSObject, @MainActor MFMailComposeViewControllerDelegate {
        private let ended: (MFMailComposeResult) -> Void

        init(ended: @escaping (MFMailComposeResult) -> Void) { self.ended = ended }

        func mailComposeController(
            _ controller: MFMailComposeViewController, didFinishWith result: MFMailComposeResult, error: (any Error)?
        ) { ended(error == nil ? result : .failed) }
    }
}

/// iOS's share sheet with the report: its text, then its files.
struct ShareSheet: UIViewControllerRepresentable {
    let message: ReportMessage
    /// Whether another app took it.
    let ended: (Bool) -> Void
    @Environment(\.dismiss) private var dismiss

    func makeUIViewController(context: Context) -> UIActivityViewController {
        // the address too: another app has no field for it
        let text = SharedText(text: "\(SupportContact.email)\n\n\(message.body)", subject: message.subject)
        let sheet = UIActivityViewController(activityItems: [text] + files(), applicationActivities: nil)
        sheet.completionWithItemsHandler = { _, isTaken, _, _ in
            dismiss()
            ended(isTaken)
        }
        return sheet
    }

    func updateUIViewController(_ sheet: UIActivityViewController, context: Context) {}

    private func files() -> [URL] {
        let folder = URL.temporaryDirectory.appending(path: "report", directoryHint: .isDirectory)
        try? FileManager.default.removeItem(at: folder)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return message.files.compactMap { file in
            let to = folder.appending(path: file.name)
            return (try? file.data.write(to: to, options: .atomic)) == nil ? nil : to
        }
    }
}

private final class SharedText: NSObject, UIActivityItemSource {
    private let text: String
    private let subject: String

    init(text: String, subject: String) {
        self.text = text
        self.subject = subject
    }

    func activityViewControllerPlaceholderItem(_ sheet: UIActivityViewController) -> Any { text }
    func activityViewController(_ sheet: UIActivityViewController, itemForActivityType type: UIActivity.ActivityType?)
        -> Any?
    { text }
    func activityViewController(
        _ sheet: UIActivityViewController, subjectForActivityType type: UIActivity.ActivityType?
    ) -> String { subject }
}
