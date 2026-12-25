// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.flow.FlowMap
import app.mauri.sukrara.core.model.flow.FlowNow
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.pump.PumpLink
import app.mauri.sukrara.core.model.pump.PumpPicture
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.agoText
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.LookImage
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.source.SourceIcon
import app.mauri.sukrara.designsystem.source.WhosePumpAsk
import app.mauri.sukrara.designsystem.source.flow.FlowClinicActions
import app.mauri.sukrara.designsystem.source.flow.FlowRow
import app.mauri.sukrara.designsystem.source.labelRes
import app.mauri.sukrara.designsystem.source.nameRes
import app.mauri.sukrara.designsystem.source.onlineHealthText
import app.mauri.sukrara.designsystem.source.service
import app.mauri.sukrara.designsystem.source.sourceSummary
import app.mauri.sukrara.designsystem.source.titleRes
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.StateStrip
import app.mauri.sukrara.feature.settings.pump.PumpBrands
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.search.SectionIcon
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.drawable
import app.mauri.sukrara.graph.picture
import java.time.Duration
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * What Settings › Source shows (docs/44 "Settings"): the glucose and the pump as they arrive ([now]), whether the person
 * answered ([answered]: an install updated from before the question runs on what it was set up to read until they do).
 */
data class SourcePageState(
    val now: SourceNow,
    val answered: Boolean = true,
    /** What this phone holds for sources not in use ([AlsoSaved]), each with its removal. */
    val saved: AlsoSaved = AlsoSaved(),
    /** A follow this phone left whose wearer isn't told yet (their name, "" = unknown; null = none: PROTOCOL-v2 "Leave"). */
    val untold: String? = null,
    /** A follow asked for beside the source in use, which goes on until they allow it (#392); null = none. */
    val asked: AskedToFollow? = null,
    /** Your MiniMed read from CareLink alone. */
    val careLinkOnly: Boolean = false,
    /** A pump just taken off (*No pump*), while its *Undo* shows. */
    val removed: PumpSystem? = null,
)

/**
 * Whom this phone asked to follow ([name], "" = unknown) and how it stands ([answer]); [reads] = the source in use still has
 * something to read.
 */
data class AskedToFollow(
    val name: String,
    val answer: Link.Answer,
    val reads: Boolean = true,
) {
    /** What goes on here meanwhile (the source's name in it): never a source and its alerts where nothing is read. */
    @get:StringRes
    val goesOn: Int
        get() =
            when (answer.request) {
                Link.Request.Waits, Link.Request.Compares -> {
                    if (reads) R.string.st_source_asked_goes_on else R.string.st_source_asked_nothing_until
                }

                Link.Request.Offered -> {
                    if (reads) R.string.st_source_asked_until_follow else R.string.st_source_asked_nothing_follow
                }

                Link.Request.Told, Link.Request.Gone -> {
                    if (reads) R.string.st_source_asked_stays else R.string.st_source_asked_nothing
                }
            }
}

/**
 * What this phone keeps for a source it doesn't read now (docs/44 Appendix G finding 12): the LibreLinkUp account (its
 * email), the Dexcom account (its name) and the Nightscout site (its address, with its token). Null = nothing kept.
 */
data class AlsoSaved(
    val libreLinkUp: String? = null,
    val dexcomShare: String? = null,
    val nightscout: String? = null,
    /** Sukrara's notification access, still on while MiniMed isn't the source (it reads nothing then: docs/51). */
    val notificationAccess: Boolean = false,
    /** The MiniMed source's CareLink sign-in (its username), kept while MiniMed isn't the source. */
    val careLink: String? = null,
) {
    val empty: Boolean get() = libreLinkUp == null && dexcomShare == null && nightscout == null && !notificationAccess && careLink == null
}

/** Where Settings › Source leads: setup's two questions in place, and the pages beside it. */
class SourceActions(
    /** *Whose glucose*: setup's person step, then its source step (Back = unchanged). */
    val changePerson: () -> Unit = {},
    /** *Choose source* and *Choose pump*: setup's own lists, as pages (Back = unchanged). */
    val changeSource: () -> Unit = {},
    val changePump: () -> Unit = {},
    /** The service that brings the glucose: its page (the sensor's, the site's, the account's, the follow's). */
    val openSource: () -> Unit = {},
    /** The request beside the source in use: *Follow someone*, where it waits or takes a new link. */
    val openRequest: () -> Unit = {},
    /** *Follow* on one that they allowed: where it asks about the history here. */
    val followAllowed: () -> Unit = {},
    /** *Cancel request*, or *Close* on one that ended: the source stays as it is. */
    val cancelRequest: () -> Unit = {},
    /** The pump's own page. */
    val openPump: (PumpSystem) -> Unit = {},
    /** Settings › Insulin pump. */
    val openInsulinPump: () -> Unit = {},
    /** *Is this Lucía's pump?* answered. */
    val answerPump: (pump: String, same: Boolean) -> Unit = { _, _ -> },
    /** The map's clinic, when it may be set up: which one, and *Don't suggest it*. */
    val clinic: FlowClinicActions? = null,
    val undoRemoved: () -> Unit = {},
    val removedGone: () -> Unit = {},
    val openSensor: () -> Unit = {},
    val openImport: () -> Unit = {},
    /** *Sign out of LibreLinkUp* (another source in use): the account is forgotten, nothing reconnects. */
    val signOutLibreLinkUp: () -> Unit = {},
    /** *Sign out of Dexcom Share* (another source in use), the same. */
    val signOutDexcomShare: () -> Unit = {},
    /** *Forget Nightscout site* (another source in use): the address and its token are forgotten. */
    val forgetNightscout: () -> Unit = {},
    /** Sukrara's notification access page, where the person turns it off (MiniMed's channel, not in use). */
    val openNotificationAccess: () -> Unit = {},
    /** *Sign out of CareLink* (another source in use): the session ends at CareLink and the sign-in is forgotten. */
    val signOutCareLink: () -> Unit = {},
)

/**
 * Settings › Source (docs/44 "The model"): *Whose glucose*, then the sensor and the pump as one thing: the map of how they
 * reach Sukrara and a row per service with what it brings and its age, each opening that service's page; *Choose pump* and
 * *Choose source* (setup's own lists: Back changes nothing); what this phone keeps for a source not in use; *See also*.
 * An unanswered install says Sukrara asks once more, with *Answer*. A pump that can't say whose it is asks here once too.
 */
@Composable
fun SourcePageContent(
    state: SourcePageState,
    now: Instant,
    actions: SourceActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val n = state.now
    val spec = n.spec
    // the follow this phone left hasn't reached the wearer yet (offline): it goes by itself once online (the Mac's words)
    state.untold?.let { wearer ->
        StateStrip(
            DsR.drawable.ds_ic_schedule,
            if (wearer.isEmpty()) stringResource(R.string.st_source_untold_unnamed) else stringResource(R.string.st_source_untold, wearer),
            emptyList(),
        )
    }
    state.asked?.let { AskedStrip(it, spec, actions) }
    if (!state.answered && spec != null) {
        StateStrip(
            DsR.drawable.ds_ic_info,
            stringResource(R.string.st_source_ask),
            listOf(stringResource(R.string.st_source_answer) to actions.changePerson),
        )
    }
    SettingsGroup {
        val whose =
            spec?.let { s ->
                val label = stringResource(s.person.labelRes())
                if (s.person == Person.Theirs && !n.name.isNullOrBlank()) "$label · ${n.name}" else label
            }
        NavigationRow(
            stringResource(R.string.st_source_whose),
            actions.changePerson,
            summary = whose ?: stringResource(R.string.st_source_not_chosen),
            icon = if (spec?.person == Person.Theirs) DsR.drawable.ds_ic_group else DsR.drawable.ds_ic_person,
        )
    }
    SettingsGroup(title = stringResource(R.string.st_source_together)) {
        val state1 = n.flow(now.epochSecond)
        FlowRow(remember(state1) { FlowMap.of(state1) }, clinic = actions.clinic)
        if (spec != null) GlucoseRow(n, spec, now, state.careLinkOnly, actions.openSource)
        n.pump?.takeIf { !n.together && it != PumpSystem.Sukrara }?.let { PumpRow(n, it, now) { actions.openPump(it) } }
    }
    Choosers(n, actions)
    AlsoSavedGroup(state.saved, actions)
    Links(n, actions)
    n.whose?.let { WhosePumpAsk(it, actions.answerPump) }
}

/** *14 min*, *1 h 30 min*, in the app's one way. */
@Composable
private fun minutesText(min: Long): String = Durations.text(min, CardWords.of(LocalResources.current).durations)

/** *2 min ago*, *just now*, as the rows of this page write an age. */
@Composable
internal fun age(
    at: Instant,
    now: Instant,
): String {
    val min = Duration.between(at, now).toMinutes()
    return when {
        min < 1 -> stringResource(DsR.string.ds_online_just_now)
        min < MIN_PER_H -> stringResource(R.string.st_source_ago, minutesText(min))
        else -> agoText(at, now)
    }
}

/** The service that brings the glucose (and the pump, when they come together): what it brings and its age, or what stopped. */
@Composable
private fun GlucoseRow(
    n: SourceNow,
    spec: SourceSpec,
    now: Instant,
    careLinkOnly: Boolean,
    open: () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val both = n.together && n.pumpAt != null
    val what = stringResource(if (both) R.string.st_source_both else R.string.st_source_glucose)
    val latest = n.latest
    val trouble = n.trouble
    val stopped = trouble != null || n.glucoseNow == FlowNow.Broken
    val minutes = latest?.let { Duration.between(it, now).toMinutes().toInt() } ?: 0
    val text =
        when {
            n.signedOut -> {
                stringResource(
                    if (spec.kind ==
                        SourceKind.Nightscout
                    ) {
                        R.string.st_source_not_connected
                    } else {
                        R.string.st_source_not_signed_in
                    },
                )
            }

            trouble != null -> {
                onlineHealthText(
                    trouble,
                    latest,
                    now,
                    stringResource(spec.titleRes(careLinkOnly)),
                    spec.kind,
                    until = (n.status as? SourceStatus.Interrupted)?.until?.let { ClockText.time(it.epochSecond) },
                )
            }

            latest == null -> {
                stringResource(R.string.st_source_none_yet)
            }

            stopped && n.miniMed == MiniMedChannelState.PumpOutOfRange -> {
                stringResource(
                    R.string.st_source_pump_far,
                    minutesText(minutes.toLong()),
                )
            }

            stopped && n.together -> {
                stringResource(R.string.st_source_both_stopped, age(latest, now))
            }

            stopped -> {
                stringResource(R.string.st_source_glucose_stopped, age(latest, now))
            }

            else -> {
                stringResource(R.string.st_source_brings, what, age(latest, now))
            }
        }
    val title = glucoseName(n, spec, careLinkOnly)
    // the line changes by itself as readings come and minutes pass: it cross-fades; no live region (TalkBack would speak
    // every minute while the page is open), the row reads it when focused
    AnimatedContent(text to stopped, transitionSpec = { Motion.fadeThrough(reduced) }, label = "source-glucose") { (t, warn) ->
        NavigationRow(
            title,
            open,
            summary = t,
            leading = {
                val look = n.sensorLook
                when {
                    spec.kind == SourceKind.Sensor && look != null -> LookImage(look.drawable, 36.dp)

                    // the row is named after the pump; someone else's is CareLink's
                    spec.kind == SourceKind.MiniMed && spec.person == Person.Yours -> LookImage(PumpPicture.Minimed.drawable, 36.dp)

                    else -> SourceIcon(spec, careLinkOnly = careLinkOnly)
                }
            },
            warning = warn,
        )
    }
}

/** What brings the glucose, by the name of its row: the sensor, the app, the account, the pump or the other Sukrara. */
@Composable
private fun glucoseName(
    n: SourceNow,
    spec: SourceSpec,
    careLinkOnly: Boolean,
): String =
    when (spec.kind) {
        SourceKind.Sensor -> n.sensorName ?: stringResource(R.string.st_sensor)
        SourceKind.PhoneApp -> Service.Juggluco.name
        SourceKind.MiniMed -> stringResource(if (spec.person == Person.Yours) DsR.string.ds_pump_minimed else DsR.string.ds_source_carelink)
        SourceKind.Sukrara -> theirSukrara(n, spec)
        else -> stringResource(spec.titleRes(careLinkOnly))
    }

/**
 * The first page's *Source*: "MiniMed 780G", "Dexcom G7 / ONE+ · Omnipod 5" (a pump with a way of its own that is on the
 * card), "Ana · LibreLinkUp"; null = nothing chosen yet.
 */
@Composable
internal fun sourceNames(n: SourceNow): String? {
    val spec = n.spec ?: return null
    if (spec.person == Person.Theirs) return sourceSummary(spec, n.name)
    val pump = n.pump?.takeIf { !n.together && n.held == null && !it.unread }
    return listOfNotNull(glucoseName(n, spec, careLinkOnly = false), pump?.let { stringResource(it.nameRes) }).joinToString(" · ")
}

/** *Ana's Sukrara*, else *Sukrara on your other phone* / *Their Sukrara*. */
@Composable
private fun theirSukrara(
    n: SourceNow,
    spec: SourceSpec,
): String =
    n.name?.takeIf { it.isNotBlank() && spec.person == Person.Theirs }?.let { stringResource(DsR.string.ds_flow_named_sukrara, it) }
        ?: stringResource(spec.titleRes())

/** The pump with a way of its own: its age, what keeps it off the card (never red: nothing is broken), or what stopped. */
@Composable
private fun PumpRow(
    n: SourceNow,
    pump: PumpSystem,
    now: Instant,
    open: () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val held = n.held
    val (text, warn) = pumpText(n, pump, now)
    val dim = if (held != null || pump.unread) Modifier.alpha(OFF_CARD) else Modifier
    AnimatedContent(text to warn, transitionSpec = { Motion.fadeThrough(reduced) }, label = "source-pump") { (t, w) ->
        NavigationRow(
            stringResource(pump.nameRes),
            open,
            summary = t,
            // its drawing; an app's or a site's own icon (AAPS, Nightscout)
            leading =
                pump.picture?.let { p -> { LookImage(p.drawable, 36.dp, dim) } }
                    ?: pump.service?.let { s -> { ServiceIcon(s, dim) } },
            warning = w,
        )
    }
}

/** What [pump]'s row says: its age, why it isn't on the card, or what stopped (true = something to fix). */
@Composable
private fun pumpText(
    n: SourceNow,
    pump: PumpSystem,
    now: Instant,
): Pair<String, Boolean> {
    val held = n.held
    val at = n.pumpAt?.let(Instant::ofEpochSecond)
    return when {
        held != null -> {
            stringResource(heldRes(held)) to false
        }

        pump == PumpSystem.Other -> {
            stringResource(R.string.st_source_pump_unread) to false
        }

        pump.unread -> {
            stringResource(R.string.st_source_pump_past) to false
        }

        n.pumpBlocked -> {
            stringResource(R.string.st_source_pump_access) to true
        }

        at == null -> {
            stringResource(R.string.st_source_pump_waiting) to false
        }

        n.pumpLink(now.epochSecond) == PumpLink.Fresh -> {
            stringResource(R.string.st_source_brings, stringResource(R.string.st_source_pump), age(at, now)) to
                false
        }

        else -> {
            stringResource(R.string.st_source_pump_stopped, age(at, now)) to true
        }
    }
}

/** The pump in use in one line, for Settings › Insulin pump: its name, then what [pumpText] says. */
@Composable
fun pumpLine(
    n: SourceNow,
    now: Instant,
): String? = n.pump?.let { stringResource(R.string.st_source_brings, stringResource(it.nameRes), pumpText(n, it, now).first) }

/** Why a pump isn't on the card, in a row. */
fun heldRes(held: PumpHeld): Int =
    when (held) {
        PumpHeld.NotSaid -> R.string.st_source_held_not_said
        PumpHeld.SomeoneElses -> R.string.st_source_held_else
        PumpHeld.GlucoseElse -> R.string.st_source_held_glucose
        PumpHeld.OwnGlucose -> R.string.st_source_held_own
    }

/** *Choose pump*, first (it decides how the glucose can arrive), and *Choose source*. */
@Composable
private fun Choosers(
    n: SourceNow,
    actions: SourceActions,
) = SettingsGroup {
    val theirs = n.spec?.person == Person.Theirs
    val name = n.name?.takeIf { it.isNotBlank() && theirs }
    val pump = n.pump
    val comes = theirs && n.together && n.pumpAt != null
    NavigationRow(
        stringResource(DsR.string.ds_choose_pump),
        actions.changePump,
        summary =
            stringResource(
                when {
                    theirs -> R.string.st_source_choose_pump_theirs
                    pump == null -> R.string.st_source_choose_pump_none
                    n.together -> R.string.st_source_choose_pump_together
                    else -> R.string.st_source_choose_pump_other
                },
            ),
        icon = DsR.drawable.ds_ic_dia_pump,
        greyed =
            if (comes) {
                Greyed(
                    name?.let { stringResource(R.string.st_source_pump_comes, it) } ?: stringResource(R.string.st_source_pump_comes_theirs),
                )
            } else {
                null
            },
        trailing = if (pump == null && !theirs) ({ PumpBrands() }) else null,
    )
    NavigationRow(
        stringResource(DsR.string.ds_choose_source),
        actions.changeSource,
        summary =
            when {
                n.spec == null -> {
                    stringResource(R.string.st_source_choose_any)
                }

                theirs -> {
                    name?.let { stringResource(R.string.st_source_choose_theirs, it) }
                        ?: stringResource(R.string.st_source_choose_theirs_unnamed)
                }

                n.together && pump == PumpSystem.Nightscout -> {
                    stringResource(R.string.st_source_choose_site)
                }

                n.together -> {
                    stringResource(R.string.st_source_choose_pumps)
                }

                pump == PumpSystem.Omnipod5 -> {
                    stringResource(R.string.st_source_choose_with_your, stringResource(pump.nameRes))
                }

                pump == PumpSystem.Aaps -> {
                    stringResource(R.string.st_source_choose_with, stringResource(pump.nameRes))
                }

                else -> {
                    stringResource(R.string.st_source_choose_other)
                }
            },
        icon = DsR.drawable.ds_ic_input,
    )
}

@Composable
private fun Links(
    n: SourceNow,
    actions: SourceActions,
) {
    val theirs = n.spec?.person == Person.Theirs
    val name = n.name?.takeIf { it.isNotBlank() && theirs }
    SettingsGroup(title = stringResource(R.string.st_see_also)) {
        NavigationRow(
            stringResource(R.string.st_pump_title),
            actions.openInsulinPump,
            summary = stringResource(R.string.st_source_see_pump),
            leading = { SectionIcon(Section.Pump) },
        )
        NavigationRow(
            stringResource(R.string.st_sensor),
            actions.openSensor,
            summary =
                when {
                    name != null -> {
                        stringResource(R.string.st_source_see_sensor_named, name)
                    }

                    // LibreView takes a Libre read here or by Juggluco alone
                    n.libreView -> {
                        stringResource(
                            R.string.st_sensor_summary,
                        )
                    }

                    else -> {
                        stringResource(R.string.st_sensor_summary_other)
                    }
                },
            leading = { SectionIcon(Section.Sensor) },
        )
        NavigationRow(
            stringResource(R.string.st_source_import),
            actions.openImport,
            summary = stringResource(R.string.st_source_import_summary),
            leading = { SectionIcon(Section.ImportHistory) },
            greyed = greyedUnless(!theirs, stringResource(DsR.string.ds_only_your_glucose)),
        )
    }
}

/** An icon of a pump that isn't on the card: it never looks in use. */
private const val OFF_CARD = 0.5f
private const val MIN_PER_H = 60

/**
 * *Also saved on this phone* (Appendix G finding 12): the accounts this phone keeps for sources it doesn't read now,
 * each removable without reconnecting it (a confirmation says what goes and what stays); hidden when there are none.
 */
@Composable
private fun AlsoSavedGroup(
    saved: AlsoSaved,
    actions: SourceActions,
) {
    if (saved.empty) return
    SettingsGroup(title = stringResource(R.string.st_source_saved_title)) {
        saved.libreLinkUp?.let { email ->
            DangerRow(
                stringResource(R.string.st_source_saved_llu),
                stringResource(R.string.st_source_saved_llu_title),
                stringResource(R.string.st_source_saved_llu_text),
                stringResource(R.string.st_source_saved_llu_action),
                actions.signOutLibreLinkUp,
                summary = email,
                icon = DsR.drawable.ds_ic_logout,
            )
        }
        saved.dexcomShare?.let { name ->
            DangerRow(
                stringResource(R.string.st_source_saved_dexcom),
                stringResource(R.string.st_source_saved_dexcom_title),
                stringResource(R.string.st_source_saved_dexcom_text),
                stringResource(R.string.st_source_saved_dexcom_action),
                actions.signOutDexcomShare,
                summary = name,
                icon = DsR.drawable.ds_ic_logout,
            )
        }
        saved.careLink?.let { username ->
            DangerRow(
                stringResource(R.string.st_source_saved_carelink),
                stringResource(R.string.st_source_saved_carelink_title),
                stringResource(R.string.st_source_saved_carelink_text),
                stringResource(R.string.st_source_saved_carelink_action),
                actions.signOutCareLink,
                summary = username,
                icon = DsR.drawable.ds_ic_logout,
            )
        }
        if (saved.notificationAccess) {
            NavigationRow(
                stringResource(R.string.st_source_saved_access),
                actions.openNotificationAccess,
                summary = stringResource(R.string.st_source_saved_access_summary),
                icon = DsR.drawable.ds_ic_notifications,
                onClickLabel = stringResource(R.string.st_source_saved_access_action),
            )
        }
        saved.nightscout?.let { site ->
            DangerRow(
                stringResource(R.string.st_source_saved_ns),
                stringResource(R.string.st_source_saved_ns_title),
                stringResource(R.string.st_source_saved_ns_text),
                stringResource(R.string.st_source_saved_ns_action),
                actions.forgetNightscout,
                summary = site,
                icon = DsR.drawable.ds_ic_link_off,
            )
        }
    }
}

/** The request beside the source in use: how it stands, that the source goes on, and the ways on and out. */
@Composable
private fun AskedStrip(
    asked: AskedToFollow,
    spec: SourceSpec?,
    actions: SourceActions,
) {
    val name = asked.name.ifEmpty { stringResource(R.string.st_source_asked_someone) }
    val source = spec?.let { stringResource(it.titleRes()) }.orEmpty()
    val answer =
        when (asked.answer) {
            Link.Answer.None, Link.Answer.Cancelled -> R.string.st_source_asked
            Link.Answer.Compare -> R.string.st_source_asked_compare
            Link.Answer.Allowed -> R.string.st_source_asked_allowed
            Link.Answer.Declined -> R.string.st_source_asked_declined
            Link.Answer.InviteUsed -> R.string.st_source_asked_used
            Link.Answer.Expired -> R.string.st_source_asked_expired
            Link.Answer.Removed -> R.string.st_source_asked_removed
        }
    val said = stringResource(answer, name).let { if (asked.name.isEmpty()) it.replaceFirstChar(Char::uppercase) else it }
    val request = asked.answer.request
    val (go, out) =
        when (request) {
            Link.Request.Waits -> R.string.st_source_asked_see to R.string.st_source_asked_cancel

            Link.Request.Compares -> R.string.st_source_asked_code to R.string.st_source_asked_cancel

            // *Not now* is to leave it here: it asks for nothing, and the source goes on
            Link.Request.Offered -> R.string.st_source_asked_follow to R.string.st_source_asked_cancel

            Link.Request.Told, Link.Request.Gone -> R.string.st_source_asked_again to R.string.st_source_asked_close
        }
    StateStrip(
        when (request) {
            Link.Request.Waits, Link.Request.Compares -> DsR.drawable.ds_ic_schedule
            Link.Request.Offered -> DsR.drawable.ds_ic_check_circle
            Link.Request.Told, Link.Request.Gone -> DsR.drawable.ds_ic_info
        },
        said + " " + stringResource(asked.goesOn, source),
        listOf(
            stringResource(go) to if (request == Link.Request.Offered) actions.followAllowed else actions.openRequest,
            stringResource(out) to actions.cancelRequest,
        ),
    )
}
