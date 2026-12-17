// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.feature.sharing.setup.SiteAnswer
import app.mauri.sukrara.feature.sharing.setup.SiteConnectResult
import app.mauri.sukrara.feature.sharing.setup.SiteConnection
import app.mauri.sukrara.feature.sharing.setup.SiteSourcePort
import app.mauri.sukrara.integrations.nightscout.site.NightscoutAccount
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSite
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSource
import app.mauri.sukrara.integrations.nightscout.site.NsConnectResult
import app.mauri.sukrara.integrations.nightscout.site.NsSourceConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * Setup's Connect step on the Nightscout source (`:integrations`): *Connect* proves the address and the token, then
 * saves the site next to the answer (`source.json`) and the token in the secure store; a new token lets treatment
 * writes be tried again. After a change of whose glucose the site read before is only offered ([confirm]): nothing is
 * read until *Connect* confirms it (its saved token is kept for it), or another site replaces it.
 *
 * Another site while one is read: its address can't say whether it is the same person's (a site that moved) or someone
 * else's, so it is tried and asked about first ([SiteConnectResult.Whose]); nothing changes until the answer.
 */
class AppSiteSource(
    private val account: NightscoutAccount,
    private val source: NightscoutSource,
    private val config: NsSourceConfig,
    /** The same person's site moved: its pump rows go on under the new address ([NsPump.sourceId]). */
    private val moved: suspend (from: String, to: String) -> Unit = { _, _ -> },
    /** Another site is read and nobody said whose it is: what was said of a pump may have been of someone else. */
    private val unasked: suspend () -> Unit = {},
) : SiteSourcePort {
    /** The site read for the person before a change of whose glucose, to confirm ("" = none). In memory only. */
    private val earlier = MutableStateFlow("")

    override val connection: Flow<SiteConnection> =
        combine(source.view, earlier) { v, e ->
            SiteConnection(
                v.root,
                v.host,
                v.configured,
                v.health,
                v.newest,
                v.readyAt,
                earlier = e.takeIf { v.root.isEmpty() }.orEmpty(),
            )
        }.distinctUntilChanged()

    /** A change of whose glucose cleared the site [root] (another person's): the Connect step offers it to confirm. */
    fun confirm(root: String) {
        earlier.value = root
    }

    override suspend fun connect(
        address: String,
        credential: String,
        whose: SiteAnswer?,
    ): SiteConnectResult {
        val saved = config.data.first()
        val before = saved.url.takeIf { it.isNotEmpty() }?.let(NightscoutSite::parse)
        val next = NightscoutSite.parse(address)
        val other = before != null && next.problem == null && next.root != before.root
        // the site to confirm keeps its saved token too: *Connect* with the address offered is the confirmation
        val savedRoot =
            saved.url
                .ifEmpty { earlier.value }
                .takeIf { it.isNotEmpty() }
                ?.let { NightscoutSite.parse(it).root }
        val asks = other && whose == null
        val (site, result) = account.connect(address, credential, savedRoot, keep = !asks)
        if (site != null && asks) return SiteConnectResult.Whose(before.host, site.host)
        if (site != null) {
            earlier.value = ""
            // nothing more is read from the site before while its history goes, or goes on under the new address
            if (other) config.set(saved.copy(url = ""))
            if (whose is SiteAnswer.Another) {
                whose.leave()
            } else if (other) {
                source.moved(site.root)
                // unasked, the pump before may be another person's: it isn't carried on
                if (whose == SiteAnswer.Same) moved(before.root, site.root)
            }
            if (before?.root != site.root && whose != SiteAnswer.Same) unasked()
            config.set(config.data.first().copy(url = site.root))
            source.retryWrites()
        }
        return when (result) {
            is NsConnectResult.Connected -> SiteConnectResult.Connected
            NsConnectResult.BadAddress -> SiteConnectResult.BadAddress
            NsConnectResult.NeedsHttps -> SiteConnectResult.NeedsHttps
            NsConnectResult.Refused -> SiteConnectResult.Refused
            NsConnectResult.NotNightscout -> SiteConnectResult.NotNightscout
            NsConnectResult.Unreachable -> SiteConnectResult.Unreachable
            NsConnectResult.Offline -> SiteConnectResult.Offline
        }
    }
}
