// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.help

import android.content.Context
import app.mauri.sukrara.AppGraph
import app.mauri.sukrara.core.data.diag.CrashRecord
import app.mauri.sukrara.core.data.support.ReportFiles
import app.mauri.sukrara.core.data.support.SupportFacts
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.feature.home.banners.CrashNews
import app.mauri.sukrara.sensor.pairing.PairingLoad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/**
 * Sukrara's side of *Help and feedback* (#312), while it runs: writes down what a report says about this phone
 * ([SupportFacts]), so the help process knows it also when Sukrara can't open.
 */
internal class SupportKeeper(
    private val graph: AppGraph,
) {
    private val facts = MutableStateFlow<SupportFacts?>(null)

    /** Once, after the unlock. */
    suspend fun start() {
        val files = ReportFiles(graph.app)
        val scope = graph.scope
        // what is known from before stays until each part says otherwise
        facts.value = withContext(graph.dispatchers.io) { files.facts() }
        scope.keep("support facts", graph.dispatchers.io) { facts.filterNotNull().collect { files.saveFacts(it) } }
        scope.keep("support source") {
            graph.monitor.hub.state
                .map { Triple(it.spec, it.name, it.sensor) }
                .distinctUntilChanged()
                .collect { (spec, name, _) ->
                    val paired = withContext(graph.dispatchers.io) { (graph.sensor.pairings.load() as? PairingLoad.Ok)?.pairing }
                    val theirs = spec?.person == Person.Theirs
                    set {
                        it.copy(
                            source = spec?.kind?.id,
                            sensor = paired?.profile?.label?.takeIf { spec?.kind == SourceKind.Sensor },
                            follower = theirs,
                            followed = name.takeIf { theirs },
                        )
                    }
                }
        }
        scope.keep("support pump") {
            graph.monitor.pumpHub.state
                .map { it.source?.model }
                .distinctUntilChanged()
                .collect { model -> set { it.copy(pump = model?.let(::pumpName)) } }
        }
        scope.keep("support alerts") {
            graph.alerts.store.settings
                .map { it.on }
                .distinctUntilChanged()
                .collect { on -> set { it.copy(alertsOn = on) } }
        }
        scope.keep("support checklist") {
            graph.alerts.readiness.readiness.collect { r ->
                set { it.copy(missing = r?.missing.orEmpty().map { m -> m.name }, failedSteps = r?.failedSteps.orEmpty().sorted()) }
            }
        }
        scope.keep("support watches") {
            graph.integrations.aura.state
                .map { s ->
                    s.watches
                        .filter { it.installed == true }
                        .map { watchName(it.name) }
                        .distinct()
                }.distinctUntilChanged()
                .collect { w -> set { it.copy(watches = w) } }
        }
    }

    private fun set(change: (SupportFacts) -> SupportFacts) = facts.update { change(it ?: SupportFacts()) }

    companion object {
        /** A crash the person may not have noticed, for home's card. */
        private val NEWS: Duration = Duration.ofHours(24)

        /** The last crash while it is news and Sukrara works again; null = none. */
        fun crashNews(context: Context): CrashNews? {
            val at = CrashRecord.lastCrash(context) ?: return null
            // the first start after it, not this one: the phone may have been restarted since
            val since = CrashRecord.backSince(context, at) ?: return null
            if (Duration.between(at, Instant.now()) > NEWS) return null
            return CrashNews(at, since, CrashRecord.lastKind(context) ?: return null)
        }

        /** The model as its maker writes it: the ids of `PumpSourceInfo.model`. */
        internal fun pumpName(model: String): String =
            when (model) {
                "minimed_780g" -> "MiniMed 780G"
                else -> model.split('_').joinToString(" ") { it.replaceFirstChar(Char::titlecase) }
            }

        /** Garmin's name for a watch, but not one the person gave it ("Ana's watch"): only a known line keeps its name. */
        internal fun watchName(name: String): String {
            val own = '\'' in name || '’' in name || LINES.none { name.contains(it, ignoreCase = true) }
            return if (own) "Garmin" else "Garmin $name"
        }

        private val LINES =
            listOf(
                "venu",
                "vivoactive",
                "vívoactive",
                "forerunner",
                "fenix",
                "fēnix",
                "epix",
                "instinct",
                "enduro",
                "marq",
                "descent",
                "tactix",
                "quatix",
                "approach",
                "lily",
                "edge",
            )
    }
}
