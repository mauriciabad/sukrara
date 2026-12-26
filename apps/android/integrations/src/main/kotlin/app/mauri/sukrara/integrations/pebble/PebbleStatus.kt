// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.core.model.AppBuild
import app.mauri.sukrara.integrations.garmin.NotLoggedUi
import app.mauri.sukrara.integrations.garmin.UpdateSide
import java.time.Instant

/**
 * Whether this build has Settings › Share with apps › *Pebble*. Nobody can install Sukrara's watch app, face or plugin yet, so a
 * published version doesn't have it: every row would be a promise, and its switch would do nothing. A development build does,
 * for who has them as files. [OUT] is what pebble.json says (`store`, PebbleStatusTest), so the store's entry brings the page.
 */
object PebbleOffer {
    const val OUT = false

    fun on(build: AppBuild) = OUT || build is AppBuild.Development
}

/** What the Pebble page and its row on Share with apps show. */
data class PebbleUi(
    val link: PebbleLinkState = PebbleLinkState(),
    val plugin: PebblePluginState = PebblePluginState(),
    /**
     * The Pebble apps here that have *notification access*: without it none of this phone's notifications reaches the watch.
     * null = not looked yet: nothing is said of it.
     */
    val readers: Set<PebblePhoneApp>? = null,
    /** *Separate alert notifications* (Settings › Alerts), which Pebble's own app needs while the link can't use it. */
    val separateAlerts: Boolean = false,
    /** Sukrara's Pebble apps are in the store ([PebbleOffer.OUT]). */
    val out: Boolean = PebbleOffer.OUT,
    /** *Not logged from your watch*. */
    val late: NotLoggedUi = NotLoggedUi(),
) {
    /** The Pebble app this phone has, also while the switch is off: the one Sukrara can use first; null = none that is real. */
    val here: PebblePhoneApp?
        get() {
            val apps = link.phoneApps
            return PebblePhoneApps.choose(apps, link.settings.phoneApp)
                ?: apps.keys.firstOrNull { apps[it] == PebbleTrust.Known }
                ?: apps.keys.firstOrNull { apps[it] == PebbleTrust.Unchecked }
        }

    /** The app here is Pebble's own, which Sukrara can't confirm yet (docs/68 "The Pebble app's certificate"). */
    val unchecked: Boolean get() = here?.let { link.phoneApps[it] } == PebbleTrust.Unchecked

    /** The Pebble apps Sukrara can use: with two, the person says which. */
    val usable: List<PebblePhoneApp> get() = PebblePhoneApp.entries.filter { link.phoneApps[it] == PebbleTrust.Known }

    /** An alert should reach the watch as a notification now, and [here] may not read them. */
    val deaf: Boolean
        get() {
            val app = here ?: return false
            return readers != null && app !in readers && if (unchecked) separateAlerts else link.alerts
        }
}

/** The Pebble link in one line: the first of these that holds, in the order a person has to solve them. */
sealed interface PebbleStatus {
    /** No Pebble app on this phone. */
    data object NoApp : PebbleStatus

    /** Something else under [app]'s name. */
    data class Foreign(
        val app: PebblePhoneApp,
    ) : PebbleStatus

    data object Off : PebbleStatus

    /** Only Pebble's own app, which gets nothing yet, and no other watch face is connected. */
    data object Unchecked : PebbleStatus

    /** The same, with the plugin connected: other makers' faces last read at [read]. */
    data class OtherFaces(
        val read: Instant?,
    ) : PebbleStatus

    /** Two Pebble apps, and the person hasn't said which one. */
    data object Choose : PebbleStatus

    data class NotAnswering(
        val app: PebblePhoneApp,
    ) : PebbleStatus

    /** The Pebble app hasn't been asked yet. */
    data object Looking : PebbleStatus

    data class NoWatch(
        val app: PebblePhoneApp,
    ) : PebbleStatus

    /** The person hasn't let [watchApp] (a UUID) talk to this phone, in [app]. */
    data class NotAllowed(
        val app: PebblePhoneApp,
        val watchApp: String,
    ) : PebbleStatus

    data class Outdated(
        val watch: String,
        val update: UpdateSide,
    ) : PebbleStatus

    /** None of Sukrara's watch apps has ever spoken. */
    data object NotOpened : PebbleStatus

    /** [watch] took the last message at [at]; null = nothing sent since Sukrara started. */
    data class Works(
        val watch: String,
        val at: Instant?,
    ) : PebbleStatus

    companion object {
        fun of(ui: PebbleUi): PebbleStatus {
            val s = ui.link
            val here = ui.here
            return when {
                here == null -> {
                    s.phoneApps.keys
                        .firstOrNull()
                        ?.let(::Foreign) ?: NoApp
                }

                !s.settings.on -> {
                    Off
                }

                ui.unchecked -> {
                    if (ui.plugin.connected) OtherFaces(ui.plugin.read) else Unchecked
                }

                s.phoneApp == null -> {
                    Choose
                }

                else -> {
                    watches(s, here)
                }
            }
        }

        private fun watches(
            s: PebbleLinkState,
            app: PebblePhoneApp,
        ): PebbleStatus {
            val refused =
                s.watches
                    .firstOrNull { it.last == PebbleSent.NotAllowed }
                    ?.device
                    ?.open
            val last = s.watches.maxByOrNull { it.delivered ?: Instant.EPOCH }
            val update = s.update
            return when {
                s.answering == false -> NotAnswering(app)
                s.answering == null -> Looking
                last == null -> NoWatch(app)
                s.notAllowed -> NotAllowed(app, refused ?: PebbleApp.App.id)
                update != null -> Outdated(last.device.name, update)
                s.heard.isEmpty() -> NotOpened
                else -> Works(last.device.name, last.delivered)
            }
        }
    }
}

/** What the row on Share with apps draws in the error colour: the person has to do something outside Sukrara. */
fun PebbleStatus.isProblem() =
    this is PebbleStatus.Foreign || this is PebbleStatus.NotAnswering || this is PebbleStatus.NotAllowed || this is PebbleStatus.Outdated
