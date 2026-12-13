// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.sharing.setup.CareLinkPlace
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.history.FillStatus
import app.mauri.sukrara.integrations.minimed.CareLinkFlow
import app.mauri.sukrara.integrations.minimed.CareLinkPage
import app.mauri.sukrara.integrations.minimed.CareLinkPageActions
import app.mauri.sukrara.integrations.minimed.CareLinkPaired
import app.mauri.sukrara.integrations.minimed.CareLinkView
import app.mauri.sukrara.integrations.minimed.careLinkCountry
import app.mauri.sukrara.integrations.minimed.careLinkRegion
import app.mauri.sukrara.integrations.minimed.rememberCareLinkSignIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant

/** What a CareLink page reads from the app: the channel's view, the saved country and switch, MiniMed's US package. */
private class CareLinkFacts(
    val view: CareLinkView,
    val country: String,
    val treatments: Boolean,
    val usPackage: Boolean,
    val person: Person,
)

@Composable
private fun careLinkFacts(graph: AppGraph): CareLinkFacts {
    val view by graph.integrations.careLinkChannel.view
        .collectAsStateWithLifecycle(CareLinkView())
    val record by remember(graph) {
        graph.source.data
            .map { Triple(it.careLinkCountry, it.careLinkTreatments, it.spec?.person) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(Triple("", true, null))
    val usPackage =
        remember {
            graph.integrations.miniMedPhone
                .installed()
                ?.endsWith(".us") == true
        }
    return CareLinkFacts(
        view,
        careLinkCountry(record.first, usPackage),
        record.second,
        usPackage,
        record.third ?: Person.Yours,
    )
}

@Composable
private fun rememberNow(graph: AppGraph): Instant {
    val now by produceState(graph.clock.now()) {
        while (true) {
            delay(NOW_MS)
            value = graph.clock.now()
        }
    }
    return now
}

/** Setup's CareLink (docs/51): under MiniMed Mobile's checklist ([CareLinkPlace.Paired]), or the sign-in alone ([CareLinkPlace.Only]). */
@Composable
internal fun CareLinkSetup(
    graph: AppGraph,
    place: CareLinkPlace,
    person: Person?,
) {
    val f = careLinkFacts(graph)
    val signIn = rememberCareLinkSignIn(graph.integrations.careLinkChannel, graph.integrations.careLinkWebView)
    val scope = rememberCoroutineScope()
    val now = rememberNow(graph)
    val onRegion: (Boolean) -> Unit = { us -> scope.launch { graph.careLinkConfig.setCountry(careLinkRegion(us, f.usPackage)) } }
    when (place) {
        CareLinkPlace.Paired -> {
            CareLinkPaired(f.view, signIn, f.country, onRegion, now)
        }

        CareLinkPlace.Only -> {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CareLinkFlow(f.view, signIn, f.country, onRegion, person ?: f.person, now)
            }
        }
    }
}

/** The CareLink rows of Settings › Source (someone else's MiniMed: the page itself) and the CareLink page. */
@Composable
internal fun CareLinkRows(
    graph: AppGraph,
    openSensor: () -> Unit,
    standalone: Boolean = false,
    /** *Bring back 90 days* opens Import history (the CareLink page; null: not offered). */
    openImport: (() -> Unit)? = null,
) {
    val f = careLinkFacts(graph)
    val signIn = rememberCareLinkSignIn(graph.integrations.careLinkChannel, graph.integrations.careLinkWebView)
    val scope = rememberCoroutineScope()
    val now = rememberNow(graph)
    val fill by graph.integrations.careLinkFill.collectAsStateWithLifecycle(FillStatus.None)
    CareLinkPage(
        f.view,
        signIn,
        f.country,
        { us -> scope.launch { graph.careLinkConfig.setCountry(careLinkRegion(us, f.usPackage)) } },
        f.person,
        f.treatments,
        now,
        CareLinkPageActions(
            setTreatments = { on -> scope.launch { graph.careLinkConfig.setTreatments(on) } },
            openSensor = openSensor,
            // the person's ask (ignored while one runs, the automatic fill's included), then Import history where it shows
            bringBack =
                openImport?.let { open ->
                    {
                        graph.integrations.bringBackCareLink()
                        open()
                    }
                },
            fill = fill,
        ),
        standalone = standalone,
    )
}

/** Settings › Source › MiniMed › CareLink: the second channel's page. */
@Composable
internal fun CareLinkScreen(
    graph: AppGraph,
    openSensor: () -> Unit,
    onBack: () -> Unit,
    openImport: () -> Unit = {},
) {
    SettingsPage(stringResource(R.string.in_carelink_title), onBack) {
        CareLinkRows(graph, openSensor, standalone = true, openImport = openImport)
    }
}

/** How often *last reading 2 minutes ago* is written again. */
private const val NOW_MS = 30_000L
