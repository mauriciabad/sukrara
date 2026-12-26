// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.data.libreview.LibreViewLogin
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading as Measured
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.CurrentSensor
import app.mauri.sukrara.integrations.librelinkup.LluUploader
import app.mauri.sukrara.integrations.libreview.LibreViewClient
import app.mauri.sukrara.integrations.libreview.LibreViewQueue
import app.mauri.sukrara.integrations.libreview.LibreViewUploader
import app.mauri.sukrara.integrations.libreview.LvAuth
import app.mauri.sukrara.integrations.libreview.LvDevice
import app.mauri.sukrara.integrations.libreview.LvGlucose
import app.mauri.sukrara.integrations.libreview.LvOwn
import app.mauri.sukrara.integrations.libreview.LvPageState
import app.mauri.sukrara.integrations.libreview.LvReadings
import app.mauri.sukrara.integrations.libreview.LvState
import app.mauri.sukrara.integrations.libreview.LvTakeOver
import app.mauri.sukrara.integrations.libreview.LvUnsent
import app.mauri.sukrara.integrations.upload.SentRanges
import app.mauri.sukrara.integrations.upload.Span
import app.mauri.sukrara.integrations.upload.UploadStatus
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant

/**
 * [SameAsSource]: the Nightscout site is where the glucose comes from, so it gets nothing back. [LibreAppUnknown]: the Libre app
 * uploads, and LibreLinkUp doesn't say which one it is. [LibreAppStopped]: it stopped uploading right after a sign-in of ours.
 */
enum class UploadState { Off, SignIn, SignInAgain, OtherDevice, SameAsSource, LibreAppUnknown, LibreAppStopped, Waiting, Sent, Behind, Failing }

/** Why something didn't go up; the words are Swift's. */
enum class UploadTrouble { Offline, Busy, Maintenance, Password, Refused, NoAnswer }

/** The upload to LibreView now, whole. Times are epoch seconds, 0 = none. */
data class LibreViewNow internal constructor(
    val state: UploadState,
    val isOn: Boolean,
    val glucose: Boolean,
    /** Insulin, carbs and notes. */
    val treatments: Boolean,
    /** LibreView refused the last ones: they go again once one of them, or a setting, changes. Glucose goes on. */
    val refusesTreatments: Boolean,
    /** The Libre app uploads the glucose, and only the treatments go up: the device that LibreView shows them under; "" = not so. */
    val beside: String,
    /** "" = no account. */
    val email: String,
    /** The last upload and how many values it had; [UploadState.Behind], [UploadState.LibreAppStopped]: since when. */
    val at: Long,
    val count: Int,
    val trouble: UploadTrouble?,
    /** Glucose goes up from here on. */
    val from: Long,
    /**
     * *Send earlier glucose*: since then this iPhone has the sensor, and LibreView lacks something of it that goes up only when asked
     * for. What the sensor told before its first scan here isn't meant: another phone had it.
     */
    val earlier: Long,
    val everyMinutes: Double,
    /** Home's word: since when LibreView lacks hours of glucose for another reason than the internet, whatever [state] says; 0 = it doesn't. */
    val behind: Long,
)

/** One value of the sensor by its own minute. */
class SensorValue(val minute: Int, val mgdl: Int, val at: Long, val rate: Double?)

/** What came of a sign-in or a takeover. [NotThere]: no Nightscout site answers at that address. */
enum class UploadAnswer { Done, OtherDevice, WrongPassword, Offline, Maintenance, NotThere, NoAnswer }

/**
 * A person's glucose, insulin, carbs and notes on their way to LibreView: Android's [LibreViewUploader] with iOS under it. There
 * is no loop: an iPhone runs for some seconds when its sensor wakes it, so every batch of readings brings its own upload when one
 * is due, and says when that is over. Everything is done one after the other in the order it was said. Any thread may call it.
 *
 * [tell]: the whole state at every change. [lacks]: from which minute of its life on the sensor should send its 5-minute values
 * again, for LibreView hasn't got them and nobody else has. [histories]: of these only the log is read, for the glucose is told.
 * [server]: a made-up LibreView on this computer; the app gives null.
 */
class LibreViewSending internal constructor(
    web: Web,
    files: Files,
    secrets: Secrets,
    histories: Histories,
    server: String?,
    failed: (String) -> Unit,
    private val tell: (LibreViewNow) -> Unit,
    private val lacks: (Int) -> Unit,
    private val clock: Clock,
) {
    constructor(
        web: Web,
        files: Files,
        secrets: Secrets,
        histories: Histories,
        server: String?,
        failed: (String) -> Unit,
        tell: (LibreViewNow) -> Unit,
        lacks: (Int) -> Unit,
    ) : this(web, files, secrets, histories, server, failed, tell, lacks, SystemClock)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Survived.report("sending", e) })
    private val todo = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val state = KeptState(files, "libreview-upload", LvState.serializer(), LvState())
    private val unsent = KeptState(files, "libreview-unsent", LvUnsent.serializer(), LvUnsent())
    private val sensor = MutableStateFlow<CurrentSensor?>(null)
    private val whose = Whose(histories)

    /** The app that uploads the glucose, while that isn't this iPhone. */
    private val libreApp = MutableStateFlow<LluUploader?>(null)

    private var newest = 0

    /** The sensor with the minute it is warm. */
    private val worn = MutableStateFlow<Worn?>(null)

    private class Worn(val life: CurrentSensor, val warm: Int)
    private val latest = MutableStateFlow<Measured?>(null)

    /** By sensor, the minutes it was asked for and hadn't: it is asked once, not after every start. */
    private val none = KeptState(files, "libreview-none", MapSerializer(String.serializer(), ListSerializer(Span.serializer())), emptyMap())

    private val login = LibreViewLogin(SwiftSecrets(secrets))
    private val uploader =
        LibreViewUploader(
            KeptSettings(files),
            SwiftSecrets(secrets),
            state,
            unsent,
            whose.treatments,
            emptyFlow(),
            sensor,
            login,
            whose.role,
            SwiftWeb(web).let { http -> server?.let { LibreViewClient(http, "$it/lv/assets", "$it/lv/librelink-config", true) } ?: LibreViewClient(http) },
            clock,
            Dispatchers.Default,
            failed,
            whose.hold,
            latest = latest,
            officialApp = libreApp,
            deviceId = LvDevice::of,
        )

    init {
        scope.launch {
            for (what in todo) {
                try {
                    what()
                } catch (e: Exception) {
                    Survived.report("sending", e)
                }
            }
        }
        next { uploader.load() }
        scope.launch {
            combine(uploader.page, state.data, unsent.data, combine(none.data, worn, ::Pair), uploader.glucoseBehind) { p, st, u, (no, w), behind ->
                now(p, st, w?.let { earlier(st, u, no.of(it), it) } ?: 0, behind?.epochSecond ?: 0)
            }
                .distinctUntilChanged()
                .collect(tell)
        }
    }

    private fun next(what: suspend () -> Unit) {
        todo.trySend(what)
    }

    /**
     * The sensor this iPhone reads for its own person, whose log [history] is. [since]: when it was scanned here last (epoch s; 0 = not known). What it had told before
     * its first scan here is of whoever read it then, and never goes up from here: LibreView would count it twice ([LvOwn]).
     */
    fun sensor(history: String, serial: String, start: Long, end: Long, wearMinutes: Int, warmupMinutes: Int, since: Long) =
        next {
            if (sensor.value?.serial != serial) newest = 0
            sensor.value =
                CurrentSensor(serial, Instant.ofEpochSecond(start), Instant.ofEpochSecond(end), wearMin = wearMinutes, scanned = since.takeIf { it > 0 }?.let(Instant::ofEpochSecond))
            worn.value = Worn(sensor.value!!, warmupMinutes)
            whose.opens(history, true, SourceKind.Sensor.id, SourceId.Libre3.id)
            libreApp.value = null
        }

    /**
     * Their own glucose comes from LibreLinkUp, so the Libre app uploads it: only the entries go up, as the app that it isn't
     * (docs/45). [deviceType]: which one it is, as LibreLinkUp says (0 = it didn't); [newest], [answered]: its newest reading, and
     * when it last said something (epoch s, 0 = nothing yet). Called at every answer of it: it shows whether that upload goes on.
     */
    fun libreApp(history: String, deviceType: Int, newest: Long, answered: Long, done: () -> Unit) =
        next {
            try {
                noSensor()
                // before whose it is: which app must not be signed in as is known by then
                libreApp.value = LluUploader(deviceType.takeIf { it != 0 }, moment(newest), moment(answered))
                whose.opens(history, true, SourceKind.LibreLinkUp.id, SourceId.LibreLinkUp.id)
                uploader.upload()
            } finally {
                done()
            }
        }

    private fun moment(s: Long): Instant? = if (s > 0) Instant.ofEpochSecond(s) else null

    private fun noSensor() {
        sensor.value = null
        worn.value = null
        latest.value = null
    }

    /** The glucose comes from somewhere else: nothing goes up. [another]: it is somebody else's, so what waited goes too (#402). */
    fun noSensor(another: Boolean) =
        next {
            whose.opens(null, true, "", "")
            noSensor()
            libreApp.value = null
            if (another) uploader.leavePerson()
        }

    /** What the sensor said: its live value, and 5-minute values it keeps. [done]: all that could be done about them is. */
    fun readings(serial: String, live: SensorValue?, fives: List<SensorValue>, done: () -> Unit) =
        next {
            try {
                if (serial != sensor.value?.serial) return@next
                val batch = LvReadings(serial, live?.let(::value), fives.filter { it.minute % LibreViewQueue.SLOT_MIN == 0 }.map(::value))
                live?.let {
                    newest = maxOf(newest, it.minute)
                    latest.value = Measured(Instant.ofEpochSecond(it.at), it.mgdl, null, SourceId.Libre3)
                }
                val isDue = uploader.hear(batch)
                look()
                // without glucose only what is due of the log goes, and this is when there is time for it
                if (isDue || !uploader.settingsFlow.first().glucose) uploader.upload()
            } finally {
                done()
            }
        }

    private fun value(v: SensorValue) = LvGlucose(v.minute, v.mgdl, v.at, v.rate)

    /** Uploads what waits: Sukrara was opened, iOS gave it a moment, or the internet is back. */
    fun look(done: () -> Unit) =
        next {
            try {
                uploader.upload()
            } finally {
                done()
            }
        }

    /** Something in the log changed: it goes up at once, also after LibreView refused what was there before. */
    fun logged(done: () -> Unit) =
        next {
            try {
                uploader.changed()
                uploader.upload()
            } finally {
                done()
            }
        }

    /** The sensor sent again all that it keeps from that minute on ([lacks]), and all of it was handed over: the rest it hasn't got. */
    fun resent(from: Int) =
        next {
            missing { w, first ->
                val had = none.data.first().of(w)
                val hasNot = had.toMutableSet()
                while (true) hasNot += first(hasNot)?.takeIf { it >= from }?.toLong() ?: break
                if (hasNot != had) none.update { mapOf(w.life.serial to SentRanges.ranges(hasNot)) }
            }
        }

    /** Says what only the sensor has: after every batch, until it was sent again or is known not to be there. */
    private suspend fun look() = missing { w, first -> first(none.data.first().of(w))?.let(lacks) }

    /** [what] gets the way to the first value that LibreView lacks and nothing here has, but for those the sensor hasn't got. */
    private suspend fun missing(what: suspend (Worn, (Set<Long>) -> Int?) -> Unit) {
        val w = worn.value ?: return
        val st = state.data.first()
        if (st.glucoseFrom <= 0 || newest == 0) return
        val own = LvOwn.of(st, w.life.serial, w.life.scannedS)
        val held = unsent.data.first()
        what(w) { none -> lacking(st, held, none, w, own, newest - OLD) }
    }

    private fun lacking(st: LvState, held: LvUnsent, none: Set<Long>, w: Worn, own: LvOwn, newest: Int): Int? =
        LibreViewQueue.lacking(
            st.sensors.firstOrNull { it.serial == w.life.serial },
            held.takeIf { it.serial == w.life.serial }?.history.orEmpty(),
            w.life.start.epochSecond,
            own,
            w.warm,
            newest,
            none,
        )

    private fun Map<String, List<Span>>.of(w: Worn): Set<Long> = SentRanges.expand(this[w.life.serial].orEmpty())

    private val CurrentSensor.scannedS: Long get() = scanned?.epochSecond ?: 0

    // MARK: what a person does

    fun signIn(email: String, password: String, answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            // whose glucose it is isn't known yet: signing in as the Libre app's own app would end its upload
            if (whose.now == null) return@asks UploadAnswer.NoAnswer
            when (val a = uploader.signIn(email, password)) {
                is LvAuth.SignedIn -> UploadAnswer.Done
                LvAuth.OtherDevice -> UploadAnswer.OtherDevice
                LvAuth.BadCredentials -> UploadAnswer.WrongPassword
                LvAuth.Guarded -> UploadAnswer.NoAnswer
                is LvAuth.Failed -> answer(a.why)
            }
        }

    fun signOut(answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            login.signOut()
            uploader.followLogin(login.current())
            UploadAnswer.Done
        }

    fun takeOver(answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            if (whose.now == null) return@asks UploadAnswer.NoAnswer
            when (val a = uploader.takeOver()) {
                LvTakeOver.Done -> UploadAnswer.Done
                LvTakeOver.SignIn -> UploadAnswer.WrongPassword
                is LvTakeOver.Failed -> answer(a.why)
            }
        }

    fun turn(on: Boolean, answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            uploader.change { it.copy(on = on) }
            UploadAnswer.Done
        }

    /** Each goes up from the moment it is chosen; what LibreView has already is corrected either way. */
    fun choose(glucose: Boolean, treatments: Boolean, answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            uploader.change { it.copy(glucose = glucose, treatments = treatments) }
            UploadAnswer.Done
        }

    /** After [UploadState.LibreAppStopped], once the person signed in to the Libre app again. */
    fun sendAgain(answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            uploader.sendAgain()
            UploadAnswer.Done
        }

    fun every(minutes: Double, answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            uploader.setInterval(minutes)
            UploadAnswer.Done
        }

    /**
     * *Send earlier glucose*: all the sensor told since its first scan here, and what waits of the ones before. Another phone can
     * have sent some of it only if the sensor went there and back.
     */
    fun sendEarlier(answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            worn.value?.let { w ->
                val st = state.data.first()
                listOfNotNull(untold(st, w.life).takeIf { it > 0 }, before(st, unsent.data.first())).minOrNull()?.let { uploader.sendEarlier(it) }
            }
            look()
            UploadAnswer.Done
        }

    /** The first value that can be this iPhone's: the sensor hadn't told it yet at its first scan here (0 = no scan known). */
    private fun untold(st: LvState, life: CurrentSensor): Long {
        val first = st.sensors.firstOrNull { it.serial == life.serial }?.scannedS ?: life.scannedS
        return if (first > 0) first - LvOwn.TOLD_S + 1 else 0
    }

    /** Since when something of the sensors before this one waits for the person's word. */
    private fun before(st: LvState, kept: LvUnsent): Long? =
        kept.rests.mapNotNull { b -> LvOwn.of(st, b.serial).let { own -> b.history.filter { it !in own }.minOfOrNull { it.epochSec } } }.minOrNull()

    /** [LibreViewNow.earlier]: since when LibreView lacks what only a person's word sends, 0 = nothing. */
    private fun earlier(st: LvState, kept: LvUnsent, none: Set<Long>, w: Worn): Long {
        if (st.glucoseFrom <= 0) return 0
        before(st, kept)?.let { return it }
        val from = untold(st, w.life)
        val until = maxOf(st.glucoseFrom, st.aloneFrom - LvOwn.TOLD_S)
        if (from <= 0 || until <= from + EARLIER_S) return 0
        val own = LvOwn.of(st, w.life.serial, w.life.scannedS)
        val waits = kept.serial == w.life.serial && kept.history.any { it.epochSec in from..until && it !in own }
        val sensorHas = lacking(st, kept, none, w, LvOwn(from, 0), ((until - w.life.start.epochSecond) / 60).toInt() - 1) != null
        return if (waits || sensorHas) from + LvOwn.TOLD_S - 1 else 0
    }

    /** One answer always; then what the change lets go up, without the person waiting for it. */
    private fun asks(answer: (UploadAnswer) -> Unit, what: suspend () -> UploadAnswer) =
        next {
            val a =
                try {
                    what()
                } catch (e: Exception) {
                    Survived.report("sending", e)
                    UploadAnswer.NoAnswer
                }
            answer(a)
            uploader.upload()
        }

    private fun answer(why: Trouble) =
        when (trouble(why)) {
            UploadTrouble.Offline -> UploadAnswer.Offline
            UploadTrouble.Maintenance -> UploadAnswer.Maintenance
            else -> UploadAnswer.NoAnswer
        }

    private fun now(p: LvPageState, st: LvState, earlier: Long, behind: Long): LibreViewNow {
        val s = p.status
        val from = p.glucoseFrom?.epochSecond ?: 0
        return LibreViewNow(
            when (s) {
                UploadStatus.Setup -> if (p.signInAgain) UploadState.SignInAgain else UploadState.SignIn
                UploadStatus.AuthFailed -> UploadState.OtherDevice
                UploadStatus.OfficialAppUploads -> UploadState.LibreAppUnknown
                is UploadStatus.LibreAppStopped -> UploadState.LibreAppStopped
                UploadStatus.Waiting -> UploadState.Waiting
                is UploadStatus.Ok -> UploadState.Sent
                is UploadStatus.Behind -> UploadState.Behind
                is UploadStatus.Failing -> UploadState.Failing
                else -> UploadState.Off
            },
            p.settings.on,
            p.settings.glucose,
            p.settings.treatments,
            st.refused,
            p.besideAs?.device.orEmpty(),
            p.email,
            when (s) {
                is UploadStatus.Behind -> s.since.epochSecond
                is UploadStatus.LibreAppStopped -> s.since.epochSecond
                else -> st.lastOkMs / 1000
            },
            st.lastCount,
            when (s) {
                is UploadStatus.Behind -> s.why
                is UploadStatus.Failing -> s.why
                else -> null
            }?.let(::trouble),
            from,
            earlier,
            p.intervalMin,
            behind,
        )
    }

    private companion object {
        /** The newest 5-minute value is about 17 minutes old, one more is never missed. */
        const val OLD = 25

        /** Less than that isn't worth a question: what is measured in the sensor's first quarter of an hour here, and some minutes. */
        const val EARLIER_S = LvOwn.TOLD_S + 600
    }
}
