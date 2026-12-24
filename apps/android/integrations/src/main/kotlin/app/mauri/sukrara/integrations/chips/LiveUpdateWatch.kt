// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.chips

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import app.mauri.sukrara.core.data.settings.ChipHide
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.LiveUpdateApp
import app.mauri.sukrara.core.model.LiveUpdatesNow
import app.mauri.sukrara.core.model.LiveUpdatesPort
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.integrations.minimed.ListenerAccess
import app.mauri.sukrara.integrations.minimed.ListenerKeeper
import app.mauri.sukrara.integrations.minimed.MiniMedFeed
import app.mauri.sukrara.integrations.omnipod.Omnipod5Feed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

/**
 * The hand-off from the notification listener (`MiniMedListener`) to *Hide the chip* (#345, #281): which apps show a Live
 * Update or a call now. Only a notification's flags, style and package are looked at, never what it says, and only while
 * [wanted] (the option is on and the chip is in use; null until the app knows). The listener writes it on the main thread
 * only, so a list of what shows never lands after the end of one that is in it.
 */
object LiveUpdatesFeed {
    val wanted = MutableStateFlow<Boolean?>(null)

    private val shown = MutableStateFlow<Map<String, String>>(emptyMap())

    /** The Live Updates showing: the notification's key → its app's package. */
    val live: StateFlow<Map<String, String>> = shown.asStateFlow()

    /** Everything on the phone as the listener found it ([own] = Sukrara's package, never counted). */
    fun showing(
        all: List<StatusBarNotification>,
        own: String,
    ) {
        shown.value = if (wanted.value == true) all.filter { counts(it, own) }.associate { it.key to it.packageName } else emptyMap()
    }

    fun posted(
        sbn: StatusBarNotification,
        own: String,
    ) {
        if (wanted.value != true) return
        // an app may take its Live Update back to a plain notification: the same key, no chip any more
        shown.update { if (counts(sbn, own)) it + (sbn.key to sbn.packageName) else it - sbn.key }
    }

    fun removed(key: String) = shown.update { it - key }

    private fun counts(
        sbn: StatusBarNotification,
        own: String,
    ) = sbn.packageName != own && hasChip(sbn.notification)

    /**
     * Android gives [n] a chip: a Live Update it promoted, or a call going on (System UI's call chip needs no promotion).
     * A screen recording or a cast has one of Android's own, which no app is told about. Another app's extras that can't be
     * opened are no call: an error here would end the process at each of its posts.
     */
    fun hasChip(n: Notification): Boolean =
        n.flags and Notification.FLAG_PROMOTED_ONGOING != 0 ||
            runCatching { n.extras.getInt(Notification.EXTRA_CALL_TYPE) }.getOrDefault(0) == Notification.CallStyle.CALL_TYPE_ONGOING
}

/** The apps *Hide the chip* lists, package to name, kept on this phone (never in a settings file) while the option is on. */
@Serializable
data class LiveUpdateApps(
    val names: Map<String, String> = emptyMap(),
) {
    /** By name, as the page lists them. */
    val apps: List<LiveUpdateApp> get() = names.map { (pkg, name) -> LiveUpdateApp(pkg, name) }.sortedBy { it.name.lowercase() }
}

/**
 * Watches other apps' Live Updates for *Hide the chip*, through the listener MiniMed Mobile and Omnipod 5 use: keeps it
 * bound while the option is [wanted][ChipHide.wanted], says what the chip does now ([beside]) and remembers the apps seen
 * ([seen]), which the settings page lists. Without the access, or with the listener unbound, none shows and the chip stays:
 * the glucose never hides on old news.
 */
class LiveUpdateWatch(
    private val context: Context,
    private val access: ListenerAccess,
    private val settings: SettingsRepository,
    private val seen: StateStore<LiveUpdateApps>,
    private val connected: StateFlow<Boolean> = MiniMedFeed.connected,
) : LiveUpdatesPort {
    private val keeper = ListenerKeeper({ access.granted() }, connected, { access.rebind() }, { access.toggle() })
    private val granted = MutableStateFlow(readAccess())

    private val showing: Flow<Set<String>> =
        combine(LiveUpdatesFeed.live, connected, LiveUpdatesFeed.wanted) { live, bound, wanted ->
            if (bound && wanted == true) live.values.toSet() else emptySet()
        }.distinctUntilChanged()

    /** What the chip does now. */
    val beside: Flow<ChipBeside> = ChipHide.flow(settings, showing)

    /** The pump app read through the same access: MiniMed Mobile (the glucose too), else Omnipod 5. */
    private val pump: Flow<PumpSystem?> =
        combine(MiniMedFeed.wanted, Omnipod5Feed.wanted) { miniMed, omnipod ->
            when {
                miniMed == true -> PumpSystem.MiniMed
                omnipod == true -> PumpSystem.Omnipod5
                else -> null
            }
        }

    override val now: Flow<LiveUpdatesNow> =
        combine(granted, seen.data, showing, pump) { (allowed, restricted), known, live, pump ->
            LiveUpdatesNow(allowed, restricted, known.apps, live, pump)
        }

    /** Runs for the app's life. */
    fun start(scope: CoroutineScope) {
        scope.keep("live updates") {
            ChipHide.wanted(settings).collect { w ->
                LiveUpdatesFeed.wanted.value = w
                // the listener may be bound for a pump already: it hands what shows now again
                if (w) MiniMedFeed.reread?.invoke() else LiveUpdatesFeed.showing(emptyList(), context.packageName)
            }
        }
        scope.keep("live updates") { keeper.keep(LiveUpdatesFeed.wanted.map { it == true }) }
        scope.keep("live updates") { showing.collect { if (it.isNotEmpty()) remember(it) } }
        scope.keep("live updates") { settings.flow(ChipHide.On).collect { if (!it) forget() } }
    }

    override fun refresh() {
        granted.value = readAccess()
        keeper.look()
    }

    override fun openAccess() {
        context.openPage(if (granted.value.second) access.appInfo() else access.page(), access.list())
    }

    /** Allowed, and else whether Android may block it (an install from a file). */
    private fun readAccess(): Pair<Boolean, Boolean> {
        val allowed = runCatching { access.granted() }.getOrDefault(false)
        return allowed to (!allowed && access.restriction() == AccessRestriction.Restricted)
    }

    private suspend fun remember(packages: Set<String>) =
        seen.update { known ->
            val new = packages - known.names.keys
            if (new.isEmpty()) known else LiveUpdateApps(known.names + new.associateWith(::name))
        }

    /** Turned off: only the apps the person turned off stay listed. Any other is on again, as it was, at its next Live Update. */
    private suspend fun forget() {
        val stays = ChipHide.stays(settings).first()
        val known = seen.data.first().names
        if (known.keys.any { it !in stays }) seen.update { LiveUpdateApps(it.names.filterKeys(stays::contains)) }
    }

    /** The app's name: Android shows a listener the apps whose notifications it gets. */
    private fun name(pkg: String): String =
        runCatching {
            val pm = context.packageManager
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        }.getOrNull()?.ifBlank { null } ?: pkg
}

/** The apps seen in memory only (tests, and the module's default). */
class LiveUpdatesInMemory(
    apps: LiveUpdateApps = LiveUpdateApps(),
) : StateStore<LiveUpdateApps> {
    private val flow = MutableStateFlow(apps)
    override val data: Flow<LiveUpdateApps> = flow

    override suspend fun update(transform: (LiveUpdateApps) -> LiveUpdateApps) = flow.update(transform)
}
