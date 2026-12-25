// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.SourceStore
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpOf
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.integrations.medtrum.EasyViewView
import app.mauri.sukrara.monitor.hub.PumpHubImpl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** The pump of an account of its own, beside the glucose that shows: what *Is this Ana's pump?* is about (`flow.account`, `pumpIs.asked`). */
@Serializable
data class AccountPump(
    val id: String,
    /** Whom the account follows, as it names them. */
    val follows: String? = null,
    /** Whose glucose shows, by an id that another person never has; null = nobody's, so nothing is asked. */
    val shown: String? = null,
    /** Their name as their source gives it, or the [site] their glucose comes from. */
    val shownName: String? = null,
    val site: String? = null,
    /** Theirs, or someone else's; null = nobody said it of who shows now. */
    val said: Boolean? = null,
)

/**
 * Whose pump it is (Android's rule: `PumpPerson`, `SourceRecord`), on a computer: **another person's active insulin beside this glucose
 * would be dangerous**. What was said of an account's pump counts only for the pump that is read now, and only while the history
 * here is of who is read: in between, as one gives way to another, nothing of an account shows.
 */
class PumpWhose(
    private val source: SourceStore,
    private val people: Histories,
    /** Whose history is here for the source that reads; null = none is, or it is changing. */
    private val here: StateFlow<Whom?>,
    /** They are still who the record says is read. */
    private val still: (Whom, SourceRecord) -> Boolean,
    private val nameOf: suspend (Whom) -> String?,
    private val account: () -> StateFlow<EasyViewView>,
    /** The account's pump that is read now, by its id. */
    reads: Flow<String?>,
    private val hub: () -> PumpHubImpl,
) {
    /** Whose glucose shows, as the pump hub is told. */
    val glucose: Flow<PumpGlucose?> =
        combine(source.data, here, reads) { _, _, read ->
            // as it is now: the flows can bring the next person before that what was said of the one before is void
            val r = source.data.first()
            val of = read.takeIf { shows(r) != null }
            r.spec?.let { s ->
                val g = r.pumpGlucose(s, null)
                g.copy(answers = g.answers.filterKeys { PumpPerson.of(it) != PumpOf.Account || it == of })
            }
        }.distinctUntilChanged()

    private fun shows(r: SourceRecord): Whom? = here.value?.takeIf { it.id.isNotEmpty() && still(it, r) }

    /** The person shown: the record's own id for them, from the first answer on; until then their history, and who they are in it. */
    private fun shownOf(
        r: SourceRecord,
        whom: Whom,
        history: String,
    ) = r.shown.ifEmpty { "$history ${whom.key}" }

    private suspend fun now(v: EasyViewView): AccountPump? {
        val id = v.pump?.takeIf { v.signedIn } ?: return null
        val r = source.data.first()
        val whom = shows(r) ?: return AccountPump(id, v.name.ifEmpty { null })
        val site = whom.takeIf { it.kind == SourceKind.Nightscout }?.id?.substringAfter("://")
        return AccountPump(
            id,
            follows = v.name.ifEmpty { null },
            shown = shownOf(r, whom, people.now().now),
            shownName = if (site == null) (nameOf(whom) ?: whom.name)?.ifEmpty { null } else null,
            site = site,
            said = r.spec?.let { PumpPerson.said(id, r.pumpGlucose(it, null)) },
        )
    }

    /** `flow.account`; null = not signed in, or nobody to read yet. [again]: whatever may bring a name. */
    fun says(again: Flow<Any?>): Flow<JsonObject?> =
        combine(flow { emitAll(account()) }, source.data, here, again) { v, _, _, _ -> now(v) }
            .distinctUntilChanged()
            .map { a -> a?.let { Wire.encodeToJsonElement(AccountPump.serializer(), it).jsonObject } }

    /** The answer to the question that was on screen ([asked]): another pump, or another person by now, takes none. */
    suspend fun answer(
        asked: JsonObject,
        same: Boolean,
    ): String? {
        val about = Wire.decodeFromJsonElement(AccountPump.serializer(), asked)
        val now = now(account().value)
        if (now == null || now.shown == null || about.id != now.id || about.shown != now.shown) return "changed"
        if (about.shownName != null && about.shownName != now.shownName) return "changed"
        val history = people.now().now
        var taken = false
        source.update { r ->
            taken = shows(r)?.let { shownOf(r, it, history) } == about.shown
            if (taken) r.answerPump(about.id, same) else r
        }
        if (!taken) return "changed"
        // someone else's: nothing of it stays
        if (!same) hub().restart(about.id)
        return null
    }
}
