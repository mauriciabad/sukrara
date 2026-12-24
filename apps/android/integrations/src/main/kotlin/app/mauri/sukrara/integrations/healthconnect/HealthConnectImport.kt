// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

/** Some of Health Connect's records, and where the next ones are. */
data class HcPage(
    val records: List<HcRecord>,
    /** Null: these were the last. */
    val next: Long?,
)

/** Health Connect refused a read: [code] is `HealthConnectException.errorCode`. */
class HealthReadException(
    val code: Int,
) : Exception("health connect read error $code") {
    /** Reading isn't allowed (any more). */
    val refused: Boolean get() = code == ERROR_SECURITY

    companion object {
        /** `HealthConnectException.ERROR_SECURITY`. */
        const val ERROR_SECURITY = 5

        /** Not Health Connect's: it didn't answer in time ([HealthConnectImport.read]). */
        const val NO_ANSWER = -1
    }
}

/** Reading glucose from Health Connect; the platform's on the phone, made-up records in tests and a debug build. */
interface HealthReader {
    fun permissions(): HcPermissions

    /**
     * Sukrara is on the screen or its monitoring service runs. Otherwise Health Connect answers a read with Sukrara's own
     * records alone, and no error: it looks as if the other apps had saved nothing.
     */
    fun inFront(): Boolean

    /**
     * The records of [app] (null: of every app Sukrara may read) in [from, until) (null = no end), newest first; [after] =
     * the page before's [HcPage.next]. Throws [HealthReadException] or SecurityException.
     */
    suspend fun page(
        app: String?,
        from: Instant?,
        until: Instant?,
        after: Long?,
    ): HcPage
}

/** What the import remembers (typed state file `health-connect-import`), epoch seconds; 0 = never. */
@Serializable
data class HcMemory(
    /** The person started an import: from then on the setting says which apps are on, and a switch counts at once. */
    val chosen: Boolean = false,
    /** An import started and didn't get to its end: stopped, failed, or the app ended under it. */
    val unfinished: Boolean = false,
    /** The last look that read every page, an import or a fill. */
    val looked: Long = 0,
    /** Where that look had to stop because the source was quiet ([HealthConnectHistory.held]). */
    val held: Long = 0,
)

/**
 * The apps turned on; [made] false: nobody imported yet. None is on before the person turns it on: Health Connect doesn't
 * say whose glucose it holds, and a parent's phone may hold the child's (docs/57 D3).
 */
data class HcChoice(
    val made: Boolean,
    val apps: Set<String>,
    /** The last import didn't get to its end ([HcMemory.unfinished]). */
    val unfinished: Boolean = false,
) {
    /** Also one whose readings are too few or too old to offer it now: it is on, so it says so and can be turned off. */
    fun on(app: HcApp): Boolean = app.app in apps
}

/**
 * Health Connect for Import history (docs/57): what it allows, which apps are on (`healthConnect.importApps`), and its
 * records a page at a time. Never a source: nothing here is live, and `HistoryImporter` stores what it reads.
 */
class HealthConnectImport(
    private val reader: HealthReader,
    private val settings: SettingsRepository,
    private val memory: StateStore<HcMemory>,
    /** This build may read other apps' glucose (the GitHub version; Google Play's reads only Sukrara's own: docs/57 Q1). */
    val otherApps: Boolean = true,
    /** Health Connect not answering a page for this long is an error, not a wait without end. */
    private val answerWithin: Duration = Duration.ofSeconds(30),
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutablePermissions = MutableStateFlow<HcPermissions?>(null)

    /** What Health Connect allows, as last checked; null before the first [recheck]. */
    val permissions: StateFlow<HcPermissions?> = mutablePermissions.asStateFlow()

    val choice: Flow<HcChoice> =
        combine(settings.flow(APPS), memory.data) { apps, m -> HcChoice(m.chosen, parse(apps), m.unfinished) }.distinctUntilChanged()

    /** Asks again: a permission changes outside Sukrara. */
    fun recheck(): HcPermissions = allowed().also { mutablePermissions.value = it }

    private fun allowed(): HcPermissions {
        val p = runCatching { reader.permissions() }.getOrDefault(HcPermissions(available = false))
        // whatever a build's manifest says, Google Play's never reads other apps
        return if (otherApps) p else p.copy(read = false, history = false)
    }

    /**
     * The person's choice, kept when an import starts: of the apps [shown] on the page the ones [on] are, the rest keep
     * what they had (reading may be taken away, or an app may have nothing in the last 30 days).
     */
    suspend fun choose(
        shown: Set<String>,
        on: Set<String>,
    ) {
        settings.update(APPS) { format(parse(it) - shown + on) }
        memory.update { it.copy(chosen = true, unfinished = true) }
    }

    /** The import got to its end. */
    suspend fun finished() = memory.update { it.copy(unfinished = false) }

    /** One switch after the first import: it counts at once. */
    suspend fun turn(
        app: String,
        on: Boolean,
    ) = settings.update(APPS) { format(if (on) parse(it) + app else parse(it) - app) }

    suspend fun remembered(): HcMemory = memory.data.first()

    /** A look that read every page ended. */
    suspend fun looked(
        at: Instant,
        held: Instant?,
    ) = memory.update { it.copy(looked = at.epochSecond, held = held?.epochSecond ?: 0) }

    /**
     * As before the first import: every app off, and nothing comes in by itself. Another person's glucose from now on, or what
     * came in was deleted.
     */
    suspend fun forget() {
        settings.set(APPS, "")
        memory.update { HcMemory() }
    }

    /**
     * Every record of [app] (null: every app's) in the span, newest first, a page at a time to [each]. Out of the front
     * ([HealthReader.inFront]) it waits when [wait], else it ends: false, not everything was read. Throws
     * [HealthReadException] when Health Connect refuses or doesn't answer, also when reading other apps was taken away.
     */
    suspend fun read(
        app: String?,
        from: Instant? = null,
        until: Instant? = null,
        wait: Boolean = true,
        each: suspend (List<HcRecord>) -> Unit,
    ): Boolean {
        // every app's: as far as it may when it starts. Its own records alone need no more than the permission to write
        val others = if (app == null) allowed().read else app != HealthConnectHistory.OWN
        var after: Long? = null
        while (true) {
            // asked before and after: a page read while Sukrara left the screen may hold its own records alone
            val page = if (reader.inFront()) answer(app, from, until, after).takeIf { reader.inFront() } else null
            // without the permission to read, Health Connect answers with Sukrara's own records and no error
            if (others && !allowed().read) throw HealthReadException(HealthReadException.ERROR_SECURITY)
            if (page == null) {
                if (!wait) return false
                pause(WAIT_MS)
                continue
            }
            each(page.records)
            after = page.next ?: return true
        }
    }

    private suspend fun answer(
        app: String?,
        from: Instant?,
        until: Instant?,
        after: Long?,
    ): HcPage =
        withTimeoutOrNull(answerWithin.toMillis()) { reader.page(app, from, until, after) }
            ?: throw HealthReadException(HealthReadException.NO_ANSWER)

    companion object {
        val APPS = SchemaSettings.text("healthConnect.importApps", default = "")
        const val WAIT_MS = 2_000L

        fun parse(apps: String): Set<String> = apps.split(',').mapNotNull { it.trim().ifEmpty { null } }.toSet()

        fun format(apps: Set<String>): String = apps.sorted().joinToString(",")
    }
}
