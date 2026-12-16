// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.avatar.AvatarImage
import app.mauri.sukrara.designsystem.banner.BannerSlot
import app.mauri.sukrara.designsystem.banner.updateBanner
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.groupCard
import app.mauri.sukrara.feature.sharing.BLOCKED
import app.mauri.sukrara.feature.sharing.NearbyFixRow
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.feature.sharing.nearbySummary
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowUpdate
import app.mauri.sukrara.share.ble.AndroidNearbyCentral
import app.mauri.sukrara.share.follower.NearbyOffer
import app.mauri.sukrara.share.follower.NearbySearch
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *Find phones nearby* on the join step: joining without a link when the wearer is next to you and has *Pair nearby*
 * open. Off: one button. Looking: what limits the search (Bluetooth off / permission, each with its fix), the phones
 * offering pairing (the wearer's picture and name; a tap asks to follow with [name]; one of another version says who
 * updates, *Update* when it is this phone) and *Stop looking*.
 */
@Composable
internal fun ColumnScope.FindNearby(
    search: NearbySearch?,
    name: String,
    greyed: Greyed?,
    actions: SetupActions,
) {
    val haptics = rememberHaptics()
    if (search == null) {
        Text(stringResource(R.string.sh_find_nearby_hint), style = MaterialTheme.typography.bodyMedium)
        Greyable(greyed) { usable ->
            OutlinedButton(
                onClick = { actions.findNearby(true) },
                enabled = usable,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.sh_find_nearby)) }
        }
        return
    }
    // docs/48: an offer of a newer version: the update notice, once, on its own above the list (as on Pair nearby
    // and Settings › Sharing); the rows say who updates
    val newer = search.offers.firstOrNull { it.update == FollowUpdate.ThisApp }
    val who =
        newer
            ?.let {
                Profile.shownName(
                    it.pairing.profile
                        ?.name
                        .orEmpty(),
                )
            }.orEmpty()
            .ifBlank { stringResource(R.string.sh_join_someone) }
    BannerSlot(
        newer?.let {
            updateBanner(
                "nearby",
                stringResource(DsR.string.ds_update_sukrara),
                stringResource(R.string.sh_find_nearby_update, who),
                actions.updateSukrara,
            )
        },
        margins = PaddingValues(0.dp),
    )
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.groupCard),
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                stringResource(R.string.sh_find_nearby),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (search.status in BLOCKED) {
                Text(
                    nearbySummary(search.status, on = true, wearer = false),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                NearbyFixRow(search.status, AndroidNearbyCentral.PERMISSIONS, actions.refreshNearby)
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier =
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        if (search.offers.isEmpty()) {
                            stringResource(R.string.sh_find_nearby_looking)
                        } else {
                            stringResource(R.string.sh_find_nearby_found)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                for (offer in search.offers) {
                    OfferRow(offer, greyed) {
                        haptics.confirm()
                        actions.joinNearby(offer, name)
                    }
                }
            }
            TextButton(
                onClick = { actions.findNearby(false) },
                modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.sh_find_nearby_stop)) }
        }
    }
}

@Composable
private fun OfferRow(
    offer: NearbyOffer,
    greyed: Greyed?,
    onClick: () -> Unit,
) {
    val name =
        Profile
            .shownName(
                offer.pairing.profile
                    ?.name
                    .orEmpty(),
            ).ifBlank { stringResource(R.string.sh_join_someone) }
    // another version can't be joined: the row says who updates (docs/48), as on the wearer's followers
    val old =
        offer.update?.let {
            Greyed(
                stringResource(
                    if (it ==
                        FollowUpdate.ThisApp
                    ) {
                        R.string.sh_followers_newer
                    } else {
                        R.string.sh_followers_older
                    },
                ),
            )
        }
    Greyable(old ?: greyed) { usable ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(enabled = usable, role = Role.Button, onClick = onClick)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AvatarImage(offer.pairing.profile?.avatar, name, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(
                        when (offer.update) {
                            null -> R.string.sh_find_nearby_ask
                            FollowUpdate.ThisApp -> R.string.sh_followers_newer
                            FollowUpdate.Wearer -> R.string.sh_followers_older
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
