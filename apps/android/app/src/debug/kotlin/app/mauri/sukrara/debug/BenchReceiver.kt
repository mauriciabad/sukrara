// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.graph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/** The bench of branch bench-29 only (never lands): writes and reads through the app's own stores. */
class BenchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = context.graph
        val what = intent.action.orEmpty().substringAfterLast('.')
        graph.scope.launch {
            try {
                when (what) {
                    "SEED" -> {
                        graph.ready.await()
                        val now = graph.clock.now().epochSecond / 60 * 60
                        repeat(30) { i ->
                            val at = Instant.ofEpochSecond(now - 7200 - i * 2400L)
                            val kind = listOf(TreatmentKind.RapidInsulin, TreatmentKind.Carbs, TreatmentKind.Note)[i % 3]
                            val t =
                                Treatment(
                                    id = "bench-$i",
                                    kind = kind,
                                    amount = if (kind == TreatmentKind.Note) 0.0 else 1.5 + i,
                                    at = at,
                                    note = if (i % 3 == 2) "bench note $i" else "",
                                    modifiedAt = at,
                                    origin = TreatmentOrigin.Phone,
                                )
                            graph.data.treatments.upsertIfNewer(TreatmentRecord(t))
                        }
                        graph.alerts.store.updateSettings { s ->
                            s.copy(
                                rules =
                                    s.rules +
                                        (AlertKind.LOW to s.rules.getValue(AlertKind.LOW).copy(threshold = 82.0, alarm = true)) +
                                        (AlertKind.VERY_LOW to s.rules.getValue(AlertKind.VERY_LOW).copy(threshold = 58.0)),
                            )
                        }
                        graph.data.secureStore.write("nightscoutSource", SECRET.encodeToByteArray())
                        graph.data.secureStore.write("sensor", SECRET.reversed().encodeToByteArray())
                        graph.alerts.runtime.mute("high", 360)
                        say("SEED done")
                    }
                    "STATE" -> {
                        graph.ready.await()
                        val rules = graph.alerts.store.settings.first().rules
                        say("STATE low=${rules[AlertKind.LOW]?.threshold} very_low=${rules[AlertKind.VERY_LOW]?.threshold}")
                        say("STATE password=${graph.data.secureStore.read("nightscoutSource")?.decodeToString()}")
                        say("STATE sensor=${graph.data.secureStore.read("sensor")?.decodeToString()?.reversed()}")
                        say("STATE damaged=${graph.data.corruption.files.value.map { it.store }}")
                        say("STATE replaced=${graph.data.databaseReplaced.value}")
                        say("STATE trouble=${graph.data.storage.trouble.first()}")
                        say("STATE end")
                    }
                    // before the first unlock: only what a restarted phone may read
                    "LOCKED" -> {
                        graph.monitorReady.await()
                        val rules = graph.alerts.store.settings.first().rules
                        say("LOCKED unlocked=${graph.unlocked.value} low=${rules[AlertKind.LOW]?.threshold}")
                        say("LOCKED sensor=${graph.data.secureStore.read("sensor")?.decodeToString()?.reversed()}")
                        say("LOCKED end")
                    }
                }
            } catch (e: Exception) {
                say("$what FAILED ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private fun say(s: String) = Log.i("SukraraBench", s)

    private companion object {
        const val SECRET = "made-up-password-29"
    }
}
