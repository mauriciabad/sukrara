// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorCatalog
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.WhosePump
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.settings.NumberSpec
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

/** What was said of one pump, in the state file ([WhosePump]). */
@Serializable
data class PumpAnswer(
    val shown: String,
    val same: Boolean,
)

/**
 * The typed state file `source.json` (schema `source.person`, `source.kind`, `source.nightscoutUrl`,
 * `source.nightscoutTreatments`, `source.libreLinkUpPatient`, `source.dexcomShareAccount`, `source.careLinkCountry`, `source.careLinkPatient`, `source.careLinkTreatments`, `source.careLinkOnly`): whose glucose this phone shows, where it comes from (by
 * their contract ids), the Nightscout source's site and treatments switch, whom LibreLinkUp reads and which Dexcom account. Empty person / kind = setup has no answer yet; an id this version
 * doesn't know, or a pair no source offers, reads as no answer ([spec]). The site stays when the source changes, so
 * going back to Nightscout needs no new address (its token stays in the secure store); a change of whose glucose clears
 * the site, LibreLinkUp's pick and the Dexcom account ([forAnotherPerson]): they were the other person's.
 */
@Serializable
data class SourceRecord(
    val person: String? = null,
    val kind: String? = null,
    val nightscoutUrl: String = "",
    val nightscoutTreatments: Boolean = true,
    /** Whom the LibreLinkUp source reads (schema `source.libreLinkUpPatient`): kept when the source changes (the way back). */
    val libreLinkUpPatient: String = "",
    /**
     * The Dexcom Share source's account, `<region>:<account id>` (schema `source.dexcomShareAccount`, "" = not signed in):
     * whose glucose it is, never its name. Kept when the source changes (the way back).
     */
    val dexcomShareAccount: String = "",
    /**
     * The MiniMed source's CareLink country (schema `source.careLinkCountry`, an ISO code; "" = the phone's region) and
     * whose glucose a care partner account reads (`source.careLinkPatient`, "" = the account's own or not picked).
     */
    val careLinkCountry: String = "",
    val careLinkPatient: String = "",
    /** The pump's manual boluses and meals from CareLink in the log (schema `source.careLinkTreatments`). */
    val careLinkTreatments: Boolean = true,
    /**
     * Your MiniMed from CareLink alone (*MiniMed CareLink*), not MiniMed Mobile's notification with CareLink (schema
     * `source.careLinkOnly`): the person's pick, kept when the source changes.
     */
    val careLinkOnly: Boolean = false,
    /**
     * Each source's wear length in minutes (schema `source.libreLinkUpWear`, `source.nightscoutWear`,
     * `source.jugglucoWear`; 0 = the format's default), for sources that don't say it: remembered across sensors and
     * source changes.
     */
    val libreLinkUpWear: Int = 0,
    val nightscoutWear: Int = 0,
    val jugglucoWear: Int = 0,
    val miniMedWear: Int = 0,
    /** One length for both ways a Dexcom app's glucose comes ([SourceKind.DexcomApp], [SourceKind.DexcomShare]). */
    val dexcomWear: Int = 0,
    /**
     * Which sensor the person said they wear, by source ([SourceKind.id] to a [SensorCatalog] id; schema
     * `source.sensorLook`), for a source that doesn't say: its name and drawing, remembered across sensors.
     */
    val sensorLook: Map<String, String> = emptyMap(),
    /**
     * When your sensor started, set on the Sensor page (schema `sensor.manualStart`, epoch s; 0 = none): only for the
     * source and person it was set for, so a source or person change clears it ([with]).
     */
    val manualStart: Long = 0,
    /**
     * The person shown now: a random id from the first answer on, new whenever whose glucose changes ([anotherShown]); never
     * shared or exported.
     * [pumpWhose] = what the person said of a pump that can't say whose it is (schema `source.pumpWhose`), by its source id:
     * it holds while the person it was said of is the one shown ([PumpPerson]).
     */
    val shown: String = "",
    val pumpWhose: Map<String, PumpAnswer> = emptyMap(),
    /**
     * A change of whose glucose that isn't finished: the sign-ins of the person before haven't let go yet. Written together with the
     * change, so one that Android cuts is finished at the next start ([AppSources.goOn]).
     * What it holds is the source that keeps its sign-in ([SourceKind.id], "" = none); null = nothing to let go.
     */
    val leaving: String? = null,
    /**
     * The moment of that change (epoch ms) while history of the person before may still be stored; 0 = it is gone. Nothing leaves this
     * phone until then ([settled]).
     */
    val leftAt: Long = 0,
    /**
     * The moment of the last change of whose glucose (epoch ms), 0 = there was none: written with the change as [leftAt], or as a follow
     * in Sukrara is left with its history or begins (`AppGraph.forgetPump`: the person stays *someone else* then), and it stays.
     * What a watch kept from before is of the person before, whenever it comes (`:integrations` WatchKey).
     */
    val cameAt: Long = 0,
) {
    val spec: SourceSpec? get() = SourceSpec.of(Person.of(person), SourceKind.of(kind))

    /** All that is stored here is of the person shown now: THE gate of everything that leaves this phone (`AppGraph.outgoing`). */
    val settled: Boolean get() = leaving == null && leftAt == 0L

    /** This record with the person before still to go: their sign-ins ([except] the source that reads the new one already) and history. */
    fun leaves(
        except: SourceKind?,
        at: Instant,
    ): SourceRecord = copy(leaving = except?.id.orEmpty(), leftAt = at.toEpochMilli(), cameAt = at.toEpochMilli())

    /**
     * This record with [spec] as the answer, the source's own settings kept; another source or person clears the manual
     * start (it was that source's sensor: an old one coming back later would say *Sensor ended* and keep no data quiet).
     * [samePerson] = the person said that someone else's glucose from [spec] is the same one's (*Is it the same person?*).
     * Two people can be someone else, so without that yes, also when nothing was stored and nothing was asked, what was said of
     * a pump is void: it is hidden and asked about again.
     */
    fun with(
        spec: SourceSpec?,
        samePerson: Boolean = false,
    ): SourceRecord {
        val same = spec?.person?.id == person && spec?.kind?.id == kind
        val next = copy(person = spec?.person?.id, kind = spec?.kind?.id, manualStart = if (same) manualStart else 0)
        // a follow left or started names its own wearer, whatever was said
        val follow = !same && spec?.person == Person.Theirs && SourceKind.Sukrara.id in listOf(kind, spec.kind.id)
        val going = spec != null && person == spec.person.id && kind != null
        val known = same || samePerson || spec?.person == Person.Yours
        return if (going && known && !follow) next else next.anotherShown()
    }

    /**
     * This record once source [kind] reads another account, person or site, and nobody said whose: someone else's may be another
     * someone's. Your own stays yours, and a source not in use says nothing of the glucose shown.
     */
    fun maybeAnother(kind: SourceKind): SourceRecord = if (spec == SourceSpec.of(Person.Theirs, kind)) anotherShown() else this

    /** This record with another person shown: what was said of a pump was said of the one before (nothing said: no id yet). */
    fun anotherShown(): SourceRecord = copy(shown = if (pumpWhose.isEmpty()) "" else newShown())

    /**
     * This record once the person said whose pump [pump] is: the person's whose glucose shows ([same]) or someone else's.
     * Only while somebody's glucose shows ([spec]).
     */
    fun answerPump(
        pump: String,
        same: Boolean,
    ): SourceRecord {
        val person = spec?.person ?: return this
        val id = shown.ifEmpty { newShown() }
        return copy(
            shown = id,
            pumpWhose =
                PumpPerson
                    .answered(pumpWhose.mapValues { (_, a) -> WhosePump(a.shown, a.same) }, pump, person, id, same)
                    .mapValues { (_, a) -> PumpAnswer(a.shown, a.same) },
        )
    }

    /**
     * This record once the app of pump [pump] may be another person's than it was said to be (removed and installed again):
     * asked again, off the card until then. One nobody spoke of is the phone's person's, as before.
     */
    fun askPumpAgain(pump: String): SourceRecord =
        pumpWhose[pump]?.let { copy(pumpWhose = pumpWhose + (pump to it.copy(shown = ""))) } ?: this

    /**
     * Whose glucose shows for THE rule of whose pump shows ([PumpPerson]): [running] = what the phone reads, [site] = the
     * Nightscout pump id. The person shown and the answers count only while this record is about the same person as
     * [running] (the two can come a moment apart: never an answer with the next person's glucose).
     */
    fun pumpGlucose(
        running: SourceSpec,
        site: String?,
    ): PumpGlucose {
        val same = running.person.id == person
        return PumpGlucose(
            running.person,
            running.kind,
            site,
            shown.takeIf { same },
            if (same) {
                pumpWhose.mapValues { (_, a) ->
                    WhosePump(a.shown, a.same)
                }
            } else {
                pumpWhose.mapValues { (_, a) -> WhosePump("", a.same) }
            },
        )
    }

    /** The stored wear length of [kind] (minutes, 0 = the default; a source that says it has none). */
    fun wearOf(kind: SourceKind): Int =
        when (kind.wear) {
            SettingsSpec.Keys.LIBRE_LINK_UP_WEAR -> libreLinkUpWear
            SettingsSpec.Keys.NIGHTSCOUT_WEAR -> nightscoutWear
            SettingsSpec.Keys.JUGGLUCO_WEAR -> jugglucoWear
            SettingsSpec.Keys.MINI_MED_WEAR -> miniMedWear
            SettingsSpec.Keys.DEXCOM_WEAR -> dexcomWear
            else -> 0
        }

    /**
     * This record after a change of whose glucose: the Nightscout site, LibreLinkUp's pick and the Dexcom account were the
     * other person's, so none is read for the new one until the person confirms the site, picks again or signs in (docs/44
     * Appendix G finding 4). [except]: the source that reads the new person already keeps its own. The sensor's start set by
     * hand and which sensor it is were the other person's.
     */
    fun forAnotherPerson(except: SourceKind? = null): SourceRecord =
        copy(
            nightscoutUrl = nightscoutUrl.takeIf { except == SourceKind.Nightscout }.orEmpty(),
            libreLinkUpPatient = libreLinkUpPatient.takeIf { except == SourceKind.LibreLinkUp }.orEmpty(),
            dexcomShareAccount = dexcomShareAccount.takeIf { except == SourceKind.DexcomShare }.orEmpty(),
            careLinkPatient = careLinkPatient.takeIf { except == SourceKind.MiniMed }.orEmpty(),
            sensorLook = sensorLook.filterKeys { it == except?.id },
            manualStart = 0,
        ).anotherShown()

    /** This record with [kind]'s wear length set to [minutes]. */
    fun withWear(
        kind: SourceKind,
        minutes: Int,
    ): SourceRecord =
        when (kind.wear) {
            SettingsSpec.Keys.LIBRE_LINK_UP_WEAR -> copy(libreLinkUpWear = minutes)
            SettingsSpec.Keys.NIGHTSCOUT_WEAR -> copy(nightscoutWear = minutes)
            SettingsSpec.Keys.JUGGLUCO_WEAR -> copy(jugglucoWear = minutes)
            SettingsSpec.Keys.MINI_MED_WEAR -> copy(miniMedWear = minutes)
            SettingsSpec.Keys.DEXCOM_WEAR -> copy(dexcomWear = minutes)
            else -> this
        }

    /**
     * This record with the sensor the person says they wear through [kind] ([id] in [SensorCatalog]; null = not said):
     * its days become the source's wear length when the source's format takes them; not said keeps the length.
     */
    fun withSensor(
        kind: SourceKind,
        id: String?,
    ): SourceRecord {
        val sensor = SensorCatalog.of(id) ?: return copy(sensorLook = sensorLook - kind.id)
        val minutes = sensor.days?.let { it * MIN_PER_DAY }
        val fits = minutes != null && wearSpec(kind)?.coerce(minutes.toDouble())?.toInt() == minutes
        return copy(sensorLook = sensorLook + (kind.id to sensor.id)).let { if (fits) it.withWear(kind, minutes) else it }
    }

    /**
     * What [kind]'s sensor life needs from the person while [running] is THE source (the answer, or what an unanswered
     * phone reads): whose glucose, the valid wear length, the manual start (only [kind]'s own).
     */
    fun lifeOf(
        kind: SourceKind,
        running: SourceSpec?,
    ): LifeSettings {
        val wear = wearSpec(kind)?.let { f -> f.coerce(wearOf(kind).takeIf { it > 0 }?.toDouble() ?: f.default).toInt() } ?: 0
        // only the source it was set for (an unanswered record has no kind: what the phone reads then)
        val own = running?.kind == kind && (this.kind == null || this.kind == kind.id)
        return LifeSettings(running?.person, wear, manualStart.takeIf { own } ?: 0)
    }

    companion object {
        private const val MIN_PER_DAY = 24 * 60

        private fun newShown() = UUID.randomUUID().toString()

        fun of(spec: SourceSpec?) = SourceRecord().with(spec)

        /** [kind]'s wear length format (schema `wear` / `wearLibre`); null = the source says the length. */
        fun wearSpec(kind: SourceKind): NumberSpec? =
            kind.wear
                ?.let { key -> SettingsSpec.SETTINGS.first { it.android == "state:$key" } }
                ?.number
                ?.let(SettingsSpec.NUMBERS::get)
    }
}

/**
 * The source, kept in two files (`source.json` and `source-backup.json`) so one damaged file never stops monitoring: a
 * damaged file is quarantined and reported (home's data-problem banner) and reads as no answer, and then the other copy
 * answers. Without that, a damaged `source.json` would send the phone back to setup and silently stop the service and
 * its alerts. Writers use [update] (setup, Settings › Source); it writes the primary first, then the backup.
 */
class SourceStore(
    private val primary: StateStore<SourceRecord>,
    private val backup: StateStore<SourceRecord>,
) : StateStore<SourceRecord> {
    override val data: Flow<SourceRecord> = combine(primary.data, backup.data) { p, b -> if (p.spec != null) p else b }

    private val writing = Mutex()

    /** One write at a time over the two files: the end of a change of whose glucose comes by itself, whatever is on the screen. */
    override suspend fun update(transform: (SourceRecord) -> SourceRecord) =
        writing.withLock {
            val next = transform(data.first())
            primary.update { next }
            backup.update { next }
        }

    /**
     * Brings the two copies back in line at start (`AppGraph.monitorReady`): an answer only one file has is copied to
     * the other (a write cut between the two files, a quarantined file). The primary wins when both have one: it is
     * written first. A clear cut between the two writes comes back from the backup: on purpose, keeping monitoring is
     * the safe failure (setup clears it again).
     */
    suspend fun heal() {
        val p = primary.data.first()
        val b = backup.data.first()
        when {
            p.spec != null && p != b -> backup.update { p }
            p.spec == null && b.spec != null -> primary.update { b }
        }
    }
}

/**
 * THE gate of everything that leaves this phone (#402): the source of [records], null while a change of whose glucose isn't finished
 * ([SourceRecord.settled]); [unanswered] = what a phone with no answer reads. One record says both, so nobody who goes by this ever
 * sees the new source while the history is still the person's before.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun outgoingSource(
    records: Flow<SourceRecord>,
    unanswered: Flow<SourceSpec?>,
): Flow<SourceSpec?> =
    records
        .map { it.spec to it.settled }
        .distinctUntilChanged()
        .flatMapLatest { (spec, settled) ->
            when {
                !settled -> flowOf(null)
                spec != null -> flowOf(spec)
                else -> unanswered
            }
        }.distinctUntilChanged()

/**
 * What a phone with no answer reads (`AppGraph.inferSource`: an install updated from before the question, a damaged
 * source file), in this order: following another Sukrara → their Sukrara; else what this phone read itself last
 * ([lastReadHere]: the sensor or Juggluco); else a sensor pairing → your sensor; else Juggluco installed after setup
 * began → Juggluco; else whose the history is ([historyOwner]). [readings] null = not readable yet (before the first
 * unlock): the pairing decides until the next start after the unlock. The readings come before the pairing: switching
 * to Juggluco kept the pairing, so a Juggluco reader with an old (or ended) pairing was taken for a sensor reader and
 * its live readings went unread; and a sensor reader whose pairing was forgotten was taken for a Juggluco reader only
 * because Juggluco is installed. The lambdas are asked only when their turn comes (the follow and the setup record
 * are loaded then).
 */
suspend fun inferredSource(
    following: suspend () -> Boolean,
    readings: ReadingsRepository?,
    paired: suspend () -> Boolean,
    jugglucoAfterSetup: suspend () -> Boolean,
): SourceSpec? {
    if (following()) return SourceSpec.TheirSukrara
    readings?.let { lastReadHere(it) }?.let { return it }
    return when {
        paired() -> SourceSpec.YourSensor
        jugglucoAfterSetup() -> SourceSpec(Person.Yours, SourceKind.PhoneApp)
        readings != null -> historyOwner(readings)
        else -> null
    }
}

/**
 * The source this phone read itself last: the newer of its sensor's readings and Juggluco's (a source change keeps the
 * history, so both can be there); null = it read neither (a new install, a follower, imports only).
 */
suspend fun lastReadHere(readings: ReadingsRepository): SourceSpec? {
    val sensor = readings.spanOf(SourceKind.Sensor.readings).last
    val app = readings.spanOf(SourceKind.PhoneApp.readings).last
    return when {
        app != null && (sensor == null || app > sensor) -> SourceSpec(Person.Yours, SourceKind.PhoneApp)
        sensor != null -> SourceSpec.YourSensor
        else -> null
    }
}

/**
 * Whose the history on this phone is when nothing else says what it reads ([inferredSource]: a wearer without a
 * pairing, a follow that ended, both from before the question, a damaged source file): a reading this phone took from a
 * sensor or imported makes it your own (your sensor); one relayed by another Sukrara someone else's (their Sukrara: a
 * person change deletes the other's readings, so the two never mix); readings only from an online source (a
 * Nightscout site, LibreLinkUp) say nothing, since either person's glucose comes that way, so nothing is guessed and
 * setup asks; none = a new install. Without it the first answer adopted that history for the other person (your own
 * readings shown as a child's, or a child's Nightscout readings taken as yours) and answering the truth later deleted it.
 */
suspend fun historyOwner(readings: ReadingsRepository): SourceSpec? {
    val all = readings.span().count
    val relayed = readings.spanOf(SourceId.Relayed).count
    val online = readings.spanOf(SourceId.Online).count
    return when {
        // a reading this phone took from a sensor or imported: only your own glucose comes that way
        all > relayed + online -> SourceSpec.YourSensor

        relayed > 0 -> SourceSpec.TheirSukrara

        // an online source's readings are either person's: ask
        else -> null
    }
}
