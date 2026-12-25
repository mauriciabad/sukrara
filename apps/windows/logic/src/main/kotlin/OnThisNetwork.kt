// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.sensor.juggluco.lan.LanView

/** Juggluco on this network (docs/67) between the window's messages and [LanJuggluco][app.mauri.sukrara.sensor.juggluco.lan.LanJuggluco]. */
object OnThisNetwork {
    /** Its id on a computer (contracts/sources/sources.json). Android's is `phoneApp`: the same web server, on the phone itself. */
    const val ID = "lanJuggluco"

    /** The windows' id of [kind], and the other way round: the same but for this one. */
    fun idOf(kind: SourceKind): String = if (kind == SourceKind.PhoneApp) ID else kind.id

    fun kindOf(id: String): SourceKind? = if (id == ID) SourceKind.PhoneApp else SourceKind.of(id)?.takeIf { it != SourceKind.PhoneApp }

    /** The question is about it, and [act] answers. */
    fun isOf(m: Question): Boolean =
        ID ==
            when (m) {
                is LookFor -> m.kind
                is Site -> m.kind
                is Patient -> m.kind
                is Retry -> m.kind
                is SignOut -> m.kind
                is BringBack -> m.kind
                else -> null
            }

    /** A phone is asked for it: nothing else waits until it has answered. */
    fun takesTime(m: Question): Boolean = isOf(m) && m !is SignOut && m !is BringBack

    /** Null = done, else why not. [holds]: the readings that the person answered about are still the ones here. */
    suspend fun act(
        m: Question,
        logic: Logic,
        holds: () -> Boolean,
    ): String? {
        val source = logic.juggluco
        when (m) {
            is LookFor -> return source.look()
            is Site -> return source.site(m.url, m.token, m.same, holds) { another, change -> logic.readPhone(another, m.same, change) }
            is Patient -> return source.patient(m.id, m.same, holds) { another, change -> logic.readPhone(another, m.same, change) }
            is Retry -> source.retry()
            is SignOut -> source.signOut { another, change -> logic.readPhone(another, null, change) }
            is BringBack -> if (!source.bringBack(m.on)) return "unknown"
            else -> return "unknown"
        }
        return null
    }

    fun shown(v: LanView) =
        SourceSetUp(
            kind = ID,
            account = v.address.ifEmpty { null },
            state = v.health.name.replaceFirstChar(Char::lowercase).takeIf { v.address.isNotEmpty() },
            people = v.sensors.map { Someone(it, it) },
            last = v.newest?.epochSecond,
            reads = v.reads.ifEmpty { null },
            // nothing of it is read: whether it has glucose, and whether it is another person's, nobody knows
            waits = v.waits?.let { Waits(it, it, glucose = true, other = true, declined = v.declined) },
            held = v.held.ifEmpty { null },
            token = v.secret,
            fill = v.history.fill.takeIf { it != FillStatus.None }?.let { Fill(it.name.lowercase(), v.history.pulling?.epochSecond) },
            found = v.found?.map { Found(it.address.toString(), it.secret) },
        )
}
