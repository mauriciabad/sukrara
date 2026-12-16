// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.SetCatalog
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.feature.settings.MetricPicture
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewNote
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.SettingsPreview
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.search.SectionIcon
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PumpLook
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Whose word it is (contracts/pump/words.json): the connected pump's own name for its auto mode, as a sentence starts
 * with it ([auto]), and for its mode with less insulin ([less]; null = the plain row). Never another pump's.
 */
internal enum class PumpWords(
    /** The model id, or what its family's ids start with. */
    val model: String?,
    @param:StringRes val auto: Int,
    @param:StringRes val less: Int?,
) {
    MiniMed("minimed_780g", R.string.st_auto_minimed, R.string.st_less_minimed),
    Omnipod("omnipod_5", R.string.st_auto_omnipod, R.string.st_less_omnipod),
    Tandem("tandem", R.string.st_auto_tandem, R.string.st_less_tandem),
    Plain(null, R.string.st_auto_mode, null),
    ;

    companion object {
        fun of(model: String?): PumpWords = entries.firstOrNull { it.model != null && model?.startsWith(it.model) == true } ?: Plain

        /** The statuses [source] can send beside the glucose: what its table says, else any its capabilities allow. */
        fun sends(source: PumpSourceInfo): Set<OverrideKind> {
            val all = SENDS[source.id] ?: PumpLook.STATUSES.toSet()
            return if (source.caps.liveBolus) all else all - setOf(OverrideKind.Bolus, OverrideKind.Extended)
        }

        val SENDS: Map<String, Set<OverrideKind>> =
            mapOf(
                "minimed" to setOf(OverrideKind.Paused, OverrideKind.Limited, OverrideKind.Manual, OverrideKind.Less),
                "omnipod5" to setOf(OverrideKind.Limited, OverrideKind.Manual, OverrideKind.Less),
            )
    }
}

/**
 * THE first row of a page that needs a pump, without one: it opens Settings › Insulin pump, whose switch turns the pump
 * on (until #315 step 6: *Choose pump* in Source). With a pump whose data doesn't come it says that instead.
 */
@Composable
internal fun ChoosePumpRow(
    pump: PumpHere,
    openPump: () -> Unit,
) {
    if (pump.source != null) return
    SettingsGroup {
        NavigationRow(
            stringResource(R.string.st_pump_title),
            openPump,
            summary = stringResource(if (pump.user) R.string.st_pump_not_here else R.string.st_pump_page_needs),
            icon = DsR.drawable.ds_ic_dia_pump,
        )
    }
}

/**
 * Metrics › Pump status: which of the pump's statuses show beside the glucose while they last, each with its picture and
 * what it means. Insulin stopped always shows; what the connected pump never sends is greyed under *On other pumps*;
 * without a pump [ChoosePumpRow] is first and everything is greyed. *See also*: the metrics' order, the same statuses on
 * the graph's line.
 */
@Composable
fun PumpStatusContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    val needs = pumpNeeds(pump, actions.openPump)
    val words = PumpWords.of(pump.source?.model)
    val sent = pump.source?.let(PumpWords::sends)
    SettingsPage(stringResource(R.string.st_pstatus), onBack, modifier) {
        ChoosePumpRow(pump, actions.openPump)
        SettingsPreview(ExampleCard.Card(pump = true, ExampleCard.Moment.SUSPENDED), c, preview, yoursGreyed = needs)
        PreviewNote(stringResource(R.string.st_pstatus_intro))
        GreyedBelow(needs) {
            SettingsGroup {
                SwitchRow(
                    stringResource(R.string.st_pstatus_stopped),
                    true,
                    {},
                    summary = stringResource(R.string.st_pstatus_stopped_sub),
                    greyed = Greyed(stringResource(R.string.st_pstatus_always)),
                    leading = { MetricPicture(ExampleCard.Status(OverrideKind.Stopped), c) },
                )
                for (k in STATUS_FIRST.filter { sent == null || it in sent }) StatusRow(k, words, c, actions, readOnly)
                if (sent != null) for (k in STATUS_REST.filter { it in sent }) StatusRow(k, words, c, actions, readOnly)
            }
            val others = PumpLook.STATUSES.filter { if (sent == null) it in STATUS_REST else it !in sent }
            if (others.isNotEmpty()) {
                SettingsGroup(
                    title = if (sent == null) null else stringResource(R.string.st_pstatus_others),
                    greyed = if (sent == null) null else Greyed(notSent(pump.source)),
                ) {
                    // another pump's: the plain words, not this one's
                    for (k in others) StatusRow(k, if (sent == null) words else PumpWords.Plain, c, actions, readOnly)
                }
            }
        }
        SettingsGroup(title = stringResource(R.string.st_see_also)) {
            OrderRow(c, actions.openOrder)
            NavigationRow(
                stringResource(R.string.st_graph_title),
                actions.openGraph,
                summary = stringResource(R.string.st_pstatus_line),
                leading = { SectionIcon(Section.Graph) },
            )
        }
    }
}

/** What every pump with an auto mode can say, then what only some send: the page's two groups without a pump. */
private val STATUS_FIRST = listOf(OverrideKind.Paused, OverrideKind.Limited, OverrideKind.Manual, OverrideKind.Less)
private val STATUS_REST = PumpLook.STATUSES - STATUS_FIRST.toSet()

/** "Your MiniMed 780G doesn't send these". */
@Composable
internal fun notSent(source: PumpSourceInfo?): String =
    SetCatalog.PUMPS[source?.model]?.let { stringResource(R.string.st_pstatus_others_named, it) }
        ?: stringResource(R.string.st_pstatus_others_pump)

/** [kind]'s name and what it means, in the connected pump's [words]. */
@Composable
internal fun statusWords(
    kind: OverrideKind,
    words: PumpWords,
): Pair<String, String> {
    val auto = stringResource(words.auto)
    val (title, sub) =
        when (kind) {
            OverrideKind.Paused -> {
                R.string.st_pstatus_paused to stringResource(R.string.st_pstatus_paused_sub)
            }

            OverrideKind.Limited -> {
                R.string.st_pstatus_limited to stringResource(R.string.st_pstatus_limited_sub, auto)
            }

            OverrideKind.Manual -> {
                R.string.st_pstatus_manual to stringResource(R.string.st_pstatus_manual_sub, auto)
            }

            OverrideKind.Less -> {
                (words.less ?: R.string.st_pstatus_less) to
                    stringResource(if (words.less != null) R.string.st_pstatus_less_named else R.string.st_pstatus_less_sub)
            }

            OverrideKind.Bolus -> {
                R.string.st_pstatus_bolus to stringResource(R.string.st_pstatus_bolus_sub)
            }

            OverrideKind.Extended -> {
                R.string.st_pstatus_extended to stringResource(R.string.st_pstatus_extended_sub)
            }

            OverrideKind.More -> {
                R.string.st_pstatus_more to stringResource(R.string.st_pstatus_more_sub)
            }

            else -> {
                R.string.st_pstatus_sleep to stringResource(R.string.st_pstatus_sleep_sub)
            }
        }
    return stringResource(title) to sub
}

@Composable
private fun StatusRow(
    kind: OverrideKind,
    words: PumpWords,
    c: GraphConfig,
    actions: GraphActions,
    readOnly: Boolean,
) {
    val (title, sub) = statusWords(kind, words)
    SwitchRow(
        title,
        kind in c.pump.statuses,
        { on -> actions.pumpStatus(kind, on) },
        summary = sub,
        readOnly = readOnly,
        leading = { MetricPicture(ExampleCard.Status(kind, modeName(kind, words)), c) },
    )
}

/** The name a mode's picture carries, as a pump sends it. */
@Composable
private fun modeName(
    kind: OverrideKind,
    words: PumpWords,
): String? =
    when (kind) {
        OverrideKind.Less -> {
            when (words) {
                PumpWords.Omnipod -> "Activity"
                PumpWords.Tandem -> "Exercise"
                else -> "Temp Target"
            }
        }

        // AAPS's own, which it sends in the phone's language
        OverrideKind.More -> {
            stringResource(R.string.st_more_aaps)
        }

        OverrideKind.Sleep -> {
            "Sleep"
        }

        else -> {
            null
        }
    }
