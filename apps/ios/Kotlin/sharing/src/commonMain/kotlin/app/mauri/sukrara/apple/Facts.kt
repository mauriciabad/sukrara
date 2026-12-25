// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

enum class Standing { Starting, NotYours, Never, Unreadable, UnreadableForNow, Sharing, Elsewhere, ElsewhereUnheard }

/** The wearer's sharing now, whole. Times are epoch seconds, 0 = none. */
class SharingNow internal constructor(
    val standing: Standing,
    val name: String?,
    val isOn: Boolean,
    val connected: Boolean,
    val followers: List<FollowerNow>,
    val requests: List<RequestNow>,
    val invites: List<InviteNow>,
    val updateHere: Boolean,
    val left: List<LeftNow>,
    /** When a relay last took a reading, since the app started. */
    val taken: Long,
)

/** A follower who stopped following by themselves. */
class LeftNow internal constructor(val key: String, val name: String, val at: Long)

/** [version]: their Sukrara is newer (1), older (-1) or of this version (0). */
class FollowerNow internal constructor(val key: String, val name: String, val since: Long, val canAdd: Boolean, val version: Int)

class RequestNow internal constructor(
    val key: String,
    val name: String,
    val label: String,
    val asked: Long,
    val invited: Long,
    val canAdd: Boolean,
    val code: String,
    val needsCode: Boolean,
    val invite: String,
)

class InviteNow internal constructor(val token: String, val label: String, val sent: Long, val ends: Long, val canAdd: Boolean)

/** What came of something asked for. */
enum class Outcome { Done, Offline, NotNow, NotKept, Gone, OtherCode }

class Reading(val at: Long, val mgdl: Int, val rate: Double?, val source: String)
