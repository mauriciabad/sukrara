// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.alarm

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.MuteLine
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.designsystem.alerts.MuteText
import app.mauri.sukrara.designsystem.alerts.rememberAlertWords
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.feature.home.R
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphConfig
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the page draws the glucose with: the same state, treatments and settings as every card. */
data class AlarmGlucose(
    val glucose: GlucoseState,
    val treatments: List<Treatment>,
    val config: GraphConfig,
    val now: Instant,
)

/** The page's buttons; each says in its activity whether it asks for the unlock. */
class AlarmActions(
    val treatment: () -> Unit,
    val mute: () -> Unit,
    val unmute: () -> Unit,
    val close: () -> Unit,
    val openApp: () -> Unit,
)

/**
 * An alarm's page over the lock screen (#368), for somebody who just woke up: which alert, the glucose card, and the two
 * things that answer it, *Treatment* and *Mute*, as buttons too big to miss with a shaking hand. *Close* and back leave the
 * alert as it is, on the notification behind; *Open Sukrara* asks for the unlock. Nothing else: whoever holds the locked
 * phone sees and does here only what its notification already offers there. On a short screen (landscape) the buttons stand
 * beside the card; with large text the words and the card scroll and the buttons stay.
 */
@Composable
fun AlarmScreen(
    page: AlarmPage,
    data: AlarmGlucose?,
    actions: AlarmActions,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (maxHeight < SHORT && maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Said(page, data, SHORT_CARD, Modifier.weight(1.2f).fillMaxHeight())
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center,
                    ) { Buttons(page, actions) }
                }
            } else {
                Column(
                    Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxHeight()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 16.dp),
                ) {
                    Said(page, data, CARD, Modifier.weight(1f).fillMaxWidth())
                    Buttons(page, actions)
                }
            }
        }
    }
}

/** Whose, which alert, what the card doesn't say, and the card. */
@Composable
private fun Said(
    page: AlarmPage,
    data: AlarmGlucose?,
    card: Dp,
    modifier: Modifier = Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 24.dp)) {
        AnimatedContent(page, transitionSpec = { Motion.fadeThrough() }, contentKey = { it.key() }, label = "alarm") { shown ->
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp).semantics(mergeDescendants = true) {
                    liveRegion =
                        LiveRegionMode.Polite
                },
            ) {
                val who = shown.alarm()?.who
                if (who != null) {
                    Text(who, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    title(shown),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                for (line in lines(shown)) {
                    Text(
                        line,
                        Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(16.dp),
        ) {
            val size = Modifier.fillMaxWidth().height(card)
            if (data == null) {
                Spacer(size)
            } else {
                // the title names the range only while it names the alert
                val said = (page as? AlarmPage.Up)?.alarm?.rangeSaid == true
                AlarmCard(data.glucose, data.treatments, data.now, data.config, size, rangeSaid = said)
            }
        }
    }
}

private fun AlarmPage.alarm() =
    when (this) {
        is AlarmPage.Opening -> null
        is AlarmPage.Up -> alarm
        is AlarmPage.Muted -> alarm
        is AlarmPage.Over -> alarm
    }

/** What a change of fades through: another alert or state, never a word that changed in one (the wait for no data's time). */
private fun AlarmPage.key(): Any =
    when (this) {
        is AlarmPage.Opening -> title.orEmpty()

        // the same words as while it opened: nothing moves
        is AlarmPage.Up -> alarm.title

        is AlarmPage.Muted -> AlarmPage.Muted::class

        is AlarmPage.Over -> AlarmPage.Over::class
    }

@Composable
private fun title(page: AlarmPage): String =
    when (page) {
        is AlarmPage.Opening -> {
            page.title.orEmpty()
        }

        is AlarmPage.Up -> {
            page.alarm.title
        }

        is AlarmPage.Muted -> {
            AlertKind.fromWire(page.alarm.kind)?.let { MuteText.line(MuteLine.SideMuted(it.side, null), rememberAlertWords()) }
                ?: page.alarm.title
        }

        is AlarmPage.Over -> {
            stringResource(R.string.alarm_over)
        }
    }

@Composable
private fun lines(page: AlarmPage): List<String> =
    when (page) {
        is AlarmPage.Up -> {
            listOfNotNull(
                page.alarm.body,
                page.also.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.alarm_also, it.joinToString(" · ")) },
            )
        }

        is AlarmPage.Muted -> {
            listOfNotNull(page.until?.let { MuteText.line(MuteLine.NotifUntil(it.epochSecond), rememberAlertWords(), ClockText::time) })
        }

        else -> {
            emptyList()
        }
    }

@Composable
private fun Buttons(
    page: AlarmPage,
    actions: AlarmActions,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (page) {
            is AlarmPage.Up -> {
                if (page.alarm.treatment) {
                    Big(R.string.home_treatment, DsR.drawable.ds_ic_add, actions.treatment, ButtonDefaults.buttonColors())
                }
                if (page.alarm.mutes) {
                    Big(R.string.alarm_mute, DsR.drawable.ds_ic_notifications_off, actions.mute, ButtonDefaults.filledTonalButtonColors())
                }
            }

            is AlarmPage.Muted -> {
                Big(R.string.home_unmute, DsR.drawable.ds_ic_notifications_active, actions.unmute, ButtonDefaults.filledTonalButtonColors())
            }

            else -> {
                Unit
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Small(R.string.alarm_close, actions.close)
            Small(R.string.alarm_open_app, actions.openApp)
        }
    }
}

@Composable
private fun Small(
    label: Int,
    onClick: () -> Unit,
) {
    TextButton(onClick, Modifier.heightIn(min = 56.dp)) { Text(stringResource(label), style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun Big(
    label: Int,
    icon: Int,
    onClick: () -> Unit,
    colors: ButtonColors,
) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 72.dp), colors = colors, shape = RoundedCornerShape(28.dp)) {
        Icon(painterResource(icon), null, Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(label), style = MaterialTheme.typography.titleLarge)
    }
}

/** Below this height a wide screen has no room for the buttons under the card. */
private val SHORT = 480.dp
private val CARD = 260.dp
private val SHORT_CARD = 208.dp
