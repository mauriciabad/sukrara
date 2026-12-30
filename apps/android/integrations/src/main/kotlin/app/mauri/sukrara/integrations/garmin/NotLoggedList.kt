// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** *Not logged from your watch* as a page shows it ([NotLoggedGroup]). */
data class NotLoggedUi(
    /** What a watch sent too late to be logged ([NotLogged]), until the person logs it or removes it. */
    val all: List<NotLogged> = emptyList(),
    /** The one of them that a pen may have logged already: the person is asked before it is logged too. */
    val byPen: LoggedByPen? = null,
)

/** The person wants [entry] in the log, and [pen] is in it already. */
data class LoggedByPen(
    val entry: NotLogged,
    val pen: WatchLogged.Pen,
)

class NotLoggedActions(
    /** Logs one after all, and lets them all go. */
    val log: (NotLogged) -> Unit = {},
    val removeAll: () -> Unit = {},
    /** The pen's question: *Log anyway*, and *Cancel*. */
    val logAnyway: (NotLogged) -> Unit = {},
    val leaveToPen: () -> Unit = {},
)

/**
 * *Not logged from your watch* for the page of any make of watch: the list is one, so what is logged or removed on a page is gone from the
 * others too. Each page's view model has an object of its own ([scope]: the view model's), as the pen's question is asked where the person tapped.
 */
class NotLoggedList(
    private val scope: CoroutineScope,
    private val watches: WatchSettingsStore?,
    /** The phone's own treatment entry: what is logged after all goes through it. */
    private val entries: WatchEntries,
) {
    private val byPen = MutableStateFlow<LoggedByPen?>(null)

    /** The pen's question goes with its entry: logged on another page meanwhile, or taken back on the watch. */
    val ui: Flow<NotLoggedUi> =
        combine(watches?.notLogged ?: flowOf(emptyList()), byPen) { all, p -> NotLoggedUi(all, p?.takeIf { it.entry in all }) }

    val actions = NotLoggedActions({ log(it) }, ::removeAll, { log(it, anyway = true) }, ::leaveToPen)

    /**
     * The person says [e] belongs in the log: stored as the watch sent it, and it leaves the list once it is there. One that a pen
     * may have logged is asked about first ([NotLoggedUi.byPen]), as in Add treatment; [anyway]: they said *Log anyway*.
     */
    fun log(
        e: NotLogged,
        anyway: Boolean = false,
    ) {
        byPen.value = null
        scope.launch {
            // refused or not stored: its row stays
            val done = e.entry(anyway)?.let { runCatching { entries.add(it) }.getOrNull() }
            if (done is WatchLogged.Pen) byPen.value = LoggedByPen(e, done)
            if (done is WatchLogged.Stored || done is WatchLogged.Known) watches?.forget(e.id)
        }
    }

    /** *Cancel* on the pen's question: nothing is logged, and its row stays. */
    fun leaveToPen() {
        byPen.value = null
    }

    fun removeAll() {
        scope.launch { watches?.forget(null) }
    }
}
