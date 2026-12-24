// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.PlaceDialog
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.feature.settings.HeaderPicture
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewNote
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.SettingsPreview
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPlace

/*
 * Settings › Metrics › All metrics (#315): how many metrics show and in which order. Every choice shows the glucose and
 * its metrics as it would leave them, by the renderer, with room for all.
 */

/**
 * Metrics › Metrics shown: how many at most in the app (none to three); what to do when they don't fit (this phone's
 * own: it depends on the screen); the notification's and the widgets' own number, or the app's. [readOnly] = a follower
 * not in Custom: the app's number is the wearer's, the rest stays this phone's.
 */
@Composable
fun MetricsShownContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    var place by rememberSaveable { mutableStateOf<GraphPlace?>(null) }
    val iob = pump.sendsIob
    SettingsPage(stringResource(R.string.st_shown), onBack, modifier) {
        SettingsPreview(ExampleCard.Card(iob), c, preview)
        SettingsGroup(
            Modifier.selectableGroup(),
            title = stringResource(R.string.st_place_app),
            greyedAbove = greyedReadOnly(readOnly),
        ) {
            SHOWN.forEachIndexed { n, (title, sub) ->
                RadioRow(
                    stringResource(title),
                    c.appMetrics == n,
                    { actions.metricsShown(n) },
                    summary = stringResource(sub),
                    below = { HeaderPicture(ExampleCard.Header(iob), c.copy(appMetrics = n)) },
                )
            }
        }
        SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_shown_fit)) {
            for (smaller in listOf(false, true)) {
                RadioRow(
                    stringResource(if (smaller) R.string.st_shown_smaller else R.string.st_shown_fewer),
                    c.metricsSmaller == smaller,
                    { actions.metricsSmaller(smaller) },
                    summary = stringResource(if (smaller) R.string.st_shown_smaller_sub else R.string.st_shown_fewer_sub),
                    mark = if (smaller) null else stringResource(R.string.st_recommended),
                    below = {
                        HeaderPicture(
                            ExampleCard.Header(iob, all = false),
                            c.copy(appMetrics = SHOWN.lastIndex, metricsSmaller = smaller),
                            share = 0.66f,
                        )
                    },
                )
            }
        }
        PlacesGroup { p ->
            ValueRow(
                placeName(p),
                c.placeMetrics[p]?.let { shownName(it) } ?: stringResource(R.string.st_same_as_app),
                { place = p },
                icon = placeIcon(p),
            )
        }
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_car_title),
                    stringResource(R.string.st_car_metrics_see),
                    Section.AndroidAuto,
                    actions.openAndroidAuto,
                ),
            ),
        )
    }
    place?.let { p ->
        // inside the sentence the choice starts small: "Same as the app (up to 3)"
        val app = shownName(c.appMetrics).replaceFirstChar { it.lowercase(LocalConfiguration.current.locales[0]) }
        PlaceDialog(
            placeName(p),
            stringResource(R.string.st_same_as_app_value, app),
            SHOWN.indices.map { Choice(shownName(it), it) },
            c.placeMetrics[p],
            { place = null },
        ) { n -> actions.metricsPlace(p, n) }
    }
}

/**
 * Metrics › Metrics order: the main metric on the right or beside the glucose, the temporary ones after it or before it.
 * The preview shows them all at once, with a temporary one, whatever fits on the card: the order is what it is about.
 */
@Composable
fun MetricsOrderContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    val everything = c.copy(appMetrics = SHOWN.lastIndex)
    val picture = ExampleCard.Header(pump.sendsIob, if (pump.sendsIob) ExampleCard.Moment.SUSPENDED else ExampleCard.Moment.TREATED)
    SettingsPage(stringResource(R.string.st_order), onBack, modifier) {
        SettingsPreview(picture, everything, preview)
        val fits = phoneFits(c, pump.sendsIob)
        PreviewNote(
            if (fits < SHOWN.lastIndex) stringResource(R.string.st_order_fits, fits) else stringResource(R.string.st_order_all),
        )
        SettingsGroup(
            Modifier.selectableGroup(),
            title = stringResource(R.string.st_metric_main),
            greyedAbove = greyedReadOnly(readOnly),
        ) {
            for (left in listOf(false, true)) {
                RadioRow(
                    stringResource(if (left) R.string.st_order_left else R.string.st_order_right),
                    c.mainLeft == left,
                    { actions.mainLeft(left) },
                    summary = stringResource(if (left) R.string.st_order_left_sub else R.string.st_order_right_sub),
                    below = { HeaderPicture(picture, everything.copy(mainLeft = left)) },
                )
            }
        }
        SettingsGroup(
            Modifier.selectableGroup(),
            title = stringResource(R.string.st_metrics_temporary),
            greyedAbove = greyedReadOnly(readOnly),
        ) {
            for (before in listOf(false, true)) {
                RadioRow(
                    stringResource(if (before) R.string.st_order_before else R.string.st_order_after),
                    c.temporaryBefore == before,
                    { actions.temporaryBefore(before) },
                    summary = stringResource(if (before) R.string.st_order_before_sub else R.string.st_order_after_sub),
                    below = { HeaderPicture(picture, everything.copy(temporaryBefore = before)) },
                )
            }
        }
        FooterText(stringResource(if (pump.any) R.string.st_order_footer_pump else R.string.st_order_footer))
    }
}
