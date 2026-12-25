// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore

/// The two lists of Settings › Source.
enum PumpOrSource: Hashable { case pump, source }

// What choosing a pump or a source does (#315, docs/44 "The model"). Connecting a pump never moves the glucose by itself; a
// pump that brought the glucose stays until the new source connects, and then both change at once; leaving a list or a page
// half-way changes nothing.
extension SettingsModel {
    /// The site, account or person of `kind` is set up: picking it is connecting it.
    func connected(_ kind: SourceKind) -> Bool {
        switch kind {
        case .nightscout: !nightscout.site.isEmpty
        case .libreLinkUp: !libreLinkUp.patient.isEmpty
        case .dexcomShare: !dexcomShare.account.isEmpty
        case .sukrara: source.following()
        case .lanJuggluco: true
        case .miniMed: careLink.connected
        }
    }

    /// Opens *Choose Pump…* or *Choose Source…*.
    func choose(_ what: PumpOrSource) {
        source.pendingPump = nil
        leaving = nil
        chooser = what
    }

    /// The list closed with nothing chosen.
    func stopChoosing() {
        chooser = nil
        leaving = nil
        source.pendingPump = nil
    }

    /// A source picked in the list. The one in use opens its page; an online one not set up yet waits on its page until it
    /// connects (#267), the one in use goes on meanwhile; any other applies at once (or asks *Keep following?* first: one
    /// person, one link). A pump chosen with it (`pendingPump`) is stored at the same moment.
    func pickSource(_ kind: SourceKind) {
        let pump = source.pendingPump
        chooser = nil
        leaving = nil
        pane = .source
        let running = source.running?.kind
        if kind == running {
            // nothing changes: the pump that brings this glucose stays too
            source.pendingPump = nil
            pages = [.service(kind)]
        } else if SourceChoiceModel.switchesWhenConnected(
            picked: kind, running: running, connected: connected(kind), reads: running.map(connected) ?? false)
        {
            pages = [.connect(kind)]
            source.pending = kind
            source.pendingPump = pump
        } else {
            source.pendingPump = pump
            apply(kind)
        }
    }

    /// The source that waited connected: it takes the place of the one in use now.
    func pendingConnected() {
        guard let kind = source.pending else { return }
        source.pending = nil
        pages = []
        apply(kind)
    }

    /// *New Link…* after a request beside the source in use ended: *Sukrara on a phone* again, the source going on.
    func askAgain() {
        pane = .source
        pages = [.connect(.sukrara)]
        source.pending = .sukrara
    }

    /// Whether the source in use is set up to read, so a follow is asked for beside it (link.json `asked`, #392).
    var asksBeside: Bool {
        guard let running = source.running?.kind, running != .sukrara else { return false }
        return connected(running)
    }

    /// A request to follow goes out: true = beside the source in use, which goes on until they allow this Mac; with nothing that
    /// reads, the source is another Sukrara first (one person, one link).
    func beginFollow() -> Bool {
        if asksBeside { return true }
        if source.running?.kind != .sukrara { source.choose(.sukrara) }
        return false
    }

    /// *Follow* on a request they allowed (`FollowerAdapter.followAllowed`): the link takes the place of the source in use, with
    /// *Their settings* as any new link. The history of the source before stays under its own name (`KeptHistory`).
    func followAllowed() {
        source.pending = nil
        // a pump picked for another source doesn't come with this one
        source.pendingPump = nil
        pages.removeAll { $0 == .connect(.sukrara) }
        source.follow()
    }

    private func apply(_ kind: SourceKind) {
        guard leave.pick(kind, from: .settings) else { return }
        // nothing there to read yet: its page has what it needs
        let empty = !connected(kind) || kind == .lanJuggluco || (kind == .sukrara && !source.following())
        if empty { pages = [.service(kind)] }
    }

    /// A pump picked in the list (nil = *No pump*).
    func pickPump(_ pump: PumpSystem?) {
        let now = sourceNow()
        chooser = nil
        removedPump = nil
        if let kind = pump?.source {
            source.pendingPump = pump?.rawValue
            if kind == source.running?.kind {
                usePump(pump)
                pickSource(kind)
            } else {
                pickSource(kind)
            }
            return
        }
        if now.together, let brought = now.pump, brought != .sukrara {
            // it brings the glucose: where that comes from now is asked first
            source.pendingPump = pump?.rawValue ?? PumpSystem.none
            leaving = brought
            chooser = .source
            return
        }
        pane = .source
        guard pump == .medtrum else {
            let was = now.pump
            usePump(pump)
            if pump == nil { removedPump = was }
            return
        }
        pages = [.medtrum]
        if easyView.current.signedIn { usePump(.medtrum) } else { addingMedtrum = true }
    }

    /// *Undo* on a pump just taken off.
    func undoRemovedPump() {
        guard let pump = removedPump else { return }
        removedPump = nil
        usePump(pump)
    }

    /// An EasyView account was accepted while Medtrum was being chosen: it is the pump now.
    func signedInToEasyView() {
        guard addingMedtrum else { return }
        addingMedtrum = false
        usePump(.medtrum)
    }

    /// A page was opened or left: what waited on it waits no more.
    func pagesChanged() {
        if let kind = source.pending, !pages.contains(.connect(kind)) {
            source.pending = nil
            source.pendingPump = nil
        }
        if addingMedtrum, !pages.contains(.medtrum) { addingMedtrum = false }
    }
}
