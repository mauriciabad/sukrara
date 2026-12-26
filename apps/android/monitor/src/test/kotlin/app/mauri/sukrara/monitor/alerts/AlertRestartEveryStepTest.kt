// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Episode
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.ScenarioDevice
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.data.json.SukraraJson
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Modifier
import java.time.Instant
import java.time.ZoneOffset
import java.util.TreeMap

/**
 * Every shared timeline through the real [AlertRuntime] twice: as it is, and with the process ending after every single input
 * (a new runtime over what was saved, read back from its file). What rings must be the same, and so must what stands on the
 * phone, except for what [KNOWN] and [KNOWN_ALONE] say of a timeline, moment by moment.
 */
class AlertRestartEveryStepTest {
    @get:Rule val folder = TemporaryFolder()

    /**
     * `alert_state.json` as a phone has it: every change writes the whole record, as the app writes it, and a process reads it
     * once, when it starts. In between it goes by what it holds in memory, as DataStore does.
     */
    private class SavedRecord(private val file: File) : StateStore<AlertRecord> {
        private val held = MutableStateFlow(AlertRecord())
        override val data: Flow<AlertRecord> = held

        override suspend fun update(transform: (AlertRecord) -> AlertRecord) {
            held.update(transform)
            file.writeText(SukraraJson.encodeToString(AlertRecord.serializer(), held.value))
        }

        fun processStarts() {
            val before = held.value
            held.value = if (file.exists()) SukraraJson.decodeFromString(AlertRecord.serializer(), file.readText()) else AlertRecord()
            assertEquals("what the file brings back", allOf(before), allOf(held.value))
        }

        /** Every field of [record]: an [Episode] has no text of its own, so its fields are read one by one. */
        private fun allOf(record: AlertRecord): String {
            val memories = listOfNotNull(record.machine?.local, record.machine?.shared)
            val episodes =
                memories.flatMap { it.episodes.values }.map { e ->
                    Episode::class.java.declaredFields
                        .filterNot { Modifier.isStatic(it.modifiers) }
                        .associate { f -> f.name to f.apply { isAccessible = true }.get(e) }
                }
            return record.toString().replace(Regex("""[\w.]+Episode@\w+"""), "…") + episodes
        }
    }

    /** The shade: what [FakePresenter] keeps, with all of what each notification says. */
    private class Shade(private val base: FakePresenter, private val now: () -> Long) : AlertPresenter by base {
        val says = mutableMapOf<AlertGroup, String>()
        val rings = mutableListOf<String>()

        override fun show(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?, relaxedMin: Int, now: Long) {
            base.show(firing, settings, silent, who, relaxedMin, now)
            val r = firing.reading
            val look = r?.let { AlertLiveValue.look(it, now) }
            says[firing.kind.group] =
                "${firing.kind.wire} value=${r?.mgdl} arrow=${look?.arrow} late=${look?.late} old=${look?.struck} " +
                "treated=${firing.treated} escalated=${firing.escalated} remind=$relaxedMin threshold=${firing.threshold}"
            if (!silent) rings += "${now()} ${firing.kind.wire} value=${r?.mgdl} treated=${firing.treated}"
        }

        override fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long) {
            base.showMuted(group, side, kind, until, settings, now)
            says[group] = "muted ${side.wire} until=$until"
        }

        override fun clear(group: AlertGroup) {
            base.clear(group)
            says.remove(group)
        }

        fun up(group: AlertGroup) = if (base.isShowing(group)) says[group] ?: "?" else "-"
    }

    private class Device(settings: AlertSettings, t0: Long, file: File, private val dies: Boolean, private val feeds: Boolean) :
        ScenarioDevice {
        private val clock = FakeClock(Instant.ofEpochSecond(t0))
        private val saved = SavedRecord(file)
        private val rig = AlertRig(clock, saved)
        val shade = Shade(rig.presenter) { rig.elapsed ?: t0 }
        private var runtime = rig.runtime(presenter = shade)
        private var source = AlertInput.Source(t0)
        private var newest: Reading? = null

        /** The scenario's time -> what stands then. */
        val seen = TreeMap<Long, Map<String, String>>()

        init {
            runBlocking {
                rig.store.setSettings(settings)
                runtime.onState(rig.wearerState(latest = null))
            }
        }

        private fun at(t: Long, elapsed: Long) {
            clock.instant = Instant.ofEpochSecond(t)
            rig.elapsed = elapsed
            // the clock was set back: the app leaves out what it stamped before, for good (`EarlierClock`)
            if (newest?.t?.isAfter(clock.instant) == true) newest = null
        }

        private suspend fun feed() {
            if (feeds) runtime.onState(stateWith(newest))
        }

        private fun stateWith(r: Reading?) =
            rig.wearerState(latest = null).copy(
                latest = r,
                recent = listOfNotNull(r),
                monitoringStartedAt = source.startedAt?.let(Instant::ofEpochSecond),
                startedAnew = source.anew,
            )

        /** The process dies and starts again over what it saved; gives what the driver must know of it: never its silent shows. */
        private suspend fun dieAndStart(): List<AlertEffect> {
            if (!dies) return emptyList()
            saved.processStarts()
            runtime = rig.runtime(presenter = shade)
            val back = runtime.start().filterNot { (it is AlertEffect.Fire && it.silent) || it is AlertEffect.Show }
            feed()
            return back
        }

        private fun look() {
            seen[rig.elapsed!!] = AlertGroup.entries.associate { it.wire to shade.up(it) }
        }

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                at(t, elapsed)
                when (input) {
                    is AlertInput.Settings -> rig.store.setSettings(input.settings)
                    is AlertInput.Treatments -> rig.treatments.value = treatmentsOf(input.doses)
                    is AlertInput.Source -> source = input
                    is AlertInput.Reading -> newest = readingOf(input.reading)
                    else -> Unit
                }
                val did = runtime.process(input)
                feed()
                (did + dieAndStart()).also { look() }
            }

        private fun readingOf(r: AlertReading) =
            Reading(
                Instant.ofEpochSecond(r.t),
                r.mgdl,
                null,
                SourceId.Libre3,
                r.rate?.let {
                    ReadingTrend(it, TrendRate.plainBand(it), TrendFrom.entries.first(), r.held)
                },
            )

        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                at(t, elapsed)
                saved.processStarts()
                runtime = rig.runtime(presenter = shade)
                val back = runtime.start()
                feed()
                (back + dieAndStart()).also { look() }
            }

        override fun imported(mgdl: Int, at: Long, t: Long, elapsed: Long) =
            runBlocking {
                at(t, elapsed)
                val r = rig.reading(mgdl, Instant.ofEpochSecond(at)).copy(source = SourceId("import-file"))
                runtime.onState(stateWith(r))
                dieAndStart()
                look()
            }

        override fun zone(zone: ZoneOffset) {
            rig.zone = zone
        }

        override fun wrist(): Set<String> = rig.published.wristKinds

        override fun lock(locked: Boolean) =
            runBlocking {
                rig.locked = locked
                if (!locked) runtime.unlocked()
                dieAndStart()
                Unit
            }

        override fun swiped(kind: AlertKind) =
            runBlocking {
                val id =
                    rig.presenter.posts
                        .last { it.kind.group == kind.group }
                        .id
                rig.presenter.gone += kind.group
                runtime.dismissed(kind.wire, id)
                dieAndStart()
                Unit
            }
    }

    /** Every moment from which the two phones show something else than before it: `<min>:<s> <group>: <whole> | <dying>`. */
    private fun differences(
        whole: Device,
        dying: Device,
    ): List<String> {
        val t0 = whole.seen.keys.firstOrNull() ?: return emptyList()
        val last = mutableMapOf<String, String>()
        return (whole.seen.keys + dying.seen.keys).toSortedSet().flatMap { t ->
            val a =
                whole.seen
                    .floorEntry(t)
                    ?.value
                    .orEmpty()
            val b =
                dying.seen
                    .floorEntry(t)
                    ?.value
                    .orEmpty()
            (a.keys intersect b.keys).mapNotNull { group ->
                val now = apart(a.getValue(group), b.getValue(group))
                val was = last.put(group, now) ?: SAME
                if (now == was) null else "%d:%02d %s: %s".format((t - t0) / 60, (t - t0) % 60, group, now)
            }
        }
    }

    /** What two notifications say differently: which alert it is, or the words that differ of the same one. */
    private fun apart(
        a: String,
        b: String,
    ): String {
        if (a == b) return SAME
        val (x, y) = a.split(' ') to b.split(' ')
        if (x.first() != y.first() || x.size != y.size) return "${x.first()} | ${y.first()}"
        val (l, r) = x.zip(y).filter { it.first != it.second }.unzip()
        return "${l.joinToString(" ")} | ${r.joinToString(" ")}"
    }

    private fun compare(feeds: Boolean) {
        val wrong = mutableListOf<String>()
        for (sc in AlertScenarios.load()) {
            if (feeds && !hubTells(sc)) continue
            lateinit var whole: Device
            lateinit var dying: Device
            AlertScenarios.run(sc) { s, t -> Device(s, t, folder.newFile(), dies = false, feeds).also { whole = it } }
            AlertScenarios.run(sc) { s, t -> Device(s, t, folder.newFile(), dies = true, feeds).also { dying = it } }
            if (whole.shade.rings !=
                dying.shade.rings
            ) {
                wrong += "${sc.file}: ${sc.title}: rang ${whole.shade.rings}, but ${dying.shade.rings}"
            }
            val differs = differences(whole, dying)
            val known = (if (feeds) KNOWN else KNOWN + KNOWN_ALONE).filterKeys { sc.title.startsWith(it) }.values.flatten()
            if (differs != known) wrong += "${sc.file}: ${sc.title}: on the phone $differs, but known is $known"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /**
     * The hub's state would need the scenario's sensor, imports and clock: those run without it only. But a scan is the hub's own word,
     * told again at every start (#416), also with the clock set back since.
     */
    private fun hubTells(sc: AlertScenarios.Scenario): Boolean {
        val events = sc.lines.flatMap { it.events }
        return events.none {
            (it.startsWith("sensor") && it !in READS) || it.startsWith("import") || (it.startsWith("clock") && SCAN !in events)
        }
    }

    @Test fun startAlone() = compare(feeds = false)

    @Test fun startAndTheHub() = compare(feeds = true)

    private companion object {
        const val SAME = "the same"
        const val SCAN = "sensor scanned"

        /** What of a sensor needs nothing but its readings and the source's start. */
        val READS = setOf("sensor on", "sensor off", SCAN)
        val NO_DATA_AGAIN = listOf("22:00 no_data: arrow=○ old=true | arrow=null old=false", "80:00 no_data: the same")

        /**
         * What the notification of the phone that goes on says | what the one that starts again says, and from when until when. No
         * ring differs. An alert that just rang takes a newer value only 10 s later ([AlertLiveValue.AFTER_RING_S]), which here is
         * the next minute; a start shows the newest reading at once.
         */
        val KNOWN =
            mapOf(
                // it rang at *Alert me anyway*, and the next reading came in the same moment
                "Alert me anyway during a rise" to listOf("4:00 level: value=63 | value=64", "5:00 level: the same"),
            )

        /**
         * The same in the run without the hub only: the app's hub gives the readings again after a start, which ends the two of
         * another value; the others aren't run with it.
         */
        val KNOWN_ALONE =
            mapOf(
                // the clock put right made the last reading old as it rang, and a fresh one came in the same moment
                "Alert me anyway while the clock is set back" to
                    listOf("8:00 level: arrow=○ late=true old=true | arrow=→ late=false old=false", "9:00 level: the same"),
                // another value for the time of the reading that rang: a start shows the one that rang until a newer reading
                "Readings that arrive out of order" to
                    listOf("7:00 level: value=120 arrow=⇈ | value=65 arrow=⇊", "8:00 level: the same"),
                "The newest reading corrected back into range" to
                    listOf("6:00 level: value=75 arrow=↘ | value=52 arrow=⇊", "7:00 level: the same"),
                // *No data* says the last value as it looked when it rang; a start posts it again, as that value looks by then
                "Import history never puts off No data" to NO_DATA_AGAIN,
                "Nor on a follower's device: it gets the imported readings" to NO_DATA_AGAIN,
            )
    }
}
