// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.minimed.ListenerAccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Locale
import app.mauri.sukrara.core.designsystem.R as DsR

/** The Omnipod 5 reader's setting (schema `pump.omnipod5`). */
object Omnipod5Settings {
    val On = SchemaSettings.bool("pump.omnipod5", default = false)

    /** The source's memory in memory only (tests, and the module's default). */
    fun inMemory(): StateStore<Omnipod5Memory> =
        object : StateStore<Omnipod5Memory> {
            private val flow = MutableStateFlow(Omnipod5Memory())
            override val data: Flow<Omnipod5Memory> = flow

            override suspend fun update(transform: (Omnipod5Memory) -> Omnipod5Memory) {
                flow.value = transform(flow.value)
            }
        }
}

class Omnipod5ViewModel(
    private val source: Omnipod5Source,
    /** Turns the reader on or off (`pump.omnipod5`). */
    private val turn: suspend (Boolean) -> Unit,
    private val access: ListenerAccess,
    private val context: Context,
    /** Someone else's glucose shows: this phone's own pump is read and never shown beside it (`PumpPerson`). */
    val someoneElses: Flow<Boolean>,
    private val now: () -> Instant,
) : ViewModel() {
    val view: StateFlow<Omnipod5View> = source.view

    fun actions() =
        Omnipod5Actions(
            turn = { on -> viewModelScope.launch { turn(on) } },
            openAccess = {
                val restricted = source.view.value.restricted
                runCatching { context.startActivity(if (restricted) access.appInfo() else access.page()) }
                    .recoverCatching { context.startActivity(access.list()) }
            },
            openOmnipod = { Omnipod5App.open(context)?.let { runCatching { context.startActivity(it) } } },
            refresh = source::refresh,
        )

    fun nowInstant() = now()
}

class Omnipod5Actions(
    val turn: (Boolean) -> Unit = {},
    /** Sukrara's notification access page (*Allow*, *Turn off*); App info first where Android blocks it. */
    val openAccess: () -> Unit = {},
    val openOmnipod: () -> Unit = {},
    /** The page came back: the access may have changed on Android's page. */
    val refresh: () -> Unit = {},
)

@Composable
fun Omnipod5Page(
    viewModel: Omnipod5ViewModel,
    modifier: Modifier = Modifier,
) {
    val view by viewModel.view.collectAsStateWithLifecycle()
    val someoneElses by viewModel.someoneElses.collectAsStateWithLifecycle(false)
    val actions = viewModel.actions()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { actions.refresh() }
    Omnipod5Content(view, viewModel.nowInstant(), actions, modifier, someoneElses)
}

/** The reader's state in this page's words. */
@Composable
fun omnipod5StatusText(
    v: Omnipod5View,
    now: Instant,
): String =
    when {
        v.installed == null -> {
            stringResource(R.string.in_op5_state_missing)
        }

        !v.access -> {
            stringResource(R.string.in_op5_state_access)
        }

        v.words == false -> {
            stringResource(R.string.in_op5_state_changed, v.installed)
        }

        !v.connected -> {
            stringResource(R.string.in_op5_state_connecting)
        }

        v.status == null -> {
            stringResource(R.string.in_op5_state_waiting)
        }

        else -> {
            val s = v.status
            val ago =
                if (now.epochSecond - s.t < 60) {
                    stringResource(DsR.string.ds_online_just_now)
                } else {
                    DateUtils.getRelativeTimeSpanString(s.t * 1000, now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS).toString()
                }
            val what =
                when {
                    s.noPod -> s.modeWord ?: stringResource(R.string.in_op5_no_pod)
                    s.iob != null -> stringResource(R.string.in_op5_mode_iob, s.modeWord.orEmpty(), units(s.iob))
                    else -> s.modeWord.orEmpty()
                }
            stringResource(R.string.in_op5_state_read, what, ago)
        }
    }

/** Active insulin as Omnipod 5 shows it: up to 2 decimals, the phone's separator. */
private fun units(u: Double): String =
    java.text.NumberFormat
        .getNumberInstance(Locale.getDefault())
        .apply { maximumFractionDigits = 2 }
        .format(u)

/**
 * Settings › Insulin pump › Omnipod 5 (docs/54 I4, #292): *Read Omnipod 5's notifications* (on: its pump on the card
 * with your own glucose, wherever it comes from; *Not on the card* says why while someone else's shows), and while on, what it read last (or why it can't: not installed, no access, a version
 * it can't read, waiting), the alarm showing, the notification access (allow, or turn off on Android's page), *Open
 * Omnipod 5*. The footer says it isn't confirmed with a real Omnipod 5 yet.
 */
@Composable
fun Omnipod5Content(
    view: Omnipod5View,
    now: Instant,
    actions: Omnipod5Actions,
    modifier: Modifier = Modifier,
    someoneElses: Boolean = false,
) = Column(modifier) {
    val reduced = LocalReducedMotion.current
    SettingsIntro(stringResource(R.string.in_op5_intro))
    SettingsGroup {
        MainSwitchRow(
            stringResource(R.string.in_op5_read),
            view.on,
            actions.turn,
            note = stringResource(if (view.on) R.string.in_op5_read_on else R.string.in_op5_read_off),
        )
    }
    if (view.on) {
        SettingsGroup {
            // why the card doesn't show it: the pump here is this phone's person's, the glucose another's
            if (someoneElses) {
                InfoRow(
                    stringResource(R.string.in_pump_withheld),
                    summary = stringResource(R.string.in_op5_withheld),
                    icon = DsR.drawable.ds_ic_warning,
                )
            }
            val text = omnipod5StatusText(view, now)
            // the state changes by itself as posts come: cross-fades, and TalkBack hears it once
            AnimatedContent(text, transitionSpec = { Motion.fadeThrough(reduced) }, label = "omnipod5-state") { t ->
                InfoRow(
                    stringResource(R.string.in_op5_state),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    summary = t,
                    icon = DsR.drawable.ds_ic_dia_pump,
                )
            }
            view.alarm?.let {
                InfoRow(stringResource(R.string.in_op5_alarm), summary = it, icon = DsR.drawable.ds_ic_warning)
            }
            NavigationRow(
                stringResource(R.string.in_op5_access),
                actions.openAccess,
                summary =
                    stringResource(
                        when {
                            view.access -> R.string.in_op5_access_on
                            view.restricted -> R.string.in_op5_access_restricted
                            else -> R.string.in_op5_access_off
                        },
                    ),
                icon = if (view.access) DsR.drawable.ds_ic_notifications else DsR.drawable.ds_ic_notifications_off,
                warning = !view.access,
            )
            if (view.installed != null) {
                NavigationRow(stringResource(R.string.in_op5_open), actions.openOmnipod, icon = DsR.drawable.ds_ic_open_in_new)
            }
        }
    }
    FooterText(stringResource(R.string.in_op5_footer))
}
