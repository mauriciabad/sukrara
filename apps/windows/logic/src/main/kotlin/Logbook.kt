// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.feature.treatments.TreatmentWriter
import app.mauri.sukrara.feature.treatments.WriterScope
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.InvalidPayload
import app.mauri.sukrara.protocol.event.TreatmentCodec
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.owner.usecase.TreatmentWire
import kotlinx.coroutines.flow.Flow as Changes
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.Duration
import java.time.Instant

/**
 * The treatments the window shows and logs (`treatments`, `log`): the followed person's log, which this PC writes to only while they let
 * it, or this PC's own beside any other source. Who may write what is Android's rule ([WriterScope]); a version is stored as the window
 * made it, and moved after the one that is here when that is as new.
 */
class Logbook(private val logic: Logic) {
    private val store get() = logic.data.treatments

    /** Whom this PC writes as; null = it can't write now. */
    private val writer: Changes<TreatmentWriter?> =
        combine(logic.spec, logic.follower.engine.state) { spec, f ->
            val me =
                when {
                    spec?.stream != true -> TreatmentWriter(key = null, throughOutbox = false)
                    f is FollowState.Following && f.canWrite -> logic.follower.engine.followerKey()?.let { TreatmentWriter(it, throughOutbox = true) }
                    else -> null
                }
            me.takeIf { WriterScope.canAdd(spec, it) }
        }.distinctUntilChanged()

    /** Those of the last [SHOWN], and whatever is dated later. Read again as any of them changes, how far it got included. */
    private val records: Changes<List<TreatmentRecord>> =
        flow {
            val from = logic.moment.clock.now() - SHOWN
            emitAll(store.since(from).map { store.records(from, LAST) })
        }.keptReading("treatments") { emptyList() }

    val state: Changes<ToWindow> =
        combine(records, writer, logic.pumpHub.state.map { p -> p.boluses.map { it.treatment }.toSet() }.distinctUntilChanged(), logic.sites.onlyReads, ::stateOf)

    /** [entry] is on the disk (null), or why it isn't. One that is here already, sent again: on its way once more if nobody has it. */
    suspend fun take(
        entry: JsonObject,
        about: Int?,
    ): String? {
        val said =
            try {
                TreatmentWire.toTreatment(TreatmentCodec.decode(JsonObject(entry + ("v" to JsonPrimitive(Wire.TREATMENT_V)))))
            } catch (e: InvalidPayload) {
                return "invalid"
            }
        return logic.overThis(about) {
            val w = writer.first() ?: return@overThis "notAllowed"
            val delivery = if (w.throughOutbox) TreatmentDelivery.Pending else TreatmentDelivery.Local
            val here = store.get(said.id)
            val again = here != null && here.treatment.copy(origin = said.origin) == said
            val next =
                when {
                    here == null -> TreatmentRecord(said, creator = w.key, author = w.key, delivery = delivery)

                    !mayChange(here, w, logic.pumpHub.state.value.boluses.map { it.treatment }.toSet()) -> return@overThis "notAllowed"

                    again && here.delivery != TreatmentDelivery.Pending && here.delivery != TreatmentDelivery.Failed -> return@overThis null

                    again -> here.copy(delivery = delivery)

                    else -> {
                        val at = maxOf(said.modifiedAt, here.treatment.modifiedAt.plusMillis(1))
                        here.copy(treatment = said.copy(modifiedAt = at), author = w.key, delivery = delivery)
                    }
                }
            // deleted before it was ever here: there is nothing to delete
            if (here == null && said.deleted) return@overThis null
            store.replace(next)
            // sending never keeps the answer waiting: it is tried again by itself
            if (w.throughOutbox) logic.scope.launch { runCatching { logic.follower.engine.publishTreatment(next) } }
            null
        }
    }

    companion object {
        /** As long as the readings (docs/67 `readings`). */
        private val SHOWN: Duration = Duration.ofDays(90)
        private val LAST: Instant = Instant.ofEpochMilli(Long.MAX_VALUE)

        /**
         * What came from elsewhere is changed there: a site's, a left link's, the pump's own ([pumps] = its boluses' ids), and beside a source
         * of one's own whatever is of the log of somebody who was followed.
         */
        private fun mayChange(
            r: TreatmentRecord,
            w: TreatmentWriter,
            pumps: Set<String?>,
        ) = !r.fromSite && !r.fromLink && !r.fromPump && r.treatment.id !in pumps && (w.throughOutbox || r.creator == null) && WriterScope.mayChange(w, r.creator)

        fun stateOf(
            all: List<TreatmentRecord>,
            w: TreatmentWriter?,
            pumps: Set<String?>,
            tokenOnlyReads: Boolean,
        ): ToWindow =
            Treatments(
                entries = all.map { r -> JsonObject(Json.parseToJsonElement(TreatmentCodec.encode(TreatmentWire.toPayload(r))).jsonObject - "v") },
                deliveries = all.filter { w != null && mayChange(it, w, pumps) }.associate { it.treatment.id to howFar(it.delivery) },
                canWrite = w != null,
                pulled = all.filter { it.fromSite }.map { it.treatment.id },
                fromPump = all.filter { it.fromPump || it.treatment.id in pumps }.map { it.treatment.id },
                tokenOnlyReads = tokenOnlyReads,
            )

        /** The window knows no word for one that nobody took yet: it is tried again at every connection, so it is on its way. */
        private fun howFar(d: TreatmentDelivery) =
            when (d) {
                TreatmentDelivery.Pending -> "sending"
                TreatmentDelivery.Failed -> "failed"
                TreatmentDelivery.Delivered -> "sent"
                TreatmentDelivery.Local -> "accepted"
            }
    }
}
