// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.support.Redact
import app.mauri.sukrara.share.owner.OwnerShareState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Tells [Redact] the names this phone knows (the person followed, the one sharing, the followers): never in the log. */
internal class KnownNames(
    private val graph: AppGraph,
) {
    private val names = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    /** Once, after the unlock. */
    fun start() {
        val scope = graph.scope
        scope.keep("known names") { names.map { n -> n.values.flatten().toSet() }.distinctUntilChanged().collect { Redact.known = it } }
        scope.keep("known names: followed") {
            graph.monitor.hub.state
                .map { it.name }
                .distinctUntilChanged()
                .collect { know("followed", setOfNotNull(it)) }
        }
        scope.keep("known names: sharing") {
            graph.shareOwner.ownerEngine.state.collect { s ->
                val sharing = s as? OwnerShareState.Sharing
                know("sharing", setOfNotNull(sharing?.profile?.name) + sharing?.followers.orEmpty().map { it.name })
            }
        }
    }

    private fun know(
        from: String,
        who: Set<String>,
    ) = names.update { it + (from to who) }
}
