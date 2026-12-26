// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation

    extension NearbyLinkFacts {
        /// `-nearby found`: the phone of whoever is followed, or looked for, in a made-up state.
        static var atLaunch: NearbyLinkFacts {
            switch UserDefaults.standard.string(forKey: "nearby") {  // settings-ok: said at the start, never kept
            case "searching": NearbyLinkFacts(state: .searching)
            case "connected": NearbyLinkFacts(state: .connected)
            case "off": NearbyLinkFacts(state: .off)
            case "notAllowed": NearbyLinkFacts(state: .notAllowed)
            case "found": NearbyLinkFacts(state: .searching, found: PhoneNearby(of: "ana", name: "Ana"))
            case "older":
                NearbyLinkFacts(state: .searching, found: PhoneNearby(of: "ana", name: "Ana", updatesThere: true))
            case "asking": NearbyLinkFacts(state: .connected, code: Code(digits: nil, isSame: false))
            case "code": NearbyLinkFacts(state: .connected, code: Code(digits: "482913", isSame: false))
            default: NearbyLinkFacts()
            }
        }
    }

    extension SharingNearby {
        /// `-nearby off`: the same for your own glucose; otherwise the first follower is near, and the second was.
        static func atLaunch(_ followers: [Follower]) -> SharingNearby {
            var facts = SharingNearby(state: followers.isEmpty ? .off : .on, known: Set(followers.prefix(2).map(\.id)))
            facts.devices = followers.prefix(1).map { Device(follower: $0.id, isMac: true) }
            switch UserDefaults.standard.string(forKey: "nearby") {  // settings-ok: said at the start, never kept
            case "off": (facts.state, facts.devices) = (.bluetoothOff, [])
            case "notAllowed": (facts.state, facts.devices) = (.notAsked, [])
            default: break
            }
            return facts
        }
    }

    extension FollowRequest {
        static var beside: FollowRequest {
            FollowRequest(
                id: "beside", name: "Pau", label: "", asked: .now, canAdd: false, code: "482913", needsCode: false,
                invite: "beside", isNearby: true)
        }
    }
#endif
