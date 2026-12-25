// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.protocol.Wire as Protocol
import app.mauri.sukrara.protocol.follow.FollowUpdate
import app.mauri.sukrara.share.follower.FollowerEngine
import app.mauri.sukrara.share.follower.NearbyOffer
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * *Pair nearby* from this PC: the phones that offer to be followed (Android's *Find phones nearby*), looked for while the page that shows them is
 * on screen ([search]) and nobody is followed or asked ([free]).
 */
class PairNearby(
    private val engine: () -> FollowerEngine,
    private val free: Flow<Boolean>,
) {
    private val shown = MutableStateFlow(false)
    private val found = MutableStateFlow<List<Offer>>(emptyList())

    /** The phones that offer it now, in the order they were found: one that changed at each look would put a person in the place of another. */
    val offers: Flow<List<Offer>> = found

    /** What was offered in this run, by id. It outlives the search, which ends as the person asks; that an offer is over the engine says. */
    private val known: MutableMap<String, NearbyOffer> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, NearbyOffer>() {
                override fun removeEldestEntry(eldest: Map.Entry<String, NearbyOffer>) = size > MOST
            },
        )

    fun search(on: Boolean) {
        shown.value = on
    }

    fun offer(id: String): NearbyOffer? = known[id]

    fun start(scope: CoroutineScope) {
        scope.keep("pair nearby") {
            combine(shown, free) { on, nobody -> on && nobody }.distinctUntilChanged().collectLatest { on ->
                try {
                    if (on) engine().findNearby().collect { lists(it.offers) }
                } finally {
                    found.value = emptyList()
                }
            }
        }
    }

    private fun lists(now: List<NearbyOffer>) {
        val here = now.associateBy(::idOf)
        known.putAll(here)
        found.value = synchronized(known) { known.filterKeys { it in here }.map { (id, o) -> said(id, o) } }
    }

    companion object {
        /** Far more than are ever near. */
        private const val MOST = 100

        /** Another offer of the same phone is another; the offer's own token stays here. */
        private fun idOf(o: NearbyOffer) = Protocol.h("offer:" + if (o.update == null) o.pairing.token else o.pairing.identity.hex)

        private fun said(
            id: String,
            o: NearbyOffer,
        ) = Offer(
            id,
            o.pairing.profile?.name.orEmpty(),
            o.pairing.profile?.avatar?.json,
            o.update?.let { if (it == FollowUpdate.ThisApp) "this" else "wearer" },
        )
    }
}
