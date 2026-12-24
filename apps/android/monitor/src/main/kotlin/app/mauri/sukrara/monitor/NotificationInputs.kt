// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.data.settings.RootSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.monitor.notify.SharingLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen

/**
 * What the glucose notification draws besides the hub state: the status-bar settings, the treatments, the graph
 * settings and the stored days (the custom card and its 7–30-day slots, the same windows as home and the widgets),
 * as one value that changes when any of them does. The stored days start empty so a slow read never holds the post.
 *
 * A store that can't be read never decides how the notification looks (#280): the lock-screen settings
 * (credential-encrypted) read as off until the first unlock and are read again every [RETRY_MS]; any other failure
 * posts the card (never the chip the person may not have chosen) and the inputs are read again, so the person's
 * choice comes back without a restart.
 */
internal fun notificationInputsOf(
    settings: SettingsRepository,
    treatments: Flow<List<Treatment>>,
    graphConfig: Flow<GraphConfig>,
    sharing: Flow<SharingLine?>,
    storedHistory: Flow<List<Reading>>,
    olderHistory: Flow<List<GlucosePoint>> = flowOf(emptyList()),
    beside: Flow<ChipBeside> = flowOf(ChipBeside.ALONE),
    log: (Throwable) -> Unit,
): Flow<NotificationInputs> =
    combine(
        NotificationStyleSettings.flow(settings),
        NotificationStyleSettings.iconFlow(settings),
        treatments,
        graphConfig,
        sharing.keptReading("notification sharing line") { null },
    ) { style, icon, list, config, line ->
        NotificationInputs(
            chip = style == NotificationStyle.Chip,
            icon = icon,
            treatments = list,
            config = config,
            sharing = line,
            rootValue = style == NotificationStyle.Text,
            off = style == NotificationStyle.Off,
        )
    }.combine(settings.flow(SurfaceSettings.LockScreen)) { inputs, lock -> inputs.copy(lockScreen = lock) }
        .combine(settings.flow(SurfaceSettings.Colorize)) { inputs, on -> inputs.copy(colorize = on) }
        // the `lock` store is credential-encrypted: before the first unlock it throws (nothing marked meanwhile)
        .combine(RootSettings.lockHide(settings).orWhileFailing(false, log)) { inputs, hide -> inputs.copy(lockHide = hide) }
        .combine(storedHistory.onStart { emit(emptyList()) }) { inputs, stored -> inputs.copy(stored = stored) }
        .combine(olderHistory.onStart { emit(emptyList()) }) { inputs, older -> inputs.copy(older = older) }
        .combine(settings.flow(GraphSettings.Pump.IobBeside)) { inputs, shows -> inputs.copy(shows = BarText.of(shows)) }
        // while it can't be known the chip stays: the glucose never hides by mistake
        .combine(beside.keptReading("other live updates") { ChipBeside.ALONE }.onStart { emit(ChipBeside.ALONE) }) { inputs, b ->
            inputs.copy(beside = b)
        }.distinctUntilChanged()
        // a failing store must never stop the foreground notification: it goes on as the card, then reads again
        .orWhileFailing(FALLBACK, log)

/** How often a failing input is read again. */
internal const val RETRY_MS = 15_000L

/** The inputs while the settings can't be read: the card (no chip, no root value), the default icon. */
private val FALLBACK = NotificationInputs(chip = false, icon = NotificationIcon.DEFAULT, treatments = emptyList(), config = GraphConfig())

/**
 * [this], or [fallback] while it fails, read again every [RETRY_MS]: [fallback] is emitted only until a value came (a
 * later failure keeps the last value shown).
 */
private fun <T> Flow<T>.orWhileFailing(
    fallback: T,
    log: (Throwable) -> Unit,
): Flow<T> =
    flow {
        var got = false
        emitAll(
            onEach { got = true }.retryWhen { cause, _ ->
                log(cause)
                if (!got) emit(fallback)
                delay(RETRY_MS)
                true
            },
        )
    }

/** The glucose notification's inputs besides the hub state. */
data class NotificationInputs(
    val chip: Boolean,
    /** The notification's icon in the status bar ([SurfaceSettings.NotifIcon], for the choice in use). */
    val icon: NotificationIcon,
    val treatments: List<Treatment>,
    val config: GraphConfig,
    val sharing: SharingLine? = null,
    /** The stored days before the live window (the multi-day slots count them). */
    val stored: List<Reading> = emptyList(),
    /** The stored days before [stored] (up to 90): a metric set over more than 31 days counts them. */
    val older: List<GlucosePoint> = emptyList(),
    /** The value shows on the lock screen ([SurfaceSettings.LockScreen]). */
    val lockScreen: Boolean = true,
    /** The card in the range colour ([SurfaceSettings.Colorize]). */
    val colorize: Boolean = false,
    /** The root text is the status bar's choice: the card, never the chip. */
    val rootValue: Boolean = false,
    /** *Nothing* is the choice: while Android still shows the notification, it shows no glucose in the bar. */
    val off: Boolean = false,
    /** The lock-screen widget may take the notification's place on the lock screen ([SurfaceSettings.lockHide]). */
    val lockHide: Boolean = false,
    /** The pump hub's state (docs/54 G7): the card is a pump card; set by the service from the hub. */
    val pump: PumpState = PumpState.None,
    /** *What the text shows* in the chip (`pump.iobBeside`). */
    val shows: BarText = BarText.GLUCOSE,
    /** What the chip does beside other apps' Live Updates now (*Hide the chip*, #345). */
    val beside: ChipBeside = ChipBeside.ALONE,
) {
    /** Without what a source or the stores may have given wrong: the glucose and its alert alone. */
    fun valueOnly() = copy(treatments = emptyList(), stored = emptyList(), older = emptyList(), pump = PumpState.None)
}
