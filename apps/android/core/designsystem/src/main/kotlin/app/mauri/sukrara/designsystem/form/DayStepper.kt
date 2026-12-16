// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.greyedUnless

/**
 * How many [days] before something is due (#315: a reminder's), a tap at a time: − and + with the day in [words] between
 * them ("On the due day", "2 days before"). − goes towards the day itself, so to TalkBack it is *1 day later*, and it
 * says the new day after each tap.
 *
 * A part of a form: no surface, title or buttons of its own.
 */
@Composable
fun DayStepper(
    days: Int,
    onDays: (Int) -> Unit,
    range: IntRange,
    words: @Composable (Int) -> String,
    modifier: Modifier = Modifier,
    style: PartStyle = PartStyles.days,
) {
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current

    fun step(by: Int) {
        haptics.tick()
        onDays((days + by).coerceIn(range))
    }
    Surface(
        modifier.fillMaxWidth().testTag("day-stepper"),
        shape = style.shape,
        color = style.container,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = style.outline,
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Step(
                R.drawable.ds_ic_remove,
                stringResource(R.string.ds_day_later),
                greyedUnless(days > range.first, stringResource(R.string.ds_day_latest)),
            ) {
                step(-1)
            }
            AnimatedContent(
                days,
                Modifier.weight(1f).padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                transitionSpec = {
                    // the words go the way of the tapped button
                    val to = if (targetState > initialState) 1 else -1
                    val enter = fadeIn(Motion.defaultEffects(reduced))
                    val exit = fadeOut(Motion.fastEffects(reduced))
                    if (reduced) {
                        enter togetherWith exit
                    } else {
                        (enter + slideInHorizontally(Motion.defaultSpatial()) { to * it / 4 }) togetherWith
                            (exit + slideOutHorizontally(Motion.defaultSpatial()) { -to * it / 4 })
                    }
                },
                label = "days",
            ) {
                Text(
                    words(it),
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
            Step(
                R.drawable.ds_ic_add,
                stringResource(R.string.ds_day_earlier),
                greyedUnless(days < range.last, stringResource(R.string.ds_day_earliest)),
            ) {
                step(1)
            }
        }
    }
}

@Composable
private fun Step(
    icon: Int,
    says: String,
    greyed: Greyed?,
    onClick: () -> Unit,
) = Greyable(greyed) { usable ->
    FilledTonalIconButton(onClick, Modifier.size(48.dp), enabled = usable) { Icon(painterResource(icon), contentDescription = says) }
}
