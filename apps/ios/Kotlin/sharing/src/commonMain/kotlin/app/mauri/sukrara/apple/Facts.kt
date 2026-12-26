// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

/** [Older]: this iPhone was put back from a backup, and the newest list of followers isn't found yet. */
enum class Standing { Starting, NotYours, Never, Unreadable, UnreadableForNow, Older, Sharing, Elsewhere, ElsewhereUnheard }

/** The wearer's sharing now, whole. Times are epoch seconds, 0 = none; a picture is its numbers as JSON (PROTOCOL-v2 "Profiles"), null = none. */
class SharingNow internal constructor(
    val standing: Standing,
    val name: String?,
    val picture: String?,
    val isOn: Boolean,
    val connected: Boolean,
    val followers: List<FollowerNow>,
    val requests: List<RequestNow>,
    val invites: List<InviteNow>,
    val updateHere: Boolean,
    val left: List<LeftNow>,
    /** Who followed and doesn't any more, the last one first. */
    val past: List<PastNow>,
    /** When a relay last took a reading, since the app started. */
    val taken: Long,
    /** When the relays last got the encrypted list of followers. */
    val backedUp: Long,
    /** When a recovery code was last kept. */
    val codeKept: Long,
    /** While this sharing identity is replaced: how many of [tellsOf] followers were told; -1 = it isn't. */
    val told: Int,
    val tellsOf: Int,
    /** null: this iPhone can't share over Bluetooth. */
    val nearby: NearbyNow?,
)

/** How sharing over Bluetooth stands. Off: a switch is, or there is nobody to share with. */
enum class NearbyStanding { Off, Starting, NotAsked, Refused, BluetoothOff, Unsupported, On }

/** [devices]: connected now, of a follower who proved it. [paired]: the followers who ever were. [pairingEnds]: *Pair nearby* is open. */
class NearbyNow internal constructor(
    val isOn: Boolean,
    val standing: NearbyStanding,
    val devices: List<DeviceNow>,
    val paired: List<String>,
    val pairingEnds: Long,
)

class DeviceNow internal constructor(val follower: String, val isMac: Boolean)

/** A follower who stopped following by themselves. */
class LeftNow internal constructor(val key: String, val name: String, val picture: String?, val at: Long)

/** [left]: they stopped following by themselves. */
class PastNow internal constructor(val key: String, val name: String, val picture: String?, val since: Long, val until: Long, val left: Boolean)

/** [version]: their Sukrara is newer (1), older (-1) or of this version (0). */
class FollowerNow internal constructor(
    val key: String,
    val name: String,
    val picture: String?,
    val since: Long,
    val canAdd: Boolean,
    val version: Int,
)

class RequestNow internal constructor(
    val key: String,
    val name: String,
    val picture: String?,
    val label: String,
    val asked: Long,
    val canAdd: Boolean,
    val code: String,
    val needsCode: Boolean,
    val invite: String,
    /** Asked beside this iPhone, without a link: [code] has six digits, and both people compare them. */
    val isNearby: Boolean,
)

class InviteNow internal constructor(val token: String, val label: String, val sent: Long, val ends: Long, val canAdd: Boolean)

/** What came of something asked for. */
enum class Outcome { Done, Offline, NotNow, NotKept, Gone, OtherCode }

/** What came of bringing the followers here ([WearerSharing.restore]). */
enum class Brought { Done, NeedsPassword, WrongPassword, NotACode, Offline, NoBackup, Unreadable, OtherShares, Same, Cancelled, NotNow, NotKept }

class Reading(val at: Long, val mgdl: Int, val rate: Double?, val source: String)
