// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.MuteLine
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.designsystem.alerts.AlertWords
import app.mauri.sukrara.designsystem.alerts.MuteText
import app.mauri.sukrara.monitor.alerts.AlertCopy
import app.mauri.sukrara.monitor.alerts.AlertPresenter
import app.mauri.sukrara.monitor.alerts.DueRing
import app.mauri.sukrara.monitor.alerts.NoDataWhy
import app.mauri.sukrara.monitor.alerts.Rang
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * What the alert runtime shows, as messages: the windows' process posts the notification, plays its sound and answers each
 * `ring` with whether it did. No answer in time means that nobody heard it, and the rules ring again.
 */
class ToastPresenter(
    private val pipe: Pipe,
    private val words: AlertWords,
    private val text: (id: String, args: List<Any>) -> String,
    private val unit: () -> GlucoseUnit,
    private val why: () -> NoDataWhy?,
    private val staleS: () -> Long?,
) : AlertPresenter {
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    override fun show(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?, relaxedMin: Int, now: Long) {
        val kind = firing.kind
        val relaxed = relaxedMin.takeIf { it > 0 }?.let { text("alert_relaxed_subtext", listOf(Durations.text(it.toLong(), words.durations))) }
        val body = AlertCopy.bodyOf(firing, words, unit(), now = now, staleS = staleS())
        toast(
            kind.group.wire, kind.wire, silent, settings.rule(kind).alarm || firing.escalated,
            AlertCopy.headline(kind, firing.treated, words, firing.escalated, why()), body.text,
            mapOf(
                "id" to firing.id, "struck" to body.strikeTo, "at" to (firing.reading?.t ?: firing.at), "sound" to settings.sounds.soundOf(kind),
                "sub" to listOfNotNull(who, relaxed).joinToString(" · "), "mutes" to settings.muteChoices(),
                "remind" to if (relaxedMin > 0) "usual" else if (settings.canRelax(kind)) "less" else null,
            ),
        )
    }

    override fun showPlain(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?) =
        toast(firing.kind.group.wire, firing.kind.wire, silent, settings.rule(firing.kind).alarm, words.get("alert_kind_${firing.kind.wire}"), "", mapOf("id" to firing.id))

    override fun showProblem(group: AlertGroup, kind: AlertKind, silent: Boolean) = toast(group.wire, kind.wire, silent, true, words.get("alert_kind_${kind.wire}"), "")

    override fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long) =
        pipe.send("muted", "slot" to group.wire, "side" to side.name, "until" to until, "text" to MuteText.line(MuteLine.SideMuted(side, null), words))

    override fun clear(group: AlertGroup) = clear(group.wire)

    override fun showPump(kind: PumpAlertKind, cause: PumpAlarm, who: String?, silent: Boolean) =
        toast(kind.wire, kind.wire, silent, true, AlertCopy.pumpHeadline(kind, words), AlertCopy.pumpBody(cause.kind, words), mapOf("sub" to who))

    override fun clearPump(kind: PumpAlertKind) = clear(kind.wire)

    override fun showSensorEnded(who: String?, sure: Boolean, alarm: Boolean?, silent: Boolean) =
        toast(DueRing.SENSOR_ENDED, DueRing.SENSOR_ENDED, silent, alarm == true, AlertCopy.sensorEndedTitle(words, sure), AlertCopy.sensorEndedBody(words, sure), mapOf("sub" to who))

    override fun clearSensorEnded() = clear(DueRing.SENSOR_ENDED)

    override suspend fun prove(due: List<DueRing>): List<Rang> =
        due.map { ring ->
            // the answer may be here before this asks: it waits in the map until now
            when (withTimeoutOrNull(ANSWER_MS) { waiting[ring.slot]?.await() }.also { waiting.remove(ring.slot) }) {
                true -> Rang(Rang.By.SUKRARA, "rang")
                false -> Rang(Rang.By.NOBODY, "Windows didn't play it")
                null -> Rang(Rang.By.NOBODY, "the window didn't answer")
            }
        }

    /** The windows' process says whether the ring of [slot] came out. */
    fun rang(slot: String, ok: Boolean) {
        waiting[slot]?.complete(ok)
    }

    private fun clear(slot: String) {
        waiting.remove(slot)?.complete(true)
        pipe.send("clear", "slot" to slot)
    }

    private fun toast(slot: String, kind: String, silent: Boolean, alarm: Boolean, title: String, body: String, more: Map<String, Any?> = emptyMap()) {
        if (!silent) waiting[slot] = CompletableDeferred()
        pipe.send("ring", mapOf("slot" to slot, "kind" to kind, "silent" to silent, "alarm" to alarm, "title" to title, "body" to body) + more)
    }

    private companion object {
        const val ANSWER_MS = 3_000L
    }
}
