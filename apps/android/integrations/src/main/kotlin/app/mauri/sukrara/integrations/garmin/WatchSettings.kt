// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.graph.GraphText
import app.mauri.sukrara.graph.MarkShow
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.WatchDisplay
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * One watch's own values as stored (settings.json `apps.garmin.watch`), each field under its schema key, the compound
 * ones in the app's own text formats (`graph.slots`, `graph.ringOrder`, `graph.marks`); null = Same
 * as the app. The metrics are three comma-separated parts, an empty one Same as the app (",TIR:604800:1,").
 */
@Serializable
data class WatchOverrides(
    @SerialName("watchSlots") val slots: String? = null,
    @SerialName("watchLast") val last: Boolean? = null,
    @SerialName("watchRingOrder") val ringOrder: String? = null,
    @SerialName("watchRingRange") val ringRange: TirRange? = null,
    @SerialName("watchRingMarks") val ringMarks: Boolean? = null,
    @SerialName("watchHours") val hours: Int? = null,
    @SerialName("watchMarks") val marks: String? = null,
    @SerialName("watchSide") val side: Boolean? = null,
    @SerialName("watchReportDays") val reportDays: Int? = null,
) {
    /** As the watch gets them: a stored value that no longer parses or is out of its format follows the app. */
    fun toDisplay() =
        WatchDisplay(
            slots = slots?.let(::parseSlots) ?: WatchDisplay.SAME_SLOTS,
            lastOn = last,
            ringOrder = ringOrder?.let(GraphText::parseRingOrder),
            ringRange = ringRange,
            ringMarks = ringMarks,
            hours = hours?.takeIf { it > 0 && SettingsSpec.GRAPH_HOURS.valid(it.toDouble()) },
            marks = marks?.let(MarkShow::parse),
            side = side,
            reportDays = reportDays?.takeIf { it in WatchDisplay.REPORT_DAYS },
        )

    companion object {
        /** Three parts, each a metric or empty; anything else (or a part that doesn't parse) follows the app. */
        private fun parseSlots(text: String): List<RingSpec?>? =
            text
                .split(",")
                .takeIf { it.size == 3 }
                ?.map { p -> p.takeIf { it.isNotBlank() }?.let(GraphText::parseSlot) }

        fun of(d: WatchDisplay) =
            WatchOverrides(
                d.slots.takeIf { s -> s.any { it != null } }?.joinToString(",") { it?.let(GraphText::slotText).orEmpty() },
                d.lastOn,
                d.ringOrder?.let(GraphText::ringOrderText),
                d.ringRange,
                d.ringMarks,
                d.hours,
                d.marks?.text,
                d.side,
                d.reportDays,
            )
    }
}

/** The makes of watch Sukrara has apps for, each with a page of its own in Share with apps. */
@Serializable
enum class WatchKind { Garmin, Pebble }

/** These entries, for the link of a [kind] of watch: what isn't logged is kept as one of its ([NotLogged.watch]). */
internal fun WatchEntries.from(kind: WatchKind): WatchEntries =
    object : WatchEntries by this@from {
        override suspend fun notLogged(e: WatchEntry) = this@from.notLogged(e.copy(watch = kind))
    }

/**
 * An entry from a watch that this phone didn't log because it is from before the phone had its key, or waited over a day
 * ([WatchLogged.When]): as the watch sent it, [k] and [a] in the contract's words, [t] when it was taken (epoch s). [watch]: the make of
 * watch it came from, whose page its notification opens; every page lists it.
 */
@Serializable
data class NotLogged(
    val id: String,
    val k: String,
    val a: String,
    val t: Long,
    val watch: WatchKind = WatchKind.Garmin,
) {
    /** Whether it can still be logged at [now]: as far back as an entry may be. */
    fun loggable(now: Instant): Boolean = now.epochSecond - t in -WatchWrites.CLOCK_S..WatchWrites.DAY_S

    /**
     * The entry again, now that the person says so on the phone: its own id, so it is never logged twice; [anyway]: also when a pen
     * logged one near it. Null = no kind of ours.
     */
    fun entry(anyway: Boolean = false): WatchEntry? =
        WatchWrites.KINDS[k]?.let { WatchEntry(id, it, a, Instant.ofEpochSecond(t), force = anyway, since = Instant.EPOCH, watch = watch) }

    companion object {
        fun of(e: WatchEntry) = NotLogged(e.id, WatchWrites.word(e.kind), e.amount, e.at.epochSecond, e.watch)
    }
}

/**
 * Every watch's own values by Garmin Connect's id for it (the typed state file `watches`), and its name when they were
 * set ([names]: the page lists a watch Garmin Connect no longer knows by it, so its values can be let go); and which of
 * Sukrara's Connect IQ app ids each watch was last known to have ([apps]), so a restart with Garmin Connect not
 * answering doesn't leave them without their fetch (#315); and the entries of any watch that weren't logged ([notLogged]),
 * until the person logs them or removes them.
 */
@Serializable
data class GarminWatches(
    val byId: Map<Long, WatchOverrides> = emptyMap(),
    val names: Map<Long, String> = emptyMap(),
    val apps: Map<Long, Set<String>> = emptyMap(),
    val notLogged: List<NotLogged> = emptyList(),
)

/** Reads and writes [GarminWatches]; a watch whose values all follow the app has no entry. */
class WatchSettingsStore(
    private val store: StateStore<GarminWatches>,
) {
    /** Each watch's own values; a watch without any isn't listed. */
    val displays: Flow<Map<Long, WatchDisplay>> =
        store.data.map { w -> w.byId.mapValues { it.value.toDisplay() }.filterValues { !it.same } }

    /** The name each watch with its own values had when they were set. */
    val names: Flow<Map<Long, String>> = store.data.map { w -> w.names.filterKeys { it in w.byId } }

    /** The app ids each watch was last known to have. */
    suspend fun apps(): Map<Long, Set<String>> = store.data.first().apps

    suspend fun setApps(
        watch: Long,
        ids: Set<String>,
    ) = store.update { w -> w.copy(apps = if (ids.isEmpty()) w.apps - watch else w.apps + (watch to ids)) }

    /** What this phone didn't log of a watch's, the newest first. */
    val notLogged: Flow<List<NotLogged>> = store.data.map { it.notLogged }

    /** Keeps [e] (once: the watch sends it again when it missed the answer) and says whether it is new. */
    suspend fun keep(e: NotLogged): Boolean {
        var added = false
        store.update { w ->
            added = w.notLogged.none { it.id == e.id }
            if (added) w.copy(notLogged = (w.notLogged + e).sortedByDescending { it.t }.take(NOT_LOGGED_KEPT)) else w
        }
        return added
    }

    /** Lets [id] go: logged after all, or removed by the person; null = all of them. */
    suspend fun forget(id: String?) =
        store.update { w -> w.copy(notLogged = if (id == null) emptyList() else w.notLogged.filterNot { it.id == id }) }

    /** [watch]'s own values ([name]: Garmin Connect's name for it); all Same as the app removes its entry. */
    suspend fun set(
        watch: Long,
        display: WatchDisplay,
        name: String? = null,
    ) = store.update { w ->
        if (display.same) {
            w.copy(byId = w.byId - watch, names = w.names - watch)
        } else {
            w.copy(
                byId = w.byId + (watch to WatchOverrides.of(display)),
                names = name?.let { w.names + (watch to it) } ?: w.names,
            )
        }
    }

    private companion object {
        /** A watch's outbox holds 24. */
        const val NOT_LOGGED_KEPT = 24
    }
}
