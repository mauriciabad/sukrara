// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind
import app.mauri.sukrara.core.model.minimed.RestrictedPhase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

/**
 * MiniMed's notification channel as setup's *Read MiniMed Mobile* sees it (docs/51): Sukrara's notification [access]
 * (and Android's restricted settings on it, [restriction]), MiniMed Mobile installed ([version]), its version's
 * [check] (running: [checking] done of total; [passed] of [total] once done), Developer options, the channel's state,
 * the newest reading, and the unit MiniMed shows against Sukrara's ([unitAsked]: the question answered).
 */
data class MiniMedSetup(
    val access: Boolean = false,
    val restriction: AccessRestriction = AccessRestriction.None,
    val installed: Boolean = false,
    val version: String? = null,
    val check: MiniMedCheck? = null,
    val checking: Pair<Int, Int>? = null,
    val passed: Int = 0,
    val total: Int = 0,
    val devOptions: Boolean = false,
    val channel: MiniMedChannelState = MiniMedChannelState.NotPosting,
    val newest: Instant? = null,
    val lastPost: Instant? = null,
    val since: Instant? = null,
    val message: String? = null,
    val messageKind: MiniMedMessageKind? = null,
    /** The language MiniMed shows [message] in (TalkBack reads it so). */
    val messageLang: String? = null,
    val unit: GlucoseUnit? = null,
    val sukraraUnit: GlucoseUnit = GlucoseUnit.MGDL,
    val unitAsked: Boolean = false,
    /** CareLink is signed in and reads someone (a care partner's pick made): the source can read through it. */
    val careLinkConnected: Boolean = false,
    /** CareLink is the person's own login, signed in: their last 90 days come back from it by themselves (#299). */
    val careLinkHistory: Boolean = false,
    /**
     * Your MiniMed is read from CareLink alone (*MiniMed CareLink*, schema `source.careLinkOnly`): the person's pick in
     * the picker, not what is installed.
     */
    val careLinkOnly: Boolean = false,
) {
    /** The version can be read: its check passed (or passed reduced, the text only). */
    val trusted: Boolean get() = check == MiniMedCheck.Passed || check == MiniMedCheck.Reduced
}

/**
 * The steps past Android's restricted settings to notification access (docs/51 "Restricted settings", #216), in place
 * of the checklist's access line: [tried] Android refused once (*App was denied access*: only then App info's ⋮ has the
 * way past it), [allowed] *Allow restricted settings* done, [access] on. Each step's button shows while it is the one to
 * do ([tryAllow], [appInfo], [allow]).
 */
data class RestrictedSteps(
    val tried: Boolean,
    val allowed: Boolean,
    val access: Boolean,
) {
    val tryAllow: Boolean get() = !tried

    val appInfo: Boolean get() = tried && !allowed

    val allow: Boolean get() = allowed && !access

    companion object {
        /**
         * The steps for [restriction] at [phase], or null for the plain access line: not restricted, already on, or (an
         * installer that may be restricted) not known to be until a return without access. [shown]: the steps were on this
         * screen already (they stay to the end, ticking).
         */
        fun of(
            restriction: AccessRestriction,
            phase: RestrictedPhase,
            access: Boolean,
            shown: Boolean,
        ): RestrictedSteps? {
            val restricted =
                restriction == AccessRestriction.Restricted ||
                    (restriction == AccessRestriction.Unsure && phase != RestrictedPhase.Start)
            if (!shown && (access || !restricted)) return null
            return RestrictedSteps(
                tried = access || phase != RestrictedPhase.Start,
                allowed = access || phase == RestrictedPhase.Allowed,
                access = access,
            )
        }
    }
}

/**
 * Where setup shows CareLink's sign-in (`:integrations`' rows, joined by the app): [Paired] = under MiniMed Mobile's
 * checklist, the same setup (your glucose: the notification's second channel, its lanes and the sign-in); [Only] =
 * CareLink is the way (someone else's glucose, or MiniMed Mobile isn't on this phone).
 */
enum class CareLinkPlace { Paired, Only }

/** A screen *Read MiniMed Mobile* opens. */
enum class MiniMedScreen {
    /** Sukrara's notification access (*Allow*, *Turn off*). */
    Access,

    /** Sukrara's App info (*⋮ › Allow restricted settings*, there once Android refused the access). */
    AppInfo,

    /** Developer options (*Turn off*). */
    DevOptions,

    /** MiniMed Mobile itself. */
    MiniMed,

    /** MiniMed Mobile's notification settings. */
    Notifications,

    /** *Send report*: the versions and the failed checks, never a reading. */
    Report,

    /** *Check for updates*: Sukrara's own (the GitHub version's About, or its store page). */
    Update,
}

/** Setup's way to the MiniMed source (`:integrations`' MiniMedSource, joined in `:app`). */
interface MiniMedSetupPort {
    val state: Flow<MiniMedSetup>

    /** Keeps the listener bound while the step is shown (MiniMed isn't the source yet). */
    fun hold(): AutoCloseable

    /** Look again (the step resumed: access may have changed); checks MiniMed's version when it hasn't been. */
    fun refresh()

    /** *Check again*. */
    fun checkAgain()

    fun open(screen: MiniMedScreen)

    /** *Switch* (true: Sukrara shows MiniMed's unit) or *Keep*: asked once. */
    suspend fun answerUnit(switch: Boolean)

    /** Stores which MiniMed row was picked: CareLink alone ([on]) or MiniMed Mobile with CareLink. */
    suspend fun setCareLinkOnly(on: Boolean)

    companion object {
        /** No MiniMed source in this build or test. */
        val None =
            object : MiniMedSetupPort {
                override val state: Flow<MiniMedSetup> = flowOf(MiniMedSetup())

                override fun hold() = AutoCloseable {}

                override fun refresh() = Unit

                override fun checkAgain() = Unit

                override fun open(screen: MiniMedScreen) = Unit

                override suspend fun answerUnit(switch: Boolean) = Unit

                override suspend fun setCareLinkOnly(on: Boolean) = Unit
            }
    }
}
