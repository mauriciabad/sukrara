// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.platform.Duration
import app.mauri.sukrara.core.platform.durationOfSeconds

/**
 * The notification channel's state (contracts/sources/minimed/health.json `channelStates`, docs/51 "States and exits"):
 * Sukrara can't read notifications ([AccessNeeded]); MiniMed Mobile isn't on the phone ([AppMissing]); it updated and
 * Sukrara's check of it failed ([AppChanged]); no status notification for [NOT_POSTING] ([NotPosting]); MiniMed reconnects
 * to the pump ([PumpOutOfRange]); two posts in a row Sukrara couldn't read ([NotRecognised]); the sensor warms up
 * ([WarmingUp]); updating, `---`, another message, one refusal ([NoReading]); a glucose ([Live]).
 */
enum class MiniMedChannelState(
    val id: String,
    /** What followers get (health.json `st`, contracts/sources/status.json). */
    val st: String,
) {
    AccessNeeded("accessNeeded", "notificationAccess"),
    AppMissing("appMissing", "pumpAppQuiet"),
    AppChanged("appChanged", "pumpAppChanged"),
    NotPosting("notPosting", "pumpAppQuiet"),
    PumpOutOfRange("pumpOutOfRange", "pumpOutOfRange"),
    NotRecognised("notRecognised", "pumpAppChanged"),
    WarmingUp("warmingUp", "warmingUp"),
    NoReading("noReading", "late"),
    Live("live", "live"),
    ;

    /** The problem [app.mauri.sukrara.core.model.SourceStatus.Interrupted] carries, null for none (live, warm-up, no reading). */
    val problem: SourceProblem?
        get() =
            when (this) {
                AccessNeeded -> SourceProblem.NotificationAccess
                AppMissing, NotPosting -> SourceProblem.PumpAppQuiet
                AppChanged, NotRecognised -> SourceProblem.PumpAppChanged
                PumpOutOfRange -> SourceProblem.PumpOutOfRange
                WarmingUp, NoReading, Live -> null
            }

    companion object {
        fun of(id: String?): MiniMedChannelState? = entries.firstOrNull { it.id == id }
    }
}

/**
 * The on-phone check of an installed MiniMed Mobile version (docs/49 SelfTest, docs/51 MiniMedSelfCheck): [Passed]; [Reduced] =
 * its resource names are gone, only the text path reads (no arrow picture, no states); [Failed] = Sukrara can't read it.
 * [Checking] = the check runs (a new version: nothing is trusted until it ends).
 */
enum class MiniMedCheck(
    val id: String,
) {
    Checking("checking"),
    Passed("passed"),
    Reduced("reduced"),
    Failed("failed"),
}

/**
 * What the phone knows of the notification channel (health.json `facts`): notification [access]; MiniMed [installed];
 * its version's [check]; the status notification [removed]; the newest post's age ([lastPostAge], null = none since the
 * listener connected), its state ([lastPost]) and message kind; how many posts in a row Sukrara couldn't read.
 */
data class MiniMedFacts(
    val access: Boolean,
    val installed: Boolean,
    val check: MiniMedCheck,
    val removed: Boolean,
    val lastPostAge: Duration?,
    val lastPost: MiniMedState?,
    val refusedInARow: Int,
    val messageKind: MiniMedMessageKind? = null,
)

/** Which channel speaks for the source (health.json `combine` `path`), like a link's path. */
enum class MiniMedPath { Notification, CareLink, None }

/**
 * MiniMed's state with its channels combined (health.json `combine`): [path] = the channel that speaks; the source's state
 * is the notification's ([notification]) or CareLink's ([careLink]); [quiet] = the other channel's problem, shown as a line
 * (the notification's state or CareLink's); [st] what followers get.
 */
data class MiniMedHealth(
    val path: MiniMedPath,
    val notification: MiniMedChannelState?,
    val careLink: OnlineHealth?,
    val quietNotification: MiniMedChannelState? = null,
    val quietCareLink: OnlineHealth? = null,
) {
    val st: String get() = notification?.st ?: careLink?.let(::careLinkSt) ?: "connecting"

    companion object {
        /** No status notification for this long: MiniMed isn't posting (health.json `notPosting_s`). */
        val NOT_POSTING: Duration = durationOfSeconds(360)

        /**
         * The same after its warm-up message (health.json `warmUpNotPosting_s`): no reading makes MiniMed post again, so the
         * message counts while its notification is up, for as long as *No data* is quiet for it (`SensorWindow.said`, #344).
         */
        val WARM_UP_NOT_POSTING: Duration = durationOfSeconds(SensorTiming.SAID_WARMUP_MIN * 60L + SensorTiming.WARMUP_GRACE_S)

        /** CareLink's states that bring readings (health.json `FLOWING`). */
        private val FLOWING = setOf(OnlineHealth.Live, OnlineHealth.Late, OnlineHealth.WarmingUp)

        /** The notification channel's state from what the phone knows (health.json `notification`), first match. */
        fun channel(f: MiniMedFacts): MiniMedChannelState {
            val age = f.lastPostAge
            val warmUp = f.lastPost == MiniMedState.Message && f.messageKind == MiniMedMessageKind.WarmUp
            return when {
                !f.access -> MiniMedChannelState.AccessNeeded
                !f.installed -> MiniMedChannelState.AppMissing
                f.check == MiniMedCheck.Failed -> MiniMedChannelState.AppChanged
                f.removed || age == null || age > (if (warmUp) WARM_UP_NOT_POSTING else NOT_POSTING) -> MiniMedChannelState.NotPosting
                f.lastPost == MiniMedState.Reconnecting -> MiniMedChannelState.PumpOutOfRange
                f.refusedInARow >= 2 -> MiniMedChannelState.NotRecognised
                warmUp -> MiniMedChannelState.WarmingUp
                f.lastPost == null || !f.lastPost.glucose -> MiniMedChannelState.NoReading
                else -> MiniMedChannelState.Live
            }
        }

        /**
         * Both channels → the source (health.json `combine`): [n] the notification's state (null: not in use, someone
         * else's glucose), [c] CareLink's (null: not signed in).
         */
        fun combine(
            n: MiniMedChannelState?,
            c: OnlineHealth?,
        ): MiniMedHealth =
            when {
                n == MiniMedChannelState.Live -> {
                    MiniMedHealth(
                        MiniMedPath.Notification,
                        n,
                        null,
                        quietCareLink = c?.takeIf { it !in FLOWING && it != OnlineHealth.Connecting },
                    )
                }

                c in FLOWING -> {
                    MiniMedHealth(MiniMedPath.CareLink, null, c, quietNotification = n)
                }

                n != null -> {
                    MiniMedHealth(MiniMedPath.None, n, null, quietCareLink = c?.takeIf { it != OnlineHealth.Connecting })
                }

                else -> {
                    MiniMedHealth(MiniMedPath.None, null, c ?: OnlineHealth.Connecting)
                }
            }

        /** CareLink's state as status.json says it (health.json `st`). */
        fun careLinkSt(h: OnlineHealth): String =
            when (h) {
                OnlineHealth.Connecting -> "connecting"
                OnlineHealth.Live -> "live"
                OnlineHealth.Late -> "late"
                OnlineHealth.NoNewReadings -> "noNewReadings"
                OnlineHealth.Offline -> "offline"
                OnlineHealth.Unreachable -> "unreachable"
                OnlineHealth.SignedOut -> "signedOut"
                OnlineHealth.RateLimited -> "rateLimited"
                OnlineHealth.ActionNeeded -> "actionNeeded"
                OnlineHealth.NotShared -> "notShared"
                OnlineHealth.Stopped -> "stopped"
                OnlineHealth.WarmingUp -> "warmingUp"
                OnlineHealth.Maintenance -> "maintenance"
            }
    }
}
