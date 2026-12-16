// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.CareLevel
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.feature.home.R
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpPartBadge
import app.mauri.sukrara.graph.PumpPartLine
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.graph.TreatmentMarks
import app.mauri.sukrara.graph.pumpLevelColor
import app.mauri.sukrara.graph.setPainter
import java.time.ZoneId
import kotlin.math.abs
import app.mauri.sukrara.core.designsystem.R as DsR
import app.mauri.sukrara.core.graph.R as GraphR

/**
 * The Pump page (docs/50 "Badges and parts"; S3): opened by a tap on the card's shape or its parts' badges (and the
 * card's TalkBack action). Where the data comes from and what active insulin counts; the set with its days, which opens
 * Settings › Infusion set ([onSet]: its changes, her sets, the reminders); the other parts as the card's badges say them;
 * a link to Settings › Insulin pump ([onSettings]).
 */
@Composable
fun PumpPage(
    state: PumpPageState,
    onBack: () -> Unit,
    onSet: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val res = LocalContext.current.resources
    val words = remember(res) { CardWords.of(res) }
    val nowS = state.now.epochSecond
    val site =
        remember(state.pump, nowS, state.params, state.treatments) {
            PumpCard.site(state.pump, nowS, state.params, PumpCard.siteEntries(state.treatments))
        }
    val parts =
        remember(state.pump, nowS, state.params, state.treatments) {
            PumpCard.forCard(state.pump, nowS, state.treatments, state.params)?.parts.orEmpty()
        }
    val lines = remember(parts, words) { PumpPartLine.of(parts, words).filter { it.kind != PartKind.Site } }
    SettingsScaffoldPage(stringResource(R.string.home_pump_open), onBack, modifier) {
        FooterText(sourceLine(state, words), Modifier.testTag("pump-source"))
        Reveal(state.clockOff != null) { state.clockOff?.let { ClockLine(it, words) } }
        SettingsGroup { SetRow(site, state, zone, onSet) }
        if (lines.isNotEmpty()) {
            SettingsGroup(title = stringResource(R.string.pump_parts)) {
                for (l in lines) {
                    CardRow {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = l.spoken },
                        ) {
                            PumpPartBadge(l, height = 22.dp)
                            Text(
                                l.spoken,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp).weight(1f),
                            )
                        }
                    }
                }
            }
        }
        SettingsGroup {
            NavigationRow(stringResource(R.string.pump_settings), onSettings, icon = DsR.drawable.ds_ic_settings)
        }
    }
}

/**
 * The set she wears, its picture, name and days left, coloured as the card's badge (due today the warning, late the
 * error); a tap opens its page. No change known: the page's name alone.
 */
@Composable
private fun SetRow(
    site: PumpPart?,
    state: PumpPageState,
    zone: ZoneId,
    open: () -> Unit,
) {
    val res = LocalContext.current.resources
    val mine = state.params.sets.sets
    val left = site?.lifeDays?.let { PumpDays.left(site.start, it, state.now.epochSecond, state.params.dayStartMin, zone) }
    val level =
        when {
            left == null || left > 0 -> CareLevel.Ok
            left == 0 -> CareLevel.Warning
            else -> CareLevel.Error
        }
    val color = pumpLevelColor(level) ?: MaterialTheme.colorScheme.onSurfaceVariant
    val name = SetText.name(res, site?.type, mine)
    val title = stringResource(GraphR.string.pump_infusion_set)
    NavigationRow(
        title,
        open,
        Modifier.testTag("pump-set"),
        summary =
            site?.let {
                buildAnnotatedString {
                    if (name != title) append(name)
                    if (left != null) {
                        if (length > 0) append(" · ")
                        withStyle(SpanStyle(color = color)) { append(SetText.left(res, left)) }
                    }
                }.ifEmpty { null }
            },
        leading = { Image(setPainter(site?.type, mine), contentDescription = null, Modifier.size(40.dp)) },
    )
}

/** "From the test pump · counts boluses only · 2m ago"; no pump attached: what still works. */
@Composable
private fun sourceLine(
    state: PumpPageState,
    words: CardWords,
): String {
    val src = state.pump.source ?: return stringResource(R.string.pump_no_source)
    // one name per source, the same as the Mac's Pump page (PumpPageText.source); an unknown source its id
    val name =
        when (src.id) {
            "synthetic" -> {
                stringResource(R.string.pump_source_test)
            }

            "minimed" -> {
                stringResource(R.string.pump_source_carelink)
            }

            AapsSystem.ID -> {
                stringResource(R.string.pump_source_aaps)
            }

            "medtrum" -> {
                stringResource(R.string.pump_source_easyview)
            }

            "sukrara" -> {
                stringResource(R.string.pump_source_sukrara)
            }

            "tidepool" -> {
                stringResource(R.string.pump_source_tidepool)
            }

            "tandem-source" -> {
                stringResource(R.string.pump_source_tandem)
            }

            else -> {
                if (src.id == "nightscout" ||
                    src.id.startsWith("nightscout:")
                ) {
                    stringResource(R.string.pump_source_nightscout)
                } else {
                    src.id
                }
            }
        }
    val counts =
        when (
            state.pump.status
                ?.iob
                ?.counts
        ) {
            IobCounts.Bolus -> stringResource(R.string.pump_counts_bolus)
            IobCounts.Net -> stringResource(R.string.pump_counts_net)
            IobCounts.Delivered -> stringResource(R.string.pump_counts_delivered)
            null -> null
        }
    val age =
        state.pump.status
            ?.t
            ?.let { state.now.epochSecond - it }
            ?.let {
                if (it < 60) {
                    stringResource(R.string.pump_just_now)
                } else {
                    stringResource(R.string.pump_ago, TreatmentMarks.duration(it, words))
                }
            }
    return listOfNotNull(stringResource(R.string.pump_from, name), counts, age).joinToString(" · ")
}

/** The new-time-zone prompt's state: "Your pump's clock is 6h behind this phone's: set its time to the phone's". */
@Composable
private fun ClockLine(
    apartS: Long,
    words: CardWords,
) {
    val apart = TreatmentMarks.duration(abs(apartS), words)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("pump-clock"),
    ) {
        Icon(
            painterResource(DsR.drawable.ds_ic_schedule),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            stringResource(if (apartS > 0) R.string.pump_page_clock_behind else R.string.pump_page_clock_ahead, apart),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        )
    }
}
